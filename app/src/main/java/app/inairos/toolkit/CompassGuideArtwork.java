package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Orthographic Pod illustration driven by session-relative sensor rotation, not a motion trace. */
final class CompassGuideArtwork {
    private CompassGuideArtwork(){}

    static void draw(Canvas canvas,Paint stroke,CompassCalibrationFeedback.Pose pose,float cx,float cy) {
        boolean live=pose!=null;
        if(!live)pose=CompassCalibrationFeedback.Pose.IDENTITY;
        Paint.Style style=stroke.getStyle();float width=stroke.getStrokeWidth();int color=stroke.getColor();
        canvas.save();canvas.translate(cx,cy);canvas.scale(1.15f,1.15f);
        try {
            stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.4f);
            stroke.setColor(PodUi.BORDER);canvas.drawPath(body(pose,-4),stroke);
            for(float x:new float[]{-11,11})for(float y:new float[]{-17,17})
                canvas.drawLine(pose.x(x,y,-4),pose.y(x,y,-4),pose.x(x,y,0),pose.y(x,y,0),stroke);
            stroke.setColor(live?PodUi.CYAN:PodUi.SECONDARY);
            canvas.drawPath(body(pose,0),stroke);
            canvas.drawPath(oval(pose,0,16,8,9),stroke);
            canvas.drawPath(oval(pose,0,-4,2,2),stroke);
        } finally {
            canvas.restore();stroke.setStyle(style);stroke.setStrokeWidth(width);stroke.setColor(color);
        }
    }

    private static Path body(CompassCalibrationFeedback.Pose pose,float z) {
        Path path=new Path();path.moveTo(pose.x(0,28,z),pose.y(0,28,z));
        curve(path,pose,z,11,28,11,22,11,17);
        path.lineTo(pose.x(11,-17,z),pose.y(11,-17,z));
        curve(path,pose,z,11,-28,-11,-28,-11,-17);
        path.lineTo(pose.x(-11,17,z),pose.y(-11,17,z));
        curve(path,pose,z,-11,22,-11,28,0,28);
        path.close();return path;
    }
    private static void curve(Path path,CompassCalibrationFeedback.Pose p,float z,
            float x1,float y1,float x2,float y2,float x3,float y3) {
        path.cubicTo(p.x(x1,y1,z),p.y(x1,y1,z),p.x(x2,y2,z),p.y(x2,y2,z),p.x(x3,y3,z),p.y(x3,y3,z));
    }
    private static Path oval(CompassCalibrationFeedback.Pose p,float cx,float cy,float rx,float ry) {
        Path path=new Path();for(int i=0;i<=32;i++){
            double angle=i*Math.PI*2/32;float x=cx+rx*(float)Math.cos(angle),y=cy+ry*(float)Math.sin(angle);
            if(i==0)path.moveTo(p.x(x,y,0),p.y(x,y,0));else path.lineTo(p.x(x,y,0),p.y(x,y,0));
        }
        path.close();return path;
    }
}
