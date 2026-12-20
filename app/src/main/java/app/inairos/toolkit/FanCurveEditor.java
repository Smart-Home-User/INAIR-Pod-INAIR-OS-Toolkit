package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Custom fan speed's By temperature tab ({@link FanCurve}): a graph of the curve (solid where it speeds up, dashed
 * where it slows again, a dot at the temperature now), four rows of temperature and speed with − and + steppers, Also speed
 * up under heavy CPU or GPU load, and Start from INAIR's curve. Steppers keep the values in order and within the limits; the highlighted
 * row previews the warming curve, independent of measured RPM and CPU/GPU overrides. Temperatures show in Android's unit; they are kept in °C.
 */
@android.annotation.SuppressLint("ViewConstructor")  // Built in code with its curve, never from XML
final class FanCurveEditor extends LinearLayout {
    // Allow a plateau beyond both extreme thresholds, including the lowest cooldown point.
    private static final int GRAPH_MIN_C = FanCurve.MIN_C - FanCurve.SLOWER - 5;
    private static final int GRAPH_MAX_C = FanCurve.MAX_C + 5;
    private static final int GRAPH_TOP_PERCENT = 70;
    /** Row columns (dp), shared with the headings so they line up: temperature, arrow, a stepper, a speed. */
    private static final int TEMP_DP = 164, ARROW_DP = 22, STEP_DP = 36, SPEED_DP = 50;

    private final boolean fahrenheit, estimate;
    private final FanCurve.Curve own;
    private FanCurve.Curve curve;
    private int tenths = Integer.MIN_VALUE;
    private final Graph graph;
    private final Row[] rows = new Row[4];
    /** Ticked: INAIR's CPU/GPU load points can pick a faster row too (the curve's temperatureOnly is the opposite). */
    private final CheckBox busy;
    /** INAIR's load levels under the load note (FanCurve.levelsLine), when the helper reads them. */
    private final TextView levels;
    /** The load checkbox and Start from INAIR's curve: shown under the live line, between them. */
    private final LinearLayout extras;

    /**
     * @param start    the curve to show first
     * @param own      the Pod's own curve, for Start from INAIR's curve
     * @param estimate rpm estimates fit this fan type
     */
    FanCurveEditor(Context context, FanCurve.Curve start, FanCurve.Curve own, boolean estimate, boolean fahrenheit) {
        super(context);
        setOrientation(VERTICAL);
        setTag("fan-curve");
        this.curve = start;
        this.own = own;
        this.estimate = estimate;
        this.fahrenheit = fahrenheit;
        graph = new Graph(context);
        graph.setTag("fan-curve-graph");
        addView(graph, new LayoutParams(-1, PodUi.dp(context, 150)));
        LayoutParams headingParams = new LayoutParams(-1, -2);
        headingParams.topMargin = PodUi.dp(context, 8);
        addView(heading(context), headingParams);
        for (int i = 0; i < 4; i++) {
            rows[i] = new Row(context, i);
            LayoutParams params = new LayoutParams(-1, -2);
            params.topMargin = PodUi.dp(context, i == 0 ? 0 : 2);
            addView(rows[i], params);
        }
        extras = new LinearLayout(context);
        extras.setOrientation(VERTICAL);
        extras.setTag("fan-curve-extras");
        TextView start1 = PodUi.text(context, FanCurve.START, 14f, PodUi.CYAN);
        start1.setTag("fan-curve-start");
        start1.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        start1.setGravity(Gravity.CENTER_VERTICAL);
        start1.setMinHeight(PodUi.dp(context, 44));
        start1.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                {android.R.attr.state_focused}, {}}, new int[]{PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, PodUi.CYAN}));
        start1.setFocusable(true);
        start1.setOnClickListener(view -> set(own.withTemperatureOnly(curve.temperatureOnly())));
        busy = new CheckBox(context);
        busy.setTag("fan-curve-busy");
        busy.setText(FanCurve.BUSY);
        busy.setTextColor(PodUi.TEXT);
        busy.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
        busy.setMinHeight(PodUi.dp(context, 44));
        busy.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{PodUi.ACTIVE, PodUi.SECONDARY}));
        busy.setChecked(!start.temperatureOnly());
        busy.setOnCheckedChangeListener((box, on) -> curve = curve.withTemperatureOnly(!on));
        extras.addView(busy, new LayoutParams(-2, -2));
        TextView note = PodUi.readingText(context, FanCurve.BUSY_NOTE, 13f, PodUi.SECONDARY);
        note.setTag("fan-curve-busy-note");
        LayoutParams noteParams = new LayoutParams(-1, -2);
        noteParams.leftMargin = PodUi.dp(context, 32);
        extras.addView(note, noteParams);
        levels = PodUi.readingText(context, "", 12f, PodUi.SECONDARY);
        levels.setTag("fan-curve-busy-levels");
        levels.setVisibility(GONE);
        LayoutParams levelsParams = new LayoutParams(-1, -2);
        levelsParams.leftMargin = PodUi.dp(context, 32);
        levelsParams.topMargin = PodUi.dp(context, 4);
        extras.addView(levels, levelsParams);
        LayoutParams startParams = new LayoutParams(-2, -2);
        startParams.topMargin = PodUi.dp(context, 4);
        extras.addView(start1, startParams);
        refresh();
    }

    /** The load checkbox and Start from INAIR's curve, placed by the dialog under its live line. */
    View extras() {
        return extras;
    }

    /** INAIR's load levels line under the load note, or null to leave it out. */
    void setLoadLevels(String line) {
        levels.setText(line == null ? "" : line);
        levels.setVisibility(line == null ? GONE : VISIBLE);
    }

    /** The curve as set now. */
    FanCurve.Curve curve() {
        return curve;
    }

    /** INAIR's fan temperature now (tenths of °C, or Integer.MIN_VALUE): the dot and the highlighted row. */
    void setTemperature(int tenths) {
        if (this.tenths == tenths) return;
        this.tenths = tenths;
        refresh();
    }

    void set(FanCurve.Curve next) {
        curve = next;
        if (busy.isChecked() == next.temperatureOnly()) busy.setChecked(!next.temperatureOnly());
        refresh();
    }

    private void refresh() {
        int now = curve.row(tenths);
        for (Row row : rows) row.update(now);
        graph.updatePreview(now);
        graph.invalidate();
    }

    /** "Pod temperature" over the temperatures and "Fan speed" centred over the speeds, lined up with the rows. */
    private static View heading(Context context) {
        LinearLayout heading = new LinearLayout(context);
        heading.setTag("fan-curve-heading");
        heading.setOrientation(HORIZONTAL);
        heading.setPadding(PodUi.dp(context, 8), 0, PodUi.dp(context, 8), 0);
        TextView temp = PodUi.text(context, FanCurve.HEADING_TEMP, 12f, PodUi.SECONDARY);
        temp.setTag("fan-curve-heading-temp");
        temp.setSingleLine(true);
        temp.setGravity(Gravity.START);
        temp.setMinWidth(PodUi.dp(context, TEMP_DP + ARROW_DP));
        heading.addView(temp, new LayoutParams(-2, -2));
        TextView speed = PodUi.text(context, FanCurve.HEADING_SPEED, 12f, PodUi.SECONDARY);
        speed.setTag("fan-curve-heading-speed");
        speed.setSingleLine(true);
        speed.setGravity(Gravity.CENTER_HORIZONTAL);
        heading.addView(speed, new LayoutParams(PodUi.dp(context, STEP_DP * 2 + SPEED_DP), -2));
        return heading;
    }

    /** One row: "Up to 45 °C" or "Over − 45 °C +", →, "− 30% +", and the rpm (with "Now" on the row in use). */
    private final class Row extends LinearLayout {
        private final int index;
        private final TextView temp, speed, rpm, nowTag;
        private final TextView tempDown, tempUp, speedDown, speedUp;

        Row(Context context, int index) {
            super(context);
            this.index = index;
            setTag("fan-curve-row-" + index);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(PodUi.dp(context, 52));
            setPadding(PodUi.dp(context, 8), 0, PodUi.dp(context, 8), 0);
            LinearLayout tempBox = new LinearLayout(context);
            tempBox.setGravity(Gravity.CENTER_VERTICAL);
            tempBox.setMinimumWidth(PodUi.dp(context, TEMP_DP));
            temp = PodUi.text(context, "", 14f, PodUi.TEXT);
            temp.setSingleLine(true);
            if (index == 0) {
                tempDown = tempUp = null;
                tempBox.addView(temp, new LayoutParams(-2, -2));
            } else {
                TextView over = PodUi.text(context, FanCurve.OVER, 14f, PodUi.TEXT);
                tempBox.addView(over, new LayoutParams(-2, -2));
                tempDown = step(context, "−", "Lower the temperature", () -> moveTemp(-1));
                tempUp = step(context, "+", "Raise the temperature", () -> moveTemp(1));
                temp.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                temp.setGravity(Gravity.CENTER);
                temp.setMinWidth(PodUi.dp(context, 54));
                tempBox.addView(tempDown, stepParams(context, 6));
                tempBox.addView(temp, new LayoutParams(-2, -2));
                tempBox.addView(tempUp, stepParams(context, 0));
            }
            addView(tempBox, new LayoutParams(-2, -2));
            TextView arrow = PodUi.text(context, "→", 14f, PodUi.SECONDARY);
            arrow.setGravity(Gravity.CENTER);
            arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(arrow, new LayoutParams(PodUi.dp(context, ARROW_DP), -2));
            speedDown = step(context, "−", "Slower", () -> moveSpeed(-5));
            speedUp = step(context, "+", "Faster", () -> moveSpeed(5));
            speed = PodUi.text(context, "", 15f, PodUi.TEXT);
            speed.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            speed.setGravity(Gravity.CENTER);
            speed.setMinWidth(PodUi.dp(context, SPEED_DP));
            speed.setTag("fan-curve-speed-" + index);
            temp.setTag("fan-curve-temp-" + index);
            addView(speedDown, stepParams(context, 0));
            addView(speed, new LayoutParams(-2, -2));
            addView(speedUp, stepParams(context, 0));
            LinearLayout side = new LinearLayout(context);
            side.setOrientation(VERTICAL);
            side.setPadding(PodUi.dp(context, 8), 0, 0, 0);
            nowTag = PodUi.text(context, "PREVIEW", 11f, PodUi.ACTIVE);
            nowTag.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            nowTag.setTag("fan-curve-now-" + index);
            rpm = PodUi.text(context, "", 12f, PodUi.SECONDARY);
            rpm.setMaxLines(2);
            side.addView(nowTag, new LayoutParams(-2, -2));
            side.addView(rpm, new LayoutParams(-2, -2));
            addView(side, new LayoutParams(0, -2, 1f));
        }

        private void moveTemp(int delta) {
            int i = index - 1;
            curve = curve.withTemps(FanCurve.stepTemp(curve.temps(), i, delta));
            refresh();
        }

        private void moveSpeed(int delta) {
            curve = curve.withSpeeds(FanCurve.stepSpeed(curve.speeds(), index, delta));
            refresh();
        }

        void update(int nowRow) {
            int[] t = curve.temps(), s = curve.speeds();
            if (index == 0) {
                // Grey: this temperature is the next row's, so it has no steppers of its own.
                temp.setText(FanCurve.upToLabel(t[0], fahrenheit));
                temp.setTextColor(PodUi.SECONDARY);
            } else {
                temp.setText(FanHeatRule.degrees(t[index - 1], fahrenheit));
                tempDown.setEnabled(FanCurve.canStepTemp(t, index - 1, -1));
                tempUp.setEnabled(FanCurve.canStepTemp(t, index - 1, 1));
            }
            speed.setText(FanCurve.speedLabel(s[index]));
            speedDown.setEnabled(FanCurve.canStepSpeed(s, index, -5));
            speedUp.setEnabled(FanCurve.canStepSpeed(s, index, 5));
            rpm.setText(FanCurve.rpmLine(s[index], estimate));
            boolean now = nowRow == index;
            nowTag.setVisibility(now ? VISIBLE : GONE);
            setBackground(now ? PodUi.roundRect(PodUi.SELECTED_FILL, Color.argb(140, 120, 178, 255), 12, getContext())
                    : null);
            setSelected(now);
            String range = index == 0 ? FanCurve.upToLabel(t[0], fahrenheit)
                    : FanCurve.OVER + " " + FanHeatRule.degrees(t[index - 1], fahrenheit);
            setContentDescription(range + ", fan " + FanCurve.speedLabel(s[index]) + (now ? ", preview at current temperature" : ""));
        }
    }

    private static LayoutParams stepParams(Context context, int leftDp) {
        LayoutParams params = new LayoutParams(PodUi.dp(context, STEP_DP), PodUi.dp(context, 40));
        params.leftMargin = PodUi.dp(context, leftDp);
        return params;
    }

    /** A cyan − or + that turns white on hover and grey when it can't step further (no box around it). */
    private static TextView step(Context context, String glyph, String description, Runnable action) {
        TextView view = PodUi.text(context, glyph, 22f, PodUi.CYAN);
        view.setGravity(Gravity.CENTER);
        view.setIncludeFontPadding(false);
        view.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_pressed},
                {android.R.attr.state_hovered}, {android.R.attr.state_focused}, {}},
                new int[]{Color.rgb(75, 79, 86), PodUi.TEXT, PodUi.TEXT, PodUi.TEXT, PodUi.CYAN}));
        view.setContentDescription(description);
        view.setClickable(true);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(clicked -> action.run());
        return view;
    }

    /** The graph: grid, the speeding-up steps (solid), the slowing steps (dashed), the temperature now, a small key. */
    private final class Graph extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), dashed = new Paint(Paint.ANTI_ALIAS_FLAG),
                grid = new Paint(), label = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
                marker = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path slows = new Path(), up = new Path();

        private int minC = GRAPH_MIN_C, maxC = GRAPH_MAX_C;
        private int[] rising, falling, speeds;
        private int previewRow;
        private String previewLabel;
        private final String coolingKey = FanCurve.slowsNote(fahrenheit);

        void updatePreview(int row) {
            rising = curve.table(FanCurve.TEMP_UP);
            falling = curve.table(FanCurve.TEMP_DOWN);
            speeds = curve.speeds();
            previewRow = row;
            minC = GRAPH_MIN_C;
            maxC = GRAPH_MAX_C;
            if (row < 0) {
                previewLabel = "Temperature unavailable";
            } else {
                // Extend the plot for a reading outside its normal span. Never pin the dot
                // to an unrelated edge temperature. Threshold comparisons stay in tenths °C.
                if (tenths < minC * 10) minC = Math.floorDiv(tenths, 100) * 10;
                if (tenths > maxC * 10) maxC = (int) Math.ceil(tenths / 100.0) * 10 + 5;
                double displayed = fahrenheit ? tenths * 0.18 + 32 : tenths / 10.0;
                previewLabel = String.format(Locale.ROOT, "Warming preview   %.1f°%s  ·  %s",
                        displayed, fahrenheit ? "F" : "C", FanCurve.speedLabel(speeds[row]));
            }
            setContentDescription("Fan speed curve. " + previewLabel + ". " + coolingKey);
        }

        Graph(Context context) {
            super(context);
            float s = PodUi.scale(context);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.5f * s);
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setColor(PodUi.ACTIVE);
            dashed.setStyle(Paint.Style.STROKE);
            dashed.setStrokeWidth(1.8f * s);
            dashed.setColor(Color.rgb(137, 148, 161));
            dashed.setPathEffect(new DashPathEffect(new float[]{5 * s, 4 * s}, 0));
            grid.setColor(Color.rgb(46, 48, 53));
            grid.setStrokeWidth(Math.max(1, s));
            label.setColor(Color.rgb(137, 148, 161));
            label.setTextSize(10.5f * s);
            dot.setColor(PodUi.TEXT);
            marker.setStyle(Paint.Style.STROKE);
            marker.setStrokeWidth(Math.max(1, s));
            marker.setColor(Color.argb(170, 245, 247, 250));
            marker.setPathEffect(new DashPathEffect(new float[]{2.5f * s, 3 * s}, 0));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override protected void onDraw(Canvas canvas) {
            float s = PodUi.scale(getContext());
            float left = 34 * s, right = getWidth() - 8 * s, top = 22 * s, bottom = getHeight() - 38 * s;
            float span = right - left;
            for (int percent = 0; percent <= 60; percent += 20) {
                float y = y(percent, top, bottom);
                canvas.drawLine(left, y, right, y, grid);
                label.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(percent + "%", left - 6 * s, y + 4 * s, label);
            }
            label.setTextAlign(Paint.Align.CENTER);
            int step = maxC - minC > 85 ? 20 : 10;
            for (int c = minC; c <= maxC - 5; c += step) {
                float x = x(c, left, span);
                canvas.drawText(fahrenheit ? Math.round(c * 9 / 5f + 32) + "°" : c + "°", x, bottom + 15 * s, label);
            }
            drawSteps(canvas, slows, dashed, falling, left, span, top, bottom);
            drawSteps(canvas, up, line, rising, left, span, top, bottom);
            if (previewRow >= 0) {
                float x = x(tenths / 10f, left, span);
                canvas.drawLine(x, top - 2 * s, x, bottom, marker);
                canvas.drawCircle(x, y(speeds[previewRow], top, bottom), 5 * s, dot);
            }
            label.setColor(PodUi.TEXT);
            canvas.drawText(previewLabel, getWidth() / 2f, 12 * s, label);
            label.setColor(Color.rgb(137, 148, 161));
            // The key.
            float ky = getHeight() - 8 * s;
            canvas.drawLine(left, ky - 4 * s, left + 20 * s, ky - 4 * s, line);
            label.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("Speeds up", left + 26 * s, ky, label);
            float second = left + 26 * s + label.measureText("Speeds up") + 22 * s;
            canvas.drawLine(second, ky - 4 * s, second + 20 * s, ky - 4 * s, dashed);
            canvas.drawText(coolingKey, second + 26 * s, ky, label);
        }

        private void drawSteps(Canvas canvas, Path path, Paint paint, int[] points, float left,
                               float span, float top, float bottom) {
            path.reset();
            path.moveTo(left, y(speeds[0], top, bottom));
            for (int i = 0; i < points.length; i++) {
                float x = x(points[i], left, span);
                path.lineTo(x, y(speeds[i], top, bottom));
                path.lineTo(x, y(speeds[i + 1], top, bottom));
            }
            path.lineTo(left + span, y(speeds[3], top, bottom));
            canvas.drawPath(path, paint);
        }

        private float x(float celsius, float left, float span) {
            return left + (celsius - minC) / (maxC - minC) * span;
        }

        private float y(int percent, float top, float bottom) {
            return bottom - percent / (float) GRAPH_TOP_PERCENT * (bottom - top);
        }
    }
}
