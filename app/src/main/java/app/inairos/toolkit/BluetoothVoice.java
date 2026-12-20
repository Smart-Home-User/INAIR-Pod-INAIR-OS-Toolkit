package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.function.Consumer;

/** Bluetooth Input's Voice page: hears a phrase and types it on the connected device. Main thread only. */
final class BluetoothVoice {
    interface Host {
        /** The connection text would be typed on now, or -1. */
        long target();
        /** Types on {@code target} only, never on a connection that replaced it. */
        boolean type(long target, int[] strokes);
        /** Everything typed before has left (a held Delete adds the next Backspace only then). */
        default boolean typingIdle(long target) { return true; }
        /** Gets the microphone ready, or lets go of it. Asks for permission only with {@code ask}. */
        void microphone(boolean on, boolean ask, Consumer<Boolean> ready);
        void awake();
        void changed();
        void haptic(int type);
    }

    /** A shorter touch listens until you pause, a longer one until the finger lifts. */
    static final long HOLD_MS = 400;
    static final long TAP_LIMIT_MS = 30_000, HOLD_LIMIT_MS = 120_000;
    /** The recognizer's last words after it was told to stop. */
    static final long FINISH_MS = 4_000;
    /** How long the page shows what was typed last. */
    static final long UNDO_MS = 120_000;
    /** Delete held: after HOLD_MS it deletes again every REPEAT_MS, like a keyboard key, until the finger lifts. */
    static final long REPEAT_MS = 60;
    /** At most this many letters per hold. */
    static final int MAX_REPEATS = 500;
    private static final long AWAKE_MS = 4_000;
    /** How long a problem stays on the page. */
    static final long NOTICE_MS = 10_000;
    /** At most this often a new partial result redraws the page. */
    static final long PARTIAL_MS = 150;
    /** Partial results shown, from the end. Only the last two lines fit anyway. */
    private static final int SHOWN_CHARACTERS = 240;

    private final Context context;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private VoiceSearch.Engine engine;
    private boolean open, listening, held, stopping;
    private long session, pressedAt;
    /** The connection a phrase is heard for. */
    private long target = -1;
    private long shownAt;
    private boolean redrawPosted;
    private String said = "", partial = "";
    /** Keys of the phrase typed last while the page still shows it as typed (0: nothing shown). */
    private int phrase;
    private BluetoothMouseUiState.Voice face = BluetoothMouseUiState.Voice.IDLE;
    private final Runnable stop = this::stop, awake = this::awake, forget = this::forgetPhrase, finish = () -> finish(""),
            clearNotice = () -> { if (!listening) show(false, "", ""); },
            redraw = this::redraw, repeat = this::repeatDelete;
    /** A finger is on Delete; it has already deleted at least once by holding. */
    private boolean deleteHeld, deleteRepeated;
    private int repeats;
    /** The connection a held Delete deletes on: another one ends the hold. */
    private long deleteTarget = -1, deleteDownAt;

    BluetoothVoice(Context context, Host host) { this.context = context; this.host = host; }

    BluetoothMouseUiState.Voice face() { return face; }

    /** Voice's page is in use on a device that takes text. The microphone is ready before the first tap. */
    void open(boolean value) {
        if (open == value) return;
        open = value;
        if (value) { host.microphone(true, false, ready -> { }); return; }
        deleteEnd();
        end();
        if (engine != null) cancelEngine();
        main.removeCallbacks(forget);
        main.removeCallbacks(clearNotice);
        main.removeCallbacks(redraw); redrawPosted = false;
        phrase = 0;
        face = BluetoothMouseUiState.Voice.IDLE;
        host.microphone(false, false, ready -> { });
    }

    /** A finger landed on the mic. */
    void press() {
        if (!open || stopping) return;
        deleteEnd();
        if (listening) { stop(); return; }
        host.haptic(HapticEngine.TICK);
        if (engine == null) engine = VoiceSearch.engines.get();
        if (!engine.available(context)) { notice("No speech recognition on this Pod", ""); return; }
        target = host.target();
        if (target < 0) { notice("Couldn’t type on this device", ""); return; }
        main.removeCallbacks(clearNotice);
        listening = held = true;
        said = partial = "";
        pressedAt = SystemClock.uptimeMillis();
        long ticket = ++session;
        show(true, "Starting", "");
        main.postDelayed(stop, HOLD_LIMIT_MS);
        awake();
        host.microphone(true, true, ready -> {
            if (ticket != session) return;
            if (ready) hear(ticket); else finish("Allow Microphone in Permissions");
        });
    }

    /** The touch on the mic was lost: nothing heard is typed. */
    void cancelTouch() {
        if (!held) return;
        held = false;
        if (listening) { end(); show(false, "", ""); }
    }
    /** The finger left the mic. */
    void lift() {
        if (!held) return;
        held = false;
        if (!listening) return;
        if (SystemClock.uptimeMillis() - pressedAt >= HOLD_MS) { stop(); return; }
        main.removeCallbacks(stop);
        main.postDelayed(stop, TAP_LIMIT_MS);
    }

    void key(int key) {
        if (!open || listening) return;
        long now = host.target();
        if (now < 0) return;
        if (key == BluetoothMouseLayout.VOICE_ENTER_KEY) { if (host.type(now, new int[]{BluetoothTyping.ENTER})) cleared(); }
        else if (key == BluetoothMouseLayout.VOICE_DELETE_KEY && backspace()) host.haptic(HapticEngine.TICK);
    }

    /** A finger landed on Delete: holding it keeps deleting. */
    void deleteDown() {
        if (!open || listening) return;
        deleteHeld = true; deleteRepeated = false; repeats = 0;
        deleteDownAt = SystemClock.uptimeMillis();
        deleteTarget = host.target();
        main.removeCallbacks(repeat);
        main.postDelayed(repeat, HOLD_MS);
    }
    /** The finger left Delete: a short touch still on the key deletes one letter (a hold already did its part). */
    void deleteUp(boolean onKey) {
        boolean held = deleteHeld, repeated = deleteRepeated;
        boolean tap = SystemClock.uptimeMillis() - deleteDownAt < HOLD_MS;  // A hold that waited on a slow link adds none
        deleteEnd();
        if (held && !repeated && tap && onKey) key(BluetoothMouseLayout.VOICE_DELETE_KEY);
    }
    /** The finger slid off Delete, or the touch was lost: nothing more is deleted. */
    void deleteCancel() { deleteEnd(); }
    private void deleteEnd() {
        deleteHeld = deleteRepeated = false;
        main.removeCallbacks(repeat);
    }
    private void repeatDelete() {
        if (!deleteHeld || !open || listening || repeats >= MAX_REPEATS || host.target() != deleteTarget) {
            deleteEnd();
            return;
        }
        // On a slow link the last Backspace is still waiting: no pile-up that would keep deleting after the lift.
        if (!host.typingIdle(deleteTarget)) { main.postDelayed(repeat, REPEAT_MS); return; }
        if (!backspace()) { deleteEnd(); return; }
        if (!deleteRepeated) host.haptic(HapticEngine.TICK);
        deleteRepeated = true;
        repeats++;
        main.postDelayed(repeat, REPEAT_MS);
    }
    /** One Backspace on the device text is typed on now. The page stops showing what was typed: it's being edited. */
    private boolean backspace() {
        long now = host.target();
        if (now < 0 || !host.type(now, new int[]{BluetoothTyping.BACKSPACE})) return false;
        if (phrase > 0) {
            main.removeCallbacks(forget);
            phrase = 0;
            show(false, "", "");
        }
        return true;
    }
    private void cleared() {
        host.haptic(HapticEngine.ACTION);
        main.removeCallbacks(forget);
        phrase = 0;
        show(false, "", "");
    }
    private void forgetPhrase() {
        phrase = 0;
        if (!listening) show(false, "", "");
    }

    private void hear(long ticket) {
        if (ticket != session || stopping) return;
        try {
            engine.dictate(context, new VoiceSearch.Callback() {
                private int code;
                private boolean over;
                private boolean current() { return ticket == session && !over; }
                @Override public void ready() {
                    if (!current() || !"Starting".equals(face.status())) return;
                    host.haptic(HapticEngine.ACTION);
                    show(true, "Listening", words());
                }
                @Override public void speechStarted() { ready(); }
                @Override public void partial(String text) {
                    if (!current() || text == null || text.trim().isEmpty()) return;
                    partial = text.trim();
                    show(true, "Listening", words());
                }
                @Override public void error(int value) { code = value; }
                @Override public void done(String text) {
                    if (!current()) return;
                    over = true;
                    if (text != null && !text.trim().isEmpty()) partial = text.trim();
                    next(ticket, "");
                }
                @Override public void failed(boolean nothingHeard) {
                    if (!current()) return;
                    over = true;
                    if (BuildConfig.DIAGNOSTICS) android.util.Log.i("INAIRVoice", "recognizer ended error=" + code);
                    next(ticket, nothingHeard ? "" : "Speech recognition stopped");
                }
            });
        } catch (RuntimeException unavailable) { finish("Speech recognition didn’t start"); }
    }
    /** One phrase is over. While the finger stays on the mic, the next one is added to it. */
    private void next(long ticket, String problem) {
        said = words();
        partial = "";
        if (held && !stopping && problem.isEmpty()) main.postDelayed(() -> hear(ticket), 60L);
        else finish(problem);
    }
    private String words() { return said.isEmpty() ? partial : partial.isEmpty() ? said : said + " " + partial; }

    private void stop() {
        if (!listening || stopping) return;
        stopping = true;
        main.removeCallbacks(stop);
        main.postDelayed(finish, FINISH_MS);
        try { engine.stop(); } catch (RuntimeException unavailable) { finish(""); }
    }
    private void finish(String problem) {
        if (!listening) return;
        String text = words();
        boolean answered = !stopping || problem.isEmpty();
        end();
        if (text.isEmpty()) { notice(problem.isEmpty() || !answered ? "Didn’t catch that" : problem, ""); return; }
        int[] strokes = BluetoothTyping.strokes(text + " ");
        if (strokes.length == 0) { notice("Only English letters can be typed", ""); return; }
        if (!host.type(target, strokes)) { notice("Couldn’t type on this device", text); return; }
        phrase = strokes.length;
        main.removeCallbacks(forget);
        main.postDelayed(forget, UNDO_MS);
        host.haptic(HapticEngine.TICK);
        show(false, "", text);
    }
    private void end() {
        boolean was = listening;
        listening = held = stopping = false;
        said = partial = ""; // Heard words are kept only on the page, and only as long as it shows them
        session++;
        main.removeCallbacks(stop);
        main.removeCallbacks(finish);
        main.removeCallbacks(awake);
        if (was) cancelEngine();
    }
    private void cancelEngine() { try { engine.cancel(); } catch (RuntimeException unavailable) { /* It is gone already. */ } }
    private void awake() {
        host.awake();
        main.postDelayed(awake, AWAKE_MS);
    }
    private void redraw() {
        redrawPosted = false;
        shownAt = SystemClock.uptimeMillis();
        if (open) host.changed();
    }
    /** A problem, shown for a while. */
    private void notice(String status, String text) {
        show(false, status, text);
        main.removeCallbacks(clearNotice);
        main.postDelayed(clearNotice, NOTICE_MS);
    }
    private void show(boolean live, String status, String text) {
        if (text.length() > SHOWN_CHARACTERS) text = "…" + text.substring(text.length() - SHOWN_CHARACTERS);
        face = new BluetoothMouseUiState.Voice(live, status, text, phrase > 0);
        if (!open) return;
        long now = SystemClock.uptimeMillis();
        // Partial results can come many times a second. Each page redraw is a full picture.
        if (live && now - shownAt < PARTIAL_MS) {
            if (!redrawPosted) { redrawPosted = true; main.postDelayed(redraw, PARTIAL_MS - (now - shownAt)); }
            return;
        }
        main.removeCallbacks(redraw); redrawPosted = false;
        shownAt = now;
        host.changed();
    }
}
