package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.List;

/** A passive view of the selected editor tab. Accepts display text only. */
final class AutomationPreview {
    private AutomationPreview() {}

    static void show(Activity owner, String who, String tab, boolean draft, List<String> checks,
            List<String> steps, List<String> conditions, boolean ordered) {
        ToolkitDialog.builder(owner).setTitle("Preview automation")
                .setView(content(owner, who, tab, draft, checks, steps, conditions, ordered))
                .setPositiveButton("Done", null).show();
    }

    static ToolkitScrollView content(Context context, String who, String tab, boolean draft,
            List<String> checks, List<String> steps, List<String> conditions, boolean ordered) {
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setTag("automation-preview");
        int inset = PodUi.dp(context, 24);
        rows.setPadding(inset, 0, inset, PodUi.dp(context, 12));
        scroll.addView(rows);
        if (who != null && !who.isBlank() && !who.equals(tab) && !tab.startsWith(who + " · "))
            line(rows, who, PodUi.TEXT, true);
        line(rows, tab, PodUi.CYAN, false);
        line(rows, draft ? "Includes unsaved changes. Nothing will run or be saved."
                : "Preview only. Nothing will run.", PodUi.SECONDARY, false);
        if (!checks.isEmpty()) {
            line(rows, "Check before testing", PodUi.WARNING, true);
            for (String check : checks) line(rows, check, PodUi.TEXT, false);
        }
        if (!steps.isEmpty()) {
            line(rows, ordered ? "In order" : "Actions", PodUi.TEXT, true);
            int number = 0;
            for (String step : steps) {
                String prefix = ordered ? (++number) + ".  " : "";
                line(rows, prefix + step, step.startsWith("Wait ") ? PodUi.SECONDARY : PodUi.TEXT, false);
            }
        }
        if (!conditions.isEmpty()) {
            line(rows, "When it runs", PodUi.TEXT, true);
            for (String note : conditions) line(rows, note, PodUi.SECONDARY, false);
        }
        return scroll;
    }

    private static void line(LinearLayout rows, String text, int color, boolean heading) {
        Context context = rows.getContext();
        TextView line = PodUi.readingText(context, text, heading ? 15 : 14, color);
        if (heading) {
            line.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            ViewCompat.setAccessibilityHeading(line, true);
        }
        int top = heading && rows.getChildCount() > 0 ? 14 : 4;
        line.setPaddingRelative(0, PodUi.dp(context, top), 0, PodUi.dp(context, 4));
        rows.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }
}
