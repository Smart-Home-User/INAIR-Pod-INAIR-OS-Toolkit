package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Centered popup asking which of the full set of windows to close for an incoming app. Rows (up to six) show the
 * app icon and label; Skip keeps every window. Choosing a row asks for an explicit confirmation naming the old and
 * the new app, focused on the safe action. {@code answer} receives the zero-based row once on confirm, or -1 on
 * skip/cancel, and is never called twice. Drawing and hit testing share {@link #layout()}.
 */
final class WindowCapacityPicker implements NativePopupSurface.Content {
    private static final int MAX_ROWS = 6;
    private static final int LIST = 0, CONFIRM = 1;
    private static final float HEADING_ICON_SIZE = 22f, HEADING_GAP = 5f;

    private final Context context;
    private final DisplayModePanel renderer;
    private final String incomingLabel;
    private final Drawable incomingIcon;
    private final String[] labels;
    private final Drawable[] icons;
    private final boolean[] selectable;
    private final IntConsumer answer;
    private final Runnable redraw;
    private final int count;

    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF surface = new RectF();
    private final RectF panel = new RectF();
    private final RectF[] targets = new RectF[MAX_ROWS + 1];  // list: rows then Skip; confirm: Keep, Close
    private int targetCount;
    private float unit = 1f;
    private record HeadingClause(String verb, Drawable icon, float iconX, float nameX, List<String> lines, float width) {}
    private HeadingClause firstClause, secondClause;
    private boolean singleLine;
    private int measuredSelection = -2, headingLineCount;
    private float measuredWidth;
    private int widthForSelection = -1;
    private float confirmationWidth;
    private Shader panelGradient;
    private float gradientTop, gradientBottom;

    private int state = LIST;
    private int selected = -1;
    private int focus;
    private int hover = -1;
    private int pressed = -1;
    private boolean answered;

    WindowCapacityPicker(Context context, DisplayModePanel renderer, String incomingLabel, String incomingPackage,
            String[] labels, String[] packages, IntConsumer answer, Runnable redraw) {
        this.context = context;
        this.renderer = renderer;
        this.incomingLabel = incomingLabel == null || incomingLabel.isBlank() ? "this app" : incomingLabel;
        incomingIcon = icon(incomingPackage);
        this.answer = answer;
        this.redraw = redraw;
        int rows = labels == null ? 0 : Math.min(MAX_ROWS, labels.length);
        count = rows;
        this.labels = new String[rows];
        icons = new Drawable[rows];
        selectable = new boolean[rows];
        for (int i = 0; i < rows; i++) {
            String label = labels[i];
            String packageName = packages != null && i < packages.length ? packages[i] : null;
            this.labels[i] = label == null || label.isBlank() ? packageName == null ? "App" : packageName : label;
            icons[i] = icon(packageName);
            selectable[i] = packageName != null && !packageName.isEmpty();
        }
        for (int i = 0; i < targets.length; i++) targets[i] = new RectF();
        focus = 0;  // the first row, or Skip when there are none
        stroke.setStyle(Paint.Style.STROKE);
        fill.setStyle(Paint.Style.FILL);
    }

    private Drawable icon(String packageName) {
        if (packageName == null || packageName.isEmpty()) return null;
        try {
            return context.getPackageManager().getApplicationIcon(packageName);
        } catch (Exception unavailable) {
            return null;
        }
    }

    // ---- Layout, shared by draw and hit testing -------------------------------------------------------------

    private void layout() {
        float density = context.getResources().getDisplayMetrics().density;
        float availW = surface.width() * .94f, availH = surface.height() * .94f;
        float preferredWidth = 400f;
        if (state == CONFIRM) {
            if (widthForSelection != selected) {
                float titleWidth = clauseWidth("Close", icons[selected], labels[selected]) + HEADING_GAP
                        + clauseWidth("and open", incomingIcon, incomingLabel + "?");
                confirmationWidth = Math.min(480f, Math.max(400f, 48f + (float) Math.ceil(titleWidth) + 1f));
                widthForSelection = selected;
            }
            preferredWidth = confirmationWidth;
        }
        float panelW = Math.min(availW, preferredWidth * density);
        measureHeading(Math.max(1f, panelW / density - 48f));
        float pad = 16f, header = 53f + (headingLineCount - 1) * 24f, row = 48f, gap = 2f, button = 48f;
        boolean stacked = state == CONFIRM && (renderer.measureTextWidth("Close " + labels[selected],14,true) + 32f
                > (panelW / density - 40f) / 2f || renderer.measureTextWidth("Keep all windows",14,true) + 32f
                > (panelW / density - 40f) / 2f);
        float needed = state == LIST
                ? pad + header + count * (row + gap) + 14f + button + pad
                : pad + header + 8f + (stacked ? 2 * button + 8f : button) + pad;
        float fit = Math.min(1f, Math.min(availH / (needed * density), panelW / (300f * density)));
        unit = density * Math.max(.35f, fit);
        float height = Math.min(availH, needed * unit);
        panel.set(surface.centerX() - panelW / 2f, surface.centerY() - height / 2f,
                surface.centerX() + panelW / 2f, surface.centerY() + height / 2f);
        float left = panel.left + pad * unit, right = panel.right - pad * unit;
        float y = panel.top + (pad + header) * unit;
        if (state == LIST) {
            targetCount = count + 1;
            for (int i = 0; i < count; i++) {
                targets[i].set(left, y, right, y + row * unit);
                y += (row + gap) * unit;
            }
            y += 14f * unit;
            targets[count].set(left, y, right, y + button * unit);
        } else {
            targetCount = 2;
            y += 8f * unit;
            if (stacked) {
                targets[0].set(left, y, right, y + button * unit);
                y += (button + 8f) * unit;
                targets[1].set(left, y, right, y + button * unit);
            } else {
                float mid = (left + right) / 2f;
                targets[0].set(left, y, mid - 4f * unit, y + button * unit);
                targets[1].set(mid + 4f * unit, y, right, y + button * unit);
            }
        }
    }

    private int hit(float x, float y) {
        if (surface.isEmpty()) return -1;
        layout();
        for (int i = 0; i < targetCount; i++) if (targets[i].contains(x, y)) return i;
        return -1;
    }

    private void measureHeading(float width) {
        int selection = state == LIST ? -1 : selected;
        if (measuredSelection == selection && measuredWidth == width) return;
        measuredSelection = selection;
        measuredWidth = width;
        if (selection < 0) {
            firstClause = clause("Open", incomingIcon, incomingLabel + "?", width);
            secondClause = null;
        } else {
            firstClause = clause("Close", icons[selection], labels[selection], width);
            secondClause = clause("and open", incomingIcon, incomingLabel + "?", width);
        }
        singleLine = secondClause != null && firstClause.lines().size() == 1 && secondClause.lines().size() == 1
                && firstClause.width() + HEADING_GAP + secondClause.width() <= width;
        headingLineCount = firstClause.lines().size();
        if (secondClause != null && !singleLine) headingLineCount += secondClause.lines().size();
    }

    private HeadingClause clause(String verb, Drawable icon, String name, float width) {
        float iconX = renderer.measureTextWidth(verb, 17f, true) + HEADING_GAP;
        float nameX = iconX + (icon == null ? 0 : HEADING_ICON_SIZE + HEADING_GAP);
        List<String> lines = PromptAppName.lines(name, Math.max(1f, width - nameX),
                line -> renderer.measureTextWidth(line, 17f, true));
        return new HeadingClause(verb, icon, iconX, nameX, lines,
                nameX + renderer.measureTextWidth(lines.get(0), 17f, true));
    }

    private float clauseWidth(String verb, Drawable icon, String name) {
        return renderer.measureTextWidth(verb, 17f, true) + HEADING_GAP
                + (icon == null ? 0 : HEADING_ICON_SIZE + HEADING_GAP) + renderer.measureTextWidth(name, 17f, true);
    }

    // ---- Drawing ---------------------------------------------------------------------------------------------

    @Override public void draw(Canvas canvas, int width, int height) {
        surface.set(0, 0, width, height);
        layout();
        float corner = 16f * unit;
        if (panelGradient == null || gradientTop != panel.top || gradientBottom != panel.bottom) {
            gradientTop = panel.top;
            gradientBottom = panel.bottom;
            panelGradient = WindowPromptStyle.background(gradientTop, gradientBottom);
        }
        fill.setColor(0xffffffff);
        fill.setShader(panelGradient);
        canvas.drawRoundRect(panel, corner, corner, fill);
        fill.setShader(null);
        stroke.setColor(WindowPromptStyle.PANEL_BORDER);
        stroke.setStrokeWidth(Math.max(1f, unit));
        canvas.drawRoundRect(panel, corner, corner, stroke);

        float textLeft = panel.left + 24f * unit, textWidth = panel.width() - 48f * unit;
        float titleY = panel.top + 35f * unit;
        drawClause(canvas, firstClause, textLeft, titleY);
        if (secondClause != null) {
            float x = singleLine ? textLeft + (firstClause.width() + HEADING_GAP) * unit : textLeft;
            float y = singleLine ? titleY : titleY + firstClause.lines().size() * 24f * unit;
            drawClause(canvas, secondClause, x, y);
        }
        titleY += (21f + (headingLineCount - 1) * 24f) * unit;
        if (state == LIST) {
            drawText(canvas, "All 6 windows are open. Choose one to close.", textLeft, titleY, textWidth, 13f,
                    PodUi.SECONDARY, false);
            for (int i = 0; i < count; i++) drawRow(canvas, i);
            RectF footer = targets[count];
            stroke.setColor(0xff344159);
            stroke.setStrokeWidth(Math.max(1f, unit * .7f));
            canvas.drawLine(textLeft, footer.top - 8f * unit, panel.right - 24f * unit, footer.top - 8f * unit, stroke);
            drawButton(canvas, count, "Skip opening " + incomingLabel, false);
        } else {
            drawText(canvas, "Unsaved work may be lost.",
                    textLeft, titleY, textWidth, 12.5f, PodUi.SECONDARY, false);
            drawButton(canvas, 0, "Keep all windows", false);
            drawButton(canvas, 1, "Close " + labels[selected], true);
        }
    }

    private void drawClause(Canvas canvas, HeadingClause clause, float x, float baseline) {
        renderer.drawPromptText(canvas, text, clause.verb(), x, baseline, 17f * unit, PodUi.TEXT, Paint.Align.LEFT, true);
        if (clause.icon() != null) {
            int left = Math.round(x + clause.iconX() * unit), top = Math.round(baseline - 18f * unit);
            int size = Math.round(HEADING_ICON_SIZE * unit);
            clause.icon().setBounds(left, top, left + size, top + size);
            clause.icon().draw(canvas);
        }
        for (String line : clause.lines()) {
            renderer.drawPromptText(canvas, text, line, x + clause.nameX() * unit, baseline,
                    17f * unit, PodUi.TEXT, Paint.Align.LEFT, true);
            baseline += 24f * unit;
        }
    }

    private void drawRow(Canvas canvas, int index) {
        RectF r = targets[index];
        drawTargetBackground(canvas, index, r, false);
        float size = 32f * unit, iconLeft = r.left + 8f * unit, cy = r.centerY();
        Drawable icon = icons[index];
        if (icon != null) {
            icon.setBounds(Math.round(iconLeft), Math.round(cy - size / 2f),
                    Math.round(iconLeft + size), Math.round(cy + size / 2f));
            icon.draw(canvas);
        } else {
            fill.setColor(PodUi.BORDER);
            canvas.drawCircle(iconLeft + size / 2f, cy, size / 2f, fill);
        }
        float x = iconLeft + size + 10f * unit;
        float labelEnd = r.right - (selectable[index] ? 40f : 10f) * unit;
        drawText(canvas, labels[index], x, textBaseline(cy, 15f), labelEnd - x, 15f,
                selectable[index] ? PodUi.TEXT : PodUi.DISABLED_TEXT, false);
        if (selectable[index]) {
            float cx = r.right - 19f * unit, arm = 4.5f * unit;
            stroke.setColor(index == focus || index == hover ? 0xffdae8fa : 0xffa7b4c8);
            stroke.setStrokeWidth(Math.max(1f, 1.8f * unit));
            stroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, stroke);
            canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, stroke);
            stroke.setStrokeCap(Paint.Cap.BUTT);
        }
    }

    private void drawButton(Canvas canvas, int index, String label, boolean emphasized) {
        RectF r = targets[index];
        drawTargetBackground(canvas, index, r, emphasized);
        text.setTextAlign(Paint.Align.CENTER);
        drawText(canvas, label, r.centerX(), textBaseline(r.centerY(), 14f), r.width() - 32f * unit, 14f,
                emphasized ? WindowPromptStyle.CLOSE_TEXT : WindowPromptStyle.BUTTON_TEXT, true);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void drawTargetBackground(Canvas canvas, int index, RectF r, boolean emphasized) {
        boolean active = index == pressed || index == hover;
        boolean focused = index == focus;
        boolean button = state == CONFIRM || index == count;
        float corner = 10f * unit;
        if (active || focused || button) {
            fill.setColor(emphasized ? (active || focused ? WindowPromptStyle.CLOSE_ACTIVE : WindowPromptStyle.CLOSE)
                    : active || focused ? WindowPromptStyle.ACTIVE : WindowPromptStyle.BUTTON);
            canvas.drawRoundRect(r, corner, corner, fill);
        }
        stroke.setColor(focused ? WindowPromptStyle.FOCUS : emphasized ? WindowPromptStyle.CLOSE_BORDER : WindowPromptStyle.BUTTON_BORDER);
        stroke.setStrokeWidth(Math.max(1f, (focused ? 1.5f : .75f) * unit));
        if (focused || button) canvas.drawRoundRect(r, corner, corner, stroke);
    }

    private float textBaseline(float centerY, float sizeSp) {
        text.setTextSize(sizeSp * unit);
        Paint.FontMetrics fm = text.getFontMetrics();
        return centerY - (fm.ascent + fm.descent) / 2f;
    }

    /** One ellipsized line; with CENTER alignment {@code x} is the middle of the line. */
    private void drawText(Canvas canvas, String value, float x, float baseline, float maxWidth, float sizeSp,
            int color, boolean bold) {
        text.setColor(color);
        text.setTextSize(sizeSp * unit);
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        String line = TextUtils.ellipsize(value, text, Math.max(0f, maxWidth), TextUtils.TruncateAt.END).toString();
        renderer.drawPromptText(canvas, text, line, x, baseline, sizeSp * unit, color, text.getTextAlign(), bold);
    }

    // ---- Pointer ---------------------------------------------------------------------------------------------

    public boolean containsPointer(float x, float y) {
        if (surface.isEmpty()) return false;
        layout();
        return panel.contains(x, y);
    }

    /** A press or release outside the panel: the same as Skip (or Back from the confirmation). */
    @Override public void outsideClick() {
        back();
    }

    @Override public boolean containsPointer(float x, float y, int width, int height) {
        surface.set(0, 0, width, height);
        return containsPointer(x,y);
    }

    @Override public boolean pointer(MotionEvent event) {
        return pointer(event.getActionMasked(), event.getX(), event.getY());
    }

    public boolean pointer(int action, float x, float y) {
        if (answered) return false;
        int target = hit(x, y);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (target < 0) return containsPointer(x, y);
                pressed = target;
                focus = target;
                redraw.run();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed < 0) return containsPointer(x, y);
                if (hover != target) { hover = target; redraw.run(); }
                return true;
            case MotionEvent.ACTION_UP: {
                int start = pressed;
                pressed = -1;
                hover = -1;
                if (start < 0) return containsPointer(x, y);
                if (start == target) activate(start);
                else redraw.run();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                cancelContact();
                return true;
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                if (hover != target) { hover = target; redraw.run(); }
                return containsPointer(x, y);
            case MotionEvent.ACTION_HOVER_EXIT:
                if (hover != -1) { hover = -1; redraw.run(); }
                return false;
            default:
                return false;
        }
    }

    /** Drops a press in progress without activating anything (focus loss, the surface going away). */
    public void cancelContact() {
        if (pressed == -1 && hover == -1) return;
        pressed = -1;
        hover = -1;
        redraw.run();
    }

    // ---- Back and keys ---------------------------------------------------------------------------------------

    public boolean handlesBack() {
        return !answered;
    }

    /** Back from the confirmation returns to the list; Back from the list skips. */
    @Override public void back() {
        if (answered) return;
        if (state == CONFIRM) {
            state = LIST;
            focus = selected >= 0 && selected < count ? selected : 0;
            selected = -1;
            pressed = hover = -1;
            redraw.run();
        } else {
            finish(-1);
        }
    }

    public boolean key(KeyEvent event) {
        if (answered || event == null) return false;
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = event.getAction() == KeyEvent.ACTION_UP;
        switch (code) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (up && !event.isCanceled()) back();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (down && event.getRepeatCount() == 0) {
                    pressed = focus;
                    redraw.run();
                } else if (up) {
                    int start = pressed;
                    pressed = -1;
                    if (start == focus && !event.isCanceled()) activate(focus); else redraw.run();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down) move(-1, false);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) move(1, false);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) move(-1, true);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) move(1, true);
                return true;
            default:
                return false;
        }
    }

    /** The list is one column (left/right do nothing); the confirmation's two buttons sit side by side. */
    private void move(int step, boolean horizontal) {
        int last = (state == LIST ? count : 1);
        int next;
        if (state == LIST) {
            if (horizontal) return;
            next = Math.max(0, Math.min(last, focus + step));
        } else {
            next = Math.max(0, Math.min(last, focus + step));
        }
        if (next != focus) {
            focus = next;
            hover = -1;
            redraw.run();
        }
    }

    // ---- Actions ---------------------------------------------------------------------------------------------

    private void activate(int target) {
        pressed = -1;
        hover = -1;
        if (state == LIST) {
            if (target >= count) {
                finish(-1);
            } else {
                if (!selectable[target]) return;
                selected = target;
                state = CONFIRM;
                focus = 0;  // Keep all windows: the safe action
                redraw.run();
            }
        } else if (target == 1) {
            finish(selected);
        } else {
            finish(-1);
        }
    }

    private void finish(int index) {
        if (answered) return;
        answered = true;
        pressed = hover = -1;
        answer.accept(index);
    }
}
