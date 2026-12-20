package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntFunction;

/**
 * Widget Deck and Button remapping share both style groups. USB Camera
 * edits just camera output through showCamera. In the combined picker,
 * cameraFirst determines which group leads. Back or an outside tap discards
 * edits. Reset stages the defaults, and Done writes only changed groups.
 */
final class CaptureStylesDialog {
    static final String SCREENSHOT_TAG = "capture-styles-screenshot";
    static final String CAMERA_TAG = "capture-styles-camera";
    private static final String SCREENSHOT_TITLE = "Pod screenshots";
    private static final String CAMERA_TITLE = "USB camera photos & videos";

    /** Title of the camera-only dialog and of the USB Camera page's style field. */
    static final String CAMERA_STYLE_TITLE = "Photo & video style";

    private CaptureStylesDialog() {}

    /**
     * The camera style on its own: the dialog title names it, so the group has no second heading.
     * Reset stages the default, Done writes only {@link CameraStyle} if it changed, and Back
     * or a tap outside discards. Screenshot settings are never read or written.
     */
    static AlertDialog showCamera(Context context, Runnable saved) {
        int cameraOpened = CameraStyle.get(context);
        Group camera = new Group(context, CAMERA_TAG, CAMERA_STYLE_TITLE, null, CameraStyle.LABELS,
                cameraOpened, CameraStyle::description, true, false);

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(PodUi.dp(context, 20), PodUi.dp(context, 4), PodUi.dp(context, 20),
                PodUi.dp(context, 12));
        panel.addView(camera.view, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = GestureSettingsDialog.show(context, CAMERA_STYLE_TITLE, "camera-style", panel, () -> {
            if (camera.selected != cameraOpened) CameraStyle.set(context, camera.selected);
            if (saved != null) saved.run();
        });
        // The shared dialog's Reset has no listener, which would dismiss it; stage the default instead.
        android.widget.Button reset = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        if (reset != null) {
            reset.setContentDescription("Reset photo and video style to default");
            reset.setOnClickListener(button -> camera.select(CameraStyle.FULL));
        }
        camera.rows[camera.selected].requestFocus();
        return dialog;
    }

    static AlertDialog show(Context context, boolean cameraFirst, Runnable saved) {
        int shotOpened = WidgetScreenshotSettings.style(context);
        int cameraOpened = CameraStyle.get(context);

        Group screenshot = new Group(context, SCREENSHOT_TAG, SCREENSHOT_TITLE,
                WidgetScreenshotSettings.enabled(context) ? WidgetScreenshotSettings.SUBTITLE
                        : "Screenshots are off. This style applies when you turn them on.",
                WidgetScreenshotSettings.STYLE_LABELS, shotOpened,
                style -> WidgetScreenshotSettings.STYLE_DESCRIPTIONS[style], !cameraFirst, true);
        Group camera = new Group(context, CAMERA_TAG, CAMERA_TITLE, null, CameraStyle.LABELS,
                cameraOpened, CameraStyle::description, cameraFirst, true);

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(PodUi.dp(context, 20), PodUi.dp(context, 4), PodUi.dp(context, 20),
                PodUi.dp(context, 12));
        Group first = cameraFirst ? camera : screenshot;
        Group second = cameraFirst ? screenshot : camera;
        panel.addView(first.view, new LinearLayout.LayoutParams(-1, -2));
        View divider = new View(context);
        divider.setBackgroundColor(PodUi.PAGE_CARD_BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, PodUi.dp(context, 1)));
        line.topMargin = PodUi.dp(context, 16);
        line.bottomMargin = PodUi.dp(context, 4);
        panel.addView(divider, line);
        panel.addView(second.view, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = GestureSettingsDialog.show(context, PodWidgetSetupLayout.CAPTURE_TITLE, "capture-styles", panel, () -> {
            if (screenshot.selected != shotOpened)
                WidgetScreenshotSettings.saveStyle(context, screenshot.selected);
            if (camera.selected != cameraOpened) CameraStyle.set(context, camera.selected);
            if (saved != null) saved.run();
        });
        // The shared dialog's Reset has no listener, which would dismiss it; stage the defaults instead.
        android.widget.Button reset = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        if (reset != null) {
            reset.setContentDescription("Reset screenshot and camera styles to defaults");
            reset.setOnClickListener(button -> {
                screenshot.select(WidgetScreenshotSettings.STYLE_ROUNDED);
                camera.select(CameraStyle.FULL);
            });
        }
        // D-pad and keyboard start on the emphasized group's current choice.
        first.rows[first.selected].requestFocus();
        return dialog;
    }

    /** A titled radio-style selector with a description that follows the staged choice. */
    private static final class Group {
        final LinearLayout view;
        final LinearLayout[] rows;
        final TextView[] marks;
        final TextView description;
        final IntFunction<String> describe;
        int selected;

        Group(Context context, String tag, String title, String subtitle, String[] labels,
                int initial, IntFunction<String> describe, boolean emphasized, boolean showHeading) {
            this.describe = describe;
            selected = initial;
            view = new LinearLayout(context);
            view.setOrientation(LinearLayout.VERTICAL);

            if (showHeading) {
                TextView heading = PodUi.readingText(context, title, 15, emphasized ? PodUi.TEXT : PodUi.SECONDARY);
                heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
                view.addView(heading, new LinearLayout.LayoutParams(-1, -2));
            }
            if (subtitle != null) {
                TextView note = PodUi.readingText(context, subtitle, 12, PodUi.SECONDARY);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = PodUi.dp(context, 2);
                view.addView(note, params);
            }

            LinearLayout list = new LinearLayout(context);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setTag(tag);
            list.setContentDescription(title);
            LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(-1, -2);
            listParams.topMargin = showHeading ? PodUi.dp(context, 10) : 0;
            view.addView(list, listParams);

            rows = new LinearLayout[labels.length];
            marks = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                int index = i;
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(PodUi.dp(context, 48));
                row.setPaddingRelative(PodUi.dp(context, 14), PodUi.dp(context, 8), PodUi.dp(context, 10),
                        PodUi.dp(context, 8));
                row.setBackground(PodUi.segmentBackground(context, 12));
                row.setClickable(true);
                row.setFocusable(true);
                row.setDefaultFocusHighlightEnabled(false);
                row.setOnClickListener(clicked -> select(index));
                row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(host, info);
                        info.setClassName(android.widget.RadioButton.class.getName());
                        info.setCheckable(true);
                        info.setChecked(host.isSelected());
                    }
                });

                TextView label = PodUi.readingText(context, labels[i], 14, PodUi.SECONDARY);
                label.setTextColor(PodUi.segmentText());
                label.setDuplicateParentStateEnabled(true);  // follows the row's selected, hover and focus
                row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView mark = PodUi.text(context, "✓", 15, PodUi.BLUE);
                mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(PodUi.dp(context, 24), -2);
                markParams.setMarginStart(PodUi.dp(context, 8));
                row.addView(mark, markParams);

                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rowParams.topMargin = PodUi.dp(context, 6);
                list.addView(row, rowParams);
                rows[i] = row;
                marks[i] = mark;
            }

            description = PodUi.readingText(context, "", 12, PodUi.SECONDARY);
            description.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
            descriptionParams.topMargin = PodUi.dp(context, 10);
            descriptionParams.setMarginStart(PodUi.dp(context, 4));
            descriptionParams.setMarginEnd(PodUi.dp(context, 4));
            view.addView(description, descriptionParams);
            render();
        }

        void select(int index) {
            if (index < 0 || index >= rows.length || index == selected) return;
            selected = index;
            render();
        }

        private void render() {
            for (int i = 0; i < rows.length; i++) {
                rows[i].setSelected(i == selected);
                marks[i].setVisibility(i == selected ? View.VISIBLE : View.INVISIBLE);
            }
            description.setText(describe.apply(selected));
        }
    }
}
