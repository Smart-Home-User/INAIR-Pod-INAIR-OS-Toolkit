package app.inairos.toolkit;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Presentation only; never reads or writes the real drawing/preferences/backend. */
final class SketchpadSettingsView extends LinearLayout {
    interface Actions {
        void brushSize(int value);
        void eraserSize(int value);
        void brushColor(int color);
        void backgroundColor(int color);
        void shake(boolean enabled);
        void apply();
        void reset();
        void guide();
        default void practiceToggle() {}
        /** 0 Brush, 1 Eraser, 2-11 a shape (SketchShape kind + 2), 12 Select, 13 Highlighter, 14 Fill. */
        default void practiceTool(int tool) {}
        default void practiceUndo() {}
        default void practiceRedo() {}
        default void practiceClear() {}
        /** The selected shape with a new border or fill. */
        default void shapeStyle(SketchShape next) {}
        /** A PodWidgetDeckWindowView.PRACTICE_* action on the selected shape. */
        default void shapeAction(int action) {}
        default void saveImage(boolean transparent) {}
    }

    private static final int TOOL_BRUSH = 0, TOOL_ERASER = 1, TOOL_FIRST_SHAPE = 2;
    static final int TOOL_SELECT = TOOL_FIRST_SHAPE + SketchShape.KINDS, TOOL_HIGHLIGHTER = TOOL_SELECT + 1,
            TOOL_FILL = TOOL_SELECT + 2, LAST_TOOL = TOOL_FILL;
    /** The shapes in the Pod's Shapes ring order. */
    private static final int[] SHAPE_ORDER = {SketchShape.LINE, SketchShape.ARROW, SketchShape.RECTANGLE,
            SketchShape.ROUNDED, SketchShape.ELLIPSE, SketchShape.TRIANGLE, SketchShape.STAR, SketchShape.HEART,
            SketchShape.BUBBLE, SketchShape.HEXAGON};

    static String shapeName(int kind) {
        String label = SketchShape.label(kind).toLowerCase(Locale.ROOT);
        return Character.toUpperCase(label.charAt(0)) + label.substring(1);
    }

    private static String toolName(int tool) {
        return tool == TOOL_SELECT ? "Select" : shapeName(tool - TOOL_FIRST_SHAPE);
    }

    private static final String[] WIDTH_NAMES = {"None", "Thin", "Medium", "Thick"};
    static final String STRAIGHTEN_HINT = "Hold still while drawing to turn the stroke into a straight line.";
    static final String HIGHLIGHTER_HINT = "Wide and see-through, in the brush color. Hold still for a straight line.";
    static final String FILL_HINT = "Tap an area on the Pod to fill it with the brush color.";
    private static final String FINISH_TEXT = "Tap with two fingers to finish";
    /** History/finish row, Start/Stop, status line and gaps, plus the minimum tool area in Portrait. */
    private static final int BELOW_CANVAS_DP = 158, TOOLS_MIN_DP = 128;

    private static final int OPAQUE = 0xFF000000;
    private static final int BRUSH_MIN = 1, BRUSH_MAX = 40, ERASER_MIN = 4, ERASER_MAX = 64;
    private static final int[] PALETTE = {
            0xFF000000, 0xFFFFFFFF, 0xFFFF3B30, 0xFFFF9500, 0xFFFFD60A,
            0xFF34C759, 0xFF00BCD4, 0xFF2F7DF4, 0xFFAF52DE};
    private static final String[] NAMES = {
            "Black", "White", "Red", "Orange", "Yellow", "Green", "Cyan", "Blue", "Purple", "Custom"};

    private final Actions actions;
    private final ToolkitScrollView scroll;
    private final Switch shake;
    private final SeekBar brushSize, eraserSize;
    private final TextView brushValue, eraserValue;
    private final ColorField brushField, backgroundField;
    private final SampleView sample;
    private final Button reset, apply;
    private final Button practiceStart, undo, redo, clear, brushTool, eraserTool, shapesTool, highlighterTool, fillTool;
    private final Button[] shapeButtons = new Button[SHAPE_ORDER.length + 1];
    private final int[] shapeButtonTools = new int[SHAPE_ORDER.length + 1];
    private final TextView practiceStatus, practiceFinish;
    private final LinearLayout shapesGrid, brushPanel, eraserPanel, pane, card, historyRow;
    // The selected shape's options (after Select, or a shape just drawn).
    private final LinearLayout shapePanel;
    private final TextView shapeTitle, fillLabel;
    private final Button[] widthButtons = new Button[4];
    private final Button[] styleButtons = new Button[SketchShape.STYLE_NAMES.length];
    private final Button[] cornerButtons = new Button[SketchShape.CORNER_RADII.length];
    private final LinearLayout cornerSection;
    private final SeekBar cornerSlider;
    private final TextView cornerValue;
    private boolean draggingCorner;
    private final TextView inkHint;
    private View brushSizeHeader;
    private final LinearLayout recentSection, recentRow;
    private int[] recentColors = new int[0];
    private final ShapeColorField borderColor, fillColor;
    private final Button frontButton, backButton, copyButton, deleteButton, doneButton;
    private final Button saveWithBackground, saveTransparent;
    private SketchShape selectedShape;
    private boolean canFront, canBack;
    private int selectedIndex = -1, shapeCount;
    private final View guide, toolOptionsDivider, canvasDivider;
    private TextView guideText;
    private boolean wideLayout;
    private int canvasLimit;
    private boolean practiceActive, practiceReady, practiceEdited, practiceCanUndo, practiceCanRedo;
    private String practiceMessage = "";
    private int selectedTool = TOOL_BRUSH;
    private boolean toolOptionsExpanded, browsingShapes;
    record ToolState(int selected, boolean expanded, boolean browsingShapes) {}
    private SketchpadSettingsState latest =
            new SketchpadSettingsState(6, 24, OPAQUE, 0xFFFFFFFF, false, false, false);
    private boolean binding, draggingBrush, draggingEraser;
    private int viewportHeight;

    /** The page header holds Save; the view keeps its state up to date. */
    Button saveButton() { return apply; }
    private Dialog colorDialog;

    SketchpadSettingsView(Context c, View preview, Actions actions) {
        super(c);
        this.actions = actions;
        setOrientation(VERTICAL);

        // Canvas pane stays fixed while the tool options scroll independently.
        PreviewBox box = new PreviewBox(c, preview);
        pane = new LinearLayout(c);
        pane.setOrientation(VERTICAL);
        pane.setGravity(Gravity.CENTER_HORIZONTAL);
        pane.addView(box, new LayoutParams(-1, -2));

        undo = toolButton(c, "Undo", "sketch-practice-undo", ToolIcon.UNDO, actions::practiceUndo);
        redo = toolButton(c, "Redo", "sketch-practice-redo", ToolIcon.REDO, actions::practiceRedo);
        clear = toolButton(c, "Clear", "sketch-practice-clear", ToolIcon.CLEAR, actions::practiceClear);
        historyRow = buttonRow(60, undo, redo, clear);
        historyRow.setTag("sketch-canvas-history");
        FrameLayout canvasActions = new FrameLayout(c);
        canvasActions.setMinimumHeight(dp(60));
        canvasActions.addView(historyRow, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        practiceFinish = PodUi.readingText(c, FINISH_TEXT, 18, PodUi.TEXT);
        practiceFinish.setTag("sketch-practice-finish");
        practiceFinish.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        practiceFinish.setGravity(Gravity.CENTER);
        practiceFinish.setMinHeight(dp(44));
        practiceFinish.setPadding(dp(12), dp(6), dp(12), dp(6));
        practiceFinish.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        practiceFinish.setVisibility(GONE);
        canvasActions.addView(practiceFinish, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        pane.addView(canvasActions, rowParams(8));

        practiceStart = PodUi.button(c, "Start drawing", true);
        practiceStart.setTag("sketch-practice-start");
        practiceStart.setOnClickListener(v -> actions.practiceToggle());
        LayoutParams startParams = new LayoutParams(-1, dp(48));
        startParams.topMargin = dp(8);
        pane.addView(practiceStart, startParams);

        practiceStatus = PodUi.readingText(c, "", 13, PodUi.SECONDARY);
        practiceStatus.setTag("sketch-practice-status");
        practiceStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        practiceStatus.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        LayoutParams statusParams = new LayoutParams(-1, -2);
        statusParams.topMargin = dp(8);
        pane.addView(practiceStatus, statusParams);

        // Tool column: scrolls on its own inside the card.
        LinearLayout form = new LinearLayout(c);
        form.setOrientation(VERTICAL);
        form.setPadding(dp(4), dp(4), dp(4), dp(8));

        FrameLayout toolHeading = new FrameLayout(c);
        toolHeading.addView(label(c, "Tools"), new FrameLayout.LayoutParams(-2, -2,
                Gravity.START | Gravity.CENTER_VERTICAL));
        TextView toolHint = PodUi.readingText(c, "Tap a tool for options", 12, PodUi.SECONDARY);
        toolHint.setTag("sketch-tool-options-hint");
        toolHint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hintSpace = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        // Reserve the same width on both sides so the hint is centered over the tool row.
        hintSpace.setMarginStart(dp(44));
        hintSpace.setMarginEnd(dp(44));
        toolHeading.addView(toolHint, hintSpace);
        form.addView(toolHeading, new LayoutParams(-1, -2));
        brushTool = toolButton(c, "Brush", "sketch-practice-tool-brush", ToolIcon.BRUSH,
                () -> toggleDrawingTool(TOOL_BRUSH));
        eraserTool = toolButton(c, "Eraser", "sketch-practice-tool-eraser", ToolIcon.ERASER,
                () -> toggleDrawingTool(TOOL_ERASER));
        shapesTool = toolButton(c, "Shapes", "sketch-practice-tool-shapes", ToolIcon.SHAPES,
                this::toggleShapes);
        shapesTool.setMaxLines(2);
        highlighterTool = toolButton(c, "Highlighter", "sketch-practice-tool-highlighter", ToolIcon.HIGHLIGHTER,
                () -> toggleDrawingTool(TOOL_HIGHLIGHTER));
        fillTool = toolButton(c, "Fill", "sketch-practice-tool-fill", ToolIcon.FILL,
                () -> toggleDrawingTool(TOOL_FILL));
        form.addView(buttonRow(72, brushTool, highlighterTool, fillTool), rowParams(8));
        form.addView(buttonRow(72, eraserTool, shapesTool, spacer(c)), rowParams(4));

        // Select, then the shapes in the Pod ring's order; three to a row.
        shapesGrid = new LinearLayout(c);
        shapesGrid.setOrientation(VERTICAL);
        shapesGrid.setTag("sketch-practice-shapes");
        for (int i = 0; i < shapeButtons.length; i++) {
            int id = i == 0 ? TOOL_SELECT : TOOL_FIRST_SHAPE + SHAPE_ORDER[i - 1];
            String name = toolName(id);
            Button b = toolButton(c, name,
                    "sketch-practice-shape-" + name.toLowerCase(Locale.ROOT).replace(' ', '-'),
                    i == 0 ? ToolIcon.SELECT : ToolIcon.FIRST_SHAPE + SHAPE_ORDER[i - 1], () -> selectTool(id));
            b.setMaxLines(2);
            shapeButtons[i] = b;
            shapeButtonTools[i] = id;
        }
        for (int i = 0; i < shapeButtons.length; i += 3) {
            Button[] row = new Button[3];
            for (int j = 0; j < 3; j++) row[j] = i + j < shapeButtons.length ? shapeButtons[i + j] : spacer(c);
            shapesGrid.addView(buttonRow(76, row), rowParams(i == 0 ? 0 : 4));
        }

        toolOptionsDivider = divider(form);

        shapePanel = new LinearLayout(c);
        shapePanel.setOrientation(VERTICAL);
        shapePanel.setTag("sketch-shape-panel");
        shapeTitle = label(c, "Selected shape");
        shapeTitle.setTag("sketch-shape-title");
        shapePanel.addView(shapeTitle, new LayoutParams(-1, -2));
        TextView shapeHint = PodUi.readingText(c,
                "To move, resize or turn it, choose Select, then Start drawing.", 12, PodUi.SECONDARY);
        shapePanel.addView(shapeHint, new LayoutParams(-1, -2));
        TextView borderLabel = label(c, "Border");
        LayoutParams borderLabelParams = new LayoutParams(-1, -2);
        borderLabelParams.topMargin = dp(12);
        shapePanel.addView(borderLabel, borderLabelParams);
        for (int w = 0; w < widthButtons.length; w++) {
            int width = w;
            Button b = toggleButton(c, WIDTH_NAMES[w], "sketch-shape-width-" + WIDTH_NAMES[w].toLowerCase(Locale.ROOT),
                    () -> chooseWidth(width));
            widthButtons[w] = b;
        }
        shapePanel.addView(buttonRow(44, widthButtons), rowParams(8));
        for (int s = 0; s < styleButtons.length; s++) {
            int style = s;
            String name = SketchShape.STYLE_NAMES[s];
            styleButtons[s] = toggleButton(c, name, "sketch-shape-style-" + name.toLowerCase(Locale.ROOT),
                    () -> chooseStyle(style));
        }
        shapePanel.addView(buttonRow(44, styleButtons), rowParams(8));
        borderColor = new ShapeColorField(shapePanel, "Border color", "sketch-shape-border-color", false);
        cornerSection = new LinearLayout(c);
        cornerSection.setOrientation(VERTICAL);
        cornerSection.setTag("sketch-shape-corners");
        cornerValue = valueText(c);
        LinearLayout cornerHeader = new LinearLayout(c);
        cornerHeader.setGravity(Gravity.CENTER_VERTICAL);
        cornerHeader.addView(label(c, "Corners"), new LayoutParams(0, -2, 1f));
        cornerHeader.addView(cornerValue, new LayoutParams(-2, -2));
        LayoutParams cornerHeaderParams = new LayoutParams(-1, -2);
        cornerHeaderParams.topMargin = dp(12);
        cornerSection.addView(cornerHeader, cornerHeaderParams);
        for (int k = 0; k < cornerButtons.length; k++) {
            int radius = SketchShape.CORNER_RADII[k];
            String name = SketchShape.CORNER_NAMES[k];
            cornerButtons[k] = toggleButton(c, name, "sketch-shape-corner-" + name.toLowerCase(Locale.ROOT).replace(' ', '-'),
                    () -> chooseCorner(radius));
        }
        cornerSection.addView(buttonRow(44, cornerButtons), rowParams(8));
        cornerSlider = new SeekBar(c);
        cornerSlider.setTag("sketch-shape-corner-radius");
        cornerSlider.setMax(SketchShape.MAX_CORNER);
        cornerSlider.setKeyProgressIncrement(1);
        cornerSlider.setSplitTrack(false);
        cornerSlider.setPadding(dp(12), 0, dp(12), 0);
        cornerSlider.setBackground(feedback());
        cornerSlider.setDefaultFocusHighlightEnabled(false);
        cornerSlider.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        cornerSlider.setProgressBackgroundTintList(ColorStateList.valueOf(PodUi.BORDER));
        cornerSlider.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{Color.rgb(120, 170, 255), Color.rgb(120, 170, 255), PodUi.TEXT}));
        cornerSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int progress, boolean fromUser) {
                if (!fromUser || binding) return;
                int kind = selectedShape == null ? -1 : selectedShape.kind;
                setTextIfChanged(cornerValue, SketchShape.cornerLabel(kind, progress));
                describe(b, kind == SketchShape.ROUNDED && progress == 0 ? "Corner radius, default"
                        : "Corner radius, " + progress + " pixels");
            }
            @Override public void onStartTrackingTouch(SeekBar b) { draggingCorner = true; }
            @Override public void onStopTrackingTouch(SeekBar b) {
                draggingCorner = false;
                chooseCorner(b.getProgress()); // one undo step when the slider is let go
            }
        });
        cornerSection.addView(cornerSlider, rowParams(4, dp(48)));
        shapePanel.addView(cornerSection, new LayoutParams(-1, -2));
        fillLabel = label(c, "Fill");
        LayoutParams fillLabelParams = new LayoutParams(-1, -2);
        fillLabelParams.topMargin = dp(12);
        shapePanel.addView(fillLabel, fillLabelParams);
        fillColor = new ShapeColorField(shapePanel, "Fill", "sketch-shape-fill", true);
        frontButton = actionButton(c, "Bring to front", "sketch-shape-front", PodWidgetDeckWindowView.PRACTICE_FRONT);
        backButton = actionButton(c, "Send to back", "sketch-shape-back", PodWidgetDeckWindowView.PRACTICE_BACK);
        copyButton = actionButton(c, "Duplicate", "sketch-shape-copy", PodWidgetDeckWindowView.PRACTICE_COPY);
        deleteButton = actionButton(c, "Delete", "sketch-shape-delete", PodWidgetDeckWindowView.PRACTICE_DELETE);
        deleteButton.setTextColor(PodUi.ERROR);
        shapePanel.addView(buttonRow(48, frontButton, backButton), rowParams(16));
        shapePanel.addView(buttonRow(48, copyButton, deleteButton), rowParams(8));
        doneButton = PodUi.button(c, "Done", true);
        doneButton.setTag("sketch-shape-done");
        doneButton.setOnClickListener(v -> {
            if (!practiceActive && selectedShape != null) actions.shapeAction(PodWidgetDeckWindowView.PRACTICE_DONE);
        });
        shapePanel.addView(doneButton, rowParams(8, dp(48)));
        form.addView(shapePanel, new LayoutParams(-1, -2));

        // Contextual controls: brush size/color, eraser size, or the six shapes.
        sample = new SampleView(c);
        sample.setTag("sketch-setup-sample");
        form.addView(sample, new LayoutParams(-1, dp(56)));

        brushPanel = new LinearLayout(c);
        brushPanel.setOrientation(VERTICAL);
        inkHint = PodUi.readingText(c, STRAIGHTEN_HINT, 12, PodUi.SECONDARY);
        inkHint.setTag("sketch-ink-hint");
        inkHint.setPadding(0, dp(8), 0, dp(8));
        brushPanel.addView(inkHint, new LayoutParams(-1, -2));
        brushValue = valueText(c);
        brushSize = slider(brushPanel, "Brush size", "sketch-setup-brush-size", brushValue,
                BRUSH_MAX - BRUSH_MIN, true);
        brushSizeHeader = brushPanel.getChildAt(1);
        centerDivider(divider(brushPanel), 16, 3);
        brushField = new ColorField(brushPanel, "Brush color", "sketch-setup-brush-color", true);
        recentSection = new LinearLayout(c);
        recentSection.setOrientation(VERTICAL);
        recentSection.setTag("sketch-recent-colors");
        TextView recentLabel = PodUi.readingText(c, "Recent colors", 12, PodUi.SECONDARY);
        recentSection.addView(recentLabel, new LayoutParams(-1, -2));
        recentRow = new LinearLayout(c);
        recentRow.setGravity(Gravity.CENTER_VERTICAL);
        recentSection.addView(recentRow, rowParams(4));
        LayoutParams recentParams = new LayoutParams(-1, -2);
        recentParams.topMargin = dp(10);
        brushPanel.addView(recentSection, recentParams);
        recentSection.setVisibility(GONE);
        form.addView(brushPanel, new LayoutParams(-1, -2));

        eraserPanel = new LinearLayout(c);
        eraserPanel.setOrientation(VERTICAL);
        eraserValue = valueText(c);
        eraserSize = slider(eraserPanel, "Eraser size", "sketch-setup-eraser-size", eraserValue,
                ERASER_MAX - ERASER_MIN, false);
        form.addView(eraserPanel, new LayoutParams(-1, -2));

        form.addView(shapesGrid, new LayoutParams(-1, -2));

        // Common controls stay available whichever tool is selected.
        canvasDivider = divider(form);
        backgroundField = new ColorField(form, "Canvas background", "sketch-setup-background", false);

        // Save as image, like the Pod's Save as image panel: the canvas circle as a PNG in Pictures.
        centerDivider(divider(form), 0, 0);
        form.addView(label(c, "Save as image"), new LayoutParams(-1, -2));
        saveWithBackground = PodUi.button(c, "With background", false);
        saveWithBackground.setTag("sketch-save-image-background");
        saveWithBackground.setOnClickListener(v -> {
            if (!practiceActive && practiceEdited) actions.saveImage(false);
        });
        saveTransparent = PodUi.button(c, "Transparent", false);
        saveTransparent.setTag("sketch-save-image-transparent");
        saveTransparent.setOnClickListener(v -> {
            if (!practiceActive && practiceEdited) actions.saveImage(true);
        });
        form.addView(buttonRow(48, saveWithBackground, saveTransparent), rowParams(8));
        TextView saveHint = PodUi.readingText(c, "Saves the drawing to Pictures › INAIR Toolkit.", 12, PodUi.SECONDARY);
        saveHint.setPadding(dp(8), dp(4), dp(8), 0);
        form.addView(saveHint, new LayoutParams(-1, -2));

        centerDivider(divider(form), 0, 14);
        shake = new Switch(c);
        shake.setTag("sketch-setup-shake");
        shake.setText("Shake to clear sketch");
        PodUi.styleSwitch(shake);
        shake.setMinHeight(dp(48));
        shake.setPadding(dp(8), 0, dp(8), 0);
        shake.setBackground(feedback());
        shake.setDefaultFocusHighlightEnabled(false);
        form.addView(shake, new LayoutParams(-1, -2));
        TextView hint = PodUi.readingText(c, "During a drawing session, shake between strokes to show Clear / Cancel.", 12, PodUi.SECONDARY);
        hint.setPadding(dp(8), 0, dp(8), 0);
        form.addView(hint, new LayoutParams(-1, -2));
        shake.setOnCheckedChangeListener((button, checked) -> {
            if (!binding && !latest.saving()) actions.shake(checked);
        });

        // Save lives in the page header (see saveButton()); Reset stays at the end of the form.
        reset = PodUi.pageButton(c, "Reset settings", false);
        reset.setTag("sketch-setup-reset");
        reset.setMinimumWidth(dp(120));
        reset.setOnClickListener(v -> actions.reset());
        LayoutParams resetParams = new LayoutParams(-2, dp(48));
        resetParams.topMargin = dp(16);
        resetParams.gravity = Gravity.START;
        form.addView(reset, resetParams);
        apply = PodUi.headerSaveButton(c, "Save Sketchpad settings");
        apply.setTag("sketch-setup-apply");
        apply.setOnClickListener(v -> actions.apply());

        guide = guideLink(c);

        scroll = new ToolkitScrollView(c);
        scroll.setTag("sketch-setup-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.addView(form, new FrameLayout.LayoutParams(-1, -2));

        // One rounded glass card. Portrait: canvas pane on top, tool scroll below.
        // Wide (see onMeasure/applyLayout): canvas pane left, tool scroll right.
        card = new LinearLayout(c);
        card.setOrientation(VERTICAL);
        card.setBackground(PodUi.pageCard(16, c));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(pane, new LayoutParams(-1, -2));
        LayoutParams scrollParams = new LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = dp(8);
        card.addView(scroll, scrollParams);
        LayoutParams cardParams = new LayoutParams(-1, 0, 1f);
        cardParams.setMargins(dp(16), dp(12), dp(16), dp(16));
        addView(card, cardParams);

        refresh();
        refreshPractice();
    }

    void setPracticeState(boolean active, boolean ready, boolean edited, boolean canUndo,
            boolean canRedo, String status) {
        boolean changedCapture = practiceActive != active;
        practiceActive = active;
        practiceReady = ready && active;
        practiceEdited = edited;
        practiceCanUndo = canUndo;
        practiceCanRedo = canRedo;
        practiceMessage = status == null ? "" : status.trim();
        if (changedCapture) {
            if (active) browsingShapes = false;
            practiceStart.setBackground(PodUi.interactiveRect(
                    active ? PodUi.CONTROL_FILL : PodUi.PRIMARY_FILL,
                    active ? PodUi.CONTROL_BORDER : PodUi.BLUE, 18, getContext()));
            refresh();
        }
        refreshPractice();
    }

    ToolState toolState() { return new ToolState(selectedTool, toolOptionsExpanded, browsingShapes); }

    void restoreToolState(ToolState state) {
        selectedTool = state.selected();
        toolOptionsExpanded = state.expanded();
        browsingShapes = state.browsingShapes();
        refreshPractice();
    }

    private void toggleDrawingTool(int tool) {
        if (practiceActive) return;
        if (tool != selectedTool) {
            selectTool(tool);
            return;
        }
        toolOptionsExpanded = browsingShapes || !toolOptionsExpanded;
        browsingShapes = false;
        refreshPractice();
    }

    private void toggleShapes() {
        if (practiceActive) return;
        if (selectedTool >= TOOL_FIRST_SHAPE && selectedTool <= TOOL_SELECT && !shapePanelShown())
            toolOptionsExpanded = !toolOptionsExpanded;
        else browsingShapes = !browsingShapes;
        refreshPractice();
    }

    private boolean shapePanelShown() { return selectedShape != null && !practiceActive; }

    /** The selected shape and its place in the stack, from the preview; null when none is selected. */
    void setSelectedShape(SketchShape shape, int index, int count) {
        // Front and back also cross the brush ink: the top shape can still go in front of the drawing.
        setSelectedShape(shape, index, count, shape != null && !(shape.aboveInk && index == count - 1),
                shape != null && !(!shape.aboveInk && index == 0));
    }

    void setSelectedShape(SketchShape shape, int index, int count, boolean canFront, boolean canBack) {
        boolean changed = (shape == null) != (selectedShape == null);
        selectedShape = shape;
        selectedIndex = index;
        shapeCount = count;
        this.canFront = canFront;
        this.canBack = canBack;
        if (changed) browsingShapes = false;
        bindShape();
        refreshPractice();
    }

    private void bindShape() {
        SketchShape shape = selectedShape;
        if (shape == null) return;
        boolean was = binding;
        binding = true;
        try {
            boolean line = shape.line();
            setTextIfChanged(shapeTitle, "Selected shape · " + shapeName(shape.kind));
            for (int w = 0; w < widthButtons.length; w++) {
                Button b = widthButtons[w];
                setVisible(b, w > 0 || !line);
                markTool(b, shape.width == w);
                // A shape keeps a border or a fill: None needs a fill.
                setEnabledAlpha(b, !practiceActive && (w > 0 || shape.fill != 0));
            }
            for (int s = 0; s < styleButtons.length; s++) {
                markTool(styleButtons[s], shape.style == s);
                setEnabledAlpha(styleButtons[s], !practiceActive && shape.width > 0);
            }
            boolean corners = shape.corners();
            setVisible(cornerSection, corners);
            if (corners) {
                for (int k = 0; k < cornerButtons.length; k++) {
                    // A rounded box's first preset is Default (its own rounding) rather than Sharp.
                    setTextIfChanged(cornerButtons[k], SketchShape.cornerName(shape.kind, k));
                    markTool(cornerButtons[k], shape.corner == SketchShape.CORNER_RADII[k]);
                    setEnabledAlpha(cornerButtons[k], !practiceActive);
                }
                if (!draggingCorner) {
                    if (cornerSlider.getProgress() != shape.corner) cornerSlider.setProgress(shape.corner);
                    setTextIfChanged(cornerValue, SketchShape.cornerLabel(shape.kind, shape.corner));
                    describe(cornerSlider, shape.kind == SketchShape.ROUNDED && shape.corner == 0
                            ? "Corner radius, default" : "Corner radius, " + shape.corner + " pixels");
                }
                cornerSlider.setEnabled(!practiceActive);
            }
            borderColor.bind(shape);
            setVisible(fillLabel, !line);
            fillColor.setShown(!line);
            fillColor.bind(shape);
            setEnabledAlpha(frontButton, !practiceActive && canFront);
            setEnabledAlpha(backButton, !practiceActive && canBack);
            setEnabledAlpha(copyButton, !practiceActive && shapeCount < SketchShape.MAX_SHAPES);
            setEnabledAlpha(deleteButton, !practiceActive);
            setEnabledAlpha(doneButton, !practiceActive);
        } finally {
            binding = was;
        }
    }

    private void chooseWidth(int width) {
        SketchShape shape = selectedShape;
        if (binding || practiceActive || shape == null || shape.width == width) return;
        if (width == 0 && shape.fill == 0) return;
        actions.shapeStyle(shape.withStroke(shape.stroke, width));
    }

    private void chooseStyle(int style) {
        SketchShape shape = selectedShape;
        if (binding || practiceActive || shape == null || shape.style == style || shape.width == 0) return;
        actions.shapeStyle(shape.withStyle(style));
    }

    private void chooseCorner(int radius) {
        SketchShape shape = selectedShape;
        if (binding || practiceActive || shape == null || !shape.corners() || shape.corner == radius) return;
        actions.shapeStyle(shape.withCorner(radius));
    }

    /** Recent brush colours, newest first (shared with the Pod's Colors ring through the drawing). */
    void setRecentColors(int[] colors) {
        int[] next = colors == null ? new int[0] : colors.clone();
        if (java.util.Arrays.equals(next, recentColors)) return;
        recentColors = next;
        recentRow.removeAllViews();
        Context c = getContext();
        for (int i = 0; i < next.length; i++) {
            int color = next[i] | OPAQUE;
            SwatchView chip = new SwatchView(c);
            chip.setColor(color);
            chip.setTag("sketch-recent-color-" + i);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setBackground(feedback());
            chip.setPadding(dp(6), dp(6), dp(6), dp(6));
            chip.setContentDescription("Use recent color " + hex(color));
            chip.setOnClickListener(v -> {
                if (!binding && !latest.saving() && !practiceActive) actions.brushColor(color);
            });
            LayoutParams params = new LayoutParams(dp(48), dp(48));
            if (i > 0) params.setMarginStart(dp(8));
            recentRow.addView(chip, params);
        }
        setVisible(recentSection, next.length > 0);
    }

    private Button actionButton(Context c, String text, String tag, int action) {
        Button b = PodUi.button(c, text, false);
        b.setTag(tag);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setOnClickListener(v -> {
            if (!practiceActive && selectedShape != null) actions.shapeAction(action);
        });
        return b;
    }

    /** An empty place in the last row of the shapes grid. */
    private static Button spacer(Context c) {
        Button b = new Button(c);
        b.setVisibility(INVISIBLE);
        b.setEnabled(false);
        b.setFocusable(false);
        b.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return b;
    }

    private void selectTool(int tool) {
        if (practiceActive) return;
        boolean changed = tool != selectedTool;
        browsingShapes = false;
        toolOptionsExpanded = true;
        selectedTool = tool;
        refreshPractice();
        if (changed) actions.practiceTool(tool);
    }

    private void refreshPractice() {
        setTextIfChanged(practiceStart, practiceActive ? "Stop drawing" : "Start drawing");
        describe(practiceStart, practiceActive ? "Stop drawing" : "Start drawing");
        setEnabledAlpha(practiceStart, practiceActive || !latest.saving());
        // The finish strip carries the capture instruction; the status line only adds messages.
        String text = !practiceMessage.isEmpty() ? practiceMessage
                : !practiceActive ? "Choose a tool, select Start drawing, then draw on the Pod."
                : !practiceReady ? "Connecting to the Pod…"
                : "";
        if (!text.isEmpty()) setTextIfChanged(practiceStatus, text);
        setVisible(practiceStatus, !text.isEmpty());
        setVisible(practiceFinish, practiceReady);
        setVisible(historyRow, !practiceActive);

        boolean tools = !practiceActive;
        boolean shapeSelected = selectedTool >= TOOL_FIRST_SHAPE && selectedTool <= TOOL_SELECT;
        boolean panel = shapePanelShown();
        boolean showDrawingOptions = toolOptionsExpanded && !browsingShapes && !shapeSelected && !panel;
        markTool(brushTool, selectedTool == TOOL_BRUSH);
        markTool(highlighterTool, selectedTool == TOOL_HIGHLIGHTER);
        markTool(fillTool, selectedTool == TOOL_FILL);
        markTool(eraserTool, selectedTool == TOOL_ERASER);
        markTool(shapesTool, shapeSelected);
        String shapeLabel = shapeSelected ? "Shapes · " + toolName(selectedTool) : "Shapes";
        setTextIfChanged(shapesTool, shapeLabel);
        for (int i = 0; i < shapeButtons.length; i++) {
            markTool(shapeButtons[i], selectedTool == shapeButtonTools[i]);
            setEnabledAlpha(shapeButtons[i], tools);
        }
        // While a shape is selected its options come first; Shapes still opens the list.
        boolean showShapes = browsingShapes || shapeSelected && toolOptionsExpanded && !panel;
        setVisible(shapePanel, panel);
        if (panel) bindShape();
        setEnabledAlpha(saveWithBackground, tools && practiceEdited);
        setEnabledAlpha(saveTransparent, tools && practiceEdited);
        describe(brushTool, showDrawingOptions && selectedTool == TOOL_BRUSH ? "Brush, hide options" : "Brush, show options");
        describe(eraserTool, showDrawingOptions && selectedTool == TOOL_ERASER ? "Eraser, hide options" : "Eraser, show options");
        describe(highlighterTool, showDrawingOptions && selectedTool == TOOL_HIGHLIGHTER
                ? "Highlighter, hide options" : "Highlighter, show options");
        describe(fillTool, showDrawingOptions && selectedTool == TOOL_FILL ? "Fill, hide options" : "Fill, show options");
        describe(shapesTool, shapeLabel + (showShapes ? ", hide options" : ", show options"));
        setVisible(shapesGrid, showShapes);
        setVisible(toolOptionsDivider, showDrawingOptions || showShapes || panel);
        // Center in the visible gap. The tool rows and sliders need extra transparent area for touch.
        centerDivider(toolOptionsDivider, 18, showShapes ? 10 : 0);
        int aboveCanvas = 18;
        if (showShapes) aboveCanvas = 13;
        else if (showDrawingOptions) aboveCanvas = selectedTool == TOOL_ERASER ? 16 : 0;
        centerDivider(canvasDivider, aboveCanvas, 3);
        boolean ink = selectedTool == TOOL_BRUSH || selectedTool == TOOL_HIGHLIGHTER || selectedTool == TOOL_FILL;
        setVisible(brushPanel, showDrawingOptions && ink);
        setTextIfChanged(inkHint, selectedTool == TOOL_HIGHLIGHTER ? HIGHLIGHTER_HINT
                : selectedTool == TOOL_FILL ? FILL_HINT : STRAIGHTEN_HINT);
        // Fill has no size: only its colour.
        setVisible(brushSize, selectedTool != TOOL_FILL);
        if (brushSizeHeader != null) setVisible(brushSizeHeader, selectedTool != TOOL_FILL);
        setVisible(eraserPanel, showDrawingOptions && selectedTool == TOOL_ERASER);
        // Fill has nothing to sample; the highlighter's sample is wide and see-through.
        setVisible(sample, showDrawingOptions && selectedTool != TOOL_FILL);
        sample.setHighlighter(selectedTool == TOOL_HIGHLIGHTER);
        setEnabledAlpha(brushTool, tools);
        setEnabledAlpha(highlighterTool, tools);
        setEnabledAlpha(fillTool, tools);
        setEnabledAlpha(eraserTool, tools);
        setEnabledAlpha(shapesTool, tools);
        setEnabledAlpha(undo, tools && practiceCanUndo);
        setEnabledAlpha(redo, tools && practiceCanRedo);
        setEnabledAlpha(clear, tools && practiceEdited);
    }

    private static void setEnabledAlpha(Button b, boolean enabled) {
        if (b.isEnabled() != enabled) b.setEnabled(enabled);
        b.setAlpha(enabled ? 1f : 0.65f);
    }

    private static void markTool(Button tool, boolean selected) {
        if (tool.isSelected() == selected) return;
        tool.setSelected(selected);
        int flags = tool.getPaintFlags();
        tool.setPaintFlags(selected ? flags | Paint.UNDERLINE_TEXT_FLAG
                : flags & ~Paint.UNDERLINE_TEXT_FLAG);
    }

    private static void setVisible(View v, boolean visible) {
        int visibility = visible ? VISIBLE : GONE;
        if (v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    private LayoutParams rowParams(int topDp) {
        return rowParams(topDp, -2);
    }

    private LayoutParams rowParams(int topDp, int heightPx) {
        LayoutParams p = new LayoutParams(-1, heightPx);
        p.topMargin = dp(topDp);
        return p;
    }

    private LinearLayout buttonRow(int heightDp, Button... buttons) {
        LinearLayout row = new LinearLayout(getContext());
        for (int i = 0; i < buttons.length; i++) {
            LayoutParams p = new LayoutParams(0, dp(heightDp), 1f);
            if (i > 0) p.setMarginStart(dp(8));
            row.addView(buttons[i], p);
        }
        return row;
    }

    /** Colored icon and caption, with a full focusable target and no resting tile. */
    private Button toolButton(Context c, String text, String tag, int icon, Runnable onClick) {
        Button b;
        if (icon <= ToolIcon.SHAPES || icon >= ToolIcon.FIRST_SHAPE) b = toggleButton(c, text, tag, onClick);
        else {
            b = PodUi.button(c, text, false);
            b.setTag(tag);
            b.setOnClickListener(v -> onClick.run());
        }
        b.setDefaultFocusHighlightEnabled(false);
        StateListDrawable feedback = new StateListDrawable();
        feedback.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(Color.TRANSPARENT, PodUi.BLUE, 10, c));
        feedback.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(Color.TRANSPARENT, PodUi.CYAN, 10, c, 2));
        // The shared hover tint and edge.
        feedback.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(PodUi.HOVER_FILL, PodUi.HOVER_EDGE, 10, c));
        feedback.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        b.setBackground(feedback);
        ToolIcon drawable = new ToolIcon(icon, dp(24));
        b.setCompoundDrawables(null, drawable, null, null);
        b.setCompoundDrawablePadding(dp(2));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(4), dp(6), dp(4), dp(6));
        return b;
    }

    /** Button with distinct selected and focused looks; selection is announced as checked. */
    private Button toggleButton(Context c, String text, String tag, Runnable onClick) {
        Button b = PodUi.button(c, text, false);
        b.setTag(tag);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setDefaultFocusHighlightEnabled(false);
        b.setBackground(PodUi.segmentBackground(c, 12));
        b.setTextColor(PodUi.segmentText());
        b.setOnClickListener(v -> onClick.run());
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setCheckable(true);
                info.setChecked(host.isSelected());
            }
        });
        return b;
    }

    void setState(SketchpadSettingsState state) {
        if (state == null) return;
        boolean savingChanged = latest.saving() != state.saving();
        latest = state;
        refresh();
        if (savingChanged) refreshPractice();
    }

    /** Closes an open selector or color dialog; true if something was closed. */
    boolean closeMenus() {
        boolean closed = false;
        if (colorDialog != null && colorDialog.isShowing()) {
            dismissColorDialog();
            closed = true;
        }
        for (ColorField field : new ColorField[]{brushField, backgroundField}) {
            if (field != null && field.selector.isOpen()) {
                field.selector.close();
                closed = true;
            }
        }
        for (ShapeColorField field : new ShapeColorField[]{borderColor, fillColor}) {
            if (field != null && field.selector.isOpen()) {
                field.selector.close();
                closed = true;
            }
        }
        return closed;
    }

    void release() {
        closeMenus();
        dismissColorDialog();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        closeMenus();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int size = MeasureSpec.getSize(heightSpec);
        viewportHeight = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED || size <= 0
                ? getResources().getDisplayMetrics().heightPixels : size;
        int width = MeasureSpec.getSize(widthSpec);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED || width <= 0)
            width = getResources().getDisplayMetrics().widthPixels;
        boolean wide = width >= dp(560) && width > viewportHeight;
        if (wide != wideLayout) applyLayout(wide);
        // Card margins/padding plus everything under the canvas (strip, Start/Stop, status).
        int room = viewportHeight - dp(60) - dp(BELOW_CANVAS_DP);
        canvasLimit = wide ? room
                : Math.min(room - dp(TOOLS_MIN_DP), Math.round(viewportHeight * 0.45f));
        super.onMeasure(widthSpec, heightSpec);
    }

    private void applyLayout(boolean wide) {
        wideLayout = wide;
        card.setOrientation(wide ? HORIZONTAL : VERTICAL);
        LayoutParams p = (LayoutParams) pane.getLayoutParams();
        LayoutParams s = (LayoutParams) scroll.getLayoutParams();
        if (wide) {
            p.width = 0;
            p.height = -1;
            p.weight = 1f;
            p.setMarginEnd(dp(16));
            s.width = 0;
            s.height = -1;
            s.weight = 1f;
            s.topMargin = 0;
            pane.setGravity(Gravity.CENTER);
        } else {
            p.width = -1;
            p.height = -2;
            p.weight = 0f;
            p.setMarginEnd(0);
            s.width = -1;
            s.height = 0;
            s.weight = 1f;
            s.topMargin = dp(8);
            pane.setGravity(Gravity.CENTER_HORIZONTAL);
        }
        pane.setLayoutParams(p);
        scroll.setLayoutParams(s);
    }

    /** Guide link for the page header, placed left of Save by the activity. */
    View guideButton() { return guide; }

    /** Icon-only Guide for tight headers; the accessible name is unchanged. */
    void setGuideCompact(boolean compact) {
        if (guideText != null) guideText.setVisibility(compact ? GONE : VISIBLE);
    }

    // ---- State -> controls (idempotent; never calls Actions) ----

    private void refresh() {
        SketchpadSettingsState s = latest;
        boolean was = binding;
        binding = true;
        try {
            if (shake.isChecked() != s.shakeToClear()) shake.setChecked(s.shakeToClear());
            bindSlider(brushSize, brushValue, "Brush size", BRUSH_MIN, BRUSH_MAX, s.brushSize(),
                    draggingBrush);
            bindSlider(eraserSize, eraserValue, "Eraser size", ERASER_MIN, ERASER_MAX, s.eraserSize(),
                    draggingEraser);
            boolean canEdit = !s.saving() && !practiceActive;
            shake.setEnabled(canEdit);
            brushSize.setEnabled(canEdit);
            eraserSize.setEnabled(canEdit);
            brushField.selector.setEnabled(canEdit);
            backgroundField.selector.setEnabled(canEdit);
            brushField.bind(s.brushColor());
            backgroundField.bind(s.backgroundColor());
            sample.set(clamp(s.brushSize(), BRUSH_MIN, BRUSH_MAX),
                    clamp(s.eraserSize(), ERASER_MIN, ERASER_MAX),
                    s.brushColor() | OPAQUE, s.backgroundColor() | OPAQUE);
            boolean canReset = canEdit && !s.atDefaults();
            if (reset.isEnabled() != canReset) reset.setEnabled(canReset);
            boolean canApply = canEdit && s.dirty();
            if (apply.isEnabled() != canApply) apply.setEnabled(canApply);
            setTextIfChanged(apply, s.saving() ? "Saving…" : "Save");
        } finally {
            binding = was;
        }
    }

    private void bindSlider(SeekBar bar, TextView value, String label, int min, int max,
            int raw, boolean dragging) {
        if (dragging) return;
        int v = clamp(raw, min, max);
        if (bar.getProgress() != v - min) bar.setProgress(v - min);
        setTextIfChanged(value, v + " px");
        describe(bar, label + ", " + v + " pixels");
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void setTextIfChanged(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    private static void describe(View view, String text) {
        if (!text.contentEquals(String.valueOf(view.getContentDescription())))
            view.setContentDescription(text);
    }

    // ---- Construction helpers ----

    private int dp(float v) {
        return PodUi.dp(getContext(), v);
    }

    private View divider(LinearLayout parent) {
        View line = new View(getContext());
        line.setTag("sketch-settings-divider");
        line.setBackgroundColor(PodUi.BORDER);
        line.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams params = new LayoutParams(-1, Math.max(1, dp(1)));
        params.topMargin = dp(8);
        params.bottomMargin = params.topMargin;
        parent.addView(line, params);
        return line;
    }

    private void centerDivider(View divider, int trailingInset, int leadingInset) {
        float offset = Math.max(-7, Math.min(7, (leadingInset - trailingInset) / 2f));
        divider.setTranslationY(dp(offset));
    }

    private TextView valueText(Context c) {
        TextView value = PodUi.text(c, "", 14, PodUi.SECONDARY);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        return value;
    }

    private TextView label(Context c, String text) {
        TextView label = PodUi.readingText(c, text, 14, PodUi.TEXT);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private StateListDrawable feedback() {
        Context c = getContext();
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, new ColorDrawable(Color.TRANSPARENT));
        states.addState(new int[]{android.R.attr.state_pressed},
                PodUi.roundRect(0x402F7DF4, PodUi.BLUE, 12, c, 2));
        states.addState(new int[]{android.R.attr.state_focused},
                PodUi.roundRect(0x302F7DF4, PodUi.BLUE, 12, c, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(0x182F7DF4, PodUi.SECONDARY, 12, c));
        states.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    private SeekBar slider(LinearLayout form, String title, String tag, TextView value,
            int max, boolean brush) {
        Context c = getContext();
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(c, title), new LayoutParams(0, -2, 1f));
        header.addView(value, new LayoutParams(-2, -2));
        form.addView(header, new LayoutParams(-1, -2));

        SeekBar bar = new SeekBar(c);
        bar.setTag(tag);
        bar.setMax(max);
        bar.setKeyProgressIncrement(1);
        bar.setSplitTrack(false);
        bar.setPadding(dp(12), 0, dp(12), 0);
        bar.setBackground(feedback());
        bar.setDefaultFocusHighlightEnabled(false);
        bar.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(PodUi.BORDER));
        bar.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{Color.rgb(120, 170, 255), Color.rgb(120, 170, 255), PodUi.TEXT}));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int progress, boolean fromUser) {
                if (binding || latest.saving() || !fromUser) return;
                int v = progress + (brush ? BRUSH_MIN : ERASER_MIN);
                value.setText(v + " px");
                describe(b, title + ", " + v + " pixels");
                if (brush) actions.brushSize(v);
                else actions.eraserSize(v);
            }

            @Override public void onStartTrackingTouch(SeekBar b) {
                if (brush) draggingBrush = true;
                else draggingEraser = true;
            }

            @Override public void onStopTrackingTouch(SeekBar b) {
                if (brush) draggingBrush = false;
                else draggingEraser = false;
                refresh();
            }
        });
        LayoutParams params = new LayoutParams(-1, dp(48));
        params.topMargin = dp(4);
        form.addView(bar, params);
        return bar;
    }

    private View guideLink(Context c) {
        // Cyan with a compact highlight, like the other guide links.
        ColorStateList tint = PodUi.linkText();
        LinearLayout link = new LinearLayout(c);
        link.setTag("sketch-setup-guide");
        link.setGravity(Gravity.CENTER_VERTICAL);
        link.setBackground(PodUi.compactLinkStates(c));
        link.setPadding(dp(12), 0, dp(12), 0);
        link.setMinimumWidth(dp(48));
        link.setClickable(true);
        link.setFocusable(true);
        link.setDefaultFocusHighlightEnabled(false);
        link.setContentDescription("Open Sketchpad settings guide");
        link.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        link.setOnClickListener(v -> actions.guide());
        ImageView icon = new ImageView(c);
        icon.setImageResource(R.drawable.ic_guide_book);
        icon.setImageTintList(tint);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setDuplicateParentStateEnabled(true);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        link.addView(icon, new LayoutParams(dp(20), dp(20)));
        TextView text = PodUi.readingText(c, "Guide", 14, PodUi.SECONDARY);
        guideText = text;
        text.setTextColor(tint);
        text.setDuplicateParentStateEnabled(true);
        text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams textParams = new LayoutParams(-2, -2);
        textParams.setMarginStart(dp(8));
        link.addView(text, textParams);
        return link;
    }

    // ---- Colors ----

    private static int paletteIndex(int color) {
        for (int i = 0; i < PALETTE.length; i++) if (PALETTE[i] == (color | OPAQUE)) return i;
        return PALETTE.length;
    }

    private static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF);
    }

    private static int hexDigit(char ch) {
        if (ch >= '0' && ch <= '9') return ch - '0';
        if (ch >= 'a' && ch <= 'f') return ch - 'a' + 10;
        if (ch >= 'A' && ch <= 'F') return ch - 'A' + 10;
        return -1;
    }

    /** Six hex digits with optional leading '#'; always opaque. Null when invalid. */
    private static Integer parseHex(String text) {
        String t = text.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.length() != 6) return null;
        int value = 0;
        for (int i = 0; i < 6; i++) {
            int d = hexDigit(t.charAt(i));
            if (d < 0) return null;
            value = (value << 4) | d;
        }
        return OPAQUE | value;
    }

    private void dismissColorDialog() {
        Dialog dialog = colorDialog;
        colorDialog = null;
        if (dialog == null) return;
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (IllegalArgumentException ignored) {
            // Its window is already gone.
        }
    }

    private void showColorDialog(boolean brush) {
        showColorDialog(brush ? "Brush color" : "Canvas background",
                brush ? latest.brushColor() : latest.backgroundColor(), color -> {
                    if (brush) actions.brushColor(color);
                    else actions.backgroundColor(color);
                });
    }

    private void showColorDialog(String subject, int startColor, java.util.function.IntConsumer apply) {
        dismissColorDialog();
        Context c = getContext();
        int initial = startColor | OPAQUE;

        Dialog dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle("Custom color");
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(VERTICAL);
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 18, c));
        card.setPadding(dp(20), dp(20), dp(20), dp(20));

        TextView title = PodUi.readingText(c, "Custom color", 16, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        card.addView(title, new LayoutParams(-1, -2));
        card.addView(PodUi.readingText(c, subject, 12, PodUi.SECONDARY), new LayoutParams(-1, -2));

        LinearLayout entry = new LinearLayout(c);
        entry.setGravity(Gravity.CENTER_VERTICAL);
        SwatchView swatch = new SwatchView(c);
        swatch.setColor(initial);
        swatch.setContentDescription("Entered color preview");
        entry.addView(swatch, new LayoutParams(dp(48), dp(48)));
        EditText edit = new EditText(c);
        edit.setText(hex(initial));
        edit.setSingleLine(true);
        edit.setSelectAllOnFocus(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        edit.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        edit.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        edit.setFilters(new InputFilter[]{
                (source, start, end, dest, dstart, dend) -> {
                    StringBuilder kept = new StringBuilder();
                    for (int i = start; i < end; i++) {
                        char ch = source.charAt(i);
                        if (ch == '#' || hexDigit(ch) >= 0) kept.append(ch);
                    }
                    return kept.length() == end - start ? null : kept.toString();
                },
                new InputFilter.LengthFilter(7)});
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * PodUi.scale(c));
        edit.setTextColor(PodUi.TEXT);
        edit.setHintTextColor(PodUi.SECONDARY);
        edit.setHint("#RRGGBB");
        edit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        edit.setIncludeFontPadding(false);
        edit.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        edit.setPadding(dp(14), 0, dp(14), 0);
        edit.setMinHeight(dp(48));
        edit.setDefaultFocusHighlightEnabled(false);
        edit.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, c));
        edit.setContentDescription(subject + " custom color, hex value");
        LayoutParams editParams = new LayoutParams(0, dp(48), 1f);
        editParams.setMarginStart(dp(12));
        entry.addView(edit, editParams);
        LayoutParams entryParams = new LayoutParams(-1, -2);
        entryParams.topMargin = dp(16);
        card.addView(entry, entryParams);

        TextView hint = PodUi.readingText(c, "Six hex digits, for example #2F7DF4.", 12, PodUi.SECONDARY);
        LayoutParams hintParams = new LayoutParams(-1, -2);
        hintParams.topMargin = dp(8);
        card.addView(hint, hintParams);

        Button cancel = PodUi.button(c, "Cancel", false);
        Button use = PodUi.button(c, "Use color", true);
        LinearLayout buttons = new LinearLayout(c);
        LayoutParams cancelParams = new LayoutParams(0, dp(48), 1f);
        cancelParams.setMarginEnd(dp(12));
        buttons.addView(cancel, cancelParams);
        buttons.addView(use, new LayoutParams(0, dp(48), 1f));
        LayoutParams buttonsParams = new LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(20);
        card.addView(buttons, buttonsParams);

        Runnable sync = () -> {
            Integer parsed = parseHex(edit.getText().toString());
            if (parsed != null) swatch.setColor(parsed);
            if (use.isEnabled() != (parsed != null)) use.setEnabled(parsed != null);
            hint.setTextColor(parsed != null ? PodUi.SECONDARY : PodUi.ERROR);
        };
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void afterTextChanged(Editable s) { sync.run(); }
        });
        Runnable commit = () -> {
            Integer parsed = parseHex(edit.getText().toString());
            if (parsed == null) return;
            dialog.dismiss();
            apply.accept(parsed);
        };
        edit.setOnEditorActionListener((v, id, event) -> {
            commit.run();
            return true;
        });
        use.setOnClickListener(v -> commit.run());
        cancel.setOnClickListener(v -> dialog.dismiss());
        sync.run();

        ToolkitScrollView holder = new ToolkitScrollView(c);
        holder.setAdaptiveRailGutter(true);
        holder.addView(card, new FrameLayout.LayoutParams(-1, -2));
        dialog.setContentView(holder);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.setLayout(Math.min(dp(360), c.getResources().getDisplayMetrics().widthPixels - dp(32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.setOnDismissListener(d -> {
            if (colorDialog == dialog) colorDialog = null;
        });
        colorDialog = dialog;
        try {
            dialog.show();
        } catch (RuntimeException e) {
            colorDialog = null;
            return;
        }
        edit.requestFocus();
    }

    /** Preset selector + current swatch + hex text for one color setting. */
    private final class ColorField {
        final PodUi.Selector selector;
        final SwatchView swatch;
        final TextView hexText;
        final boolean brush;
        final String subject;

        ColorField(LinearLayout form, String subject, String tag, boolean brush) {
            Context c = getContext();
            this.brush = brush;
            this.subject = subject;
            form.addView(label(c, subject), new LayoutParams(-1, -2));
            selector = new PodUi.Selector(c, subject, index -> {
                if (binding || latest.saving()) return;
                if (index >= PALETTE.length) showColorDialog(brush);
                else if (PALETTE[index] != (current() | OPAQUE)) {
                    if (brush) actions.brushColor(PALETTE[index]);
                    else actions.backgroundColor(PALETTE[index]);
                }
            });
            selector.setTag(tag);
            selector.setOptions(NAMES);
            swatch = new SwatchView(c);
            hexText = PodUi.readingText(c, "", 14, PodUi.SECONDARY);
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(selector, new LayoutParams(Math.max(dp(128), selector.preferredWidthPx()), -2));
            LayoutParams swatchParams = new LayoutParams(dp(32), dp(32));
            swatchParams.setMarginStart(dp(12));
            row.addView(swatch, swatchParams);
            LayoutParams hexParams = new LayoutParams(0, -2, 1f);
            hexParams.setMarginStart(dp(8));
            row.addView(hexText, hexParams);
            LayoutParams rowParams = new LayoutParams(-1, -2);
            rowParams.topMargin = dp(8);
            form.addView(row, rowParams);
        }

        private int current() {
            return brush ? latest.brushColor() : latest.backgroundColor();
        }

        void bind(int color) {
            color |= OPAQUE;
            int index = paletteIndex(color);
            if (selector.selectedIndex() != index) selector.setSelectedIndex(index);
            swatch.setColor(color);
            setTextIfChanged(hexText, hex(color));
            describe(swatch, subject + " swatch, " + NAMES[index] + " " + hex(color));
        }
    }

    /** The selected shape's border or fill colour: presets, Custom, and No fill for the fill. */
    private final class ShapeColorField {
        final PodUi.Selector selector;
        final SwatchView swatch;
        final TextView hexText;
        final LinearLayout row;
        final boolean fill;
        final String subject;

        ShapeColorField(LinearLayout parent, String subject, String tag, boolean fill) {
            Context c = getContext();
            this.fill = fill;
            this.subject = subject;
            selector = new PodUi.Selector(c, subject, this::choose);
            selector.setTag(tag);
            if (fill) {
                String[] options = new String[NAMES.length + 1];
                options[0] = "No fill";
                System.arraycopy(NAMES, 0, options, 1, NAMES.length);
                selector.setOptions(options);
            } else selector.setOptions(NAMES);
            swatch = new SwatchView(c);
            hexText = PodUi.readingText(c, "", 14, PodUi.SECONDARY);
            row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(selector, new LayoutParams(Math.max(dp(128), selector.preferredWidthPx()), -2));
            LayoutParams swatchParams = new LayoutParams(dp(32), dp(32));
            swatchParams.setMarginStart(dp(12));
            row.addView(swatch, swatchParams);
            LayoutParams hexParams = new LayoutParams(0, -2, 1f);
            hexParams.setMarginStart(dp(8));
            row.addView(hexText, hexParams);
            parent.addView(row, rowParams(8));
        }

        private void choose(int index) {
            SketchShape shape = selectedShape;
            if (binding || practiceActive || shape == null) return;
            int preset = fill ? index - 1 : index;
            if (fill && index == 0) {
                if (shape.fill == 0) return;
                if (shape.width == 0) {
                    // A shape keeps a border or a fill.
                    Toast.makeText(getContext(), "Give the shape a border first", Toast.LENGTH_SHORT).show();
                    bindShape();
                    return;
                }
                actions.shapeStyle(shape.withFill(0));
            } else if (preset >= PALETTE.length) {
                int start = fill ? (shape.fill != 0 ? shape.fill : shape.stroke) : shape.stroke;
                showColorDialog(subject, start, this::use);
            } else use(PALETTE[preset]);
        }

        private void use(int color) {
            SketchShape shape = selectedShape;
            if (practiceActive || shape == null) return;
            actions.shapeStyle(fill ? shape.withFill(color | OPAQUE)
                    : shape.withStroke(color | OPAQUE, shape.width == 0 ? SketchShape.MEDIUM : shape.width));
        }

        void setShown(boolean shown) { setVisible(row, shown); }

        void bind(SketchShape shape) {
            int color = fill ? shape.fill : shape.stroke;
            boolean none = fill && color == 0;
            int index = none ? 0 : paletteIndex(color) + (fill ? 1 : 0);
            if (selector.selectedIndex() != index) selector.setSelectedIndex(index);
            selector.setEnabled(!practiceActive);
            swatch.setVisibility(none ? INVISIBLE : VISIBLE);
            if (!none) swatch.setColor(color);
            String text = none ? "None" : hex(color);
            setTextIfChanged(hexText, text);
            describe(swatch, subject + " swatch, " + text);
        }
    }

    // ---- Views ----

    /** Square color chip; draws only its own color. */
    private static final class SwatchView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private int color = OPAQUE;

        SwatchView(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1, PodUi.dp(c, 1)));
            stroke.setColor(PodUi.SECONDARY);
        }

        void setColor(int next) {
            next |= OPAQUE;
            if (next == color) return;
            color = next;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float inset = stroke.getStrokeWidth() / 2f;
            bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
            float radius = PodUi.dp(getContext(), 8);
            fill.setColor(color);
            canvas.drawRoundRect(bounds, radius, radius, fill);
            canvas.drawRoundRect(bounds, radius, radius, stroke);
        }
    }

    /** Synthetic brush stroke with an eraser gap/outline; independent of the real drawing. */
    private final class SampleView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path curve = new Path();
        private final PathMeasure measure = new PathMeasure();
        private boolean positionReady;
        private final Path clip = new Path();
        private final RectF bounds = new RectF();
        private final float[] position = new float[2];
        private int brush = -1, eraser = -1, brushColor, background;
        private boolean highlighter;
        private int builtWidth = -1, builtHeight = -1;

        SampleView(Context c) {
            super(c);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setHighlighter(boolean value) {
            if (highlighter == value) return;
            highlighter = value;
            invalidate();
        }

        void set(int brushPx, int eraserPx, int brushArgb, int backgroundArgb) {
            if (brush == brushPx && eraser == eraserPx && brushColor == brushArgb
                    && background == backgroundArgb) return;
            brush = brushPx;
            eraser = eraserPx;
            brushColor = brushArgb;
            background = backgroundArgb;
            describe(this, "Sample. Brush " + brushPx + " pixels, " + hex(brushArgb)
                    + ". Eraser " + eraserPx + " pixels. Canvas " + hex(backgroundArgb) + ".");
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (brush < 0) return;
            int w = getWidth(), h = getHeight();
            if (w != builtWidth || h != builtHeight) {
                builtWidth = w;
                builtHeight = h;
                float pad = dp(24);
                positionReady = false;
                curve.reset();
                curve.moveTo(pad, h * 0.62f);
                curve.cubicTo(w * 0.30f, h * 0.05f, w * 0.50f, h * 0.95f, w - pad, h * 0.38f);
                clip.reset();
                clip.addRoundRect(0, 0, w, h, dp(12), dp(12), Path.Direction.CW);
            }
            float unit = Math.min(PodUi.scale(getContext()), h * 0.8f / ERASER_MAX);
            int save = canvas.save();
            canvas.clipPath(clip);
            canvas.drawColor(background);

            paint.setStyle(Paint.Style.STROKE);
            if (highlighter) {
                paint.setStrokeWidth(Math.max(1f, PodWidgetDeckWindowView.highlighterWidth(brush) * unit));
                paint.setColor(Color.argb(PodWidgetDeckWindowView.HIGHLIGHTER_ALPHA, Color.red(brushColor),
                        Color.green(brushColor), Color.blue(brushColor)));
                canvas.drawPath(curve, paint);
                canvas.restoreToCount(save);
                drawFrame(canvas, w, h);
                return;
            }
            paint.setStrokeWidth(Math.max(1f, brush * unit));
            paint.setColor(brushColor);
            canvas.drawPath(curve, paint);

            // The eraser follows the curve. Color and tool sizes do not change its center.
            if (!positionReady) {
                measure.setPath(curve, false);
                positionReady = measure.getPosTan(measure.getLength() * 0.62f, position, null);
            }
            float radius = eraser * unit / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(background);
            canvas.drawCircle(position[0], position[1], radius, paint);
            boolean light = (0.299f * Color.red(background) + 0.587f * Color.green(background)
                    + 0.114f * Color.blue(background)) > 128f;
            int ink = light ? Color.rgb(20, 20, 22) : Color.WHITE;
            paint.setColor(ink);
            canvas.drawCircle(position[0], position[1], Math.max(1.5f, dp(2)), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(1.5f)));
            canvas.drawCircle(position[0], position[1], radius, paint);
            canvas.restoreToCount(save);

            drawFrame(canvas, w, h);
        }

        private void drawFrame(Canvas canvas, int w, int h) {
            float inset = Math.max(1f, dp(1)) / 2f;
            bounds.set(inset, inset, w - inset, h - inset);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(PodUi.BORDER);
            paint.setStrokeWidth(inset * 2f);
            canvas.drawRoundRect(bounds, dp(12), dp(12), paint);
        }
    }

    /** Local vector icons for the tool selector; tinted by selected state. */
    private static final class ToolIcon extends android.graphics.drawable.Drawable {
        static final int BRUSH = 0, ERASER = 1, SHAPES = 2, UNDO = 3, REDO = 4,
                CLEAR = 5, FIRST_SHAPE = 6, SELECT = FIRST_SHAPE + SketchShape.KINDS, HIGHLIGHTER = SELECT + 1,
                FILL = SELECT + 2;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int kind, size;
        private int alpha = 255;

        ToolIcon(int kind, int size) {
            this.kind = kind;
            this.size = size;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            setBounds(0, 0, size, size);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void draw(Canvas canvas) {
            float u = size / 24f;
            int save = alpha == 255 ? canvas.save() : canvas.saveLayerAlpha(0, 0, size, size, alpha);
            canvas.scale(u, u);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            switch (kind) {
                case BRUSH -> {
                    paint.setColor(Color.rgb(74, 207, 255));
                    PodWidgetDeckWindowView.drawSketchBrushIcon(canvas, paint, 12f, 12f);
                }
                case ERASER -> PodWidgetDeckWindowView.drawSketchEraserIcon(canvas, paint, 12f, 12f);
                case HIGHLIGHTER -> {
                    paint.setColor(Color.rgb(74, 207, 255));
                    PodWidgetDeckWindowView.drawSketchHighlighterIcon(canvas, paint, 12f, 12f, Color.rgb(255, 214, 10));
                }
                case FILL -> PodWidgetDeckWindowView.drawSketchBucketIcon(canvas, paint, 12f, 12f,
                        Color.rgb(74, 207, 255), Color.rgb(133, 183, 235));
                case SHAPES -> {
                    paint.setColor(Color.rgb(92, 220, 164));
                    PodWidgetDeckWindowView.drawSketchShapesGroupIcon(canvas, paint, 12f, 12f);
                }
                case CLEAR -> {
                    paint.setColor(PodUi.WARNING);
                    PodWidgetDeckWindowView.drawSketchClearIcon(canvas, paint, 12f, 12f);
                }
                case UNDO, REDO -> {
                    paint.setColor(Color.rgb(255, 126, 105));
                    if (kind == REDO) canvas.scale(-1f, 1f, 12f, 12f);
                    WidgetNavigationGlyphs.drawReturn(canvas, paint, 12f, 12f);
                }
                case SELECT -> {
                    paint.setColor(Color.rgb(92, 220, 164));
                    paint.setStrokeWidth(1.6f);
                    canvas.scale(1.2f, 1.2f, 12f, 12f);
                    PodWidgetDeckWindowView.drawSketchSelectIcon(canvas, paint, 12f, 12f);
                }
                default -> {
                    // The same shape icons as the Pod's Shapes ring.
                    paint.setColor(Color.rgb(92, 220, 164));
                    paint.setStrokeWidth(1.6f);
                    canvas.scale(1.2f, 1.2f, 12f, 12f);
                    SketchShape.drawIcon(canvas, paint, kind - FIRST_SHAPE, 12f, 12f);
                }
            }
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) { this.alpha = alpha; invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Clips the supplied live preview and keeps it touch-transparent and unannounced. */
    private final class PreviewBox extends FrameLayout {
        private final Path circularClip = new Path();
        PreviewBox(Context c, View preview) {
            super(c);
            ViewParent old = preview.getParent();
            if (old instanceof ViewGroup group) group.removeView(preview);
            preview.setClickable(false);
            preview.setLongClickable(false);
            preview.setFocusable(false);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setClipChildren(true);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            android.graphics.drawable.GradientDrawable border = new android.graphics.drawable.GradientDrawable();
            border.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            border.setColor(Color.TRANSPARENT);
            border.setStroke(Math.max(1, dp(1)), PodUi.BORDER);
            setForeground(border);
            addView(preview, new FrameLayout.LayoutParams(-1, -1));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            // Capped by the width and the measured height left over by the rest of the screen.
            int size = Math.min(width, Math.max(1, canvasLimit));
            super.onMeasure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY));
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return false;
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            int save = canvas.save();
            circularClip.reset();
            circularClip.addCircle(getWidth()/2f, getHeight()/2f,
                    Math.min(getWidth(), getHeight())/2f, Path.Direction.CW);
            canvas.clipPath(circularClip);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);
        }

        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return false;
        }
    }
}
