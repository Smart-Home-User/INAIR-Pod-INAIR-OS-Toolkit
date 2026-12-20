package app.inairos.toolkit;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a voice command said, made comparable: lower case, no punctuation, number words as digits, spoken
 * durations as seconds, and the words that don't change the meaning ("please", "can you", "the") left out.
 * Pure and English only; no Android calls.
 */
final class VoiceText {
    private VoiceText() {}

    private static final Map<String, Integer> UNITS = Map.ofEntries(
            Map.entry("zero", 0), Map.entry("one", 1), Map.entry("two", 2), Map.entry("three", 3),
            Map.entry("four", 4), Map.entry("five", 5), Map.entry("six", 6), Map.entry("seven", 7),
            Map.entry("eight", 8), Map.entry("nine", 9), Map.entry("ten", 10), Map.entry("eleven", 11),
            Map.entry("twelve", 12), Map.entry("thirteen", 13), Map.entry("fourteen", 14), Map.entry("fifteen", 15),
            Map.entry("sixteen", 16), Map.entry("seventeen", 17), Map.entry("eighteen", 18), Map.entry("nineteen", 19));
    private static final Map<String, Integer> TENS = Map.of("twenty", 20, "thirty", 30, "forty", 40, "fourty", 40,
            "fifty", 50, "sixty", 60, "seventy", 70, "eighty", 80, "ninety", 90);
    /** Words that only make a sentence polite or longer. "to", "on", "off", "up" and "down" stay (they matter). */
    static final Set<String> FILLER = Set.of("please", "hey", "hi", "ok", "okay", "the", "my", "a", "an", "for", "me",
            "now", "just", "quickly", "can", "could", "would", "will", "you", "i", "want", "wanna", "like", "id",
            "lets", "let", "us", "should", "ahead", "kindly", "thanks", "thank", "um", "uh", "this", "it", "that",
            "some", "bit", "little", "be", "is", "are", "do", "does", "need", "needs", "and", "of", "your");

    /** Lower case, accents and punctuation gone, "3-d" / "3 d" as "3d", "a.i." as "ai", number words as digits. */
    static String normalize(String raw) {
        if (raw == null) return "";
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replace('’', '\'').replace('‘', '\'')
                .replace("&", " and ").replace("%", " percent ");
        text = text.replaceAll("\\ba\\.?\\s*i\\.?(?=\\s|$|\\d)", "ai ");     // "a.i.", "a i"
        text = text.replaceAll("'s\\b", "").replace("'", "");
        text = text.replaceAll("[^a-z0-9.:]+", " ");
        text = text.replaceAll("(?<!\\d)\\.|\\.(?!\\d)", " ");               // keep only decimal points
        text = text.replaceAll("(\\d):(\\d\\d)", "$1 minute $2 second");      // "1:30" spoken as a time
        text = text.replaceAll("\\b(\\d)\\s*-?\\s*d\\b", "$1d");             // "3 d", "3-d"
        text = text.replaceAll("\\bthree\\s*d\\b", "3d").replaceAll("\\btwo\\s*d\\b", "2d");
        text = text.replaceAll("\\s+", " ").trim();
        text = text.replaceAll("\\bwi fi\\b", "wifi");                       // "Wi-Fi" as one word
        return numbers(text);
    }

    /** Number words as digits: "forty five" 45, "a hundred" 100, "one twenty" stays as two numbers. */
    static String numbers(String text) {
        if (text.isEmpty()) return text;
        String[] words = text.split(" ");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            Integer unit = UNITS.get(w), ten = TENS.get(w);
            boolean hundredNext = i + 1 < words.length && words[i + 1].equals("hundred");
            if ((w.equals("a") || w.equals("one")) && hundredNext) {
                out.add("100");
                i++;
                continue;
            }
            if (ten != null) {
                int value = ten;
                if (i + 1 < words.length && UNITS.containsKey(words[i + 1]) && UNITS.get(words[i + 1]) < 10
                        && UNITS.get(words[i + 1]) > 0) {
                    value += UNITS.get(words[i + 1]);
                    i++;
                }
                out.add(Integer.toString(value));
            } else if (unit != null) {
                if (hundredNext && unit > 0) { out.add(Integer.toString(unit * 100)); i++; }
                else out.add(Integer.toString(unit));
            } else if (w.equals("hundred")) {
                out.add("100");
            } else {
                out.add(w);
            }
        }
        return String.join(" ", out);
    }

    /** The meaningful words: normalized, then without the filler words. */
    static List<String> words(String raw) {
        String text = normalize(raw);
        if (text.isEmpty()) return List.of();
        List<String> out = new ArrayList<>();
        for (String w : text.split(" ")) if (!FILLER.contains(w)) out.add(w);
        return out;
    }

    /** The first whole number in {@code text}, or null ("volume 50", "brightness forty"). */
    static Integer firstNumber(String normalized) {
        for (String w : normalized.split(" ")) {
            if (w.matches("\\d{1,4}")) return Integer.parseInt(w);
        }
        return null;
    }

    /** Spoken between the two parts of a sub-channel ("eleven dash one", "eleven point one"). */
    static final Set<String> CHANNEL_SEPARATORS = Set.of("dash", "hyphen", "minus", "point", "dot", "period");

    /**
     * A spoken TV channel, written with a dash whatever was said: "5", "11-1" (from "11-1", "11.1", "11 dash 1",
     * "eleven point one"). Null unless there's exactly one: "one twenty" (two numbers) could be 120 or 1-20.
     */
    static String channel(String raw) {
        if (raw == null) return null;
        // A written dash between digits disappears with the other punctuation: say it as a word first.
        String spoken = raw.replaceAll("(\\d)\\s*[-‐‑–—−﹣－]\\s*(\\d)", "$1 dash $2");
        // Any other dash next to a number ("-7", "11-") makes it unclear which channel was meant, and so does a
        // sign on a word ("-seven", "eleven -"): only a dash inside a word ("twenty-one") is a plain hyphen.
        if (spoken.matches("(?s).*(\\d\\s*[-‐‑–—−﹣－]|[-‐‑–—−﹣－]\\s*\\d|(^|\\s)[-‐‑–—−﹣－]|[-‐‑–—−﹣－](\\s|$)).*"))
            return null;
        String text = normalize(spoken);
        if (text.isEmpty()) return null;
        String[] w = text.split(" ");
        String found = null;
        for (int i = 0; i < w.length; i++) {
            // A dash, point or dot counts only between two numbers ("minus seven", "eleven dash" aren't channels).
            if (CHANNEL_SEPARATORS.contains(w[i])) return null;
            if (!w[i].matches("\\d+(\\.\\d+)?")) continue;
            String major = w[i], minor = null;
            if (major.contains(".")) {
                String[] parts = major.split("\\.");
                major = parts[0];
                minor = parts[1];
            } else if (i + 2 < w.length && CHANNEL_SEPARATORS.contains(w[i + 1]) && w[i + 2].matches("\\d+")) {
                minor = w[i + 2];
                i += 2;
            }
            if (found != null) return null;  // A second number
            if (major.length() > 4 || minor != null && minor.length() > 3) return null;
            int number = Integer.parseInt(major);
            if (number == 0) return null;
            found = minor == null ? Integer.toString(number) : number + "-" + Integer.parseInt(minor);
        }
        return found;
    }

    /** A channel as {@link #channel} writes it. */
    static boolean validChannel(String channel) {
        return channel != null && channel.matches("[1-9]\\d{0,3}(-\\d{1,3})?");
    }

    /**
     * A spoken length of time in seconds, or -1: "5 minutes", "90 seconds", "1 hour 30 minutes", "half an hour",
     * "a minute and a half", "an hour", "2 and a half minutes", "1.5 hours". Up to 24 hours.
     */
    static int durationSeconds(String raw) {
        String text = " " + normalize(raw) + " ";
        text = text.replace(" half an hour ", " 30 minute ").replace(" half a minute ", " 30 second ")
                .replace(" quarter of an hour ", " 15 minute ").replace(" quarter hour ", " 15 minute ")
                .replace(" an hour ", " 1 hour ").replace(" a minute ", " 1 minute ").replace(" a second ", " 1 second ");
        text = text.replaceAll(" (hours|hrs|hr) ", " hour ").replaceAll(" (minutes|mins|min) ", " minute ")
                .replaceAll(" (seconds|secs|sec) ", " second ");
        String[] w = text.trim().split(" ");
        double total = 0;
        boolean any = false;
        for (int i = 0; i < w.length; i++) {
            int scale = w[i].equals("hour") ? 3600 : w[i].equals("minute") ? 60 : w[i].equals("second") ? 1 : 0;
            if (scale == 0) continue;
            Double amount = null;
            if (i >= 1 && w[i - 1].matches("\\d+(\\.\\d+)?")) amount = Double.parseDouble(w[i - 1]);
            // "2 and a half minutes"
            if (i >= 4 && w[i - 1].equals("half") && w[i - 2].equals("a") && w[i - 3].equals("and")
                    && w[i - 4].matches("\\d{1,6}")) amount = Integer.parseInt(w[i - 4]) + 0.5;
            if (amount == null) continue;  // "timer minute" isn't a length
            // "a minute and a half": half of the unit just said.
            if (i + 3 < w.length && w[i + 1].equals("and") && w[i + 2].equals("a") && w[i + 3].equals("half")) amount += 0.5;
            total += amount * scale;
            any = true;
        }
        if (!any) return -1;
        long seconds = Math.round(total);
        return seconds <= 0 || seconds > 24 * 3600 ? -1 : (int) seconds;
    }

    /** Edit distance (insert, delete, change one letter), for the closest command to what was heard. */
    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int change = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + change);
            }
            int[] swap = prev; prev = cur; cur = swap;
        }
        return prev[b.length()];
    }

    /** 1 for the same words, towards 0 the more letters differ. */
    static double similarity(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 1;
        int longest = Math.max(a.length(), b.length());
        return 1.0 - (double) distance(a, b) / longest;
    }

    /** The words in a stable order, so "bluetooth off" and "off bluetooth" compare equal. */
    static String sorted(List<String> words) {
        List<String> copy = new ArrayList<>(words);
        Collections.sort(copy);
        return String.join(" ", copy);
    }
}
