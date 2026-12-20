package app.inairos.toolkit;

import android.content.Context;

/**
 * Gemini's background-start exemption, used by builds 660-664 for the Shizuku Gemini Live
 * shortcut. Since build 665 Toolkit only resets an exemption an older build set. The package is
 * fixed; see BackgroundStartExemption for the rule and return values.
 */
final class GeminiStartExemption {
    static final String OP = BackgroundStartExemption.OP;

    static String apply(Context context, boolean allow) {
        return BackgroundStartExemption.apply(context, AssistantChoices.GEMINI, allow);
    }

    private GeminiStartExemption() {}
}
