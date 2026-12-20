package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Sections of the AI & Voice Assistant chooser, and what each choice opens. Pure.
 * <ul>
 * <li>VOICE: apps with a tested direct voice entry and apps with live modes for voice,
 *     video or screen sharing.</li>
 * <li>AI_APP: known AI apps without a tested voice entry; they open their main screen.</li>
 * <li>OTHER: remaining assistant apps (automation tools, launchers); they open the screen
 *     they declare for the assistant gesture, else their main screen.</li>
 * </ul>
 * Package names were confirmed against store listings (2026-10-28). Only installed apps are shown.
 */
final class AssistantChoices {
    enum Section { VOICE, AI_APP, OTHER }

    /** A live mode: Toolkit starts the app's voice session, then turns on its camera or screen share. */
    enum LiveMode { VOICE, VIDEO, SCREEN_SHARE }

    /** Button and description names of the live modes, in {@link LiveMode} order. */
    static final String[] LIVE_MODE_NAMES = {"Voice", "Video", "Screen share"};

    static final String CHATGPT = "com.openai.chatgpt";
    /**
     * Grok. Selecting it maps the shortcut to Grok Live (voice): its public xai-grok://voice link
     * opens Grok Voice (tested on the Pod, build 663). Video and screen share have no link, so
     * Toolkit opens Grok Voice and presses Grok's own buttons by name.
     */
    static final String GROK = "ai.x.grok";
    /**
     * Gemini. Selecting it maps the shortcut to Gemini Live, not "open the Gemini app": the saved
     * value is this package, and both the launcher and the chooser treat it as Gemini Live. Google
     * only starts Live from Gemini's own buttons: with root, Toolkit opens Gemini's Live screen
     * directly; with Shizuku, it opens Gemini and presses its Live button by name.
     */
    static final String GEMINI = "com.google.android.apps.bard";
    /**
     * Live with the camera / with screen share. These are Toolkit choice IDs shaped like package
     * names so settings backups accept them; they are never opened as packages.
     */
    static final String GEMINI_VIDEO = GEMINI + ".livevideo";
    static final String GEMINI_SCREEN_SHARE = GEMINI + ".livescreen";
    static final String GROK_VIDEO = GROK + ".livevideo";
    static final String GROK_SCREEN_SHARE = GROK + ".livescreen";
    /** The Gemini Live choices in {@link LiveMode} order: voice, video, screen share. */
    static final List<String> GEMINI_LIVE = List.of(GEMINI, GEMINI_VIDEO, GEMINI_SCREEN_SHARE);
    /** The Grok Live choices in {@link LiveMode} order: voice, video, screen share. */
    static final List<String> GROK_LIVE = List.of(GROK, GROK_VIDEO, GROK_SCREEN_SHARE);
    static final Set<String> VOICE = Set.of(CHATGPT, GROK, GoogleVoiceRoute.PACKAGE);
    /** Known assistant apps that open to their main screen. */
    static final List<String> AI_APPS = List.of(
            "com.anthropic.claude",
            "ai.perplexity.app.android",
            "com.microsoft.copilot",
            "com.facebook.stella",
            "com.amazon.dee.app",
            "com.deepseek.chat");

    /** The link that opens this app straight into voice, or null (Google uses its voice screen). */
    static String voiceLink(String packageName) {
        if (CHATGPT.equals(packageName)) return "https://chat.com/voice";
        if (isGrokLive(packageName)) return "xai-grok://voice?source=shortcut";
        return null;
    }

    static boolean isGeminiLive(String packageName) {
        return packageName != null && GEMINI_LIVE.contains(packageName);
    }

    static boolean isGrokLive(String packageName) {
        return packageName != null && GROK_LIVE.contains(packageName);
    }

    /** A Gemini Live or Grok Live choice. */
    static boolean isLive(String packageName) {
        return isGeminiLive(packageName) || isGrokLive(packageName);
    }

    /** The live mode of a live choice, or null for any other choice. */
    static LiveMode liveMode(String choice) {
        if (choice == null) return null;
        int index = isGeminiLive(choice) ? GEMINI_LIVE.indexOf(choice) : GROK_LIVE.indexOf(choice);
        return index < 0 ? null : LiveMode.values()[index];
    }

    /** The installed app a choice opens: the app's package for a live mode, else the choice itself. */
    static String appPackage(String choice) {
        if (isGeminiLive(choice)) return GEMINI;
        if (isGrokLive(choice)) return GROK;
        return choice;
    }

    /** "Gemini Live" or "Grok Live", or null for any other choice. */
    static String liveTitle(String choice) {
        if (isGeminiLive(choice)) return "Gemini Live";
        if (isGrokLive(choice)) return "Grok Live";
        return null;
    }

    /** Gemini's widget feature name for a Gemini Live choice: liveconv, livescreen or livevideo. */
    static String geminiLiveFeature(String choice) {
        if (GEMINI_SCREEN_SHARE.equals(choice)) return "livescreen";
        if (GEMINI_VIDEO.equals(choice)) return "livevideo";
        return "liveconv";
    }

    /** "Gemini Live (voice)", "Grok Live (screen share)" and so on; null for any other choice. */
    static String liveLabel(String choice) {
        LiveMode mode = liveMode(choice);
        if (mode == null) return null;
        return liveTitle(choice) + " (" + LIVE_MODE_NAMES[mode.ordinal()].toLowerCase(java.util.Locale.ROOT)
                + ")";
    }

    static Section section(String packageName) {
        // Every live mode opens into a live voice conversation, so they sit with voice.
        if (isLive(packageName)) return Section.VOICE;
        if (VOICE.contains(packageName)) return Section.VOICE;
        if (AI_APPS.contains(packageName)) return Section.AI_APP;
        return Section.OTHER;
    }

    /** {@code ordered} filtered to one section, keeping its order. */
    static List<String> in(Section section, Collection<String> ordered) {
        List<String> result = new ArrayList<>();
        for (String packageName : ordered)
            if (packageName != null && !packageName.isEmpty() && section(packageName) == section)
                result.add(packageName);
        return result;
    }

    private AssistantChoices() { }
}
