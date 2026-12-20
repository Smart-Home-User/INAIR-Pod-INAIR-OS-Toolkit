package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;

/** Shared wording for the optional service shortcut in Button remapping and guides. */
final class ServiceShortcutHelp {
    static final String TITLE = "Service shortcut";
    static final String INSTRUCTION = "Hold the touchscreen center and either volume button for 2 seconds, "
            + "then release both to start or stop the INAIR OS Toolkit service.";
    static final String REQUIREMENT = "Requires connected Shizuku or root.";
    static final String HELP_TEXT =
            "Hold the center of the Pod screen, then hold either volume button for 2 seconds. Release both to start or stop Toolkit.\n\n"
            + "• Toolkit starts in Native Air Mouse.\n"
            + "• It works with or without an external display.\n"
            + "• Turning it off doesn't change your other shortcuts.\n\n"
            + "If it can't start Toolkit, use the Start/Stop button in the app. That always works.\n\n"
            + "Requires: Shizuku or Root, already connected";

    private ServiceShortcutHelp() {}

    static View icon(Activity activity) {
        View help = new WidgetHelpIcon(activity);
        help.setContentDescription("Service shortcut help");
        help.setTooltipText("Service shortcut help");
        help.setOnClickListener(view -> show(activity));
        return help;
    }

    static void show(Activity activity) {
        ToolkitDialog.builder(activity)
                .setTitle(TITLE)
                .setMessage(HelpText.of(activity, HELP_TEXT))
                .setPositiveButton("Done", null)
                .show();
    }
}
