package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * 1092: the pause wait after a command ends at most 3 s after the last new words, and a stretch of background sound
 * that ends with no words gives back its extra wait; a busy notification spot (INAIR's own pop-up) isn't counted as the
 * banner being refused; the microphone notification uses the one channel INAIR doesn't pop up. Synthetic data only.
 */
final class Checks1092 {
    private static int checks;
    private static final long SPEECH_START = 2_400L;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** For exact 1091: a new stretch of speech always added 2.4 s, so background sound kept the listen going. */
    static String previous(Instrumentation test) throws Exception {
        VoiceCommandSession session = session(test);
        try {
            long late = onMain(test, () -> {
                heard(session, "open app drawer");
                long words = SystemClock.uptimeMillis() - 2_900L;
                set(session, "lastWordsAt", words);
                settleAfter(session, SPEECH_START);
                return (long) field(session, "settleAt") - words;
            });
            if (late > 3_050L) throw new AssertionError("A new stretch kept the wait going: it ends " + late + " ms after the last words");
            return "The wait is capped";
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        try {
            pause(test);
            banner(test);
            microphone();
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
        return checks + " checks: the pause wait ends at most 3 s after the last words, a stretch of background sound "
                + "with no words gives back its wait (not while a newer stretch is open, and an extra segment can't close "
                + "one), taken-back guesses aren't new words, new words still wait 1.2 s, a yes/no answer keeps its full "
                + "wait; only a fresh busy reading of the notification spot isn't a refusal; the microphone notification's "
                + "channel isn't popped by INAIR";
    }

    // ---- The pause wait ----------------------------------------------------------------------------------------------
    private static VoiceCommandSession session(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        return onMain(test, () -> new VoiceCommandSession(context, new VoiceCommandSession.Host() {
            @Override public PrivilegeBridge bridge() { return null; }
            @Override public boolean presenting() { return false; }
            @Override public Context renderContext() { return context; }
            @Override public void microphone(boolean on, Consumer<Boolean> ready) { ready.accept(false); }
            @Override public void launch(String packageName) { }
            @Override public void runAutomation(String key) { }
            @Override public String gestureMode(String mode) { return null; }
            @Override public String customGestures(boolean on) { return null; }
            @Override public String widgets(String what, int page) { return null; }
            @Override public String time(String command, int seconds) { return null; }
        }));
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static void partial(VoiceCommandSession session, String text, boolean segment) throws Exception {
        Method partial = VoiceCommandSession.class.getDeclaredMethod("partialWords", List.class, boolean.class, boolean.class);
        partial.setAccessible(true);
        partial.invoke(session, List.of(text), segment, false);
    }

    /** New words (a partial result), as the recognizer hands them over. Main thread. */
    private static void heard(VoiceCommandSession session, String text) throws Exception { partial(session, text, false); }

    private static void segment(VoiceCommandSession session, String text) throws Exception { partial(session, text, true); }

    private static void settleAfter(VoiceCommandSession session, long delay) throws Exception {
        Method settle = VoiceCommandSession.class.getDeclaredMethod("settleAfter", long.class);
        settle.setAccessible(true);
        settle.invoke(session, delay);
    }

    /** A new stretch of speech began (as onBeginningOfSpeech does). */
    private static void stretch(VoiceCommandSession session) throws Exception {
        ((HeardWords) field(session, "words")).nextPart();
        settleAfter(session, HeardWords.SPEECH_START_SETTLE_MS);
    }

    private static long settleAt(VoiceCommandSession session) throws Exception { return (long) field(session, "settleAt"); }

    private static void pause(Instrumentation test) throws Exception {
        // The pure parts.
        require(HeardWords.MAX_QUIET_MS == 3_000L, "At most 3 s after the last words");
        require(HeardWords.settleTime(10_000L, -1L) == 10_000L, "No words yet: no cap");
        require(HeardWords.settleTime(10_000L, 5_000L) == 8_000L, "Capped 3 s after the last words");
        require(HeardWords.settleTime(6_000L, 5_000L) == 6_000L, "A shorter wait stays");
        require(HeardWords.blank(null) && HeardWords.blank(List.of(" ", "")) && !HeardWords.blank(List.of("", "open")),
                "Blank means no words in any guess");
        VoiceCommandSession session = session(test);
        try {
            onMain(test, () -> {
                // The first stretch, its words (the wait is 1.2 s), then the recognizer hands that part over.
                stretch(session);
                heard(session, "open");
                long now = SystemClock.uptimeMillis();
                long wait = settleAt(session) - now;
                require(wait >= 1_100L && wait <= 1_250L, "New words wait 1.2 s: " + wait);
                segment(session, "open");
                // A new stretch (background sound) long after the words: never more than 3 s after them.
                long old = now - 2_900L;
                set(session, "lastWordsAt", old);
                stretch(session);
                long after = settleAt(session) - old;
                require(after <= 3_050L, "A stretch can't extend the wait past 3 s after the last words: " + after);
                // That stretch ends with no words (background sound): the wait goes back to 1.2 s after the words.
                segment(session, "");
                long back = settleAt(session) - SystemClock.uptimeMillis();
                require(back <= 50L, "An empty stretch gives back its wait (ends now, 2.9 s after the words): " + back);
                // A stretch right after words still gets its 2.4 s (its words may still come).
                long fresh = SystemClock.uptimeMillis();
                set(session, "lastWordsAt", fresh);
                stretch(session);
                long extended = settleAt(session) - fresh;
                require(extended >= 2_300L && extended <= 3_050L, "A stretch right after words still waits for them: " + extended);
                // Two stretches open; the first ends empty while the newer one is still open: its wait stays.
                stretch(session);
                long before = settleAt(session);
                segment(session, "");
                require(settleAt(session) == before, "A newer open stretch keeps its wait");
                return null;
            });
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
        // A segment with no matching speech start can't close a newer stretch.
        HeardWords counted = new HeardWords();
        counted.segment(List.of(""));
        counted.nextPart();
        require(counted.stretchOpen(), "A newer stretch stays open after an extra segment");
        counted.segment(List.of(""));
        require(!counted.stretchOpen(), "Its own segment closes it");
        // Words before any speech start: that part's late segment doesn't close the stretch that began after it.
        HeardWords early = new HeardWords();
        early.update("open");
        early.nextPart();
        early.segment(List.of(""));
        require(early.stretchOpen(), "The first part's late segment leaves the newer stretch open");
        early.segment(List.of(""));
        require(!early.stretchOpen(), "The newer stretch's own segment closes it");
        // Guesses taken back by a blank segment aren't new words: the wait isn't extended.
        VoiceCommandSession retract = session(test);
        try {
            onMain(test, () -> {
                stretch(retract);
                heard(retract, "open");
                segment(retract, "open");
                stretch(retract);
                heard(retract, "set");
                long old = SystemClock.uptimeMillis() - 500L;
                set(retract, "lastWordsAt", old);
                segment(retract, "");  // The second part ends with nothing: "set" is taken back
                require((long) field(retract, "lastWordsAt") == old, "Taking guesses back doesn't count as new words");
                long until = settleAt(retract) - old;
                require(until >= 1_150L && until <= 1_250L, "The wait goes back to 1.2 s after the words that stay: " + until);
                return null;
            });
        } finally {
            onMain(test, () -> { retract.close(); return null; });
        }
        // A yes/no answer keeps its full wait (only command listens are capped).
        VoiceCommandSession answer = session(test);
        try {
            onMain(test, () -> {
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object confirming = Enum.valueOf((Class) Class.forName(VoiceCommandSession.class.getName() + "$Phase"), "CONFIRMING");
                Object idle = field(answer, "phase");
                set(answer, "phase", confirming);
                try {
                    heard(answer, "yes");
                    set(answer, "lastWordsAt", SystemClock.uptimeMillis() - 2_900L);
                    long now = SystemClock.uptimeMillis();
                    settleAfter(answer, SPEECH_START);
                    long wait = settleAt(answer) - now;
                    require(wait >= 2_300L, "A yes/no answer isn't cut short: " + wait);
                } finally {
                    set(answer, "phase", idle);
                }
                return null;
            });
        } finally {
            onMain(test, () -> { answer.close(); return null; });
        }
    }

    // ---- A busy notification spot -------------------------------------------------------------------------------------
    private static NativeGestureNoticeHost.Closure closure(NativeGestureNoticeHost.CloseReason reason, boolean attached,
            CompactGestureNoticePolicy.WaitReason observed, CompactGestureNoticePolicy.WaitReason budget) {
        return new NativeGestureNoticeHost.Closure(reason, attached, 1_200L, attached ? 600L : 0L, 0, observed, budget);
    }

    private static void banner(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        onMain(test, () -> {
            NativeGestureNoticeHost host = new NativeGestureNoticeHost(context, new Handler(Looper.getMainLooper()));
            CompactGestureNoticePolicy.WaitReason busyNotice = CompactGestureNoticePolicy.WaitReason.NATIVE_NOTICE_BUSY;
            try {
                require(!host.noticeBusy(), "Nothing shown yet: not busy");
                // Closed ones: busy only if it closed while waiting with a fresh busy reading.
                set(host, "lastClosure", closure(NativeGestureNoticeHost.CloseReason.CANCELLED, false, busyNotice, busyNotice));
                set(host, "closedBusy", true);
                require(host.noticeBusy(), "Closed while INAIR's pop-up held the spot: busy (not a refusal)");
                set(host, "lastClosure", closure(NativeGestureNoticeHost.CloseReason.ACQUISITION_TIMEOUT, false,
                        CompactGestureNoticePolicy.WaitReason.WINDOWS_BUSY, CompactGestureNoticePolicy.WaitReason.WINDOWS_BUSY));
                require(host.noticeBusy(), "Its own wait ran out with other windows on the spot: busy too");
                set(host, "lastClosure", closure(NativeGestureNoticeHost.CloseReason.ATTACH_REFUSED, false, busyNotice, busyNotice));
                require(!host.noticeBusy(), "INAIR refused it: a refusal, whatever it saw before");
                set(host, "lastClosure", closure(NativeGestureNoticeHost.CloseReason.CANCELLED, false, busyNotice, busyNotice));
                set(host, "closedBusy", false);
                require(!host.noticeBusy(), "An older busy reading (not fresh when it closed) doesn't count");
                set(host, "lastClosure", closure(NativeGestureNoticeHost.CloseReason.HOST_OR_OWNERSHIP_CHANGED, true, busyNotice, busyNotice));
                set(host, "closedBusy", true);
                require(!host.noticeBusy(), "One that was on screen isn't a busy acquisition");
                // One on its way: its latest reading, only while fresh and for the same displays.
                set(host, "lastClosure", null);
                set(host, "closedBusy", false);
                set(host, "finished", (Consumer<Boolean>) shown -> { });
                set(host, "waitReason", busyNotice);
                set(host, "waitEpoch", field(host, "displayEpoch"));
                set(host, "waitSampledAt", SystemClock.uptimeMillis());
                require(host.noticeBusy(), "On its way with INAIR's pop-up on the spot just now: busy");
                set(host, "waitSampledAt", SystemClock.uptimeMillis() - 5_000L);
                require(!host.noticeBusy(), "A busy reading from seconds ago doesn't count");
                set(host, "waitSampledAt", SystemClock.uptimeMillis());
                set(host, "waitEpoch", (int) field(host, "displayEpoch") - 1);
                require(!host.noticeBusy(), "Read before the displays changed: doesn't count");
                set(host, "waitEpoch", field(host, "displayEpoch"));
                set(host, "waitReason", CompactGestureNoticePolicy.WaitReason.READY);
                require(!host.noticeBusy(), "The spot free now: not busy");
            } finally {
                set(host, "finished", null);
                host.destroy();
            }
            return null;
        });
    }

    // ---- The microphone notification ----------------------------------------------------------------------------------
    private static void microphone() {
        // INAIR's SystemUI pops every new notification on the glasses except this channel ID.
        require("drm_download_channel".equals(MicrophoneForegroundService.CHANNEL),
                "The microphone notification uses the channel INAIR doesn't pop up");
    }
}
