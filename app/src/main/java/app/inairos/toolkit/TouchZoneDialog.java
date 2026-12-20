package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Presentation-only "Touch zones" popup. It stages the inward reach of the four centered Pod
 * touchscreen edge-hold zones and reports one {@link AppPreferences.EdgeZoneSettings} on Done.
 * It never persists anything and never talks to the privileged helper; the caller owns both.
 * Cancel, Back and lifecycle dismissal report nothing.
 *
 * All geometry is in normalized 416x416 touch-sensor units, not physical pixels.
 */
final class TouchZoneDialog {
    private static final int TOP = 0, BOTTOM = 1, LEFT = 2, RIGHT = 3;
    private static final String[] EDGE_NAMES = {"Top", "Bottom", "Left", "Right"};

    /** Normalized sensor size and the span every band covers along its own edge. */
    private static final int SENSOR = 416;
    private static final int BAND_START = 128;
    private static final int BAND_END = 288;
    /** Extra normalized reach around a band that still counts as a tap on it. */
    private static final float HIT_SLOP = 16f;

    private static final int MIN_DEPTH = EdgeCenterHoldZone.MIN_DEPTH;
    private static final int MAX_DEPTH = EdgeCenterHoldZone.MAX_DEPTH;
    private static final int DEFAULT_DEPTH = EdgeCenterHoldZone.DEFAULT_DEPTH;
    /** Keyboard / D-pad step for the sliders, in normalized units. Touch stays 1 unit. */
    private static final int KEY_STEP = 4;

    private static final int FOCUS = Color.rgb(120, 176, 255);
    private static final int SCREEN_FILL = Color.rgb(16, 16, 18);
    private static final int MAX_WIDTH_PORTRAIT_DP = 440;
    private static final int MAX_WIDTH_WIDE_DP = 720;
    private static final int WINDOW_MARGIN_DP = 16;
    /** Body width at which the preview moves beside the controls. */
    private static final int SIDE_BY_SIDE_DP = 480;

    private TouchZoneDialog() { }

    static void show(Context context, AppPreferences.EdgeZoneSettings initial,
            Consumer<AppPreferences.EdgeZoneSettings> onSave) {
        AlertDialog dialog = new AlertDialog.Builder(context).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        boolean[] closed = new boolean[1];
        dialog.setOnDismissListener(ignored -> closed[0] = true);
        dialog.setView(build(context, initial, dialog::dismiss, result -> {
            if (closed[0] || !dialog.isShowing()) return;
            closed[0] = true;
            dialog.dismiss();
            if (onSave != null) onSave.accept(result);
        }));
        dialog.setCancelable(true);
        // A stray outside tap should not throw away slider work; Cancel and Back still do.
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setTitle("Touch zones");
            dialog.getWindow().setLayout(dialogWidth(context), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** Staged, unsaved values. */
    private static final class Staged {
        boolean shared;
        int sharedDepth;
        final int[] depths = new int[4];

        int depth(int edge) { return shared ? sharedDepth : depths[edge]; }
    }

    private static int clampDepth(int value) {
        return Math.max(MIN_DEPTH, Math.min(MAX_DEPTH, value));
    }

    private static Staged stage(AppPreferences.EdgeZoneSettings initial) {
        Staged staged = new Staged();
        if (initial == null) {
            staged.shared = true;
            staged.sharedDepth = DEFAULT_DEPTH;
            java.util.Arrays.fill(staged.depths, DEFAULT_DEPTH);
            return staged;
        }
        staged.shared = initial.shared();
        staged.sharedDepth = clampDepth(initial.sharedDepth());
        staged.depths[TOP] = clampDepth(initial.top());
        staged.depths[BOTTOM] = clampDepth(initial.bottom());
        staged.depths[LEFT] = clampDepth(initial.left());
        staged.depths[RIGHT] = clampDepth(initial.right());
        return staged;
    }

    private static int percent(int depth) {
        return Math.round(depth * 100f / SENSOR);
    }

    private static String reach(int depth) {
        return percent(depth) + "% inward reach";
    }

    private static View build(Context context, AppPreferences.EdgeZoneSettings initial,
            Runnable cancel, Consumer<AppPreferences.EdgeZoneSettings> done) {
        Staged staged = stage(initial);
        int[] selectedEdge = {-1};
        boolean[] sharedFocused = new boolean[1];

        Card card = new Card(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(PodUi.dp(context, 14), PodUi.dp(context, 18),
                PodUi.dp(context, 14), PodUi.dp(context, 12));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, context));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(PodUi.dp(context, 6), 0, PodUi.dp(context, 6), 0);
        TextView heading = PodUi.readingText(context, "Touch zones", 19f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ViewCompat.setAccessibilityHeading(heading, true);
        header.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView scope = PodUi.readingText(context, "Pod touchscreen edge holds", 12f,
                PodUi.SECONDARY);
        LinearLayout.LayoutParams scopeParams = new LinearLayout.LayoutParams(-1, -2);
        scopeParams.topMargin = PodUi.dp(context, 3);
        header.addView(scope, scopeParams);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));

        PreviewView preview = new PreviewView(context);

        Switch linked = new Switch(context);
        linked.setText("Same size for all edges");
        PodUi.styleSwitch(linked);
        linked.setChecked(staged.shared);
        linked.setMinHeight(PodUi.dp(context, 48));
        linked.setMinimumHeight(PodUi.dp(context, 48));
        linked.setPadding(PodUi.dp(context, 14), PodUi.dp(context, 6),
                PodUi.dp(context, 12), PodUi.dp(context, 6));
        linked.setDefaultFocusHighlightEnabled(false);
        linked.setBackground(controlBackground(context));

        SliderRow sharedRow = new SliderRow(context, "Zone depth");
        SliderRow[] edgeRows = new SliderRow[4];
        for (int i = 0; i < 4; i++) edgeRows[i] = new SliderRow(context, EDGE_NAMES[i]);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.addView(linked, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = PodUi.dp(context, 8);
        controls.addView(sharedRow, rowParams);
        for (SliderRow row : edgeRows) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = PodUi.dp(context, 8);
            controls.addView(row, params);
        }
        TextView note = PodUi.readingText(context,
                "Depth is how far each zone reaches in from its edge, as a share of the touchscreen ("
                        + percent(MIN_DEPTH) + "–" + percent(MAX_DEPTH) + "%). Each zone "
                        + "covers the middle of its edge. The preview uses the sensor's own "
                        + "coordinates; touches outside the sensor can't be detected.",
                12f, PodUi.SECONDARY);
        note.setLineSpacing(PodUi.dp(context, 2), 1f);
        note.setSingleLine(false);
        note.setMaxLines(Integer.MAX_VALUE);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = PodUi.dp(context, 12);
        noteParams.setMarginStart(PodUi.dp(context, 4));
        noteParams.setMarginEnd(PodUi.dp(context, 4));
        controls.addView(note, noteParams);

        Body body = new Body(context, preview, controls);
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, Color.rgb(52, 52, 57));
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = PodUi.dp(context, 12);
        card.addView(scroll, scrollParams);

        Button resetZones = footerButton(context, "Reset touch zones", false);

        // Pushes staged values into every widget and applies selection styling.
        Runnable refresh = () -> {
            resetZones.setEnabled(!staged.shared || staged.sharedDepth != DEFAULT_DEPTH);
            resetZones.setAlpha(resetZones.isEnabled() ? 1f : .45f);
            int[] effective = new int[4];
            for (int i = 0; i < 4; i++) effective[i] = staged.depth(i);
            preview.setDepths(effective);
            sharedRow.setDepth(staged.sharedDepth);
            sharedRow.setVisibility(staged.shared ? View.VISIBLE : View.GONE);
            for (int i = 0; i < 4; i++) {
                edgeRows[i].setDepth(staged.depths[i]);
                edgeRows[i].setVisibility(staged.shared ? View.GONE : View.VISIBLE);
                edgeRows[i].setSelected(!staged.shared && selectedEdge[0] == i);
            }
            sharedRow.setSelected(staged.shared && (selectedEdge[0] >= 0 || sharedFocused[0]));
            preview.setSelectedEdge(selectedEdge[0]);
            preview.setHighlightAll(staged.shared && sharedFocused[0]);
        };

        IntConsumer selectEdge = edge -> {
            selectedEdge[0] = edge;
            if (!staged.shared && edge >= 0) edgeRows[edge].bar.requestFocus();
            refresh.run();
        };
        preview.onEdgeTap = selectEdge;
        preview.onHoverEdge = edge -> {
            for (int i = 0; i < 4; i++) edgeRows[i].setActivated(!staged.shared && edge == i);
            sharedRow.setActivated(staged.shared && edge >= 0);
        };

        sharedRow.onDepth = depth -> {
            staged.sharedDepth = depth;
            refresh.run();
        };
        sharedRow.onFocus = focused -> {
            sharedFocused[0] = focused;
            refresh.run();
        };
        for (int i = 0; i < 4; i++) {
            final int edge = i;
            edgeRows[i].onDepth = depth -> {
                staged.depths[edge] = depth;
                selectedEdge[0] = edge;
                refresh.run();
            };
            edgeRows[i].onFocus = focused -> {
                if (!focused) return;
                selectedEdge[0] = edge;
                refresh.run();
            };
            View.OnHoverListener hover = (view, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_HOVER_ENTER
                        || action == MotionEvent.ACTION_HOVER_MOVE) {
                    preview.setHoverEdge(edge);
                } else if (action == MotionEvent.ACTION_HOVER_EXIT) {
                    preview.setHoverEdge(-1);
                }
                return false;
            };
            edgeRows[i].setOnHoverListener(hover);
            edgeRows[i].bar.setOnHoverListener(hover);
        }

        linked.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                staged.shared = true;
            } else {
                // Independent sliders start from the current linked value.
                staged.shared = false;
                java.util.Arrays.fill(staged.depths, staged.sharedDepth);
            }
            sharedFocused[0] = false;
            refresh.run();
        });
        resetZones.setOnClickListener(view -> {
            staged.shared = true;
            staged.sharedDepth = DEFAULT_DEPTH;
            java.util.Arrays.fill(staged.depths, DEFAULT_DEPTH);
            selectedEdge[0] = -1;
            sharedFocused[0] = false;
            linked.setChecked(true);
            refresh.run();
        });
        resetZones.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, PodUi.BORDER, 12, context));
        refresh.run();

        View divider = new View(context);
        divider.setBackgroundColor(Color.rgb(52, 52, 57));
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams =
                new LinearLayout.LayoutParams(-1, PodUi.dp(context, 1));
        dividerParams.topMargin = PodUi.dp(context, 10);
        dividerParams.setMarginStart(PodUi.dp(context, 6));
        dividerParams.setMarginEnd(PodUi.dp(context, 6));
        card.addView(divider, dividerParams);

        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(-1, -2);
        resetParams.topMargin = PodUi.dp(context, 10);
        card.addView(resetZones, resetParams);

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        Button close = footerButton(context, context.getText(android.R.string.cancel), false);
        close.setOnClickListener(view -> { if (cancel != null) cancel.run(); });
        footer.addView(close, new LinearLayout.LayoutParams(0, -2, 1f));
        Button confirm = footerButton(context, "Done", true);
        confirm.setOnClickListener(view -> {
            int shared = clampDepth(staged.sharedDepth);
            AppPreferences.EdgeZoneSettings result = staged.shared
                    ? new AppPreferences.EdgeZoneSettings(true, shared, shared, shared, shared,
                            shared)
                    : new AppPreferences.EdgeZoneSettings(false, shared,
                            clampDepth(staged.depths[TOP]), clampDepth(staged.depths[BOTTOM]),
                            clampDepth(staged.depths[LEFT]), clampDepth(staged.depths[RIGHT]));
            if (done != null) done.accept(result);
        });
        LinearLayout.LayoutParams confirmParams = new LinearLayout.LayoutParams(0, -2, 1f);
        confirmParams.setMarginStart(PodUi.dp(context, 12));
        footer.addView(confirm, confirmParams);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = PodUi.dp(context, 16);
        card.addView(footer, footerParams);
        return card;
    }

    /** Preview and controls: stacked when narrow, side by side when the dialog is wide. */
    private static final class Body extends LinearLayout {
        private final View preview;
        private final View controls;

        Body(Context context, View preview, View controls) {
            super(context);
            this.preview = preview;
            this.controls = controls;
            setPadding(PodUi.dp(context, 6), PodUi.dp(context, 2),
                    PodUi.dp(context, 6), PodUi.dp(context, 2));
            addView(preview, new LinearLayout.LayoutParams(-2, -2));
            addView(controls, new LinearLayout.LayoutParams(-1, -2));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            boolean side = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                    && MeasureSpec.getSize(widthSpec) >= PodUi.dp(context, SIDE_BY_SIDE_DP);
            setOrientation(side ? HORIZONTAL : VERTICAL);
            LinearLayout.LayoutParams previewParams = (LinearLayout.LayoutParams) preview.getLayoutParams();
            LinearLayout.LayoutParams controlParams = (LinearLayout.LayoutParams) controls.getLayoutParams();
            previewParams.width = -2;
            previewParams.height = -2;
            if (side) {
                previewParams.gravity = Gravity.TOP;
                controlParams.width = 0;
                controlParams.weight = 1f;
                controlParams.topMargin = 0;
                controlParams.setMarginStart(PodUi.dp(context, 12));
            } else {
                previewParams.gravity = Gravity.CENTER_HORIZONTAL;
                controlParams.width = -1;
                controlParams.weight = 0f;
                controlParams.topMargin = PodUi.dp(context, 12);
                controlParams.setMarginStart(0);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Label, live "N% inward reach" value, and a 48dp slider on a quiet panel. */
    private static final class SliderRow extends LinearLayout {
        final SeekBar bar;
        private final TextView value;
        private final String name;
        IntConsumer onDepth;
        java.util.function.Consumer<Boolean> onFocus;

        SliderRow(Context context, String name) {
            super(context);
            this.name = name;
            setOrientation(VERTICAL);
            setPadding(PodUi.dp(context, 14), PodUi.dp(context, 8),
                    PodUi.dp(context, 14), PodUi.dp(context, 4));
            setBackground(panel(context));

            LinearLayout line = new LinearLayout(context);
            line.setOrientation(HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = PodUi.readingText(context, name, 14f, PodUi.TEXT);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
            value = PodUi.text(context, "", 13f, PodUi.TEXT);
            value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            value.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(-2, -2);
            valueParams.setMarginStart(PodUi.dp(context, 12));
            line.addView(value, valueParams);
            addView(line, new LinearLayout.LayoutParams(-1, -2));

            bar = new SeekBar(context);
            bar.setMax(MAX_DEPTH - MIN_DEPTH);
            bar.setKeyProgressIncrement(KEY_STEP);
            bar.setSplitTrack(false);
            bar.setPadding(PodUi.dp(context, 12), 0, PodUi.dp(context, 12), 0);
            bar.setDefaultFocusHighlightEnabled(false);
            // Touch must be able to focus the slider so tapping an edge can hand focus to it.
            bar.setFocusable(true);
            bar.setFocusableInTouchMode(true);
            bar.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(PodUi.BORDER));
            bar.setThumbTintList(new ColorStateList(
                    new int[][] {{android.R.attr.state_pressed}, {android.R.attr.state_focused},
                            {android.R.attr.state_hovered}, {}},
                    new int[] {PodUi.ACTIVE, PodUi.ACTIVE, PodUi.ACTIVE, PodUi.TEXT}));
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress,
                        boolean fromUser) {
                    if (!fromUser) return;
                    int depth = clampDepth(MIN_DEPTH + progress);
                    bind(depth);
                    if (onDepth != null) onDepth.accept(depth);
                }

                @Override public void onStartTrackingTouch(SeekBar seekBar) { }

                @Override public void onStopTrackingTouch(SeekBar seekBar) { }
            });
            bar.setOnFocusChangeListener((view, focused) -> {
                if (onFocus != null) onFocus.accept(focused);
            });
            addView(bar, new LinearLayout.LayoutParams(-1, PodUi.dp(context, 48)));
        }

        void setDepth(int depth) {
            if (bar.getProgress() != depth - MIN_DEPTH) bar.setProgress(depth - MIN_DEPTH);
            bind(depth);
        }

        private void bind(int depth) {
            String text = reach(depth);
            if (!text.contentEquals(value.getText())) value.setText(text);
            bar.setContentDescription(name + " " + (name.equals("Zone depth") ? "" : "zone depth, ")
                    + text);
        }
    }

    /**
     * Round Pod touchscreen with four translucent edge bands clipped to the circle, plus a
     * label inside each band. Values are normalized to the 416x416 sensor.
     */
    private static final class PreviewView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path circle = new Path();
        private final Path band = new Path();
        private final RectF rect = new RectF();
        private final int[] depths = {DEFAULT_DEPTH, DEFAULT_DEPTH, DEFAULT_DEPTH, DEFAULT_DEPTH};
        private int selected = -1;
        private int hover = -1;
        private int pressed = -1;
        private boolean highlightAll;
        IntConsumer onEdgeTap;
        IntConsumer onHoverEdge;

        PreviewView(Context context) {
            super(context);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        void setDepths(int[] next) {
            System.arraycopy(next, 0, depths, 0, 4);
            setContentDescription(describe());
            invalidate();
        }

        void setSelectedEdge(int edge) {
            if (selected == edge) return;
            selected = edge;
            invalidate();
        }

        void setHighlightAll(boolean value) {
            if (highlightAll == value) return;
            highlightAll = value;
            invalidate();
        }

        void setHoverEdge(int edge) {
            if (hover == edge) return;
            hover = edge;
            if (onHoverEdge != null) onHoverEdge.accept(edge);
            invalidate();
        }

        private String describe() {
            StringBuilder out = new StringBuilder("Pod touchscreen preview. ");
            for (int i = 0; i < 4; i++) {
                out.append(EDGE_NAMES[i]).append(" zone, ").append(reach(depths[i])).append(". ");
            }
            return out.toString();
        }

        private int marginX() { return PodUi.dp(getContext(), 26); }

        private int marginY() { return PodUi.dp(getContext(), 6); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int available = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                    ? PodUi.dp(context, 300) : MeasureSpec.getSize(widthSpec);
            // Leave room for header, footer and a few controls in short (landscape) windows.
            int cap = Math.max(PodUi.dp(context, 132),
                    Math.min(PodUi.dp(context, 220),
                            dialogMaxHeight(context) - PodUi.dp(context, 190)));
            int diameter = Math.max(PodUi.dp(context, 120),
                    Math.min(available - 2 * marginX(), cap));
            setMeasuredDimension(diameter + 2 * marginX(), diameter + 2 * marginY());
        }

        private float diameter() {
            return Math.min(getWidth() - 2f * marginX(), getHeight() - 2f * marginY());
        }

        /** Normalized rectangle of one band. */
        private static void edgeRect(int edge, int depth, RectF out) {
            switch (edge) {
                case TOP: out.set(BAND_START, 0, BAND_END, depth); break;
                case BOTTOM: out.set(BAND_START, SENSOR - depth, BAND_END, SENSOR); break;
                case LEFT: out.set(0, BAND_START, depth, BAND_END); break;
                default: out.set(SENSOR - depth, BAND_START, SENSOR, BAND_END); break;
            }
        }

        private int hit(float x, float y) {
            float d = diameter();
            if (d <= 0f) return -1;
            float u = d / SENSOR;
            float nx = (x - (getWidth() - d) / 2f) / u;
            float ny = (y - (getHeight() - d) / 2f) / u;
            float half = SENSOR / 2f;
            if (Math.hypot(nx - half, ny - half) > half + HIT_SLOP) return -1;
            int best = -1;
            float bestDistance = HIT_SLOP;
            for (int i = 0; i < 4; i++) {
                edgeRect(i, depths[i], rect);
                float dx = Math.max(Math.max(rect.left - nx, 0f), nx - rect.right);
                float dy = Math.max(Math.max(rect.top - ny, 0f), ny - rect.bottom);
                float distance = (float) Math.hypot(dx, dy);
                if (distance <= bestDistance) {
                    bestDistance = distance;
                    best = i;
                }
            }
            return best;
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = hit(event.getX(), event.getY());
                    invalidate();
                    return pressed >= 0;
                case MotionEvent.ACTION_MOVE:
                    if (pressed >= 0 && hit(event.getX(), event.getY()) != pressed) {
                        pressed = -1;
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    int edge = pressed;
                    pressed = -1;
                    invalidate();
                    if (edge >= 0) {
                        performClick();
                        if (onEdgeTap != null) onEdgeTap.accept(edge);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    pressed = -1;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        @Override public boolean performClick() {
            return super.performClick();
        }

        @Override public boolean onHoverEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_HOVER_EXIT) {
                setHoverEdge(-1);
            } else {
                setHoverEdge(hit(event.getX(), event.getY()));
            }
            return true;
        }

        @Override protected void onDraw(Canvas canvas) {
            Context context = getContext();
            float d = diameter();
            if (d <= 0f) return;
            float scale = PodUi.scale(context);
            float left = (getWidth() - d) / 2f;
            float top = (getHeight() - d) / 2f;
            float u = d / SENSOR;
            float cx = left + d / 2f;
            float cy = top + d / 2f;

            fill.setStyle(Paint.Style.FILL);
            fill.setColor(SCREEN_FILL);
            canvas.drawCircle(cx, cy, d / 2f, fill);
            circle.reset();
            circle.addCircle(cx, cy, d / 2f, Path.Direction.CW);

            for (int edge = 0; edge < 4; edge++) {
                boolean strong = highlightAll || edge == selected;
                boolean warm = edge == hover || edge == pressed;
                edgeRect(edge, depths[edge], rect);
                rect.set(left + rect.left * u, top + rect.top * u,
                        left + rect.right * u, top + rect.bottom * u);
                band.reset();
                band.addRect(rect, Path.Direction.CW);
                band.op(circle, Path.Op.INTERSECT);

                fill.setStyle(Paint.Style.FILL);
                // Selected: the selection blue, fuller than hover's, with a white edge so the two stay apart.
                fill.setColor(strong ? Color.argb(204, Color.red(PodUi.ACTIVE), Color.green(PodUi.ACTIVE),
                                Color.blue(PodUi.ACTIVE))
                        : warm ? Color.argb(140, 88, 170, 250) : Color.argb(92, 47, 125, 244));
                canvas.drawPath(band, fill);
                if (strong || warm) {
                    stroke.setStyle(Paint.Style.STROKE);
                    stroke.setStrokeWidth((strong ? 2f : 1.5f) * scale);
                    stroke.setColor(strong ? PodUi.TEXT : FOCUS);
                    canvas.drawPath(band, stroke);
                }

                text.setTextSize(11f * scale);
                text.setColor(strong ? Color.WHITE : PodUi.TEXT);
                Paint.FontMetrics metrics = text.getFontMetrics();
                canvas.save();
                canvas.translate(rect.centerX(), rect.centerY());
                if (edge == LEFT) canvas.rotate(-90f);
                if (edge == RIGHT) canvas.rotate(90f);
                canvas.drawText(EDGE_NAMES[edge], 0f, -(metrics.ascent + metrics.descent) / 2f,
                        text);
                canvas.restore();
            }

            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(1.5f * scale);
            stroke.setColor(PodUi.BORDER);
            canvas.drawCircle(cx, cy, d / 2f, stroke);

        }
    }

    private static Button footerButton(Context context, CharSequence text, boolean primary) {
        Button button = new Button(context);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(primary ? Color.WHITE : PodUi.CYAN);
        button.setIncludeFontPadding(false);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(2);
        button.setMinHeight(PodUi.dp(context, 48));
        button.setMinimumHeight(PodUi.dp(context, 48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(PodUi.dp(context, 14), 0, PodUi.dp(context, 14), 0);
        button.setStateListAnimator(null);
        button.setElevation(0f);
        button.setDefaultFocusHighlightEnabled(false);
        button.setBackground(primary ? primaryBackground(context) : controlBackground(context));
        return button;
    }

    /** Quiet panel; selected = blue ring (this slider drives the highlighted edge). */
    private static StateListDrawable panel(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(28, 42, 68), PodUi.BLUE, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_activated},
                PodUi.roundRect(Color.rgb(46, 46, 50), Color.rgb(96, 96, 102), 12, context, 1));
        states.addState(new int[] {},
                PodUi.roundRect(Color.rgb(37, 37, 40), PodUi.BORDER, 12, context, 1));
        return states;
    }

    /** Outlined control: quiet hover, blue ring on focus, deeper blue when pressed. */
    private static StateListDrawable controlBackground(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 50, 76), PodUi.BLUE, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(34, 44, 62), FOCUS, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(46, 46, 50), Color.rgb(96, 96, 102), 12, context, 1));
        states.addState(new int[] {},
                PodUi.roundRect(Color.rgb(37, 37, 40), PodUi.BORDER, 12, context, 1));
        return states;
    }

    private static StateListDrawable primaryBackground(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 84, 160), Color.WHITE, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(48, 104, 196), Color.WHITE, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(58, 118, 214), FOCUS, 12, context, 1));
        states.addState(new int[] {},
                PodUi.roundRect(Color.rgb(44, 100, 190), PodUi.BLUE, 12, context, 1));
        return states;
    }

    /** Bounds of the live window of this context, not the physical display. */
    private static int[] windowSize(Context context) {
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (manager != null) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Rect bounds = manager.getCurrentWindowMetrics().getBounds();
                return new int[] {bounds.width(), bounds.height()};
            }
            Point size = new Point();
            manager.getDefaultDisplay().getSize(size);
            return new int[] {size.x, size.y};
        }
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return new int[] {metrics.widthPixels, metrics.heightPixels};
    }

    private static int dialogWidth(Context context) {
        int margin = PodUi.dp(context, WINDOW_MARGIN_DP);
        int cap = PodUi.dp(context, PodUi.windowClass(context) == PodUi.WindowClass.PORTRAIT
                ? MAX_WIDTH_PORTRAIT_DP : MAX_WIDTH_WIDE_DP);
        return Math.max(1, Math.min(cap, windowSize(context)[0] - 2 * margin));
    }

    private static int dialogMaxHeight(Context context) {
        int margin = PodUi.dp(context, WINDOW_MARGIN_DP);
        return Math.max(PodUi.dp(context, 160), windowSize(context)[1] - 2 * margin);
    }

    /** Applies the responsive width/height bounds so the scroll area stays contained. */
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
