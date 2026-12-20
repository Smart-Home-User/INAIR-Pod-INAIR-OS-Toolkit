package app.inairos.toolkit;

import android.graphics.*;

/** The raised keys on the Pod's remote pages. Font-free, so the privileged Pod layer can draw a pressed key too. */
final class PodKeyArtwork {
    static final int GLYPH=0xffeff3f5, GLYPH_OFF=0xff59656d, PLAY=0xfff5f7fa;
    private static final int OFF=0xff13191e, OFF_EDGE=0xff252e35;
    private static final int[] BEVEL={0xff7f97a6,0xff3a4a56,0xff141b21}, FACE={0xff33414c,0xff232e37,0xff1a232b};
    private static final int[] HELD_BEVEL={0xff65e6ff,0xff3fa6bb,0xff1d4453}, HELD_FACE={0xff235061,0xff204a59,0xff1d4453};
    private static final int[] BLUE_RIM={0xffb4cbd8,0xff5d7c8d,0xff1d2f3a}, BLUE_HELD_RIM={0xffd8f7ff,0xff7fc3d6,0xff2b5566};
    private static final int[] BLUE_FACE={0xff284352,0xff3b5d70,0xff4a6f83}, BLUE_HELD={0xff3a6073,0xff4f7b90,0xff6190a6};
    private static final int[] RING_RIM={0xff8299a8,0xff3c4c57,0xff151c22}, RING_FACE={0xff34424d,0xff242f38,0xff182028};
    private static final int[] WELL={0xff0a0f13,0xff121a20,0xff3e4f5b};
    static final float PAD_X=208f, PAD_Y=263f, PAD_RADIUS=92f, PAD_WELL=43.5f, PAD_SELECT=36f;
    private static final float PAD_ARROW=(PAD_RADIUS+PAD_WELL)/2f+1f;
    private PodKeyArtwork(){}

    private static Paint fill(int color){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);p.setColor(color);return p;
    }
    private static Paint down(float half,int[] colors,float middle){
        Paint p=fill(Color.WHITE);
        p.setShader(new LinearGradient(0,-half,0,half,colors,new float[]{0f,middle,1f},Shader.TileMode.CLAMP));return p;
    }
    private static Paint shadow(int alpha,float blur){
        Paint p=fill(alpha<<24);p.setMaskFilter(new BlurMaskFilter(blur*1.6f,BlurMaskFilter.Blur.NORMAL));return p;
    }
    static Paint line(int color,float width){
        Paint p=fill(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);return p;
    }
    private static void off(Canvas c,float w,float h){
        float r=Math.min(w,h)/2f;
        c.drawRoundRect(-w/2,-h/2,w/2,h/2,r,r,fill(OFF));
        c.drawRoundRect(-w/2+.5f,-h/2+.5f,w/2-.5f,h/2-.5f,r-.5f,r-.5f,line(OFF_EDGE,1f));
    }

    /** Graphite key with a soft seat, a bevel that catches light at the top, and a satin face. */
    static void key(Canvas c,float x,float y,float w,float h,boolean enabled,boolean held){
        int saved=c.save();c.translate(x,y);
        if(!enabled)off(c,w,h);
        else{
            float r=Math.min(w,h)/2f,k=1.5f;
            if(!held)c.drawRoundRect(-w/2,-h/2+2.4f,w/2,h/2+2.4f,r,r,shadow(0x9a,2.2f));
            c.drawRoundRect(-w/2,-h/2,w/2,h/2,r,r,down(h/2,held?HELD_BEVEL:BEVEL,.42f));
            c.drawRoundRect(-w/2+k,-h/2+k,w/2-k,h/2-k,r-k,r-k,down(h/2,held?HELD_FACE:FACE,.5f));
        }
        c.restoreToCount(saved);
    }
    static void key(Canvas c,float x,float y,float size,boolean enabled){key(c,x,y,size,size,enabled,false);}
    /** The same key with a corner radius of its own (a rounded square rather than a capsule). */
    static void key(Canvas c,float x,float y,float w,float h,float radius,boolean enabled){
        int saved=c.save();c.translate(x,y);
        float r=Math.min(radius,Math.min(w,h)/2f),k=1.5f;
        if(!enabled){
            c.drawRoundRect(-w/2,-h/2,w/2,h/2,r,r,fill(OFF));
            c.drawRoundRect(-w/2+.5f,-h/2+.5f,w/2-.5f,h/2-.5f,r-.5f,r-.5f,line(OFF_EDGE,1f));
        }else{
            c.drawRoundRect(-w/2,-h/2+2.4f,w/2,h/2+2.4f,r,r,shadow(0x9a,2.2f));
            c.drawRoundRect(-w/2,-h/2,w/2,h/2,r,r,down(h/2,BEVEL,.42f));
            c.drawRoundRect(-w/2+k,-h/2+k,w/2-k,h/2-k,r-k,r-k,down(h/2,FACE,.5f));
        }
        c.restoreToCount(saved);
    }

    /** The upper or lower part of a split key: round at its outer end and nearly square toward the middle. */
    static void part(Canvas c,float x,float y,float w,float h,boolean upper,boolean enabled){
        int saved=c.save();c.translate(x,y);
        if(!enabled){
            c.drawPath(part(w,h,0,upper),fill(OFF));
            c.drawPath(part(w,h,.5f,upper),line(OFF_EDGE,1f));
        }else{
            c.save();c.translate(0,2.4f);c.drawPath(part(w,h,0,upper),shadow(0x9a,2.2f));c.restore();
            c.drawPath(part(w,h,0,upper),down(h/2,BEVEL,.42f));
            c.drawPath(part(w,h,1.5f,upper),down(h/2,FACE,.5f));
        }
        c.restoreToCount(saved);
    }
    private static Path part(float w,float h,float inset,boolean upper){
        float outer=w/2-inset,inner=9-inset,top=upper?outer:inner,bottom=upper?inner:outer;
        Path shape=new Path();
        shape.addRoundRect(inset-w/2,inset-h/2,w/2-inset,h/2-inset,
                new float[]{top,top,top,top,bottom,bottom,bottom,bottom},Path.Direction.CW);
        return shape;
    }

    /** Dished blue key for the main action: round when w equals h, otherwise a capsule. */
    static void blue(Canvas c,float x,float y,float w,float h,boolean enabled,boolean held){
        int saved=c.save();c.translate(x,y);
        if(!enabled)off(c,w,h);
        else{
            float r=h/2f,k=1.6f;
            if(!held)c.drawRoundRect(-w/2,-r+2.3f,w/2,r+2.3f,r,r,shadow(0xa0,2.3f));
            Paint rim=fill(Color.WHITE);
            rim.setShader(new LinearGradient(-r*.4f,-r,r*.4f,r,held?BLUE_HELD_RIM:BLUE_RIM,new float[]{0f,.4f,1f},Shader.TileMode.CLAMP));
            c.drawRoundRect(-w/2,-r,w/2,r,r,r,rim);
            c.drawRoundRect(-w/2+k,-r+k,w/2-k,r-k,r-k,r-k,face(w,r,held));
        }
        c.restoreToCount(saved);
    }
    private static Paint face(float w,float r,boolean held){
        int[] colors=held?BLUE_HELD:BLUE_FACE;
        if(w>2*r)return down(r,colors,.55f);
        Paint p=fill(Color.WHITE);
        p.setShader(new RadialGradient(r*.1f,r*1.05f,r*2.1f,new int[]{colors[2]+0x030405,colors[1],colors[0]},
                new float[]{0f,.5f,1f},Shader.TileMode.CLAMP));
        return p;
    }

    /** One ring for the four directions around Select. */
    static void pad(Canvas c,boolean enabled,boolean select){
        int saved=c.save();c.translate(PAD_X,PAD_Y);
        if(enabled){
            c.drawCircle(0,3,PAD_RADIUS,shadow(0xa0,3f));
            c.drawCircle(0,0,PAD_RADIUS,down(PAD_RADIUS,RING_RIM,.42f));
            c.drawCircle(0,0,PAD_RADIUS-1.5f,down(PAD_RADIUS,RING_FACE,.5f));
            c.drawCircle(0,0,PAD_WELL,down(PAD_WELL,WELL,.6f));
        }else off(c,2*PAD_RADIUS,2*PAD_RADIUS);
        c.drawCircle(0,0,PAD_WELL-1.3f,fill(0xff0c1116));
        c.restoreToCount(saved);
        blue(c,PAD_X,PAD_Y,2*PAD_SELECT,2*PAD_SELECT,select,false);
    }
    static void padArrow(Canvas c,int degrees,int color,float width){
        int saved=c.save();c.translate(PAD_X,PAD_Y);c.rotate(degrees);
        chevron(c,0,-PAD_ARROW,0,1.42f,color,width);
        c.restoreToCount(saved);
    }
    static void chevron(Canvas c,float x,float y,int degrees,float scale,int color,float width){
        int saved=c.save();c.translate(x,y);c.rotate(degrees);c.scale(scale,scale);
        Path mark=new Path();mark.moveTo(-6,3);mark.lineTo(0,-3);mark.lineTo(6,3);
        c.drawPath(mark,line(color,width));c.restoreToCount(saved);
    }

    /** A triangle with softened corners. */
    static void triangle(Canvas c,int color,float x1,float y1,float x2,float y2,float x3,float y3){
        Path mark=new Path();mark.moveTo(x1,y1);mark.lineTo(x2,y2);mark.lineTo(x3,y3);mark.close();
        c.drawPath(mark,fill(color));c.drawPath(mark,line(color,1.6f));
    }
    static void bar(Canvas c,int color,float x,float y,float w,float h){
        c.drawRoundRect(x-w/2,y-h/2,x+w/2,y+h/2,w/2,w/2,fill(color));
    }
}
