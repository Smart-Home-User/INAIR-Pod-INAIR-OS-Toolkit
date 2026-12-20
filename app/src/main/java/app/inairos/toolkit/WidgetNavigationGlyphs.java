package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Shared, bounded widget controls and navigation glyphs. */
final class WidgetNavigationGlyphs {
    // Mirror the close icon's outer stroked edge at x327.5 in the416px frame.
    static final float MENU_INK_LEFT = 88.5f;

    /** Six broad, flat-ended cog teeth and the hub used by Widget Deck settings. */
    static void settingsGear(Path outline,Path hub) {
        for(int i=0;i<6;i++){
            double a=Math.toRadians(-90+i*60),nx=Math.cos(a),ny=Math.sin(a),tx=-ny,ty=nx;
            double[][] points={{-30,7.6},{-19,7.6},{0,0},{1,0},{19,7.6},{30,7.6}};
            for(int j=0;j<points.length;j++){
                float x,y;
                if(j==2||j==3){double side=j==2?-2.2:2.2;x=12+(float)(nx*10+tx*side);y=12+(float)(ny*10+ty*side);}
                else{double angle=a+Math.toRadians(points[j][0]);x=12+(float)(Math.cos(angle)*points[j][1]);y=12+(float)(Math.sin(angle)*points[j][1]);}
                if(i==0&&j==0)outline.moveTo(x,y);else outline.lineTo(x,y);
            }
        }
        outline.close();hub.addCircle(12,12,3.3f,Path.Direction.CW);
    }

    /** The same gear the Bluetooth page draws (outline + hub, 1.9 stroke in 24-unit space), {@code size} px across. */
    static void drawSettingsGear(Canvas canvas, Paint paint, float x, float y, int color, float size) {
        Path outline = new Path(), hub = new Path();
        settingsGear(outline, hub);
        Paint.Style style = paint.getStyle();
        float width = paint.getStrokeWidth();
        Paint.Join join = paint.getStrokeJoin();
        int previous = paint.getColor();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.9f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
        float unit = size / 24f;
        canvas.save();
        canvas.translate(x - 12f * unit, y - 12f * unit);
        canvas.scale(unit, unit);
        canvas.drawPath(outline, paint);
        canvas.drawPath(hub, paint);
        canvas.restore();
        paint.setStyle(style);
        paint.setStrokeWidth(width);
        paint.setStrokeJoin(join);
        paint.setColor(previous);
    }

    static void drawMenuLabel(Canvas canvas, Paint paint, SafeBitmapText font, int color) {
        String label = "Menu";
        float size = 15f;
        float x = MENU_INK_LEFT - font.bounds(label, size, false).left;
        font.draw(canvas, paint, label, x, 60f, size, color, Paint.Align.LEFT, false);
    }

    private static final Path RETURN = createReturn();
    private static Path createReturn() {
        Path path = new Path();
        path.moveTo(-4f, 6f);
        path.lineTo(1f, 6f);
        path.cubicTo(9f, 6f, 9f, -3f, 1f, -3f);
        path.lineTo(-6f, -3f);
        path.moveTo(-2f, -7f);
        path.lineTo(-6f, -3f);
        path.lineTo(-2f, 1f);
        return path;
    }
    static void drawReturn(Canvas canvas, Paint paint, float x, float y) {
        canvas.save();
        canvas.translate(x, y);
        canvas.drawPath(RETURN, paint);
        canvas.restore();
    }
    private static final Path BACK = createBack();
    private static Path createBack() {
        Path path=new Path();
        path.moveTo(4f,-8f);path.lineTo(-4f,0f);path.lineTo(4f,8f);
        return path;
    }
    static void drawBackChevron(Canvas canvas,Paint paint,float x,float y) {
        canvas.save();canvas.translate(x,y);canvas.drawPath(BACK,paint);canvas.restore();
    }
    private static final Path PREVIOUS = chevron(-1), NEXT = chevron(1);
    private static Path chevron(int direction) {
        float x=direction<0?SketchNavigation.LEFT_X:SketchNavigation.RIGHT_X;
        Path path=new Path();
        path.moveTo(x-direction*SketchNavigation.CHEVRON_HALF_WIDTH,SketchNavigation.Y-SketchNavigation.CHEVRON_HALF_HEIGHT);
        path.lineTo(x+direction*SketchNavigation.CHEVRON_HALF_WIDTH,SketchNavigation.Y);
        path.lineTo(x-direction*SketchNavigation.CHEVRON_HALF_WIDTH,SketchNavigation.Y+SketchNavigation.CHEVRON_HALF_HEIGHT);
        return path;
    }

    /** Smooth bundled glyphs remain identical and font-safe in app, Shizuku and root. */
    static void drawDeckFooter(Context context,Canvas canvas,Paint paint,int position,int count) {
        // Keep the protected footer touch area, but draw no navigation for a lone widget.
        if(count<2)return;
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.2f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(PodUi.SECONDARY);
        canvas.drawPath(PREVIOUS,paint);canvas.drawPath(NEXT,paint);
        String label=SketchNavigation.label(position,count);
        SafeBitmapText text=SafeBitmapText.get(context);
        float baseline=SketchNavigation.Y-text.bounds(label,SketchNavigation.TEXT_SIZE,false).centerY();
        text.draw(canvas,paint,label,SketchNavigation.CENTER,baseline,SketchNavigation.TEXT_SIZE,
                PodUi.SECONDARY,Paint.Align.CENTER,false);
    }
    private WidgetNavigationGlyphs() { }
}
