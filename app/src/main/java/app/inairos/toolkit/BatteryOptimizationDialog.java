package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

/** Presentation only; Android owns the exemption decision and the caller owns every action. */
final class BatteryOptimizationDialog {
    private static final int MAX_WIDTH_DP = 440;
    private static final int MARGIN_DP = 16;

    private BatteryOptimizationDialog() {}

    static AlertDialog show(Activity owner, boolean exempt, boolean direct,
            Runnable enableExemption, Runnable disableExemption,
            Runnable openAppSettings, Runnable openOptimizationList) {
        AlertDialog dialog = new AlertDialog.Builder(owner).create();
        final boolean[] actionTaken = {false};
        dialog.setOnDismissListener(ignored -> actionTaken[0] = true);
        dialog.setView(content(owner, exempt, direct,
                action(dialog, actionTaken, enableExemption),
                action(dialog, actionTaken, disableExemption),
                action(dialog, actionTaken, openAppSettings),
                action(dialog, actionTaken, openOptimizationList), dialog::dismiss));
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setTitle("Battery optimization");
            dialog.getWindow().setLayout(dialogWidth(owner), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    private static Runnable action(AlertDialog dialog, boolean[] actionTaken, Runnable callback) {
        return () -> {
            if (actionTaken[0] || !dialog.isShowing()) return;
            actionTaken[0] = true;
            dialog.dismiss();
            if (callback != null) callback.run();
        };
    }

    /** Separate content entry point allows geometry and callback checks without OS settings UI. */
    static View content(Context context, boolean exempt, boolean direct,
            Runnable enableExemption, Runnable disableExemption,
            Runnable openAppSettings, Runnable openOptimizationList, Runnable close) {
        Card card = new Card(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(context, 20), dp(context, 19), dp(context, 20), dp(context, 14));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, context));

        TextView heading = label(context, "Battery optimization", 19, PodUi.TEXT, true);
        heading.setTag("battery-dialog-title");
        ViewCompat.setAccessibilityHeading(heading, true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, PodUi.BORDER);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView status = label(context,
                exempt ? "Disabled" : "Enabled", 15,
                exempt ? PodUi.SUCCESS : PodUi.WARNING, true);
        status.setTag("battery-dialog-status");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(context, 14), dp(context, 11), dp(context, 14), dp(context, 11));
        status.setBackground(PodUi.roundRect(Color.rgb(32, 43, 59), PodUi.BORDER, 12, context));
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(context, 14);
        body.addView(status, statusParams);

        TextView explanation = label(context,
                exempt
                        ? "Android skips most battery-saving limits for Toolkit. It may use more battery, and some device limits still apply."
                        : "Android may apply its normal battery-saving limits to Toolkit.",
                13, PodUi.SECONDARY, false);
        explanation.setLineSpacing(dp(context, 3), 1f);
        LinearLayout.LayoutParams explanationParams = new LinearLayout.LayoutParams(-1, -2);
        explanationParams.topMargin = dp(context, 12);
        body.addView(explanation, explanationParams);

        if (!exempt) {
            Button request = button(context,
                    direct ? "Disable optimization" : "Request exemption", true);
            request.setTag("battery-dialog-request");
            request.setFilterTouchesWhenObscured(true);
            request.setContentDescription(direct
                    ? "Disable battery optimization for INAIR OS Toolkit using the selected privileged backend"
                    : "Request battery optimization exemption from Android");
            request.setOnClickListener(view -> { if (enableExemption != null) enableExemption.run(); });
            LinearLayout.LayoutParams requestParams = new LinearLayout.LayoutParams(-1, -2);
            requestParams.topMargin = dp(context, 18);
            body.addView(request, requestParams);
        } else {
            Button restore = button(context,
                    direct ? "Restore optimization" : "Restore in Android settings", true);
            restore.setTag("battery-dialog-restore");
            restore.setFilterTouchesWhenObscured(true);
            restore.setContentDescription(direct
                    ? "Restore battery optimization for INAIR OS Toolkit using the selected privileged backend"
                    : "Open Android settings to restore battery optimization");
            restore.setOnClickListener(view -> { if (disableExemption != null) disableExemption.run(); });
            LinearLayout.LayoutParams restoreParams = new LinearLayout.LayoutParams(-1, -2);
            restoreParams.topMargin = dp(context, 18);
            body.addView(restore, restoreParams);
        }

        Button appSettings = button(context, "Open INAIR OS Toolkit app info", false);
        appSettings.setTag("battery-dialog-app-settings");
        appSettings.setContentDescription("Open Android App info for INAIR OS Toolkit");
        appSettings.setOnClickListener(view -> { if (openAppSettings != null) openAppSettings.run(); });
        LinearLayout.LayoutParams appParams = new LinearLayout.LayoutParams(-1, -2);
        appParams.topMargin = dp(context, 10);
        body.addView(appSettings, appParams);

        Button list = button(context, "View battery optimization list", false);
        list.setTag("battery-dialog-list");
        list.setOnClickListener(view -> { if (openOptimizationList != null) openOptimizationList.run(); });
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(-1, -2);
        listParams.topMargin = dp(context, 10);
        body.addView(list, listParams);

        scroll.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = dp(context, 10);
        card.addView(scroll, scrollParams);

        View divider = new View(context);
        divider.setBackgroundColor(PodUi.BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(context, 1));
        dividerParams.topMargin = dp(context, 12);
        card.addView(divider, dividerParams);

        Button closeButton = button(context, "Close", false);
        closeButton.setTag("battery-dialog-close");
        closeButton.setOnClickListener(view -> { if (close != null) close.run(); });
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(-1, -2);
        closeParams.topMargin = dp(context, 12);
        card.addView(closeButton, closeParams);
        return card;
    }

    private static Button button(Context context, String title, boolean primary) {
        Button button = new Button(context);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(primary ? Color.WHITE : PodUi.TEXT);
        button.setGravity(Gravity.CENTER);
        button.setIncludeFontPadding(false);
        button.setMinHeight(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        button.setPadding(dp(context, 14), dp(context, 6), dp(context, 14), dp(context, 6));
        button.setStateListAnimator(null);
        button.setElevation(0f);
        button.setBackground(buttonBackground(context, primary));
        return button;
    }

    private static StateListDrawable buttonBackground(Context context, boolean primary) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, PodUi.roundRect(
                primary ? Color.rgb(58, 118, 214) : Color.rgb(45, 60, 82),
                PodUi.BLUE, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_focused}, PodUi.roundRect(
                primary ? Color.rgb(48, 104, 196) : Color.rgb(34, 44, 62),
                Color.rgb(120, 176, 255), 12, context, 2));
        states.addState(new int[] {android.R.attr.state_hovered}, PodUi.roundRect(
                primary ? Color.rgb(44, 100, 190) : Color.rgb(35, 52, 78),
                PodUi.BLUE, 12, context, 1));
        states.addState(new int[0], PodUi.roundRect(
                primary ? Color.rgb(36, 84, 160) : Color.rgb(37, 37, 40),
                primary ? PodUi.BLUE : PodUi.BORDER, 12, context, 1));
        return states;
    }

    private static TextView label(Context context, String text, int size, int color,
            boolean medium) {
        TextView label = PodUi.readingText(context, text, size, color);
        if (medium) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private static int dp(Context context, int size) { return PodUi.dp(context, size); }

    private static int[] windowSize(Context context) {
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (manager != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                Rect bounds = manager.getCurrentWindowMetrics().getBounds();
                return new int[] {bounds.width(), bounds.height()};
            }
            Point point = new Point();
            manager.getDefaultDisplay().getSize(point);
            return new int[] {point.x, point.y};
        }
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return new int[] {metrics.widthPixels, metrics.heightPixels};
    }

    private static int dialogWidth(Context context) {
        return Math.max(1, Math.min(dp(context, MAX_WIDTH_DP),
                windowSize(context)[0] - 2 * dp(context, MARGIN_DP)));
    }

    private static int dialogMaxHeight(Context context) {
        return Math.max(dp(context, 160),
                windowSize(context)[1] - 2 * dp(context, MARGIN_DP));
    }

    private static final class Card extends LinearLayout {
        Card(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int width = dialogWidth(context);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                width = Math.min(width, MeasureSpec.getSize(widthSpec));
            }
            int height = dialogMaxHeight(context);
            if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                height = Math.min(height, MeasureSpec.getSize(heightSpec));
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        }
    }
}
