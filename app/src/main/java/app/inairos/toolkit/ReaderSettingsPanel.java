package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Reader settings: how a page turn reaches the reading app, and how the center zoom
 * behaves. Done applies both choices to a connected helper.
 */
final class ReaderSettingsPanel extends LinearLayout {
    private static final String[] DETAILS = {
            "Works in most reading apps.",
            "For web pages, PDFs and documents.",
            "Swipes drag the page up or down a step, for continuous-scroll readers and comics."
    };
    private static final String[] ZOOM_DETAILS = {
            "Keeps zooming while you hold. For PDFs, comics, photos and web pages.",
            "Zooms in quick steps, one more every 0.6 s while you hold. For Kindle books, where zoom changes the text size."
    };
    private final LinearLayout options;
    private final LinearLayout[] rows = new LinearLayout[ReaderGesture.METHOD_LABELS.length];
    private final GradientDrawable[] rings = new GradientDrawable[rows.length];
    private final View[] dots = new View[rows.length];
    private final LinearLayout[] zoomRows = new LinearLayout[ReaderGesture.ZOOM_STYLE_LABELS.length];
    private final GradientDrawable[] zoomRings = new GradientDrawable[zoomRows.length];
    private final View[] zoomDots = new View[zoomRows.length];

    private final InputSettingsDraft draft;
    private android.widget.Button reset;

    ReaderSettingsPanel(Context context) {
        this(new InputSettingsDraft(context, ReaderSettings.STORE));
    }

    private ReaderSettingsPanel(InputSettingsDraft context) {
        super(context);
        draft = context;
        setOrientation(VERTICAL);
        setClipToPadding(false);
        int side = dp(20);
        setPadding(side, dp(4), side, dp(8));
        addView(body("Turn pages with"), lp(-1, -2, 0));
        options = new LinearLayout(context);
        options.setOrientation(VERTICAL);
        LayoutParams optionParams = lp(-1, -2, 6);
        optionParams.setMarginStart(-dp(10));
        optionParams.setMarginEnd(-dp(10));
        addView(options, optionParams);
        addView(body("If pages don't turn in an app, try another choice."), lp(-1, -2, 8));
        for (int method = 0; method < rows.length; method++) {
            final int choice = method;
            rows[method] = optionRow(method, ReaderGesture.METHOD_LABELS[method], DETAILS[method], rings, dots);
            rows[method].setTag("reader-turn-" + method);
            rows[method].setOnClickListener(view -> select(choice));
            options.addView(rows[method], new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        showSelected(ReaderSettings.turnMethod(context));
        // Hold the center, then slide up or down.
        addView(body("Zoom"), lp(-1, -2, 18));
        LinearLayout zoomOptions = new LinearLayout(context);
        zoomOptions.setOrientation(VERTICAL);
        LayoutParams zoomParams = lp(-1, -2, 6);
        zoomParams.setMarginStart(-dp(10));
        zoomParams.setMarginEnd(-dp(10));
        addView(zoomOptions, zoomParams);
        for (int style = 0; style < zoomRows.length; style++) {
            final int choice = style;
            zoomRows[style] = optionRow(style, ReaderGesture.ZOOM_STYLE_LABELS[style], ZOOM_DETAILS[style],
                    zoomRings, zoomDots);
            zoomRows[style].setTag("reader-zoom-" + style);
            zoomRows[style].setOnClickListener(view -> selectZoom(choice));
            zoomOptions.addView(zoomRows[style], new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        showZoomSelected(ReaderSettings.zoomStyle(context));
        // Sliding up or down scrolls with Scroll's speed and direction.
        addView(body("Sliding up or down scrolls the page with Scroll's speed and direction."), lp(-1, -2, 18));
        TextView link = PodUi.text(context, "Scroll settings ›", 14f, PodUi.CYAN);
        link.setTag("reader-scroll-settings");
        link.setMinHeight(dp(48));
        link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        link.setFocusable(true);
        link.setClickable(true);
        PodUi.linkHover(link);
        link.setOnClickListener(view -> ScrollSettingsPanel.show(getContext()));
        addView(link, lp(-2, -2, 0));
    }

    /** Opens the panel in a Toolkit dialog with a Done button. */
    static android.app.AlertDialog show(Context context) {
        ReaderSettingsPanel panel = new ReaderSettingsPanel(context);
        var dialog = GestureSettingsDialog.show(context, "Reader settings", "reader-settings-scroll", panel, () -> {
            if (panel.draft.save()) {
                PrivilegeBridge bridge = PrivilegeBridge.get(context);
                if (bridge.isConnected()) ReaderSettings.push(context, bridge);
            }
        });
        panel.reset = dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
        panel.reset.setContentDescription("Reset Reader defaults");
        panel.reset.setTag("reader-reset");
        panel.reset.setOnClickListener(view -> {
            panel.select(ReaderGesture.DEFAULT_METHOD);
            panel.selectZoom(ReaderGesture.DEFAULT_ZOOM_STYLE);
        });
        panel.refreshReset();
        return dialog;
    }

    /** Marks one row chosen; the rows stay in place, so focus and layout are kept. */
    private void showSelected(int selected) {
        for (int method = 0; method < rows.length; method++) {
            boolean chosen = method == selected;
            rows[method].setSelected(chosen);
            rows[method].setBackground(rowBackground(chosen));
            rings[method].setStroke(dp(2), chosen ? PodUi.BLUE : PodUi.SECONDARY);
            dots[method].setVisibility(chosen ? VISIBLE : INVISIBLE);
            rows[method].setContentDescription(ReaderGesture.METHOD_LABELS[method] + ". " + DETAILS[method]
                    + (chosen ? " Selected." : ""));
        }
    }

    private void showZoomSelected(int selected) {
        for (int style = 0; style < zoomRows.length; style++) {
            boolean chosen = style == selected;
            zoomRows[style].setSelected(chosen);
            zoomRows[style].setBackground(rowBackground(chosen));
            zoomRings[style].setStroke(dp(2), chosen ? PodUi.BLUE : PodUi.SECONDARY);
            zoomDots[style].setVisibility(chosen ? VISIBLE : INVISIBLE);
            zoomRows[style].setContentDescription(ReaderGesture.ZOOM_STYLE_LABELS[style] + ". "
                    + ZOOM_DETAILS[style] + (chosen ? " Selected." : ""));
        }
    }

    private void refreshReset() {
        if (reset != null) reset.setEnabled(ReaderSettings.turnMethod(draft) != ReaderGesture.DEFAULT_METHOD
                || ReaderSettings.zoomStyle(draft) != ReaderGesture.DEFAULT_ZOOM_STYLE);
    }

    private void selectZoom(int style) {
        Context context = getContext();
        if (style == ReaderSettings.zoomStyle(context)) return;
        ReaderSettings.setZoomStyle(context, style);
        refreshReset();
        showZoomSelected(style);
        announceForAccessibility("Zoom: " + ReaderGesture.ZOOM_STYLE_LABELS[style]);
    }

    private void select(int method) {
        Context context = getContext();
        if (method == ReaderSettings.turnMethod(context)) return;
        ReaderSettings.setTurnMethod(context, method);
        refreshReset();
        showSelected(method);
        announceForAccessibility("Turn pages with " + ReaderGesture.label(method));
    }

    /** Single-choice row: radio mark plus a tinted, outlined selected state (as in Settings). */
    private LinearLayout optionRow(int index, String title, String detail,
            GradientDrawable[] rings, View[] dots) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setDefaultFocusHighlightEnabled(false);
        FrameLayout radio = new FrameLayout(context);
        radio.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        rings[index] = ring;
        View ringView = new View(context);
        ringView.setBackground(ring);
        radio.addView(ringView, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(PodUi.BLUE);
        dots[index] = new View(context);
        dots[index].setBackground(dot);
        radio.addView(dots[index], new FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER));
        LayoutParams radioParams = new LayoutParams(dp(24), dp(24));
        radioParams.setMarginEnd(dp(12));
        row.addView(radio, radioParams);
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(VERTICAL);
        TextView name = PodUi.readingText(context, title, 14f, PodUi.TEXT);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        labels.addView(name, new LayoutParams(-1, -2));
        labels.addView(body(detail), lp(-1, -2, 2));
        row.addView(labels, new LayoutParams(0, -2, 1f));
        for (int i = 0; i < row.getChildCount(); i++)
            row.getChildAt(i).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.RadioButton.class.getName());
                info.setCheckable(true);
                info.setChecked(host.isSelected());
            }
        });
        return row;
    }

    private StateListDrawable rowBackground(boolean selected) {
        return GlassSurface.optionRow(getContext(), 12, selected);  // See-through, the shared blue
    }

    private TextView body(String text) {
        TextView view = PodUi.text(getContext(), text, 13f, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    private LayoutParams lp(int width, int height, int top) {
        LayoutParams params = new LayoutParams(
                width == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : width == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(width),
                height == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : height == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(height));
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
