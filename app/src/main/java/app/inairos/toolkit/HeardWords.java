package app.inairos.toolkit;

import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The words the speech recognizer has heard so far in one listen. This Pod's on-device recognizer splits speech at
 * every short pause, keeps listening while there's sound, and answers "no match" when it's stopped early, so a press,
 * the time limit or a pause after the words uses these instead of losing them.
 *
 * <p>The current part keeps every alternative of the newest result (so a "no" or "cancel" in any guess still counts).
 * A part ends when the next one starts or the recognizer hands it over as a segment; its best guess then stays in
 * front of the next part's words, so a command said with a pause ("open … settings") counts as a whole. A recognizer
 * whose partial text already repeats the earlier part isn't doubled.
 *
 * <p>Kept only in memory, until the next listen or the listen ends. Pure apart from the error constants.
 */
final class HeardWords {
    /** No newer words for this long after some were heard: the command is complete. */
    static final long SETTLE_MS = 1_200L;
    /** A new stretch of speech began: its words get this long to arrive before the command counts as complete. */
    static final long SPEECH_START_SETTLE_MS = 2_400L;
    /**
     * Never longer than this after the last new words: background sound that the recognizer takes for new stretches
     * of speech (with no words) can't keep the listen going.
     */
    static final long MAX_QUIET_MS = 3_000L;

    /** When the pause wait may end at the latest, for a wait asked to end at {@code wanted} (uptime ms). */
    static long settleTime(long wanted, long lastWordsAt) {
        return lastWordsAt < 0 ? wanted : Math.min(wanted, lastWordsAt + MAX_QUIET_MS);
    }

    /** A stretch of speech began and hasn't been handed over as a segment yet (its words may still come). */
    boolean stretchOpen() { return parts > ended; }

    /** A result with no words in any guess (a stretch that ended with nothing heard). */
    static boolean blank(List<String> alternatives) { return trimmed(alternatives) == null; }
    private static final int MAX_OTHERS = 24;
    /** The best guesses of the parts that have ended, joined. */
    private String earlier = "";
    /** The newest result's alternatives for the current part, best first. */
    private List<String> current = List.of();
    /** The other guesses of the parts that have ended, each on its own (a "no" or "cancel" there still counts). */
    private final List<String> endedOthers = new ArrayList<>();
    /**
     * The last part ended when the next stretch began, from partial results only, so its words were still provisional;
     * a segment arriving before the new stretch has any words is that part's final version and replaces it.
     */
    private boolean provisional, revised;
    private String beforeProvisional = "";
    private int provisionalOthers;
    private int partials, segments, parts;
    /** Segments matched to a stretch that began (never more than the stretches): an extra one can't close a newer one. */
    private int ended;
    /** Words came before any speech start: that part has no start, so its segment doesn't close a later stretch. */
    private boolean unstarted;

    /** Records the recognizer's partial text; true when the best guess changed (the pause wait starts again). */
    boolean update(String text) {
        return update(text == null ? null : List.of(text));
    }

    /**
     * Records a result's alternatives for the current part (best first, in place: a blank best guess stays first, so
     * only a real first guess can confirm while a "no" in any guess still counts); true when the best guess changed.
     * A result with no words at all changes nothing.
     */
    boolean update(List<String> alternatives) {
        List<String> next = trimmed(alternatives);
        if (next == null) return false;
        partials++;
        if (parts == 0) unstarted = true;
        String before = words();
        current = next;
        return !before.equals(words());
    }

    /**
     * The recognizer's final result for the current part. Unlike a partial one, a final result with no words clears
     * the current part's guesses (an older "yes" in it no longer counts); the parts that ended stay.
     */
    void result(List<String> alternatives) {
        List<String> next = trimmed(alternatives);
        partials++;
        current = next == null ? List.of() : next;
    }

    /**
     * The recognizer handed over one finished part (a segment); true when the best guess changed. A segment with no
     * words ends the part with nothing heard (its partial guesses no longer count). One that arrives after the next
     * stretch began, before that stretch has words, replaces the previous part's provisional words.
     */
    boolean segment(List<String> alternatives) {
        List<String> next = trimmed(alternatives);
        segments++;
        if (unstarted) unstarted = false;  // It ends the part that had no start
        else if (ended < parts) ended++;
        String before = words();
        revised = current.isEmpty() && provisional;
        if (revised) {
            earlier = beforeProvisional;
            endedOthers.subList(endedOthers.size() - provisionalOthers, endedOthers.size()).clear();
        }
        provisional = false;
        current = next == null ? List.of() : next;
        endPart(false);
        return !before.equals(words());
    }

    /** The last segment replaced the previous part's provisional words (not new words of the current stretch). */
    boolean revisedLast() { return revised; }

    /** A new stretch of speech began: the current part is finished (its words still provisional). */
    void nextPart() {
        parts++;
        endPart(true);
    }

    private void endPart(boolean fromPartials) {
        if (current.isEmpty()) return;
        int added = 0;
        for (String other : current.subList(1, current.size()))
            if (!other.isEmpty() && endedOthers.size() < MAX_OTHERS) { endedOthers.add(other); added++; }
        beforeProvisional = earlier;
        provisionalOthers = added;
        provisional = fromPartials;
        earlier = join(earlier, current.get(0));
        current = List.of();
    }

    private static List<String> trimmed(List<String> alternatives) {
        if (alternatives == null) return null;
        List<String> next = new ArrayList<>();
        boolean heard = false;
        for (String text : alternatives) {
            String trimmed = text == null ? "" : text.trim();
            next.add(trimmed);
            heard |= !trimmed.isEmpty();
        }
        return heard ? List.copyOf(next) : null;
    }

    /** Earlier parts in front of {@code text}, unless the text already starts with them. */
    static String join(String earlier, String text) {
        if (earlier.isEmpty()) return text;
        if (text.isEmpty()) return earlier;
        return repeats(earlier, text) ? text : earlier + " " + text;
    }

    /**
     * The text already starts with the earlier words. The last earlier word may have grown since ("open setting" then
     * "open settings please"), but a single earlier word must match whole: "open" then "OpenVPN" are two parts.
     */
    private static boolean repeats(String earlier, String text) {
        String[] e = earlier.toLowerCase(Locale.ROOT).split("\\s+"), t = text.toLowerCase(Locale.ROOT).split("\\s+");
        if (t.length < e.length) return false;
        for (int i = 0; i < e.length - 1; i++) if (!e[i].equals(t[i])) return false;
        String last = e[e.length - 1], same = t[e.length - 1];
        return last.equals(same) || (e.length > 1 && same.startsWith(last));
    }

    /** The best guess so far ("" when nothing was heard). */
    String words() {
        return current.isEmpty() ? earlier : join(earlier, current.get(0));
    }

    /** Every alternative so far, best first, each after the earlier parts (empty when nothing was heard). */
    List<String> all() {
        if (current.isEmpty()) return earlier.isEmpty() ? List.of() : List.of(earlier);
        List<String> out = new ArrayList<>(current.size());
        for (String text : current) out.add(join(earlier, text));
        return out;
    }

    /**
     * Guesses to check on their own for a "no" or "cancel": the other guesses of the parts that ended and, once a part
     * has ended, each guess of the current part (they're joined to the earlier words in {@link #all()}).
     */
    List<String> others() {
        List<String> out = new ArrayList<>(endedOthers);
        if (!earlier.isEmpty()) for (String text : current) if (!text.isEmpty()) out.add(text);
        return out;
    }

    boolean any() { return !earlier.isEmpty() || !current.isEmpty(); }

    /** For the outcome log (never the words): results, segments and speech starts this listen. */
    String counts() {
        String best = words();
        int count = best.isEmpty() ? 0 : best.split("\\s+").length;
        return "partials=" + partials + " segments=" + segments + " parts=" + parts + " words=" + count
                + " alternatives=" + all().size();
    }

    boolean finalSegment() {
        return segments > 0 && !provisional && current.isEmpty() && !stretchOpen() && any();
    }

    void clear() {
        earlier = "";
        current = List.of();
        endedOthers.clear();
        provisional = revised = false;
        beforeProvisional = "";
        provisionalOthers = 0;
        partials = segments = parts = ended = 0;
        unstarted = false;
    }

    /** After these errors the words heard so far count as the command (stopped early, or no final result). */
    static boolean useAfter(int error) {
        return error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
    }
}
