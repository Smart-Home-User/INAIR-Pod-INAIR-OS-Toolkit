package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One press of the Voice commands action: get the microphone (through Shizuku or Root, like Bluetooth Input's
 * Voice), listen once until the speaker pauses, match what was heard (VoiceCommands), ask "yes" when it's only close
 * or it closes something, then run it and say what happened on a card on the screen it was started from: the
 * external display (the glasses card, or INAIR's notification banner), or the Pod's own screen without one. Pressing
 * again stops listening, or answers yes. Heard words are never stored or logged.
 */
final class VoiceCommandSession {
    private static final String TAG = "INAIRVoiceCommands";
    private static final long LISTEN_MS = 9_000L, CONFIRM_MS = 6_000L, RESULT_MS = 3_500L, WARNING_MS = 5_500L;
    /** The question's microphone listens this long; the question itself stays at most QUESTION_MAX_MS. */
    static final long QUESTION_MIC_MS = 10_000L, QUESTION_MAX_MS = VoiceQuestionLayout.MAX_MS;
    /** A question's listen that ended without yes or no listens again only with this much microphone time left. */
    private static final long QUESTION_RELISTEN_MS = 1_500L;

    /** The service's side: the display, the microphone, launching, automations, gestures, widgets and timers. */
    interface Host {
        PrivilegeBridge bridge();
        boolean presenting();
        Context renderContext();
        void microphone(boolean on, java.util.function.Consumer<Boolean> ready);
        void launch(String packageName);
        void runAutomation(String key);
        /** Switches to a gesture mode (starting custom gestures when they're off); null, or why not. */
        String gestureMode(String mode);
        /** Turns custom gestures on or off; null, or why not. */
        String customGestures(boolean on);
        /** "show" (page -1: preferred), "page", "next", "previous", "close"; null, or why not. */
        String widgets(String what, int page);
        /** A timer or stopwatch command id (VoiceCommands), seconds for a new timer; null, or why not. */
        String time(String command, int seconds);
        /** Custom gestures are on (not Native Air Mouse). */
        default boolean customActive() { return false; }
        /** Opens an AI assistant choice (AssistantChoices) the way the AI & Voice Assistant button does. */
        default void assistant(String choice) { }
    }

    /** ASKING: a yes/no question is on its way to a screen; a press counts as yes only once it's there (CONFIRMING). */
    private enum Phase { IDLE, PREPARING, LISTENING, ASKING, CONFIRMING, RUNNING }

    private final Context context;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitVoiceCommands");
        thread.setDaemon(true);
        return thread;
    });
    /** Reads this press's names to match (launcher labels, automations, modes, pages) while the microphone starts. */
    private final ExecutorService namesLoader = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ToolkitVoiceNames");
        thread.setDaemon(true);
        return thread;
    });
    /** The names for the current press (read when it was pressed); null between presses. */
    private java.util.concurrent.Future<VoiceCommands.Names> namesForPress;
    /** The names once read for this press (one read per press). */
    private VoiceCommands.Names pressNames;
    /** The user closed this press's card (a tap or Home): no more cards until the next press. */
    private boolean closedByUser;
    private PodVolumeController volume;
    private SpeechRecognizer recognizer;
    private Phase phase = Phase.IDLE;
    private long phaseSince;
    /** Read by the worker too, just before it changes something. */
    private volatile int generation;
    /** The press whose TV command is being sent (a closed card cancels it). */
    private int tvTicket = -1;
    /** A press is listening (the page's Test a command waits for it; there's one microphone). Main thread. */
    static boolean listening;
    /** {@code presenting}: started on the external display, so its cards go there; otherwise to the Pod's own screen. */
    private boolean presenting, single;
    /** When this press and its current listen happened (uptime ms, -1 not yet), for the timing log. No words. */
    private long pressAt, listenAt, readyAt, speechAt, firstWordsAt, lastWordsAt, endAt;
    private VoiceCommands.Match pending;
    private long lastPartialAt, settleAt;
    /** The words heard so far in this listen: a press, the time limit or a pause uses them (see HeardWords). */
    private final HeardWords words = new HeardWords();
    /** A pause after some words: the command is complete, without waiting for the recognizer to end by itself. */
    private final Runnable settle = () -> {
        // A provisional Yes must neither approve nor cut off a delayed final result.
        if (phase == Phase.CONFIRMING && words.any() && confirmation(words.all(), words.others(), true) == 1) return;
        if ((phase == Phase.LISTENING || phase == Phase.CONFIRMING) && words.any()) useWords(phase == Phase.CONFIRMING, "pause");
    };
    /** This press asked for the microphone and hasn't given it back yet. */
    private boolean micHeld;
    /**
     * The yes/no question that stays until it's answered (-1: none on its way or showing), whether it's on a screen,
     * when its microphone stops (uptime ms) and when it was shown. Main thread.
     */
    private int questionId = -1, questionCount;
    private boolean questionShown, questionCue;
    private long questionMicUntil, questionShownAt;
    /**
     * A yes or no said, or the voice button, went to the helper for the question on a screen (it decides, in order
     * with taps and Home); how, for the log. Main thread.
     */
    private boolean questionAnswered;
    private String questionAnswerVia;
    /** A question nobody answers ends after a while. */
    private final Runnable questionTimeout = () -> {
        if (phase != Phase.CONFIRMING || questionId < 0) return;
        Log.i(TAG, "Voice outcome answer=none via=no_answer");
        finish(card("Nothing was changed", "No answer", PodUi.SECONDARY), RESULT_MS);
    };
    /** The helper never answered a spoken answer (it went away): nothing runs. */
    private final Runnable answerTimeout = () -> {
        if (phase != Phase.CONFIRMING || !questionAnswered) return;
        Log.i(TAG, "Voice outcome answer=none via=no_reply");
        finish(card("Nothing was changed", "Try again", PodUi.SECONDARY), RESULT_MS);
    };
    private final Runnable prepareTimeout = () -> {
        if (phase == Phase.PREPARING) finish(card("Microphone not ready", "Try again", PodUi.WARNING), WARNING_MS);
    };
    /** A step that never answers (a helper that went away) ends quietly. */
    private final Runnable runTimeout = () -> { if (phase == Phase.RUNNING) finish(null, 0); };
    /** A question that never reaches a screen (a stalled helper) doesn't keep the microphone. */
    private final Runnable askTimeout = () -> {
        if (phase == Phase.ASKING) finish(card("Nothing was changed", "Try again", PodUi.SECONDARY), RESULT_MS);
    };
    /** The listening limit: the words heard so far count (stopping now can drop them); without any, stop and wait. */
    private final Runnable timeout = () -> {
        if ((phase == Phase.LISTENING || phase == Phase.CONFIRMING) && words.any()) { useWords(phase == Phase.CONFIRMING, "limit"); return; }
        if (questionListening()) { logTiming("question_mic_off"); questionMicOff(); return; }  // Tapping now
        if (recognizer != null) recognizer.stopListening();
    };
    private final Runnable giveUp = () -> {
        if ((phase == Phase.LISTENING || phase == Phase.CONFIRMING) && words.any()) { useWords(phase == Phase.CONFIRMING, "limit"); return; }
        if (questionListening()) { questionMicOff(); return; }
        logTiming("gave_up");
        finish(phase == Phase.CONFIRMING
                ? card("Nothing was changed", "Didn't hear yes", PodUi.SECONDARY)
                : card("Didn't hear a command", "Press again and say “what can I say”", PodUi.WARNING), WARNING_MS);
    };

    VoiceCommandSession(Context context, Host host) {
        this.context = context.getApplicationContext();
        this.host = host;
    }

    /** The Voice commands button was pressed. {@code windowMode}: ExternalShortcutPolicy, UNKNOWN without one. */
    void press(boolean presenting, int windowMode) {
        cancelAssistant();
        // A step that never answered (a helper that went away) doesn't block the next press for long.
        if ((phase == Phase.PREPARING || phase == Phase.RUNNING || phase == Phase.ASKING)
                && SystemClock.uptimeMillis() - phaseSince > 15_000L) {
            generation++;
            stopRecognizer();
            releaseMic();
            phase = Phase.IDLE;
        }
        switch (phase) {
            case LISTENING -> {
                // Pressing again starts listening over (what was heard so far is dropped), so a wrong start is quick
                // to fix. The microphone stays this press's.
                logTiming("restart");
                Log.i(TAG, "Voice outcome restart");
                generation++;  // The old listen's late answers do nothing
                listen(false);
                return;
            }
            case CONFIRMING -> {
                if (questionAnswered) return;  // The helper is deciding already
                logTiming("press_yes");
                // A question on a screen: the helper decides (a No or Home a moment earlier wins).
                if (answerQuestion(true, "press")) return;
                VoiceCommands.Match match = pending; pending = null; stopRecognizer(); answeredYes = true; run(match); return;
            }
            case PREPARING, ASKING, RUNNING -> { return; }
            default -> { }
        }
        answeredYes=false;windowLease=null;windowRequest++;
        this.presenting = presenting;
        this.single = windowMode == ExternalShortcutPolicy.SINGLE;
        closedByUser = false;
        pressAt = SystemClock.uptimeMillis();
        int ticket = ++generation;
        phase(Phase.PREPARING);
        // The names to match (app labels take a moment to load) are read while the microphone starts.
        namesForPress = loadNames();
        micHeld = true;
        main.removeCallbacks(prepareTimeout);
        main.postDelayed(prepareTimeout, 8_000L);
        host.microphone(true, ok -> {
            if (ticket != generation || phase != Phase.PREPARING) return;
            main.removeCallbacks(prepareTimeout);
            if (!Boolean.TRUE.equals(ok)) {
                finish(card("Microphone not allowed", "Allow Microphone in Toolkit's Permissions", PodUi.WARNING),
                        WARNING_MS);
                return;
            }
            listen(false);
        });
        // The first card after asking for the microphone, so drawing it doesn't delay listening. Not when the
        // microphone already answered (a refusal's card is showing).
        if (ticket == generation && phase == Phase.PREPARING)
            show(card("Voice commands", "Getting the microphone ready…", PodUi.ACTIVE), -1);
    }

    /** Reads the names to match off the main thread (null if it can't start: then no app or automation names). */
    private java.util.concurrent.Future<VoiceCommands.Names> loadNames() {
        try {
            return namesLoader.submit(() -> names(context));
        } catch (RuntimeException rejected) {
            return null;
        }
    }

    /**
     * The user closed the voice card (a tap on the Pod, or Home; the helper already took it away): a listen ends as
     * cancelled and a question as no, without another card. A command already running finishes, except a TV command
     * still being sent, which stops.
     */
    void dismissed() {
        cancelAssistant();
        // This press shows no more cards (its command may still finish), also if another press arrives meanwhile.
        if (phase != Phase.IDLE) closedByUser = true;
        switch (phase) {
            case PREPARING, LISTENING -> {
                if (phase == Phase.LISTENING) logTiming("tap_cancel");
                Log.i(TAG, "Voice outcome tap_cancel");
                finish(null, -2);
            }
            case ASKING, CONFIRMING -> {
                Log.i(TAG, "Voice outcome answer=no via=tap");
                questionId = -1;  // The helper closed the question with the card
                finish(null, -2);
            }
            case RUNNING -> {
                if (tvTicket != generation) return;
                Log.i(TAG, "Voice outcome tv_cancel via=tap");
                finish(null, -2);  // Its connection closes and nothing more is sent
            }
            default -> { }
        }
    }

    /**
     * What happened to the question shown with the No and Yes buttons (VoiceQuestionLayout events). Main thread.
     */
    void question(int id, int event) {
        if (id != questionId || pending == null || (phase != Phase.ASKING && phase != Phase.CONFIRMING)) return;
        VoiceCommands.Match match = pending;
        switch (event) {
            case VoiceQuestionLayout.OPENED -> {
                if (phase != Phase.ASKING || questionShown) return;
                main.removeCallbacks(askTimeout);
                questionShown = true;
                questionCue = true;
                questionShownAt = SystemClock.uptimeMillis();
                questionMicUntil = questionShownAt + QUESTION_MIC_MS;  // As the helper's bar
                phase(Phase.CONFIRMING);
                main.removeCallbacks(questionTimeout);
                main.postDelayed(questionTimeout, QUESTION_MAX_MS);
                listenAt = SystemClock.uptimeMillis();
                readyAt = speechAt = firstWordsAt = lastWordsAt = endAt = -1L;
                int ticket = generation;
                main.postDelayed(() -> {
                    if (ticket == generation && phase == Phase.CONFIRMING && pending == match && questionId == id)
                        listen(true);
                }, 200L);
            }
            case VoiceQuestionLayout.FAILED -> {
                if (phase != Phase.ASKING) return;
                Log.i(TAG, "Voice question couldn't be shown; asking with the card");
                questionId = -1;
                askWithCard(match);
            }
            case VoiceQuestionLayout.YES -> {
                if (phase != Phase.CONFIRMING) return;
                String via = answeredVia();
                if (via.equals("button")) logTiming("tap_yes");
                Log.i(TAG, "Voice outcome answer=yes via=" + via);
                questionId = -1;  // The helper closed it
                pending = null;
                answeredYes = true;
                run(match);
            }
            case VoiceQuestionLayout.NO -> {
                String via = answeredVia();
                if (via.equals("button")) logTiming("tap_no");
                Log.i(TAG, "Voice outcome answer=no via=" + via);
                questionId = -1;
                finish(card("Nothing was changed", "Cancelled", PodUi.SECONDARY), RESULT_MS);
            }
            case VoiceQuestionLayout.CLOSED -> questionClosed(match);
            case VoiceQuestionLayout.TIMED_OUT -> {
                // Nobody answered in time (or the voice window is about to end): the press ends, no card asks again.
                Log.i(TAG, "Voice outcome answer=none via=no_answer");
                questionId = -1;
                finish(card("Nothing was changed", "No answer", PodUi.SECONDARY), RESULT_MS);
            }
            default -> { }
        }
    }

    /** How the answer the helper just reported was given: said, the voice button, or a tap on the question. */
    private String answeredVia() {
        String via = questionAnswered && questionAnswerVia != null ? questionAnswerVia : "button";
        questionAnswered = false;
        questionAnswerVia = null;
        main.removeCallbacks(answerTimeout);
        return via;
    }

    /**
     * Yes or no said, or the voice button pressed, while the question is on a screen: the helper decides, in order
     * with taps on No and Home, and its YES or NO comes back through {@link #question}. Listening stops meanwhile.
     * False when there's no question on a screen (the caller answers itself, as with the card). Without the helper
     * nothing runs: it may have closed the question a moment ago.
     */
    private boolean answerQuestion(boolean yes, String via) {
        if (!questionListening() || questionAnswered) return false;
        PrivilegeBridge bridge = host.bridge();
        if (bridge == null) {
            Log.i(TAG, "Voice outcome answer=none via=no_helper");
            finish(card("Nothing was changed", "Try again", PodUi.SECONDARY), RESULT_MS);
            return true;
        }
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        main.removeCallbacks(settle);
        generation++;  // The recognizer's late answers do nothing
        stopRecognizer();
        releaseMic();
        questionAnswered = true;
        questionAnswerVia = via;
        int id = questionId, ticket = generation;
        main.removeCallbacks(answerTimeout);
        main.postDelayed(answerTimeout, 3_000L);
        bridge.answerVoiceQuestionByVoice(id, yes, sent -> {
            if (Boolean.TRUE.equals(sent) || ticket != generation || !questionAnswered || questionId != id) return;
            Log.i(TAG, "Voice outcome answer=none via=no_helper");
            finish(card("Nothing was changed", "Try again", PodUi.SECONDARY), RESULT_MS);
        });
        return true;
    }

    /**
     * The question went away by itself (its display changed, or its card was taken): the voice card asks instead,
     * as before (say yes or no, or press again).
     */
    private void questionClosed(VoiceCommands.Match match) {
        questionId = -1;
        questionShown = false;
        questionAnswered = false;  // A yes said just then is asked again with the card
        questionAnswerVia = null;
        main.removeCallbacks(answerTimeout);
        main.removeCallbacks(questionTimeout);
        // Running out of time comes as TIMED_OUT; anything else asks again with the card.
        Log.i(TAG, "Voice question closed by itself; asking with the card");
        // The card asks again, with the microphone: answers count only once it's on a screen (ASKING until then).
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        generation++;
        stopRecognizer();
        phase(Phase.ASKING);
        main.removeCallbacks(askTimeout);
        main.postDelayed(askTimeout, 8_000L);
        int ticket = generation;
        // The microphone this press still holds is used again; only one it gave back is asked for.
        if (micHeld) { askWithCard(match); return; }
        micHeld = true;
        host.microphone(true, ok -> {
            if (ticket != generation || phase != Phase.ASKING || pending != match) return;
            if (!Boolean.TRUE.equals(ok)) {
                finish(card("Nothing was changed", "Microphone not allowed", PodUi.SECONDARY), RESULT_MS);
                return;
            }
            askWithCard(match);
        });
    }

    /** The question's microphone is listening (its popup or Pod card is up). */
    private boolean questionListening() {
        return questionShown && questionId >= 0 && phase == Phase.CONFIRMING;
    }

    /**
     * The question's listen ended without yes or no: it listens again while its microphone time lasts, otherwise
     * the microphone goes off and tapping No or Yes (or the voice button) answers.
     */
    private void questionListenEnded(String why) {
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        if (questionMicUntil - SystemClock.uptimeMillis() >= QUESTION_RELISTEN_MS) {
            Log.i(TAG, "Voice question listens again (" + why + ")");
            generation++;  // The old recognizer's late answers do nothing
            listen(true);
            return;
        }
        questionMicOff();
    }

    /** The question's microphone stops: the popup shows "Tap Yes or No". The question stays. */
    private void questionMicOff() {
        if (!questionListening()) return;
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        generation++;
        stopRecognizer();
        releaseMic();
        questionMicUntil = 0L;
        Log.i(TAG, "Voice question: microphone off, waiting for a tap");
        PrivilegeBridge bridge = host.bridge();
        if (bridge == null || pending == null) return;
        String title = questionTitle(pending);
        boolean danger = pending.command().asks();
        bridge.voiceQuestionMicOff(questionId,
                presenting ? null : ModeChipRenderer.renderPodQuestion(title, danger, false, true),
                presenting ? null : ModeChipRenderer.renderPodQuestion(title, danger, false, false));
    }

    /** The question goes from the screen (answered another way, or this press ended). */
    private void endQuestion() {
        main.removeCallbacks(questionTimeout);
        main.removeCallbacks(answerTimeout);
        questionAnswered = false;
        questionAnswerVia = null;
        boolean shown = questionShown;
        questionShown = false;
        if (questionId < 0) return;
        int id = questionId;
        questionId = -1;
        PrivilegeBridge bridge = host.bridge();
        if (bridge != null) bridge.endVoiceQuestion(id);
        if (shown) Log.i(TAG, "Voice question ended");
    }

    private static String questionTitle(VoiceCommands.Match match) {
        return match.exact() ? match.title() + "?" : "Did you mean “" + match.title() + "”?";
    }

    /** The service is going away. */
    void close() {
        windowLease=null;windowRequest++;
        endQuestion();
        generation++;
        stopRecognizer();
        main.removeCallbacksAndMessages(null);
        releaseMic();
        pending = null;
        phase = Phase.IDLE;
        if (volume != null) { volume.close(); volume = null; }
        namesForPress = null;
        worker.shutdownNow();
        namesLoader.shutdownNow();
    }

    private void listen(boolean confirming) {
        stopRecognizer();
        words.clear();
        int ticket = generation;
        boolean online = VoiceCommandSettings.online(context);
        // Offline uses only the on-device recognizer, so speech never leaves the Pod; Online is the user's choice.
        if (!online && !offlineAvailable(context)) {
            finish(card("Offline speech recognition isn't available", "Choose Online on the Voice commands page",
                    PodUi.WARNING), WARNING_MS);
            return;
        }
        if (online && !SpeechRecognizer.isRecognitionAvailable(context)) {
            finish(card("Speech recognition unavailable", "Turn on Speech Services by Google in Android's app list",
                    PodUi.WARNING), WARNING_MS);
            return;
        }
        // The hints only if the names are ready (they usually are by now); listening doesn't wait for them.
        Intent intent = recognizerIntent(context, online, !confirming, confirming ? null : namesNow(300L));
        VoiceCommandsActivity.stopTests();  // A press takes the microphone from a test on the Voice commands page
        try {
            recognizer = createRecognizer(context, online);
        } catch (RuntimeException unavailable) {
            finish(card("Speech recognition unavailable", "Try again", PodUi.WARNING), WARNING_MS);
            return;
        }
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                if (!current(ticket, confirming)) return;
                if (readyAt < 0) readyAt = SystemClock.uptimeMillis();
                if (confirming && questionShown) {
                    // The question shows it's listening; the cue once (not again when it listens again).
                    if (questionCue) VoiceCues.play(context, VoiceCues.LISTEN);
                    questionCue = false;
                    return;
                }
                VoiceCues.play(context, VoiceCues.LISTEN);  // Speak now, also when no card can be shown
                show(confirming ? card(pending == null ? "" : questionTitle(pending), "Say yes or no, or press again for yes",
                        PodUi.ACTIVE) : card("Listening…", "Say a command · press again to start over", PodUi.ACTIVE), -1);
            }
            // This Pod's recognizer splits speech at each short pause: a new stretch starts a new part of the command,
            // and its words get time to arrive before the pause wait can end the listen.
            @Override public void onBeginningOfSpeech() {
                if (!current(ticket, confirming)) return;
                if (speechAt < 0) speechAt = SystemClock.uptimeMillis();
                words.nextPart();
                settleAfter(HeardWords.SPEECH_START_SETTLE_MS);
            }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() {
                if (!current(ticket, confirming)) return;
                endAt = SystemClock.uptimeMillis();
                settleAfter(HeardWords.SETTLE_MS);
            }
            @Override public void onError(int error) { if (current(ticket, confirming)) recognitionError(error, confirming); }
            @Override public void onResults(Bundle results) { if (current(ticket, confirming)) heard(results, confirming); }
            @Override public void onPartialResults(Bundle partial) {
                if (current(ticket, confirming)) partialWords(results(partial), false, confirming);
            }
            // A segmented session hands over each finished part, then ends without onResults.
            @Override public void onSegmentResults(Bundle segment) {
                if (current(ticket, confirming)) partialWords(results(segment), true, confirming);
            }
            @Override public void onEndOfSegmentedSession() {
                if (!current(ticket, confirming)) return;
                if (words.any()) useWords(confirming, "session_end");
                else recognitionError(SpeechRecognizer.ERROR_NO_MATCH, confirming);
            }
            @Override public void onEvent(int eventType, Bundle params) { }
        });
        phase(confirming ? Phase.CONFIRMING : Phase.LISTENING);
        listening = true;
        listenAt = SystemClock.uptimeMillis();
        readyAt = speechAt = firstWordsAt = lastWordsAt = endAt = -1L;
        try {
            recognizer.startListening(intent);
        } catch (RuntimeException failed) {
            finish(card("Couldn't start listening", "Try again", PodUi.WARNING), WARNING_MS);
            return;
        }
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        // A question on a screen listens until its bar runs out; then it waits for a tap.
        long limit = !confirming ? LISTEN_MS
                : questionShown ? Math.max(0L, questionMicUntil - SystemClock.uptimeMillis()) : CONFIRM_MS;
        main.postDelayed(timeout, limit);
        main.postDelayed(giveUp, limit + 4_000L);
    }

    private static List<String> results(Bundle bundle) {
        return bundle == null ? null : bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
    }

    /** The pause wait starts again (only once some words were heard). */
    private void settleAfter(long delay) { settleAtTime(SystemClock.uptimeMillis() + delay); }

    /**
     * The pause wait ends at {@code at} (now at the earliest); while listening for a command, never more than
     * MAX_QUIET_MS after the last new words (a yes/no answer keeps its full wait).
     */
    private void settleAtTime(long at) {
        if (!words.any()) return;
        main.removeCallbacks(settle);
        long until = phase == Phase.CONFIRMING ? at : HeardWords.settleTime(at, lastWordsAt);
        settleAt = Math.max(SystemClock.uptimeMillis(), until);
        main.postAtTime(settle, settleAt);
    }

    /** As settleAfter, but a later pending wait (a new stretch of speech) stays. */
    private void settleNoSooner(long delay) {
        if (main.hasCallbacks(settle) && SystemClock.uptimeMillis() + delay < settleAt) return;
        settleAfter(delay);
    }

    /** New words for the current part (a partial result) or a finished part (a segment, also one with no words). */
    private void partialWords(List<String> text, boolean segment, boolean confirming) {
        if (!segment && (text == null || text.isEmpty())) return;
        boolean blankEnd = segment && HeardWords.blank(text);
        boolean changed = segment ? words.segment(text) : words.update(text);
        if (blankEnd) {
            // A part that ended with no words (background sound, or guesses taken back) brings no new words: with no
            // newer stretch open, the wait goes back to 1.2 s after the last words (the extra wait it started is given back).
            if (!words.stretchOpen() && lastWordsAt >= 0) settleAtTime(lastWordsAt + HeardWords.SETTLE_MS);
        } else if (changed) {  // New words: the pause wait starts again
            lastWordsAt = SystemClock.uptimeMillis();
            if (firstWordsAt < 0) firstWordsAt = lastWordsAt;
            // A late final version of the previous part doesn't cut the new stretch's own wait short.
            if (segment && words.revisedLast()) settleNoSooner(HeardWords.SETTLE_MS);
            else settleAfter(HeardWords.SETTLE_MS);
        }
        String best = words.words();
        if (best.isEmpty() || confirming || !VoiceCommandSettings.showHeard(context)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastPartialAt < 250L) return;
        lastPartialAt = now;
        show(card("Listening…", "“" + shorten(best) + "”", PodUi.ACTIVE), -1);
    }

    private void recognitionError(int error, boolean confirming) {
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        Log.i(TAG, "Recognition error " + error + " " + words.counts());
        if (HeardWords.useAfter(error) && words.any()) { useWords(confirming, "stopped"); return; }
        if (confirming && questionListening()) {
            // The question stays: nothing heard listens again while its time lasts; any other problem turns the
            // microphone off, and tapping No or Yes still answers.
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                questionListenEnded("error " + error);
            else questionMicOff();
            return;
        }
        logTiming("error");
        boolean online = VoiceCommandSettings.online(context);
        String[] text = switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> confirming
                    ? new String[]{"Nothing was changed", "Didn't hear yes"}
                    : new String[]{"Didn't hear a command", "Press again and say “what can I say”"};
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    new String[]{"Microphone not allowed", "Allow Microphone in Toolkit's Permissions"};
            case SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                    online ? new String[]{"No internet", "Connect Wi-Fi, or choose Offline on the Voice commands page"}
                            : new String[]{"English isn't ready offline", "Download it on the Voice commands page, or choose Online"};
            case 12, 13 -> new String[]{"English isn't downloaded",
                    "Download it on the Voice commands page, or choose Online"};
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> new String[]{"Speech recognition is busy", "Try again"};
            default -> new String[]{"Speech recognition stopped", "Try again"};
        };
        finish(card(text[0], text[1], PodUi.WARNING), WARNING_MS);
    }

    private void heard(Bundle results, boolean confirming) {
        List<String> said = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String before = words.words();
        words.result(said);  // The final guesses are the current part's words (a blank one clears an older guess)
        if (said == null || said.isEmpty() || said.get(0).isBlank()) {
            main.removeCallbacks(timeout);
            main.removeCallbacks(giveUp);
            if (confirming && questionListening()) {  // An empty answer: the question stays and listens again
                Log.i(TAG, "Voice outcome answer=none blank_final " + words.counts());
                stopRecognizer();
                questionListenEnded("blank");
                return;
            }
            if (confirming) {  // An explicitly empty answer: an earlier "yes" doesn't approve on its own
                logTiming("blank");
                Log.i(TAG, "Voice outcome answer=none blank_final " + words.counts());
                stopRecognizer();
                pending = null;
                finish(card("Nothing was changed", "Didn't hear yes", PodUi.SECONDARY), RESULT_MS);
                return;
            }
            recognitionError(SpeechRecognizer.ERROR_NO_MATCH, confirming);
            return;
        }
        long now = SystemClock.uptimeMillis();  // Words that came (or changed) with the final result have a time
        if (firstWordsAt < 0) firstWordsAt = now;
        if (lastWordsAt < 0 || !words.words().equals(before)) lastWordsAt = now;
        heardText(words.all(), confirming, "result");  // After the parts said before it
    }

    /** The words heard so far count as the command; the recognizer stops (its own late answer is ignored). */
    private void useWords(boolean confirming, String via) {
        List<String> said = words.all();  // Every alternative, so a no or cancel in any guess still counts
        Log.i(TAG, "Using the partial words");
        heardText(said, confirming, via);
    }

    static int confirmation(List<String> said, List<String> others, boolean finished) {
        for (String text : said) if (VoiceCommands.answer(text) == 0) return 0;
        for (String text : others) if (VoiceCommands.answer(text) == 0) return 0;
        return finished && !said.isEmpty() ? VoiceCommands.answer(said.get(0)) : -1;
    }

    private void heardText(List<String> said, boolean confirming, String via) {
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        logTiming(via);
        String counts = words.counts();  // Before the recognizer stops (that clears the words); never the words
        boolean finished = "result".equals(via) || ("session_end".equals(via) && words.finalSegment());
        List<String> others = words.others();  // A finished part's other guesses: a no or cancel there still counts
        stopRecognizer();
        if (confirming) {
            // Yes only from the recognizer's best guess, said as a whole; a no in any guess is no.
            int answer = confirmation(said, others, finished);
            VoiceCommands.Match match = pending;
            Log.i(TAG, "Voice outcome answer=" + (answer == 1 ? "yes" : answer == 0 ? "no" : "none") + " " + counts);
            // Neither yes nor no ("maybe"): a question on a screen stays and listens again while its time lasts.
            if (answer != 1 && answer != 0 && match != null && questionListening()) {
                questionListenEnded("not yes or no");
                return;
            }
            // A question on a screen: the helper decides (a No tapped or Home a moment earlier wins).
            if ((answer == 1 || answer == 0) && match != null && answerQuestion(answer == 1, "voice")) return;
            pending = null;
            if (answer == 1 && match != null) { answeredYes = true; run(match); }
            else finish(card("Nothing was changed", answer == 0 ? "Cancelled" : "Didn't hear yes", PodUi.SECONDARY),
                    RESULT_MS);
            return;
        }
        // The names to match are usually read by now; otherwise they're waited for here without holding the main
        // thread, so a tap or Home can still end the press (this match then never runs).
        VoiceCommands.Names ready = namesNow(0L);
        if (ready == null) {
            awaitNames(said, others, counts, generation, SystemClock.uptimeMillis() + NAMES_WAIT_MS);
            return;
        }
        decide(said, others, counts, ready);
    }

    private static final long NAMES_WAIT_MS = 4_000L;

    private void awaitNames(List<String> said, List<String> others, String counts, int ticket, long until) {
        if (ticket != generation) return;  // The press ended meanwhile
        VoiceCommands.Names ready = namesNow(0L);
        if (ready == null && SystemClock.uptimeMillis() < until) {
            main.postDelayed(() -> awaitNames(said, others, counts, ticket, until), 50L);
            return;
        }
        if (ready == null) {
            // Android's app list stalled: match without app and automation names rather than wait longer.
            Log.w(TAG, "Voice names not ready; matching without app names");
            ready = VoiceCommands.Names.none();
        }
        decide(said, others, counts, ready);
    }

    /** What was heard, against this press's names: ask, run, or say why not. */
    private void decide(List<String> said, List<String> others, String counts, VoiceCommands.Names names) {
        VoiceCommands.State state = state();
        List<VoiceCommands.Own> own = VoiceCommandSettings.ownPhrases(context);
        // "Cancel" heard on its own in a part wins over anything but an exact command of the joined words.
        VoiceCommands.Match match = VoiceCommands.match(said, others, names, own, state);
        String best = said.get(0).trim();
        for (String guess : said) if (best.isEmpty()) best = guess.trim();  // A blank best guess: the next one
        String echo = VoiceCommandSettings.showHeard(context) ? "“" + shorten(best) + "” · " : "";
        if (match == null) {
            Log.i(TAG, "Voice outcome no_match " + counts);
            finish(card("Didn't catch that", echo + "Say “what can I say” for ideas", PodUi.WARNING), WARNING_MS);
            return;
        }
        if (match.command().id().equals("cancel")) {
            Log.i(TAG, "Voice outcome cancel " + counts);
            finish(card("Cancelled", "", PodUi.SECONDARY), 1500L);
            return;
        }
        String unavailable = VoiceCommands.unavailable(match.command(), state);
        String why = unavailable != null ? unavailable : VoiceCommands.ambiguous(match);
        if (why != null) {
            Log.i(TAG, "Voice outcome " + (unavailable != null ? "unavailable " : "ambiguous ") + match.command().id()
                    + " " + counts);
            finish(card(match.title(), why, PodUi.WARNING), WARNING_MS);
            return;
        }
        VoiceWindow op=VoiceWindow.from(match.command().id());
        if(op!=null){
            PrivilegeBridge bridge=host.bridge();
            if(bridge==null||!presenting){failed(match.title(),"Needs an external display and Toolkit access");return;}
            int amount=op.number()?op.parseAmount(match.target()):0;
            int ticket=generation;
            phase(Phase.PREPARING);
            main.removeCallbacks(prepareTimeout);
            main.postDelayed(()->{
                if(ticket==generation&&phase==Phase.PREPARING)failed(match.title(),"Window check timed out");
            },8_000L);
            bridge.prepareVoiceWindow(op,amount,op.named()?match.target():"",lease->{
                if(generation!=ticket||phase!=Phase.PREPARING)return;
                main.removeCallbacks(prepareTimeout);
                if(lease==null||lease.handle()<=0){
                    failed(match.title(),VoiceWindow.problem(lease==null?VoiceWindow.STALE:(int)lease.handle()));return;
                }
                windowLease=lease;
                confirmOrRun(match,counts);
            });
            return;
        }
        confirmOrRun(match,counts);
    }

    private PrivilegeBridge.WindowVoiceLease windowLease;
    private volatile int windowRequest;
    private void confirmOrRun(VoiceCommands.Match match,String counts){
        boolean asks = match.command().asks()
                && (!match.command().id().equals("close_app") || VoiceCommandSettings.askBeforeClosing(context))
                // Wi-Fi off asks unless no network is connected for sure, like the Pod Wi-Fi page's switch.
                && (!match.command().id().equals("wifi_off") || !wifiKnownDisconnected(context));
        Log.i(TAG, "Voice outcome " + (!match.exact() || asks ? "asks " : "runs ") + match.command().id()
                + (match.exact() ? "" : " close") + " " + counts);
        if (!match.exact() || asks) {
            pending = match;
            phase(Phase.ASKING);  // A press counts as yes only once the question is on a screen
            main.removeCallbacks(askTimeout);
            main.postDelayed(askTimeout, 5_000L);
            askQuestion(match);
            return;
        }
        answeredYes = false;
        run(match);
    }
    /** The command running now was asked about and answered yes (Wi-Fi off without the question rechecks the link). */
    private boolean answeredYes;

    /**
     * Asks with No and Yes buttons that stay until answered (on the external display a centered popup like Window
     * controls; on the Pod's own screen its card). If that can't be shown (an older helper), the voice card asks.
     */
    private void askQuestion(VoiceCommands.Match match) {
        PrivilegeBridge bridge = host.bridge();
        if (bridge == null) { askWithCard(match); return; }
        String title = questionTitle(match);
        boolean danger = match.command().asks();  // Closes or turns something off: Yes is red and No the default
        String yes = match.command().id().equals("close_app") && match.targetName() != null
                && !match.targetName().isBlank() ? "Yes, close " + match.targetName() : "Yes";
        int id = ++questionCount;
        questionId = id;
        questionShown = false;
        byte[] podButtons = presenting ? null : ModeChipRenderer.renderPodQuestion(title, danger, true, true);
        byte[] podPlain = presenting ? null : ModeChipRenderer.renderPodQuestion(title, danger, true, false);
        int ticket = generation;
        bridge.showVoiceQuestion(id, title, yes, danger, (int) QUESTION_MIC_MS, podButtons, podPlain, accepted -> {
            if (ticket != generation || questionId != id || phase != Phase.ASKING || pending != match) return;
            if (!accepted) {
                questionId = -1;
                askWithCard(match);
            }
        });
    }

    /** The voice card asks: say yes or no, or press again for yes (no buttons). */
    private void askWithCard(VoiceCommands.Match match) {
        main.removeCallbacks(askTimeout);
        main.postDelayed(askTimeout, 5_000L);
        int ticket = generation;
        show(card(questionTitle(match), "Say yes or no, or press again for yes", PodUi.ACTIVE), -1, shown -> {
            if (ticket != generation || phase != Phase.ASKING || pending != match) return;
            main.removeCallbacks(askTimeout);
            // Ends without hiding anything: newer feedback may be showing (the helper takes away a late card).
            if (!shown) { Log.i(TAG, "Question couldn't be shown; nothing was changed"); finish(null, -2); return; }
            phase(Phase.CONFIRMING);
            // The answer's own timing starts now (a press in the next moment confirms before it listens).
            listenAt = SystemClock.uptimeMillis();
            readyAt = speechAt = firstWordsAt = lastWordsAt = endAt = -1L;
            main.postDelayed(() -> {
                if (ticket == generation && phase == Phase.CONFIRMING && pending == match) listen(true);
            }, 200L);
        });
    }

    private void run(VoiceCommands.Match match) {
        endQuestion();  // Yes said, or the voice button pressed: the question goes
        if (match == null) { finish(null, 0); return; }
        phase(Phase.RUNNING);
        // Listening is over (also when a press said yes): its timers and recognizer can't end the command.
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        main.removeCallbacks(askTimeout);
        stopRecognizer();
        releaseMic();  // A slow command doesn't keep the microphone
        main.removeCallbacks(runTimeout);
        main.postDelayed(runTimeout, 12_000L);
        PrivilegeBridge bridge = host.bridge();
        String id = match.command().id(), target = match.target(), title = match.title();
        Log.i(TAG, "Voice command " + id);
        VoiceWindow window=VoiceWindow.from(id);
        if(window!=null){
            if(bridge==null||windowLease==null||window.asks()&&!answeredYes){
                failed(title,"Window change cancelled");return;
            }
            answeredYes=false;
            int ticket=generation, request=++windowRequest;
            var lease=windowLease;windowLease=null;
            bridge.applyVoiceWindow(lease,()->request==windowRequest,reply->{
                if(ticket!=generation||phase!=Phase.RUNNING)return;
                if(reply==VoiceWindow.OPENING&&!window.distance())finish(null,0);
                else if(window.distance()&&reply>=VoiceWindow.MIN&&reply<=VoiceWindow.MAX)done(window.feedback(reply));
                else failed(title,VoiceWindow.problem(reply));
            });
            return;
        }
        switch (id) {
            case "open_app" -> { host.launch(target); done(title); }
            case "close_app" -> {
                if (bridge == null) { failed(title, "Toolkit's helper isn't connected"); return; }
                int ticket = generation;
                bridge.closeWindowsOf(target, closed -> {
                    if (ticket != generation) return;
                    if (closed > 0) done(title);
                    else failed(title, closed == 0 ? match.targetName() + " isn't open on the external display"
                            : "Couldn't close it · Try again");
                });
            }
            case "run_automation" -> { host.runAutomation(target); done(title); }
            case "app_drawer" -> helper(AppPreferences.ShortcutAction.APP_DRAWER.code, null);
            case "window_controls" -> helper(AppPreferences.ShortcutAction.WINDOW_CONTROLS.code, null);
            case "recenter_view" -> helper(AppPreferences.ShortcutAction.RECENTER_VIEW.code, title);
            case "recenter_cursor" -> helper(AppPreferences.ShortcutAction.RECENTER_CURSOR.code, title);
            case "fullscreen" -> helper(AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN.code, null);
            case "make_fullscreen" -> helper(AppPreferences.ShortcutAction.MAKE_APP_FULLSCREEN.code, null);
            case "desktop" -> helper(AppPreferences.ShortcutAction.GO_TO_DESKTOP.code, null);
            case "window_top" -> helper(AppPreferences.ShortcutAction.PIN_WINDOW_TOP.code, null);
            case "window_bottom" -> helper(AppPreferences.ShortcutAction.WINDOW_BOTTOM_CENTER.code, null);
            case "window_center" -> helper(AppPreferences.ShortcutAction.CENTER_WINDOW.code, null);
            case "ai3d" -> helper(AppPreferences.ShortcutAction.TOGGLE_AI3D.code, null);
            case "air_mouse" -> helper(AppPreferences.ShortcutAction.NATIVE_AIR_MOUSE.code, title);
            case "back" -> {
                if (bridge == null) { failed(title, "Toolkit's helper isn't connected"); return; }
                bridge.sendKey(KeyEvent.KEYCODE_BACK);
                done(title);
            }
            case "gesture_mode" -> result(title, host.gestureMode(target));
            case "custom_on" -> result(title, host.customGestures(true));
            case "custom_off" -> result(title, host.customGestures(false));
            case "play_pause" -> media(bridge, 1, title);
            case "stop_media" -> media(bridge, 6, title);
            case "next_track" -> media(bridge, 3, title);
            case "previous_track" -> media(bridge, 2, title);
            case "volume_up", "volume_down", "volume_set", "mute", "unmute" -> volume(id, target, title);
            case "brightness_set", "brighter", "dimmer" -> brightness(bridge, id, target);
            case "fan_default", "fan_silent", "fan_off" -> fan(bridge, id, title);
            case "bluetooth_on", "bluetooth_off" -> bluetooth(bridge, id.equals("bluetooth_on"), title);
            case "wifi_on", "wifi_off" -> wifi(bridge, id.equals("wifi_on"), title);
            case "screenshot" -> screenshot(bridge, title);
            case "battery" -> battery();
            case "time" -> {
                String now = android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date());
                finish(card("It's " + now, "", PodUi.SUCCESS), RESULT_MS);
            }
            case "widgets" -> result(title, host.widgets("show", -1));
            case "widget_page" -> result(title, host.widgets("page", parse(target)));
            case "widget_next" -> result(title, host.widgets("next", -1));
            case "widget_previous" -> result(title, host.widgets("previous", -1));
            case "widgets_close" -> result(title, host.widgets("close", -1));
            case "timer", "timer_pause", "timer_resume", "timer_cancel", "stopwatch_start", "stopwatch_stop",
                    "stopwatch_reset" -> result(title, host.time(id, parse(target)));
            case "tool_compass" -> result(title, host.widgets("tool", 1));
            case "tool_level" -> result(title, host.widgets("tool", 2));
            case "tool_sound" -> result(title, host.widgets("tool", 3));
            case "tool_magnet" -> result(title, host.widgets("tool", 4));
            case "ai3d_on" -> helper(VoiceCommands.AI3D_ON_ACTION, null);
            case "ai3d_off" -> helper(VoiceCommands.AI3D_OFF_ACTION, null);
            case "gemini_live", "gemini_camera", "gemini_screen", "grok_live", "grok_camera", "grok_screen",
                    "chatgpt_voice", "google_assistant" -> assistant(id);
            case "gesture_list" -> gestureList();
            case "gesture_next", "gesture_previous" -> gestureStep(id.equals("gesture_next") ? 1 : -1);
            case "open_target" -> { host.launch(target); done(title); }
            case "tv_volume_up", "tv_volume_down", "tv_mute", "tv_unmute", "tv_off", "tv_on", "tv_play", "tv_pause",
                    "tv_channel", "tv_channel_up", "tv_channel_down", "tv_input" -> tv(id, target, title);
            case "help" -> help();
            default -> finish(null, 0);
        }
    }

    /** A helper-owned action; it shows its own popup for most, so a card only when {@code title} is given. */
    private void helper(int action, String title) {
        PrivilegeBridge bridge = host.bridge();
        if (bridge == null || !bridge.isConnected()) { failed(title == null ? "Voice commands" : title,
                "Toolkit's helper isn't connected"); return; }
        if (title != null) {
            int ticket = generation;
            bridge.runVoiceAction(action, ran -> {
                if (ticket != generation) return;
                if (Boolean.TRUE.equals(ran)) done(title); else failed(title, "Couldn't do that right now");
            });
            return;
        }
        // The action shows its own panel or popup: take the listening card away first so it doesn't hide it.
        finish(null, 0);
        int ticket = generation;
        main.postDelayed(() -> {
            if (ticket != generation) return;  // Another press started
            // The sound once the helper has the action (it shows its own panel); a refusal sounds like one.
            bridge.runVoiceAction(action, ran -> {
                if (ticket == generation) VoiceCues.play(context, Boolean.TRUE.equals(ran) ? VoiceCues.DONE : VoiceCues.FAIL);
            });
        }, 150L);
    }

    /** The assistant choice a spoken command opens (AssistantChoices). */
    static String assistantChoice(String id) {
        return switch (id) {
            case "gemini_live" -> AssistantChoices.GEMINI;
            case "gemini_camera" -> AssistantChoices.GEMINI_VIDEO;
            case "gemini_screen" -> AssistantChoices.GEMINI_SCREEN_SHARE;
            case "grok_live" -> AssistantChoices.GROK;
            case "grok_camera" -> AssistantChoices.GROK_VIDEO;
            case "grok_screen" -> AssistantChoices.GROK_SCREEN_SHARE;
            case "chatgpt_voice" -> AssistantChoices.CHATGPT;
            default -> GoogleVoiceRoute.PACKAGE;
        };
    }

    /** The assistant opens its own screen and listens: this press's card and the microphone go first. */
    private void assistant(String id) {
        String choice = assistantChoice(id);
        finish(null, 0);
        int ticket = generation;
        cancelAssistant();
        Runnable launch = () -> {
            assistantLaunch = null;
            if (ticket == generation) host.assistant(choice);
        };
        assistantLaunch = launch;
        main.postDelayed(launch, 250L);
    }

    /** An assistant that hasn't opened yet: Home, a tap or a new press stops it. */
    private Runnable assistantLaunch;

    private void cancelAssistant() {
        if (assistantLaunch != null) main.removeCallbacks(assistantLaunch);
        assistantLaunch = null;
    }

    private static String modeTitle(int mode) {
        return mode == GestureModeOrder.NATIVE ? "Native Air Mouse" : GestureModesActivity.LABELS[mode];
    }

    /** One step through the gesture modes, as center + Volume steps (Native Air Mouse is part of the cycle). */
    private void gestureStep(int direction) {
        GestureModeOrder order = GestureModeSettings.cycle(context);
        int current = host.customActive() ? GestureModeOrder.ordinalOf(AppPreferences.getGestureMode(context))
                : GestureModeOrder.NATIVE;
        int next = order.step(current, direction);
        if (next == GestureModeOrder.NATIVE) {
            helper(AppPreferences.ShortcutAction.NATIVE_AIR_MOUSE.code, "Native Air Mouse");
            return;
        }
        result(modeTitle(next) + " gestures", host.gestureMode(GestureModeOrder.NAMES[next]));
    }

    /** The gesture modes in their center + Volume order, and which one is on now. */
    private void gestureList() {
        GestureModeOrder order = GestureModeSettings.cycle(context);
        int current = host.customActive() ? GestureModeOrder.ordinalOf(AppPreferences.getGestureMode(context))
                : GestureModeOrder.NATIVE;
        List<String> names = new ArrayList<>();
        names.add(modeTitle(GestureModeOrder.NATIVE));
        for (int mode : order.shown()) names.add(modeTitle(mode));
        String now = "Now: " + modeTitle(order.isShown(current) ? current : GestureModeOrder.NATIVE);
        String say = "Say a mode's name, or “next gesture mode”";
        String[] rows = {now, String.join(" · ", names), say};
        byte[] pod = ModeChipRenderer.renderPodCard("Gesture modes", String.join("\n", rows), PodUi.ACTIVE);
        if (!presenting) { finish(new Card(null, null, pod, PodUi.ACTIVE), 9_000L); return; }
        byte[] glasses = ModeChipRenderer.renderGestureGuide(host.renderContext(), "Gesture modes",
                GestureIconRenderer.Type.VOICE, rows, PodUi.ACTIVE, "Voice commands");
        finish(new Card(glasses, banner("Gesture modes", now + " · " + say, PodUi.ACTIVE), pod, PodUi.ACTIVE), 9_000L);
    }

    /** A TV command for the last-used TV (VoiceTv), on its own connection off the main thread. */
    private void tv(String id, String channel, String title) {
        String device = VoiceTv.last(context);
        if (device.isEmpty()) { failed(title, "No TV yet · Open a TV's remote in Remotes once"); return; }
        String name = VoiceTv.label(context, device);
        int ticket = generation;
        tvTicket = ticket;
        show(card(title, name + " · Sending…", PodUi.ACTIVE), 12_000L);
        try {
            worker.execute(() -> {
                String why = VoiceTv.run(context, device, id, channel == null ? "" : channel, () -> ticket == generation);
                if (VoiceTv.STOPPED.equals(why)) return;
                main.post(() -> {
                    if (ticket != generation) return;
                    if (why == null) finish(card(title, name, PodUi.SUCCESS), RESULT_MS);
                    else if (why.equals(VoiceTv.ALREADY_OFF) || why.equals(VoiceTv.ALREADY_ON))
                        finish(card(title, why, PodUi.SECONDARY), RESULT_MS);
                    else if (why.equals(VoiceTv.MUTE_SWITCHED) || why.equals(VoiceTv.PLAY_SWITCHED)
                            || why.equals(VoiceTv.SOURCE_MENU))
                        finish(card(title, why, PodUi.SUCCESS), RESULT_MS);
                    else failed(title, why);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            finish(null, 0);
        }
    }

    private void media(PrivilegeBridge bridge, int action, String title) {
        if (bridge == null) { failed(title, "Toolkit's helper isn't connected"); return; }
        bridge.controlPodMedia(action);
        done(title);
    }

    private void volume(String id, String target, String title) {
        if (volume == null) volume = new PodVolumeController(context, () -> { }, () -> { });
        PodVolumeController.State now = PodVolumeController.read(context);
        if (!now.available()) { failed(title, "The Pod's volume can't be changed"); return; }
        int percent;
        switch (id) {
            case "volume_up" -> { percent = Math.min(100, now.percent() + 10); volume.setPercent(percent); }
            case "volume_down" -> { percent = Math.max(0, now.percent() - 10); volume.setPercent(percent); }
            case "volume_set" -> { percent = parse(target); volume.setPercent(percent); }
            case "mute" -> { if (!now.muted()) volume.toggleMute(); done("Muted"); return; }
            default -> { if (now.muted()) volume.toggleMute(); done("Unmuted"); return; }
        }
        done("Volume " + percent + "%");
    }

    private void brightness(PrivilegeBridge bridge, String id, String target) {
        if (bridge == null || !bridge.isConnected()) { failed("Brightness", "Toolkit's helper isn't connected"); return; }
        int ticket = generation;
        Object owner = bridge.getConnectionIdentity();
        try {
            worker.execute(() -> {
                int percent;
                if (id.equals("brightness_set")) percent = parse(target);
                else {
                    int[] read = bridge.readPodBrightness(owner, () -> ticket == generation);
                    if (read[0] != PodBrightnessPolicy.OK || read[1] < 0) {
                        main.post(() -> { if (ticket == generation) failed("Brightness", "Couldn't read the brightness"); });
                        return;
                    }
                    percent = Math.max(1, Math.min(100, read[1] + (id.equals("brighter") ? 15 : -15)));
                }
                int[] wrote = bridge.setPodBrightnessPercent(owner, percent, () -> ticket == generation);
                main.post(() -> {
                    if (ticket != generation) return;
                    if (wrote[0] == PodBrightnessPolicy.OK) done("Brightness " + percent + "%");
                    else failed("Brightness " + percent + "%", "Couldn't change the brightness");
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            finish(null, 0);
        }
    }

    private void fan(PrivilegeBridge bridge, String id, String title) {
        if (bridge == null || !bridge.isConnected()) { failed(title, "Toolkit's helper isn't connected"); return; }
        int ticket = generation;
        int value = id.equals("fan_default") ? 0 : id.equals("fan_silent") ? 1 : 2;
        bridge.setInairSetting(InairSettings.FAN_MODE, value, 0, outcome -> {
            if (ticket != generation) return;
            if (outcome == InairSettingsCommand.FAN_MODE_SAVED) done(title);
            else failed(title, outcome == InairSettingsCommand.UNAVAILABLE ? "This Pod has no fan"
                    : "Couldn't change the fan");
        });
    }

    private void bluetooth(PrivilegeBridge bridge, boolean on, String title) {
        if (bridge == null || !bridge.isConnected()) { failed(title, "Toolkit's helper isn't connected"); return; }
        int ticket = generation;
        Object owner = bridge.getConnectionIdentity();
        try {
            worker.execute(() -> {
                // The press and the connection are checked right before the radio changes: a press that ended
                // (timed out, Stop) or a helper that was replaced changes nothing.
                int outcome = bridge.setPodBluetoothEnabled(on, owner, () -> ticket == generation);
                if (outcome == -2) return;
                main.post(() -> {
                    if (ticket != generation) return;
                    if (outcome == 0) done(title);
                    else failed(title, "Couldn't change Bluetooth");
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            finish(null, 0);
        }
    }

    /** No network connected for sure (Wi-Fi off, or on with no link); an unknown state counts as connected. */
    static boolean wifiKnownDisconnected(Context context) {
        int link = PodWifiStatus.read(context).link();
        return link == PodWifiStatus.DISCONNECTED || link == PodWifiStatus.OFF;
    }

    /** Wi-Fi on or off through the helper, as the Pod Wi-Fi page's switch (off asked first while connected). */
    private void wifi(PrivilegeBridge bridge, boolean on, String title) {
        if (bridge == null || !bridge.isConnected()) { failed(title, "Toolkit's helper isn't connected"); return; }
        int ticket = generation;
        java.util.function.Consumer<String> answer = result -> {
            if (ticket != generation) return;
            if ("requested".equals(result)) done(title);
            else if (PrivilegeBridge.WIFI_NOT_CURRENT.equals(result)) failed(title, "A network connected meanwhile: say it again to turn Wi-Fi off");
            else failed(title, result == null || result.isEmpty() ? "Couldn't change Wi-Fi" : result);
        };
        // Checked again right before the helper call: a press that has ended changes nothing, and an Off that wasn't
        // asked about (nothing was connected) doesn't go out if a network has connected since.
        boolean asked = answeredYes;
        if (on) bridge.enablePodWifi(answer, () -> ticket == generation);
        else bridge.disablePodWifi(answer, () -> ticket == generation && (asked || wifiKnownDisconnected(context)));
    }

    /** The Pod widgets' screenshot, the same as holding both volume buttons. */
    private void screenshot(PrivilegeBridge bridge, String title) {
        if (bridge == null || !bridge.isConnected()) { failed(title, "Toolkit's helper isn't connected"); return; }
        int ticket = generation;
        bridge.takePodWidgetScreenshot(outcome -> {
            if (ticket != generation) return;
            switch (outcome) {
                // Taken and on its way to Pictures; the Pod's own "Screenshot saved" (or "Couldn't save") says how it went.
                case 0 -> finish(card(title, "Saving to Pictures…", PodUi.SECONDARY), RESULT_MS);
                case 1 -> failed(title, "Open the Pod widgets first");
                case 2 -> failed(title, "Screenshots are off in Widget setup");
                default -> failed(title, "Couldn't take a screenshot");
            }
        });
    }

    private void battery() {
        BatteryManager manager = context.getSystemService(BatteryManager.class);
        int level = manager == null ? -1 : manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        boolean charging = manager != null && manager.isCharging();
        if (level < 0 || level > 100) { failed("Battery level", "Couldn't read the battery"); return; }
        finish(card("Battery " + level + "%", charging ? "Charging" : "", PodUi.SUCCESS), RESULT_MS);
    }

    private void help() {
        List<String> ideas = VoiceCommands.suggestions(state(), presenting ? 6 : 4);
        String more = presenting ? "" : "An external display adds apps, windows and gestures";
        // The Pod card too: for a press on the Pod's own screen, and as the last resort on the external display.
        List<String> lines = new ArrayList<>(presenting ? ideas.subList(0, Math.min(4, ideas.size())) : ideas);
        if (!presenting) lines.add(more);
        byte[] pod = ModeChipRenderer.renderPodCard("Try saying", String.join("\n", lines), PodUi.ACTIVE);
        if (!presenting) { finish(new Card(null, null, pod, PodUi.ACTIVE), 9_000L); return; }
        byte[] glasses = ModeChipRenderer.renderGestureGuide(host.renderContext(), "Try saying",
                GestureIconRenderer.Type.VOICE, ideas.toArray(new String[0]), PodUi.ACTIVE, "Voice commands");
        // The banner has one line: the first two ideas.
        String banner = String.join(" · ", ideas.subList(0, Math.min(2, ideas.size())));
        finish(new Card(glasses, banner("Try saying", banner, PodUi.ACTIVE), pod, PodUi.ACTIVE), 9_000L);
    }

    private void result(String title, String why) { if (why == null) done(title); else failed(title, why); }
    private void done(String title) { finish(card(title, "", PodUi.SUCCESS), RESULT_MS); }
    private void failed(String title, String why) { finish(card(title, why, PodUi.WARNING), WARNING_MS); }

    /** Ends this press: the last card (null: none; duration -2: the card shown already stays), and the microphone. */
    private void finish(Card card, long durationMs) {
        endQuestion();  // Its card takes the question's place (the helper also ends it when that card arrives)
        answeredYes=false;windowLease=null;windowRequest++;
        generation++;  // Late answers from this press (helper callbacks, the recognizer) do nothing now
        main.removeCallbacks(timeout);
        main.removeCallbacks(giveUp);
        main.removeCallbacks(prepareTimeout);
        main.removeCallbacks(runTimeout);
        main.removeCallbacks(askTimeout);
        stopRecognizer();
        pending = null;
        // The next press reads them again (renamed or newly installed apps); an unfinished read is dropped.
        if (namesForPress != null) namesForPress.cancel(true);
        namesForPress = null;
        pressNames = null;
        if (card != null) {
            // Done and didn't-work sounds, so the result is clear without looking (Cancelled stays quiet).
            if (card.accent() == PodUi.WARNING) VoiceCues.play(context, VoiceCues.FAIL);
            else if (card.accent() == PodUi.SUCCESS || card.accent() == PodUi.ACTIVE) VoiceCues.play(context, VoiceCues.DONE);
            show(card, durationMs);
        }
        else if (durationMs != -2) {
            PrivilegeBridge bridge = host.bridge();
            if (bridge != null) bridge.hideModeChip();
        }
        releaseMic();
        phase(Phase.IDLE);
    }

    private void releaseMic() {
        if (!micHeld) return;
        micHeld = false;
        host.microphone(false, ignored -> { });
    }

    /** The recognition request, the same for a press and the page's Test a command; {@code command}: not a yes/no. */
    static Intent recognizerIntent(Context context, boolean online, boolean command) {
        return recognizerIntent(context, online, command, command ? names(context) : null);
    }

    /** {@code names}: the names a command listen is biased toward (already read for this press). */
    static Intent recognizerIntent(Context context, boolean online, boolean command, VoiceCommands.Names names) {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, VoiceCommandSettings.LANGUAGE)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName())
                // Integers: the Pod's speech service reads them as Integer and ignores Long values.
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200);
        if (!online) intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
        // This Pod's on-device recognizer splits speech at short pauses and keeps the finished parts to itself; a
        // segmented session asks it to hand each part over (onSegmentResults). Toolkit's own pause and time limit end
        // the listen. Only for an offline command: a yes/no listen is shorter than the session's minimum, and the
        // online recognizer keeps its standard request.
        if (Build.VERSION.SDK_INT >= 33 && !online && command)
            intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,
                            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, (int) LISTEN_MS);
        if (Build.VERSION.SDK_INT >= 33 && command && names != null)
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,
                    new ArrayList<>(VoiceCommands.biasing(names)));
        return intent;
    }

    /** Offline: only Android's on-device recognizer (speech stays on the Pod); Online: the default one. */
    static SpeechRecognizer createRecognizer(Context context, boolean online) {
        // offlineAvailable() already needs Android 12; the check is repeated here for the API checker.
        return online || Build.VERSION.SDK_INT < 31 ? SpeechRecognizer.createSpeechRecognizer(context)
                : SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
    }

    /** Offline needs Android's on-device recognizer (Android 12 and later); EXTRA_PREFER_OFFLINE alone is a hint. */
    static boolean offlineAvailable(Context context) {
        try {
            return Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** A recognizer answer for the listening (or yes/no) step that's still going on. */
    private boolean current(int ticket, boolean confirming) {
        return ticket == generation && phase == (confirming ? Phase.CONFIRMING : Phase.LISTENING);
    }

    private void phase(Phase next) {
        phase = next;
        phaseSince = SystemClock.uptimeMillis();
    }

    private void stopRecognizer() {
        SpeechRecognizer current = recognizer;
        recognizer = null;
        listening = false;
        main.removeCallbacks(settle);
        words.clear();  // Not kept after the listen ends
        if (current == null) return;
        try { current.cancel(); } catch (RuntimeException ignored) { }
        try { current.destroy(); } catch (RuntimeException ignored) { }
    }

    /**
     * How the listen that just ended spent its time, in milliseconds after the listen started (the listen itself after
     * the press): ready to hear, speech started, first and last new words, end of speech, decided. Never the words.
     */
    /** Where the time went, once per decided listen (milliseconds only, never the words). */
    private void logTiming(String via) { Log.i(TAG, "Voice timing " + timing(via)); }

    private String timing(String via) {
        long now = SystemClock.uptimeMillis();
        return "via=" + via + " listen=" + (listenAt - pressAt) + " ready=" + since(readyAt) + " speech=" + since(speechAt)
                + " words=" + since(firstWordsAt) + ".." + since(lastWordsAt) + " end=" + since(endAt)
                + " decided=" + since(now);
    }

    private String since(long at) { return at < 0 ? "-" : Long.toString(at - listenAt); }

    /**
     * The pictures for one card, and its accent. Started on the external display: the glasses card, INAIR's
     * notification banner for when that can't be drawn, and the Pod card as a last resort. Started on the Pod's own
     * screen: only the Pod card, so it stays there.
     */
    private record Card(byte[] glasses, byte[] banner, byte[] pod, int accent) {}

    private Card card(String title, String hint, int accent) {
        // Not cached: a card can show what was said.
        byte[] pod = ModeChipRenderer.renderPodCard(title, hint, accent);
        if (!presenting) return new Card(null, null, pod, accent);
        return new Card(ModeChipRenderer.render(host.renderContext(), title, hint, accent, false),
                banner(title, hint, accent), pod, accent);
    }

    /** The one-line 800x110 banner for INAIR's notification surface (null if it can't be drawn). */
    private byte[] banner(String title, String hint, int accent) {
        try {
            return CompactGestureNoticeRenderer.render(host.renderContext(),
                    title == null || title.isBlank() ? "Voice commands" : title,
                    hint == null ? "" : hint.replace("\n", " · "), GestureIconRenderer.Type.VOICE, accent);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void show(Card card, long durationMs) { show(card, durationMs, null); }

    /** {@code shown}: whether the card reached a screen (false without a helper). */
    private void show(Card card, long durationMs, java.util.function.Consumer<Boolean> shown) {
        PrivilegeBridge bridge = host.bridge();
        if (closedByUser) {  // The user closed this press's card
            if (shown != null) main.post(() -> shown.accept(false));
            return;
        }
        if (bridge != null && card != null)
            bridge.showVoiceCardSet(card.glasses(), card.banner(), card.pod(), durationMs, shown);
        else if (shown != null) main.post(() -> shown.accept(false));
    }

    private VoiceCommands.State state() { return state(context, presenting, single); }

    /** What can run now: the display, the fan, which assistant apps are installed and the last-used TV. */
    static VoiceCommands.State state(Context context, boolean display, boolean single) {
        boolean fan = false;
        try { fan = Settings.Global.getInt(context.getContentResolver(), InairSettings.FAN_AVAILABLE, 0) == 1; }
        catch (RuntimeException ignored) { }
        java.util.Set<String> installed = new java.util.HashSet<>();
        PackageManager manager = context.getPackageManager();
        for (String app : new java.util.HashSet<>(VoiceCommands.ASSISTANT_APPS.values())) {
            try {
                if (manager.getApplicationInfo(app, 0).enabled) installed.add(app);
            } catch (PackageManager.NameNotFoundException | RuntimeException missing) { /* Not installed */ }
        }
        String tv = "";
        try {
            String id = VoiceTv.last(context);
            if (!id.isEmpty()) tv = VoiceTv.label(context, id);
        } catch (RuntimeException unreadable) { /* No TV */ }
        return new VoiceCommands.State(display, single, AppPreferences.isWidgetDeckEnabled(context), fan, installed, tv);
    }

    /**
     * The names to match for this press: launcher apps, saved automations, shown gesture modes, Widget Deck pages.
     * Read when the button was pressed (in the background); read now if that didn't finish within a second.
     */
    /**
     * The names read in the background when the button was pressed, once per press: waits at most {@code waitMs} for
     * that read (null while it's still going). Never read again on the main thread: a read that failed or couldn't
     * start gives no app or automation names.
     */
    private VoiceCommands.Names namesNow(long waitMs) {
        if (pressNames != null) return pressNames;
        java.util.concurrent.Future<VoiceCommands.Names> loading = namesForPress;
        try {
            if (loading != null) pressNames = loading.get(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException slow) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception failed) {
            Log.w(TAG, "Voice names couldn't be read: " + failed.getClass().getSimpleName());
        }
        if (pressNames == null) pressNames = VoiceCommands.Names.none();
        return pressNames;
    }

    static VoiceCommands.Names names(Context context) {
        Map<String, String> apps = new LinkedHashMap<>(), sounds = new java.util.HashMap<>();
        try {
            PackageManager manager = context.getPackageManager();
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo info : manager.queryIntentActivities(launcher, 0)) {
                if (info.activityInfo == null || context.getPackageName().equals(info.activityInfo.packageName)) continue;
                CharSequence label = info.loadLabel(manager);
                if (label == null || label.length() == 0) continue;
                // Apps sharing a name (also "Mail" and "MAIL") map to all of them ("a|b"), so a spoken name never
                // picks one silently.
                VoiceCommands.addName(apps, sounds, label.toString(), info.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) { }
        Map<String, String> automations = new LinkedHashMap<>();
        sounds.clear();
        try {
            for (AutomationRunner.Choice choice : AutomationRunner.choices(context))
                VoiceCommands.addName(automations, sounds, choice.label(), choice.key());
        } catch (RuntimeException ignored) { }
        Map<String, String> modes = new LinkedHashMap<>();
        for (int mode : GestureModeSettings.cycle(context).shown()) {
            String name = GestureModeOrder.NAMES[mode];
            String spoken = VoiceCommands.MODE_NAMES.get(name);
            if (spoken != null) modes.put(spoken, name);
        }
        Map<String, String> pages = new LinkedHashMap<>();
        for (int id : AppPreferences.getEnabledWidgetPageIds(context)) {
            AppPreferences.WidgetPage page = AppPreferences.WidgetPage.fromId(id);
            if (page != null) pages.put(page.label, Integer.toString(id));
        }
        // Own phrases for app shortcuts and activities: the current name of each, while its app is installed.
        Map<String, String> targets = new LinkedHashMap<>();
        try {
            PackageManager manager = context.getPackageManager();
            for (VoiceCommands.Own own : VoiceCommandSettings.ownPhrases(context)) {
                if (!own.command().equals("open_target") || targets.containsKey(own.target())) continue;
                String name = targetLabel(manager, LaunchTarget.parse(own.target()));
                if (name != null) targets.put(own.target(), name);
            }
        } catch (RuntimeException ignored) { }
        return new VoiceCommands.Names(apps, automations, modes, pages, targets);
    }

    /** "Gallery", "Gallery · Albums" (an activity), or the shortcut's own name; null when its app or activity is gone. */
    static String targetLabel(PackageManager manager, LaunchTarget target) {
        if (target == null) return null;
        try {
            CharSequence app = manager.getApplicationInfo(target.packageName, 0).loadLabel(manager);
            String appName = app == null ? target.packageName : app.toString();
            return switch (target.kind) {
                case APP -> appName;
                case ACTIVITY -> {
                    android.content.pm.ActivityInfo info = manager.getActivityInfo(
                            new android.content.ComponentName(target.packageName, target.name), 0);
                    CharSequence label = info.loadLabel(manager);
                    String text = label == null ? "" : label.toString().trim();
                    yield text.isEmpty() || text.equals(appName) ? appName : appName + " · " + text;
                }
                case SHORTCUT -> target.label.isEmpty() ? appName : target.label;
            };
        } catch (PackageManager.NameNotFoundException | RuntimeException gone) {
            return null;
        }
    }

    private static int parse(String number) {
        try { return Integer.parseInt(number); } catch (RuntimeException invalid) { return -1; }
    }

    private static String shorten(String text) {
        String trimmed = text.trim();
        return trimmed.length() > 60 ? trimmed.substring(0, 59) + "…" : trimmed;
    }
}
