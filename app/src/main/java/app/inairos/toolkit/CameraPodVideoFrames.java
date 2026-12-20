package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import java.nio.ByteBuffer;

/** Cached Pod artwork in YUV420, with only its circular screen replaced by each camera frame. */
final class CameraPodVideoFrames implements CameraRecorder.Frames {
    private static final int W = CameraPodFrame.VIDEO_WIDTH, H = CameraPodFrame.VIDEO_HEIGHT;
    private final CameraRecorder.Frames source;
    private final int side, turns;
    private final ByteBuffer cameraY, cameraU, cameraV;
    private final byte[] baseY = new byte[W*H], baseU = new byte[W*H/4], baseV = new byte[W*H/4];
    private final int[] left = new int[H], right = new int[H], uvLeft = new int[H/2], uvRight = new int[H/2];
    private final int[] sourceX = new int[W], sourceY = new int[H], sourceUvX = new int[W/2], sourceUvY = new int[H/2];
    // Pixels the picture's round edge passes through, and how much of each it covers out of 256.
    private final int[] edge, covered;
    // Frames ownership is serialized by CameraRecorder: copy, then release last on its worker.
    // A start failure releases before the recorder thread begins; never free a tap during copy.
    private boolean released;

    CameraPodVideoFrames(Context context, CameraRecorder.Frames source, int side) {
        this(context, source, side, 0);
    }

    CameraPodVideoFrames(Context context, CameraRecorder.Frames source, int side, int turns) {
        this.turns = turns;
        if (source == null || side < 16 || side > CameraPodFrame.SCREEN_SIDE || (side & 1) != 0)
            throw new IllegalArgumentException("Invalid camera frame");
        this.source = source; this.side = side;
        cameraY = ByteBuffer.allocateDirect(side*side);
        cameraU = ByteBuffer.allocateDirect(side*side/4); cameraV = ByteBuffer.allocateDirect(side*side/4);
        Bitmap template = CameraPodFrame.videoTemplate(context);
        try {
            int[] pixels = new int[W*H]; template.getPixels(pixels,0,W,0,0,W,H);
            for (int i=0;i<pixels.length;i++) baseY[i]=(byte)y(pixels[i]);
            for (int row=0;row<H/2;row++) for (int col=0;col<W/2;col++) {
                int at=row*2*W+col*2;
                int r=0,g=0,b=0;
                for (int dy=0;dy<2;dy++) for (int dx=0;dx<2;dx++) {
                    int c=pixels[at+dy*W+dx]; r+=(c>>16)&255;g+=(c>>8)&255;b+=c&255;
                }
                r=(r+2)/4;g=(g+2)/4;b=(b+2)/4;
                baseU[row*(W/2)+col]=(byte)(((-38*r-74*g+112*b+128)>>8)+128);
                baseV[row*(W/2)+col]=(byte)(((112*r-94*g-18*b+128)>>8)+128);
            }
        } finally { template.recycle(); }
        float cx=CameraPodFrame.VIDEO_LEFT+PodScreenshotFrame.SCREEN_X;
        float cy=CameraPodFrame.VIDEO_TOP+PodScreenshotFrame.SCREEN_Y;
        // The camera's round edge (darkened by the tap) spreads past the display's circle, so only the circle's edge shows.
        float radius=PodScreenshotFrame.DISPLAY_RADIUS, reach=PodScreenshotFrame.PICTURE_RADIUS;
        for (int row=0;row<H;row++) {
            span(row+.5f,cx,cy,radius,left,right,row,1);
            sourceY[row]=sample(row+.5f,cy-reach,reach*2,side);
        }
        for (int col=0;col<W;col++) sourceX[col]=sample(col+.5f,cx-reach,reach*2,side);
        int[] at=new int[W*8], part=new int[at.length];
        int edges=0;
        for (int row=0;row<H;row++) for (int col=0;col<W;col++) {
            double inside=radius+.5-Math.hypot(col+.5-cx,row+.5-cy);
            if (inside>0 && inside<1) { at[edges]=row*W+col;part[edges++]=(int)(inside*256); }
        }
        edge=java.util.Arrays.copyOf(at,edges);covered=java.util.Arrays.copyOf(part,edges);
        for (int row=0;row<H/2;row++) {
            span(row*2+1f,cx,cy,radius,uvLeft,uvRight,row,2);
            sourceUvY[row]=sample(row*2+1f,cy-reach,reach*2,side/2);
        }
        for (int col=0;col<W/2;col++) sourceUvX[col]=sample(col*2+1f,cx-reach,reach*2,side/2);
    }
    private static int y(int c) {
        return ((66*((c>>16)&255)+129*((c>>8)&255)+25*(c&255)+128)>>8)+16;
    }
    private static int sample(float position,float origin,float length,int size) {
        return Math.max(0,Math.min(size-1,(int)((position-origin)*size/length)));
    }
    private static void span(float y,float cx,float cy,float radius,int[] starts,int[] ends,int row,int step) {
        double squared=radius*radius-(y-cy)*(y-cy);
        if (squared<=0) { starts[row]=0;ends[row]=-1;return; }
        double half=Math.sqrt(squared), offset=step/2.0;
        starts[row]=Math.max(0,(int)Math.ceil((cx-half-offset)/step));
        ends[row]=Math.min(CameraPodFrame.VIDEO_WIDTH/step-1,(int)Math.floor((cx+half-offset)/step));
    }
    static boolean fits(ByteBuffer b,int width,int height,int row,int pixel) {
        return b!=null && !b.isReadOnly() && row>0 && pixel>0
                && row>=(long)(width-1)*pixel+1
                && (long)(height-1)*row+(long)(width-1)*pixel+1<=b.remaining();
    }
    private static void background(ByteBuffer b,byte[] data,int width,int height,int row,int pixel) {
        int base=b.position();
        if (pixel==1) {
            ByteBuffer out=b.duplicate();
            for (int y=0;y<height;y++) {out.position(base+y*row);out.put(data,y*width,width);}
        } else for (int y=0;y<height;y++) for (int x=0;x<width;x++) b.put(base+y*row+x*pixel,data[y*width+x]);
    }
    // Rotate only the camera pixels inside the upright Pod artwork, including the blended edge.
    private int sensor(int x,int y,int size) {
        return switch (turns) {
            case 1 -> x*size + size-1-y;
            case 2 -> (size-1-y)*size + size-1-x;
            case 3 -> (size-1-x)*size + y;
            default -> y*size+x;
        };
    }

    @Override public int copy(int last,int timeoutMs,ByteBuffer y,int yRow,ByteBuffer u,ByteBuffer v,int uvRow,int uvPixel) {
        if (released) return -1;
        if (!fits(y,W,H,yRow,1) || !fits(u,W/2,H/2,uvRow,uvPixel) || !fits(v,W/2,H/2,uvRow,uvPixel)
                || (uvPixel!=1 && uvPixel!=2)) return -2;
        cameraY.clear();cameraU.clear();cameraV.clear();
        int result=source.copy(last,timeoutMs,cameraY,side,cameraU,cameraV,side/2,1);
        if (result<=0) return result;
        background(y,baseY,W,H,yRow,1);background(u,baseU,W/2,H/2,uvRow,uvPixel);background(v,baseV,W/2,H/2,uvRow,uvPixel);
        int yBase=y.position(),uBase=u.position(),vBase=v.position();
        for (int row=0;row<H;row++) for (int col=left[row];col<=right[row];col++)
            y.put(yBase+row*yRow+col,cameraY.get(sensor(sourceX[col],sourceY[row],side)));
        for (int i=0;i<edge.length;i++) {
            int row=edge[i]/W,col=edge[i]%W,picture=cameraY.get(sensor(sourceX[col],sourceY[row],side))&255;
            y.put(yBase+row*yRow+col,(byte)((picture*covered[i]+(baseY[edge[i]]&255)*(256-covered[i]))>>8));
        }
        for (int row=0;row<H/2;row++) for (int col=uvLeft[row];col<=uvRight[row];col++) {
            int input=sensor(sourceUvX[col],sourceUvY[row],side/2),output=row*uvRow+col*uvPixel;
            u.put(uBase+output,cameraU.get(input));v.put(vBase+output,cameraV.get(input));
        }
        return result;
    }
    @Override public void release() { if (!released) {released=true;source.release();} }
}
