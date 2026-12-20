package app.inairos.toolkit;

import java.util.function.Predicate;

/**
 * Which Google screen the Voice Assistant shortcut opens. Watched on the Pod (2026-10-28) with
 * Google not set as Android's default assistant: the voice assist and classic voice search screens
 * both listened; the hands-free voice command screen and Gemini's AI-assist gateway closed
 * themselves. The first target Google still declares is used; null means open the app instead. Pure.
 */
final class GoogleVoiceRoute {
    static final String PACKAGE = "com.google.android.googlequicksearchbox";

    record Target(String action, String activity) { }

    /** Standard Android voice-assistant request, so least likely to change with Google app updates. */
    static final Target VOICE_ASSIST = new Target("android.intent.action.VOICE_ASSIST",
            PACKAGE + ".GoogleAppVoiceAssistEntrypoint");
    static final Target CLASSIC_VOICE_SEARCH = new Target(PACKAGE + ".action.CLASSIC_GSA_VOICE_SEARCH",
            PACKAGE + ".ImplicitGsaVoiceSearchEntrypointInternal");
    static final Target[] ORDER = {VOICE_ASSIST, CLASSIC_VOICE_SEARCH};

    /** @param declared true when Google's exported activity for the target still handles its action */
    static Target choose(Predicate<Target> declared) {
        for (Target target : ORDER) if (declared.test(target)) return target;
        return null;
    }

    private GoogleVoiceRoute() { }
}
