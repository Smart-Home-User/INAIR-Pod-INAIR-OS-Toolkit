package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Explains an open ADB TCP port (AdbTcpPort): what it lets other devices do, when to allow Android's prompt, and how to
 * close it in the installed Shizuku build. The setup guide's Pair step and Manage Shizuku show it while a port is open.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its tag, never from XML
final class TcpModeNotes extends LinearLayout {
    static final String TITLE = "TCP port %d is open", HOW = "Security risk and how to turn it off", LINK = "TCP mode and its security risks";
    static final String BODY = "This is fine on a network you trust. Any device on the network can make Android ask "
            + "\"Allow USB debugging?\" with an RSA key fingerprint, but it can't connect unless you allow it.";
    /** The service is called Shizuku in every build, and Toolkit's own Start brings up the same prompt. */
    static final String CAUTION = "Only allow it if you just started Shizuku.";
    static final String SAFER = "Wireless debugging is safer because it only accepts devices you paired with a code.";

    /** Opens the page explaining TCP mode; the owner sets the click. */
    final TextView link;
    private final TextView off;
    private String shown = "";

    TcpModeNotes(Context context, String tag) {
        super(context);
        setOrientation(VERTICAL);
        setTag(tag);
        line(BODY, PodUi.SECONDARY, tag + "-body", 0);
        line(CAUTION, PodUi.WARNING, tag + "-caution", 4);
        off = line("", PodUi.SECONDARY, tag + "-off", 4);
        link = PodUi.readingText(context, LINK, 13, PodUi.CYAN);
        link.setTag(tag + "-link");
        link.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        link.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        link.setClickable(true);
        link.setFocusable(true);
        PodUi.linkHover(link);
        link.setDefaultFocusHighlightEnabled(false);
        android.graphics.drawable.Drawable chevron = context.getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setBounds(0, 0, PodUi.dp(context, 8), PodUi.dp(context, 12));
            chevron.setTintList(link.getTextColors());
            link.setCompoundDrawablesRelative(null, null, chevron, null);
            link.setCompoundDrawablePadding(Math.round(link.getPaint().measureText("  ")));
        }
        link.setMinHeight(PodUi.dp(context, 36));
        addView(link, new LayoutParams(-2, -2));
    }

    void onLink(Runnable open) {
        link.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            open.run();
        });
    }

    /** The steps for the installed build (null: none, or one Toolkit doesn't know). */
    void update(boolean installed, ShizukuBuildCatalog.Build build, boolean kept) {
        String text = SAFER + " " + steps(installed, build == null ? "" : build.id(), ShizukuApp.theApp(), kept);
        if (text.equals(shown)) return;
        shown = text;
        off.setText(NumberedSteps.styled(text));
    }

    /**
     * How to close the port, with menu names between "**": Shizuku-Next (14.0.46) and thedjchi's build (13.7.0) have a TCP
     * mode switch, the original has none. Turning it off closes the port, except in Shizuku-Next while Wireless debugging
     * is on; a restart closes it in both. {@code kept} is a port set to survive restarts (AdbTcpPort.kept). Pure.
     */
    static String steps(boolean installed, String build, String app, boolean kept) {
        String stays = "If the port stays open, restart the Pod.";
        if (installed && build.equals("next"))
            return "To turn TCP mode off: in " + app + ", open **Settings → Wireless debugging** and turn off **TCP mode**"
                    + (kept ? " and **Keep the ADB port after reboot**. " : ". ") + stays;
        if (kept) return "The Pod is set to keep this port open after a restart. Turn that off where you turned it on.";
        if (installed && build.equals("thedjchi"))
            return "To turn TCP mode off: in " + app + ", open **Settings** and turn off **TCP mode** under Behavior. "
                    + "If it asks to restart Shizuku, stay on Wi-Fi and tap **OK**. " + stays;
        if (!installed || build.equals("rikka")) return "To close the port, restart the Pod.";
        return "To close the port, turn off TCP mode in " + app + "'s settings if it has it, or restart the Pod.";
    }

    private TextView line(String text, int color, String tag, int top) {
        TextView line = PodUi.readingText(getContext(), text, 12.5f, color);
        line.setTag(tag);
        line.setLineSpacing(0f, 1.08f);
        line.setFallbackLineSpacing(false);  // The arrow's own font would spread its line
        LayoutParams params = new LayoutParams(-1, -2);
        params.topMargin = PodUi.dp(getContext(), top);
        addView(line, params);
        return line;
    }
}
