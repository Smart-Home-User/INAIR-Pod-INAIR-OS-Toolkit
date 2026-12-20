package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

final class WidgetScreenshotSettings {
    /** Shared by the Widget Deck and Button remapping cards, which toggle the same setting. */
    static final String TITLE = "Screenshots";
    static final String SUBTITLE = "Pod screen only — no external display";
    static final String PRIVACY = "Screenshots may show private info, like QR codes.";
    static final String HOW_TO = "Hold both volume buttons together for 2 seconds. When the countdown finishes, "
            + "release both to save.\n\n"
            + "Captures the Pod screen when neither an external display nor Miracast is connected. "
            + "The image shows the open widget or INAIR’s built-in interface if widgets are closed. "
            + "Find saved images in Pictures/INAIR Toolkit.";

    static final String STYLE_TITLE = "Screenshot style";
    static final String[] STYLE_LABELS = {"Round", "With Pod frame"};
    // Explained only in help; the cards show just the dropdown.
    static final String[] STYLE_DESCRIPTIONS = {
            "Saves a round picture of whatever is on INAIR Pod's screen, in its black glass, with a transparent background.",
            "Saves the same round picture on an image of INAIR Pod, with a transparent background."};
    static final int STYLE_ROUNDED = 0, STYLE_POD = 1;

    /** Help for both cards: how-to, then one bullet per style with its name bold and white. */
    static CharSequence helpText(Context context) {
        SpannableStringBuilder text = new SpannableStringBuilder(HOW_TO).append("\n\n");
        emphasize(text, STYLE_TITLE);
        text.append('\n');
        for (int i = 0; i < STYLE_LABELS.length; i++) {
            int start = text.length();
            emphasize(text, STYLE_LABELS[i] + ":");
            text.append(' ').append(STYLE_DESCRIPTIONS[i]).append('\n');
            text.setSpan(new BulletSpan(PodUi.dp(context, 8), PodUi.TEXT, PodUi.dp(context, 2)),
                    start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text.append('\n').append(PRIVACY);
    }

    private static void emphasize(SpannableStringBuilder text, String value) {
        int start = text.length();
        text.append(value);
        text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(PodUi.TEXT), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    static boolean enabled(Context context) {
        return context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE)
                .getBoolean("widget_screenshot", true);
    }

    static void save(Context context, boolean enabled) {
        context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit()
                .putBoolean("widget_screenshot", enabled).apply();
    }

    static int style(Context context) {
        int value = context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE)
                .getInt("screenshot_style", STYLE_ROUNDED);
        return value == STYLE_POD ? STYLE_POD : STYLE_ROUNDED;
    }

    static void saveStyle(Context context, int style) {
        context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit()
                .putInt("screenshot_style", style == STYLE_POD ? STYLE_POD : STYLE_ROUNDED).apply();
    }

    /** One three-way choice for the Pod's Widget setup page: Off, Round (screen only), On Pod. */
    static final int MODE_OFF = 0, MODE_ROUND = 1, MODE_POD = 2;

    static int mode(boolean enabled, int style) {
        return !enabled ? MODE_OFF : style == STYLE_POD ? MODE_POD : MODE_ROUND;
    }

    static int mode(Context context) { return mode(enabled(context), style(context)); }

    /** Off keeps the saved style, so turning screenshots back on restores it. */
    static void saveMode(Context context, int mode) {
        if (mode == MODE_OFF) { save(context, false); return; }
        context.getSharedPreferences("toolkit_shortcut", Context.MODE_PRIVATE).edit()
                .putBoolean("widget_screenshot", true)
                .putInt("screenshot_style", mode == MODE_POD ? STYLE_POD : STYLE_ROUNDED).apply();
    }

    private WidgetScreenshotSettings() {}
}
