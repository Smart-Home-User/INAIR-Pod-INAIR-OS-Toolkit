package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.ScrollView;

/** Keeps Reset and Done accessible while a gesture settings panel scrolls. */
final class GestureSettingsDialog {
    private GestureSettingsDialog() {}

    static AlertDialog show(Context context, String title, String tag, View panel, Runnable done) {
        ToolkitScrollView scroll = PodUi.popupScrollView(context);
        scroll.setTag(tag);
        scroll.addView(panel, new ScrollView.LayoutParams(-1, -2));
        android.widget.FrameLayout body = new android.widget.FrameLayout(context);
        android.widget.FrameLayout.LayoutParams content = new android.widget.FrameLayout.LayoutParams(-1, -2);
        content.bottomMargin = PodUi.dp(context, 8);
        body.addView(scroll, content);
        android.view.View divider = new android.view.View(context);
        divider.setBackgroundColor(PodUi.PAGE_CARD_BORDER);
        android.widget.FrameLayout.LayoutParams line = new android.widget.FrameLayout.LayoutParams(-1,
                Math.max(1, PodUi.dp(context, 1)), Gravity.BOTTOM);
        line.setMargins(PodUi.dp(context, 20), 0, PodUi.dp(context, 20), 0);
        body.addView(divider, line);
        AlertDialog dialog = ToolkitDialog.builder(context).setTitle(title).setView(body)
                .setNeutralButton("Reset", null).setPositiveButton("Done", (button, which) -> done.run()).show();
        dialog.setCanceledOnTouchOutside(true);
        return dialog;
    }
}
