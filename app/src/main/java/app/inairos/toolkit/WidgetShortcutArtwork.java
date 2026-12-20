package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Shared app/privileged artwork. Bundled bitmap text never initializes headless native fonts. */
final class WidgetShortcutArtwork {
    static final float LABEL_X = 114f, LABEL_SIZE = 15f, STAR_X = 267f;
    // Mirror the 22 px inset of the leading icon when the page number is hidden.
    static final float SHORTCUT_STAR_X = WidgetShortcutList.RIGHT - 22f;
    static final float PAGE_RIGHT = 308f, PAGE_SIZE = 11f;
    static final float FOOTER_HINT_SIZE=13f;
    static final float RAIL_LEFT = WidgetShortcutList.RAIL_LEFT;
    static final float HEADER_LEFT = 86f, HEADER_RIGHT = 330f;
    static void draw(Context context, Canvas canvas, WidgetShortcutList list, int preferred) {
        draw(context, canvas, list, preferred, -1L);
    }
    static void draw(Context context,Canvas canvas,WidgetShortcutUi ui,int preferred){
        ui.preferred(preferred);
        draw(context,canvas,ui.list,preferred,ui.animationTime());
        if(!ui.list.arranging()){
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            WidgetNavigationGlyphs.drawMenuLabel(canvas,p,SafeBitmapText.get(context),
                    ui.optionsPressed()?PodUi.TEXT:PodUi.CYAN);
        }
        ui.menu.draw(context,canvas);
    }
    static void draw(Context context, Canvas canvas, WidgetShortcutList list, int preferred, long animationTime) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        SafeBitmapText text = SafeBitmapText.get(context);
        drawChrome(canvas, paint, text, list);
        if(list.resetConfirm()){
            background(canvas,paint,new RectF(65,113,350,386));
            text.draw(canvas,paint,list.showPageNumbers?"Reset page order?":"Reset shortcut order?",208,168,19,PodUi.TEXT,Paint.Align.CENTER,true);
            text.draw(canvas,paint,"Only the order changes",208,207,14,PodUi.SECONDARY,Paint.Align.CENTER,false);
            text.draw(canvas,paint,"Hidden items stay hidden",208,231,13,PodUi.SECONDARY,Paint.Align.CENTER,false);
            control(canvas,paint,new RectF(80,260,198,310),14,PodWidgetControlPalette.FILL,PodWidgetControlPalette.BORDER);
            control(canvas,paint,new RectF(218,260,336,310),14,PodWidgetControlPalette.FILL,PodWidgetControlPalette.BORDER);
            text.draw(canvas,paint,"Cancel",139,290,14,PodUi.CYAN,Paint.Align.CENTER,false);
            text.draw(canvas,paint,"Reset",277,290,14,PodUi.CYAN,Paint.Align.CENTER,false);return;
        }
        int save = canvas.save();
        canvas.clipRect(WidgetShortcutList.LEFT, WidgetShortcutList.TOP,
                WidgetShortcutList.RIGHT, WidgetShortcutList.BOTTOM);
        // Viewport backing is the page's own backdrop (not a flat opaque panel), so translucent rows
        // show the same gradient as the rest of the page and repeated frames never stack.
        background(canvas, paint, new RectF(WidgetShortcutList.LEFT, WidgetShortcutList.TOP,
                WidgetShortcutList.RIGHT, WidgetShortcutList.BOTTOM));
        for (int i = 0; i < list.count(); i++) {
            float y = list.rowTop(i);
            if (y + WidgetShortcutList.ROW_HEIGHT < WidgetShortcutList.TOP || y > WidgetShortcutList.BOTTOM) continue;
            int page = list.pageAt(i);
            boolean movingRow = list.arranging() && page == list.moving();
            boolean pressedRow = page == list.pressed();
            control(canvas, paint, new RectF(WidgetShortcutList.LEFT, y,
                    WidgetShortcutList.RIGHT, y + WidgetShortcutList.ROW_HEIGHT), 12f,
                    movingRow ? PodWidgetControlPalette.SELECTED_FILL
                            : pressedRow ? PodWidgetControlPalette.PRESSED_FILL : PodWidgetControlPalette.ROW_FILL,
                    movingRow ? PodWidgetControlPalette.SELECTED_BORDER
                            : pressedRow ? PodWidgetControlPalette.PRESSED_BORDER : PodWidgetControlPalette.ROW_BORDER);
            float centerY = y + WidgetShortcutList.ROW_HEIGHT * .5f;
            int iconSave = canvas.save();
            boolean chosen = list.arranging() && page == list.moving();
            if (chosen) canvas.scale(1.08f, 1.08f, 88f, centerY);
            if (list.arranging() && animationTime >= 0L) canvas.rotate(wiggle(animationTime, i), 88f, centerY);
            icon(canvas, paint, page, 88f, centerY); canvas.restoreToCount(iconSave);
            text.draw(canvas, paint, WidgetShortcutList.label(page), LABEL_X, centerY + 5.5f,
                    LABEL_SIZE, PodUi.TEXT, Paint.Align.LEFT, false);
            if(list.showPageNumbers)text.draw(canvas, paint, "Pg " + list.pageNumber(page), PAGE_RIGHT, centerY + 4f,
                    PAGE_SIZE, chosen ? PodUi.ACTIVE : PodUi.SECONDARY, Paint.Align.RIGHT, false);
            if (page == preferred) star(canvas, paint, list.showPageNumbers ? STAR_X : SHORTCUT_STAR_X, centerY);
        }
        if (list.count() == 0) text.draw(canvas, paint, "Open options to show shortcuts", 208f, 229f,
                15f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        canvas.restoreToCount(save);
        if (list.maxOffset() <= 0f) return;
        float height = Math.max(28f, 202f * (WidgetShortcutList.BOTTOM - WidgetShortcutList.TOP)
                / (list.count() * WidgetShortcutList.STEP));
        float top = 133f + (202f - height) * list.offset() / list.maxOffset();
        // Re-lay the page backdrop under the rail first: its track is translucent.
        background(canvas,paint,new RectF(326f,106f,352f,362f));
        ScrollRailArtwork.track(canvas,paint,338f,133f,335f,top,height,1f,ScrollRailArtwork.POD,false);
        ScrollRailArtwork.arrows(canvas,paint,338f,116f,350f,1f,ScrollRailArtwork.POD,
                list.offset()>.5f,list.offset()<list.maxOffset()-.5f,false);
    }

    static float wiggle(long elapsed, int index) {
        long shifted = Math.max(0L, elapsed - index * 30L);
        return -6f * (float) Math.cos(shifted * Math.PI / 330.0);
    }
    private static void drawChrome(Canvas canvas, Paint paint, SafeBitmapText text, WidgetShortcutList list) {
        // Clear the Menu too when entering Arrange; keep the heading in its existing position.
        background(canvas, paint, new RectF(66f,34f,126f,64f));
        background(canvas, paint, new RectF(HEADER_LEFT,64f,380f,113f));
        background(canvas, paint, new RectF(88f,344f,310f,386f));
        String title=list.arranging()?list.showPageNumbers?"Reorder pages":"Reorder shortcuts":WidgetPages.NAVIGATION_TITLE;
        RectF titleInk=text.bounds(title,WidgetPages.TITLE_SIZE,true);
        float titleCenter=(WidgetNavigationMenu.TOP_CONTROLS_BOTTOM+WidgetShortcutList.TOP)*.5f;
        float baseline=list.arranging()?84f-titleInk.bottom:titleCenter-titleInk.centerY();
        text.draw(canvas, paint, title, 208f,baseline,
                WidgetPages.TITLE_SIZE,PodUi.TEXT,Paint.Align.CENTER,true);
        if (list.arranging()) {
            String hint = arrangeHint(list);
            text.draw(canvas, paint, hint,208f,107f,11f,PodUi.SECONDARY,Paint.Align.CENTER,false);
            boolean wait=list.pending();
            control(canvas,paint,new RectF(98f,350f,218f,382f),16f,
                    wait?PodWidgetControlPalette.DISABLED_FILL:PodWidgetControlPalette.FILL,
                    wait?PodWidgetControlPalette.DISABLED_BORDER:PodWidgetControlPalette.BORDER);
            control(canvas,paint,new RectF(230f,350f,318f,382f),16f,PodWidgetControlPalette.FILL,PodWidgetControlPalette.BORDER);
            text.draw(canvas,paint,"Reset order",158f,372f,13f,list.pending()?PodUi.SECONDARY:PodUi.CYAN,Paint.Align.CENTER,false);
            text.draw(canvas,paint,"Done",274f,372f,14f,PodUi.CYAN,Paint.Align.CENTER,false);
        } else text.draw(canvas,paint,"Tap to open · Hold for options",208f,367f,FOOTER_HINT_SIZE,
                PodUi.SECONDARY,Paint.Align.CENTER,false);
    }
    static String arrangeHint(WidgetShortcutList list) {
        return list.pending() ? list.doneRequested() ? "Saving before Done..." : "Saving order..."
                : list.moving() >= 0 ? "Tap a position or use volume keys"
                : "Tap a widget to select";
    }
    private static void background(Canvas canvas, Paint paint, RectF bounds) {
        int save = canvas.save(); canvas.clipRect(bounds); paint.setStyle(Paint.Style.FILL);
        paint.setShader(PodWidgetBackground.shader());
        canvas.drawCircle(208f,208f,208f,paint); paint.setShader(null); canvas.restoreToCount(save);
    }
    /** Translucent control: fill plus a 1px edge centred inside the bounds, so geometry is unchanged. */
    private static void control(Canvas canvas, Paint paint, RectF r, float radius, int fill, int edge) {
        paint.setShader(null); paint.setStyle(Paint.Style.FILL); paint.setColor(fill);
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1f); paint.setColor(edge);
        canvas.drawRoundRect(new RectF(r.left + .5f, r.top + .5f, r.right - .5f, r.bottom - .5f),
                radius - .5f, radius - .5f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private static void star(Canvas c, Paint p, float x, float y) {
        Path path = new Path();
        for (int i = 0; i < 10; i++) {
            double angle = Math.toRadians(-90 + i * 36);
            float radius = i % 2 == 0 ? 7f : 3.2f;
            float px = x + radius * (float) Math.cos(angle), py = y + radius * (float) Math.sin(angle);
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close(); p.setStyle(Paint.Style.FILL); p.setColor(PodUi.CYAN); c.drawPath(path, p);
    }
    private static void icon(Canvas c, Paint p, int id, float x, float y) {
        p.setStyle(Paint.Style.STROKE); p.setColor(PodUi.SECONDARY);
        p.setStrokeWidth(2f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        int save = c.save(); c.translate(x, y);
        switch (id) {
            case WidgetPages.REMOTE_CONTROLS -> {
                c.drawRoundRect(new RectF(-9,-14,9,14),4,4,p);
                Path play = new Path();
                play.moveTo(-2,-7); play.lineTo(5,-3); play.lineTo(-2,1); play.close();
                c.drawPath(play,p);
                c.drawCircle(-3,8,1.5f,p); c.drawCircle(3,8,1.5f,p);
            }
            case WidgetPages.CONTROLS -> {
                c.drawLine(-12,-7,12,-7,p);c.drawCircle(-4,-7,3,p);
                c.drawLine(-12,7,12,7,p);c.drawCircle(5,7,3,p);
            }
            case WidgetPages.CAMERA -> {
                // Camera body, lens and a cable: a USB camera rather than the Pod's own.
                c.drawRoundRect(new RectF(-13,-8,9,9),3,3,p);c.drawCircle(-2,0,4.5f,p);
                Path cable=new Path();cable.moveTo(9,0);cable.lineTo(13,0);cable.lineTo(13,10);c.drawPath(cable,p);
            }
            case WidgetPages.BLUETOOTH_MOUSE -> {
                // Bluetooth Input: a D-pad, a mouse and a pointer.
                BluetoothInputIcon.draw(c, p, 30f, PodUi.SECONDARY, BluetoothInputIcon.TILE);
                p.setStrokeWidth(2f);
            }
            case WidgetPages.DEBUGGING -> {
                c.drawRoundRect(new RectF(-12,-13,12,13),4,4,p);
                c.drawLine(-6,-4,-2,0,p);c.drawLine(-2,0,-6,4,p);
                c.drawLine(1,5,7,5,p);
            }
            case 0, 7 -> {
                c.drawCircle(0, 0, 12, p); c.drawLine(0, 0, 0, -7, p); c.drawLine(0, 0, 5, 3, p);
                if (id == 7) { c.drawLine(-4, -16, 4, -16, p); c.drawLine(0, -16, 0, -12, p); }
            }
            case 1 -> {
                c.drawRoundRect(new RectF(-13, -10, 13, 10), 4, 4, p);
                Path play = new Path(); play.moveTo(-3, -5); play.lineTo(5, 0); play.lineTo(-3, 5); play.close(); c.drawPath(play, p);
            }
            case 2 -> {
                int speakerSave = c.save(); c.scale(.72f, .72f);
                PodVolumeArcArtwork.speaker(c,p,0f,0f,false,true);
                c.restoreToCount(speakerSave);
            }
            case 3 -> {
                c.drawCircle(0, 0, 12, p);
                Path needle = new Path(); needle.moveTo(5, -8); needle.lineTo(2, 3); needle.lineTo(-5, 8); needle.lineTo(-2, -3); needle.close(); c.drawPath(needle, p);
            }
            case 4 -> {
                for (int[] cell : new int[][]{{-12, -12}, {4, -12}, {-12, 4}})
                    c.drawRect(cell[0], cell[1], cell[0] + 8, cell[1] + 8, p);
                c.drawLine(5, 5, 12, 5, p); c.drawLine(12, 5, 12, 12, p); c.drawLine(4, 11, 7, 11, p);
            }
            case 5 -> {
                Path pencil = new Path(); pencil.moveTo(-10, 6); pencil.lineTo(5, -9); pencil.lineTo(11, -3);
                pencil.lineTo(-4, 12); pencil.lineTo(-12, 14); pencil.close(); c.drawPath(pencil, p);
                c.drawLine(2, -6, 8, 0, p);
            }
            case 6 -> {
                for (int row = 0; row < 2; row++) for (int col = 0; col < 2; col++) {
                    float a = -12 + col * 14, b = -12 + row * 14;
                    c.drawRoundRect(new RectF(a, b, a + 10, b + 10), 2, 2, p);
                }
            }
            case WidgetPages.SHORTCUTS -> {
                c.drawLine(-12,-8,12,-8,p);c.drawLine(-12,0,12,0,p);c.drawLine(-12,8,12,8,p);
            }
            case WidgetPages.WALLPAPER -> {
                // A photo: frame, hills and a sun.
                c.drawRoundRect(new RectF(-13,-10,13,10),3,3,p);
                Path hills=new Path();hills.moveTo(-11,8);hills.lineTo(-4,0);hills.lineTo(1,5);hills.lineTo(5,2);hills.lineTo(11,8);
                c.drawPath(hills,p);c.drawCircle(5,-4,2.2f,p);
            }
        }
        c.restoreToCount(save); p.setStyle(Paint.Style.FILL);
    }
    private WidgetShortcutArtwork() {}
}
