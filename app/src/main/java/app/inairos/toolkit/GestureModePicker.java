package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Compact picker on the same centered surface as Window Controls. */
final class GestureModePicker implements NativePopupSurface.Content {
    private static final float WIDTH = 500f, HEADER = 63f, ROW = 43f, FOOTER = 108f;
    private static final float CONFIRM_HEIGHT = 166f;
    private static final int TALL_VIEWPORT = 900;
    private static final float RAIL_X = WIDTH - 24f;
    private GestureModeOrder order;
    private final int current;
    private final SafeBitmapText text;
    private final Runnable cancel;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chevron = new Path();
    private int selected;
    private int firstVisible;
    enum FooterAction { NONE, CUSTOM_GESTURES, SHOW_ALL }
    private FooterAction footerAction = FooterAction.NONE;
    private boolean confirming;
    private boolean confirmShowAll;
    private GesturePickerVisibility visibility;
    private boolean distanceAvailable;
    private boolean editing;
    private int editIndex;
    private String editMessage;

    GestureModePicker(GestureModeOrder order, int current, SafeBitmapText text, Runnable cancel) {
        this.order = order;
        this.current = order.modeAt(order.positionOf(current));
        this.selected = this.current;
        this.text = text;
        this.cancel = cancel;
    }

    int selected() { return selected; }
    FooterAction footerAction() { return footerAction; }
    boolean confirming() { return confirming; }
    boolean confirmsShowAll() { return confirmShowAll; }
    void promptShowAll() { confirming = true; confirmShowAll = false; }
    void dismissConfirmation() { confirming = false; confirmShowAll = false; }

    private boolean offersShowAll() { return editing && visibility != null && visibility.hiddenCount(distanceAvailable) > 0; }
    boolean matches(GestureModeOrder available) { return order.equals(available); }
    boolean editing() { return editing; }
    int editMode() { return visibility.modeAt(editIndex); }
    GesturePickerVisibility visibility() { return visibility; }

    void setVisibility(GesturePickerVisibility choices, boolean distanceAvailable) {
        this.visibility = choices;
        this.distanceAvailable = distanceAvailable;
        order = choices.cycle(distanceAvailable);
        selected = order.modeAt(order.positionOf(selected));
        if (!offersShowAll() && footerAction == FooterAction.SHOW_ALL) footerAction = FooterAction.CUSTOM_GESTURES;
        editMessage = null;
    }

    boolean openVisibility() {
        if (visibility == null || editing) return false;
        editing = true;
        footerAction = FooterAction.NONE;
        firstVisible = 0;
        int start = 0;
        for (int i = 0; i < GestureModeOrder.COUNT; i++) {
            if (visibility.modeAt(i) == selected) { start = i; break; }
        }
        editIndex = start;
        if (!GesturePickerVisibility.available(editMode(), distanceAvailable)) step(1);
        return true;
    }

    boolean leaveVisibility() {
        if (!editing) return false;
        editing = false;
        footerAction = FooterAction.NONE;
        firstVisible = 0;
        editMessage = null;
        return true;
    }

    void setEditMessage(String message) { editMessage = message; }

    void step(int direction) {
        if (direction == 0) return;
        if (confirming) { confirmShowAll = direction > 0; return; }
        int rows = listSize();
        int count = rows + (offersShowAll() ? 2 : 1);
        int index = switch (footerAction) {
            case CUSTOM_GESTURES -> rows;
            case SHOW_ALL -> rows + 1;
            default -> editing ? editIndex : order.positionOf(selected);
        };
        do {
            index = Math.floorMod(index + Integer.signum(direction), count);
        } while (editing && index < rows
                && !GesturePickerVisibility.available(visibility.modeAt(index), distanceAvailable));
        footerAction = index == rows ? FooterAction.CUSTOM_GESTURES
                : index > rows ? FooterAction.SHOW_ALL : FooterAction.NONE;
        if (index >= rows) return;
        if (editing) { editIndex = index; editMessage = null; }
        else selected = order.modeAt(index);
    }

    private int listSize() { return editing ? GestureModeOrder.COUNT : order.positions(); }
    private int rows(int height) { return Math.min(height >= TALL_VIEWPORT ? 7 : 5, listSize()); }

    private RectF bounds(int width, int height, int rows) {
        float cardHeight = confirming ? CONFIRM_HEIGHT : HEADER + rows * ROW + FOOTER;
        float scale = Math.min(PopupSizing.controls(width,height),
                Math.min(width * .86f / WIDTH, height * .78f / cardHeight));
        return new RectF((width-WIDTH*scale)/2f,(height-cardHeight*scale)/2f,
                (width+WIDTH*scale)/2f,(height+cardHeight*scale)/2f);
    }

    @Override public boolean containsPointer(float x,float y,int width,int height) {
        return bounds(width,height,rows(height)).contains(x,y);
    }

    @Override public void outsideClick() { cancel.run(); }
    @Override public boolean handlesBack() { return true; }
    @Override public void back() { cancel.run(); }

    @Override public void draw(Canvas canvas,int width,int height) {
        if (!text.available()) return;
        int rows = rows(height);
        int lastStart = listSize() - rows;
        int position = footerAction != FooterAction.NONE ? listSize() - 1
                : editing ? editIndex : order.positionOf(selected);
        int firstAnchor = position, lastAnchor = position;
        if (editing) {
            // Keep an unavailable row at either end inspectable even though focus skips it.
            if (position == 1 && !GesturePickerVisibility.available(visibility.modeAt(0), distanceAvailable))
                firstAnchor = 0;
            int last = listSize() - 1;
            if (position == last - 1 && !GesturePickerVisibility.available(visibility.modeAt(last), distanceAvailable))
                lastAnchor = last;
        }
        firstVisible = Math.max(lastAnchor - rows + 1, Math.min(firstVisible, Math.min(firstAnchor, lastStart)));
        float rowRight = lastStart > 0 ? WIDTH - 43f : WIDTH - 16f;
        RectF card = bounds(width,height,rows);
        float scale = card.width()/WIDTH;
        int save = canvas.save();
        canvas.translate(card.left,card.top);
        canvas.scale(scale,scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF21A2028);
        canvas.drawRoundRect(0,0,WIDTH,card.height()/scale,22,22,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setColor(0x9066A6FF);
        canvas.drawRoundRect(1,1,WIDTH-1,card.height()/scale-1,22,22,paint);
        paint.setStyle(Paint.Style.FILL);
        if (confirming) {
            label(canvas,"Show all modes?",24,42,27,PodUi.TEXT,true);
            label(canvas,"Every gesture is set to Shown. Your order is kept.",24,74,17,PodUi.SECONDARY,false);
            label(canvas,"Swipe up/down or use Volume. Tap center to confirm.",24,99,17,PodUi.SECONDARY,false);
            drawButton(canvas,16,246,113,"Cancel",!confirmShowAll,false);
            drawButton(canvas,254,484,113,"Show all",confirmShowAll,false);
            canvas.restoreToCount(save);
            return;
        }
        label(canvas,editing ? "Show/Hide gestures" : "Gesture list",24,42,27,PodUi.TEXT,true);
        if (!editing && visibility != null) {
            int hidden = visibility.hiddenCount(distanceAvailable);
            if (hidden > 0) text.draw(canvas,paint,order.positions()+" shown · "+hidden+" hidden",
                    WIDTH-24,40,16,PodUi.SECONDARY,Paint.Align.RIGHT,false);
        }
        for (int index=0;index<rows;index++) {
            int listPosition = firstVisible + index;
            int mode = editing ? visibility.modeAt(listPosition) : order.modeAt(listPosition);
            float top=HEADER+index*ROW;
            boolean focused = footerAction == FooterAction.NONE && listPosition == position;
            if (focused) {
                paint.setColor(0xFF253F62);
                canvas.drawRoundRect(16,top,rowRight,top+ROW-4,10,10,paint);
            }
            String title=mode==GestureModeOrder.NATIVE ? "Native Air Mouse"
                    : GestureNoticePolicy.title(GestureModeOrder.NAMES[mode]);
            if (editing) {
                boolean available = GesturePickerVisibility.available(mode, distanceAvailable);
                label(canvas,title,27,top+28,21,available ? PodUi.TEXT : PodUi.SECONDARY,focused);
                String status = !available ? "Multi-window only" : visibility.shown(mode) ? "Shown" : "Hidden";
                text.draw(canvas,paint,status,rowRight-13,top+27,16,PodUi.SECONDARY,Paint.Align.RIGHT,false);
            } else {
                text.draw(canvas,paint,(listPosition+1)+".",47,top+27,17,PodUi.SECONDARY,Paint.Align.RIGHT,false);
                label(canvas,title,59,top+28,21,PodUi.TEXT,focused);
                if (mode==current) text.draw(canvas,paint,"Current",rowRight-13,top+27,
                        16,PodUi.SECONDARY,Paint.Align.RIGHT,false);
            }
        }
        float footer=HEADER+rows*ROW;
        if (lastStart > 0) drawScrollRail(canvas, rows, lastStart, footer);
        String instruction = "Swipe up/down or use Volume. Tap center to select.";
        String swipe = visibility == null ? "Swipe left to cancel." : "Swipe left to cancel. Swipe right for Show/Hide.";
        if (editing) {
            instruction = editMessage == null ? "Swipe up/down or use Volume. Tap center to change." : editMessage;
            swipe = "Swipe left to return to the gesture list.";
        }
        label(canvas,instruction,24,footer+21,17,PodUi.SECONDARY,false);
        label(canvas,swipe,24,footer+43,17,PodUi.SECONDARY,false);
        paint.setColor(0xFF313C49);
        canvas.drawRect(16,footer+53,484,footer+54,paint);
        boolean showAll = offersShowAll();
        drawButton(canvas,16,showAll ? 330 : 484,footer+62,"Custom gestures",
                footerAction == FooterAction.CUSTOM_GESTURES,true);
        if (showAll) drawButton(canvas,338,484,footer+62,"Show all",footerAction == FooterAction.SHOW_ALL,false);
        canvas.restoreToCount(save);
    }

    private void drawButton(Canvas canvas, float left, float right, float top, String title,
                            boolean focused, boolean icon) {
        paint.setColor(focused ? 0xFF253F62 : 0xFF242F3A);
        canvas.drawRoundRect(left,top,right,top+37,8,8,paint);
        float center = (left + right) / 2;
        float textWidth = text.width(title,17,focused);
        if (icon) {
            float x = center - (textWidth + 21f) / 2 + 6f;
            float y = top + 18.5f;
            paint.setColor(PodUi.CYAN);
            paint.setStrokeWidth(1.4f);
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(x,y,4.7f,paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 8; i++) {
                int save = canvas.save();
                canvas.rotate(i * 45f,x,y);
                canvas.drawRoundRect(x-1f,y-6.7f,x+1f,y-4.2f,.5f,.5f,paint);
                canvas.restoreToCount(save);
            }
            center += 10.5f;
        }
        text.draw(canvas,paint,title,center,top+24,17,PodUi.CYAN,Paint.Align.CENTER,focused);
    }

    private void drawScrollRail(Canvas canvas, int rows, int lastStart, float footer) {
        float top = HEADER + 23f, bottom = footer - 23f;
        float thumbHeight = (bottom - top) * rows / listSize();
        float thumbTop = top + (bottom - top - thumbHeight) * firstVisible / lastStart;
        paint.setColor(0xFF313C49);
        canvas.drawRoundRect(RAIL_X - 2f,top,RAIL_X + 2f,bottom,2f,2f,paint);
        paint.setColor(0xFF697A8E);
        canvas.drawRoundRect(RAIL_X - 2.5f,thumbTop,RAIL_X + 2.5f,thumbTop + thumbHeight,2.5f,2.5f,paint);
        drawChevron(canvas, HEADER + 10f, -1, firstVisible > 0);
        drawChevron(canvas, footer - 10f, 1, firstVisible < lastStart);
    }

    private void drawChevron(Canvas canvas, float y, int direction, boolean available) {
        chevron.reset();
        chevron.moveTo(RAIL_X - 5f,y - 2.5f * direction);
        chevron.lineTo(RAIL_X,y + 2.5f * direction);
        chevron.lineTo(RAIL_X + 5f,y - 2.5f * direction);
        paint.setColor(available ? 0xFF86B1E5 : 0xFF536174);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(chevron,paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void label(Canvas canvas,String value,float x,float y,float size,int color,boolean bold) {
        text.draw(canvas,paint,value,x,y,size,color,Paint.Align.LEFT,bold);
    }
}
