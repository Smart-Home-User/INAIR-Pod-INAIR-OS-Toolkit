package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Explicit physical-output geometry; never use this to reinterpret a logical app surface. */
final class PhysicalFeedbackPlacement {
    enum Layout { TWO_D, FULL_SBS, HALF_SBS }
    enum Anchor { CENTER, DRAW_PREVIEW, DISTANCE_SLIDER }

    /** Bitmap-local pixels map to output pixels as (x + pixelX*scaleX, y + pixelY*scaleY). */
    record Placement(float x,float y,float scaleX,float scaleY) { }

    /**
     * The caller must verify the active output layout; dimensions are not stereo evidence.
     * Full SBS has two undistorted eye viewports. Half SBS packs each eye at half its
     * intended horizontal width, so each bitmap is precompressed only on X. Identical
     * eye-local centers produce zero disparity when the output is interpreted that way.
     * Unknown layout/invalid dimensions produce no drawable placements.
     */
    static List<Placement> place(int bitmapWidth,int bitmapHeight,int outputWidth,int outputHeight,
            Layout layout) {
        return place(bitmapWidth,bitmapHeight,outputWidth,outputHeight,layout,false);
    }

    static List<Placement> place(int bitmapWidth,int bitmapHeight,int outputWidth,int outputHeight,
            Layout layout, boolean drawPreview) {
        return place(bitmapWidth,bitmapHeight,outputWidth,outputHeight,layout,
                drawPreview?Anchor.DRAW_PREVIEW:Anchor.CENTER);
    }

    static List<Placement> place(int bitmapWidth,int bitmapHeight,int outputWidth,int outputHeight,
            Layout layout,Anchor anchor) {
        if(layout==null||bitmapWidth<=0||bitmapHeight<=0||outputWidth<=0||outputHeight<=0
                ||layout!=Layout.TWO_D&&outputWidth<2)return Collections.emptyList();
        int eyes=layout==Layout.TWO_D?1:2;
        double eyeWidth=outputWidth/(double)eyes;
        double compression=layout==Layout.HALF_SBS?.5:1.0;
        int referenceWidth=(int)Math.ceil(eyeWidth/compression);
        double preferred=PopupSizing.feedback(bitmapWidth,bitmapHeight,referenceWidth,outputHeight);
        // Measure the safe inset in physical eye pixels, including for half-SBS output.
        double margin=Math.min(eyeWidth,outputHeight)*.06;
        double scale=Math.min(preferred,Math.min(
                (eyeWidth-2*margin)/(bitmapWidth*compression),
                (outputHeight-2*margin)/bitmapHeight));
        double sx=scale*compression,sy=scale;
        double localX=(eyeWidth-bitmapWidth*sx)/2;
        double y=(outputHeight-bitmapHeight*sy)/2;
        if (anchor!=Anchor.CENTER) {
            // Work in the uncompressed eye viewport, then pack X for half-SBS like the main gesture popup.
            double inset=Math.min(referenceWidth,outputHeight)*.035;
            double height=anchor==Anchor.DRAW_PREVIEW?.25:.13;
            double width=anchor==Anchor.DRAW_PREVIEW?.32:.25;
            sy=Math.min(outputHeight*height/bitmapHeight,referenceWidth*width/bitmapWidth);
            sx=sy*compression;
            localX=eyeWidth-(inset*compression+bitmapWidth*sx);
            y=outputHeight-inset-bitmapHeight*sy;
        }
        List<Placement> result=new ArrayList<>(eyes);
        for(int eye=0;eye<eyes;eye++)result.add(new Placement(
                (float)(eye*eyeWidth+localX),(float)y,(float)sx,(float)sy));
        return Collections.unmodifiableList(result);
    }
}
