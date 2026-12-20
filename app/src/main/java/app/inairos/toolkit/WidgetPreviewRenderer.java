package app.inairos.toolkit;

import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.Xml;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import java.util.Arrays;
import org.xmlpull.v1.XmlPullParser;

/**
 * Lazy, bounded picker artwork. Never binds a widget or runs its update receiver.
 * Like launcher pickers, every preview is drawn at the widget's default cell size
 * ({@link WidgetPreviewSize}); a static preview image keeps its own shape at that width, and
 * empty transparent margins are cropped.
 * The result is a {@link Preview} that also carries the widget's cell span for the picker grid.
 */
final class WidgetPreviewRenderer {
    /** Largest bitmap side; bigger previews are drawn scaled down but keep their intrinsic size. */
    private static final int MAX_BITMAP_PX = 1200;
    /** Picker cards can show a preview a little larger than its laid-out size, so draw it sharper. */
    private static final float OVERSAMPLE = 1.5f;

    /** A rendered preview: intrinsic size is its laid-out size; {@link #spanX} × {@link #spanY} its cells. */
    static final class Preview extends BitmapDrawable {
        final int spanX, spanY;
        Preview(Resources resources, Bitmap bitmap, int[] span) {
            super(resources, bitmap);
            spanX = span[0];
            spanY = span[1];
        }
    }

    private WidgetPreviewRenderer() { }

    static Drawable registered(Context context, AppWidgetProviderInfo info) {
        if (info == null || info.provider == null) return null;
        String pkg=info.provider.getPackageName();
        int targetX=0, targetY=0;
        if (Build.VERSION.SDK_INT >= 31) { targetX=info.targetCellWidth; targetY=info.targetCellHeight; }
        // The settings manager uses the store's 160dpi context: these dimensions are logical dp.
        int[] span=WidgetPreviewSize.spans(targetX,targetY,info.minWidth,info.minHeight);
        if (Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0) {
            Drawable layout=layout(context,pkg,info.previewLayout,span);
            if (layout != null) return layout;
        }
        Drawable image;
        try { image=info.loadPreviewImage(context,0); }
        catch (RuntimeException unavailable) { return null; }
        return image == null ? null : framed(context,image,span);
    }

    static Drawable declared(Context context, String pkg, int metadataResource) {
        if (pkg == null || metadataResource == 0) return null;
        int previewLayout=0, previewImage=0, targetX=0, targetY=0;
        float minWidth=0, minHeight=0;
        Resources resources;
        try {
            resources=context.getPackageManager().getResourcesForApplication(pkg);
            XmlResourceParser xml=resources.getXml(metadataResource);
            try {
                int event=xml.getEventType();
                while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) event=xml.next();
                if (event != XmlPullParser.START_TAG || !"appwidget-provider".equals(xml.getName())) return null;
                // Compiled provider XML can omit the textual namespace even for framework
                // attributes, so read them by Android attribute ID.
                int[] wanted={android.R.attr.minWidth, android.R.attr.minHeight, android.R.attr.previewImage,
                        android.R.attr.previewLayout, android.R.attr.targetCellWidth, android.R.attr.targetCellHeight};
                int[] sorted=wanted.clone();
                Arrays.sort(sorted);
                TypedArray values=resources.obtainAttributes(Xml.asAttributeSet(xml),sorted);
                try {
                    float density=resources.getDisplayMetrics().density;
                    minWidth=values.getDimension(Arrays.binarySearch(sorted,wanted[0]),0)/density;
                    minHeight=values.getDimension(Arrays.binarySearch(sorted,wanted[1]),0)/density;
                    previewImage=values.getResourceId(Arrays.binarySearch(sorted,wanted[2]),0);
                    previewLayout=values.getResourceId(Arrays.binarySearch(sorted,wanted[3]),0);
                    targetX=values.getInt(Arrays.binarySearch(sorted,wanted[4]),0);
                    targetY=values.getInt(Arrays.binarySearch(sorted,wanted[5]),0);
                } finally { values.recycle(); }
            } finally { xml.close(); }
        } catch (Exception unavailable) { return null; }
        int[] span=WidgetPreviewSize.spans(targetX,targetY,minWidth,minHeight);
        if (Build.VERSION.SDK_INT >= 31 && previewLayout != 0) {
            Drawable layout=layout(context,pkg,previewLayout,span);
            if (layout != null) return layout;
        }
        if (previewImage != 0) try {
            Drawable image=resources.getDrawable(previewImage,context.getTheme());
            if (image != null) return framed(context,image,span);
        } catch (RuntimeException unavailable) { }
        return null;
    }

    /** The provider's preview layout laid out at the widget's full default size. */
    private static Drawable layout(Context context, String pkg, int layoutId, int[] span) {
        if (pkg == null || layoutId == 0) return null;
        Size size=size(context,span);
        try {
            FrameLayout frame=new FrameLayout(context);
            View preview=new RemoteViews(pkg,layoutId).apply(context,frame);
            frame.addView(preview);
            frame.measure(View.MeasureSpec.makeMeasureSpec(size.width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(size.height,View.MeasureSpec.EXACTLY));
            frame.layout(0,0,size.width,size.height);
            Bitmap bitmap=size.bitmap();
            Canvas canvas=new Canvas(bitmap);
            canvas.scale(size.scale,size.scale);
            frame.draw(canvas);
            return size.drawable(context,trimmed(bitmap),span);
        } catch (RuntimeException unavailable) { return null; }
    }

    /**
     * A static preview image at the widget's default width in its own shape (no letterbox, so the
     * picker card hugs the picture). A very tall picture is limited to four rows' height.
     */
    private static Drawable framed(Context context, Drawable image, int[] span) {
        Size box=size(context,span);
        int w=box.width, h=box.height;
        int iw=image.getIntrinsicWidth(), ih=image.getIntrinsicHeight();
        if (iw > 0 && ih > 0) {
            h=Math.max(1,Math.round(w*(ih/(float)iw)));
            float density=context.getResources().getDisplayMetrics().density;
            int tallest=Math.max(1,Math.round(WidgetPreviewSize.layoutSizeDp(span[0],WidgetPreviewSize.MAX_SPAN)[1]*density));
            if (h > tallest) { w=Math.max(1,Math.round(w*(tallest/(float)h))); h=tallest; }
        }
        Size size=sized(context,w,h);
        try {
            Bitmap bitmap=size.bitmap();
            image.setBounds(0,0,bitmap.getWidth(),bitmap.getHeight());
            image.draw(new Canvas(bitmap));
            return size.drawable(context,trimmed(bitmap),span);
        } catch (RuntimeException unavailable) { return image; }
    }

    /** Alpha at or below this counts as empty when cropping margins (soft haze, not content). */
    private static final int EMPTY_ALPHA = 8;

    /**
     * Crops fully transparent margins, so a picker card hugs what the preview actually shows
     * (layouts are often drawn with empty space around the widget). The content keeps its scale.
     * A preview with nothing visible keeps its full size.
     */
    static Bitmap trimmed(Bitmap bitmap) {
        int width=bitmap.getWidth(), height=bitmap.getHeight();
        int[] row=new int[width];
        // Find the first and last visible rows. The side margins can only shrink from here.
        int top=0, bottom=height-1, left;
        while (true) {
            bitmap.getPixels(row,0,width,0,top,width,1);
            left=emptyColumns(row,width,1,width,false);
            if (left < width) break;
            if (++top == height) return bitmap;
        }
        int right=emptyColumns(row,width,1,width,true);
        while (bottom > top) {
            bitmap.getPixels(row,0,width,0,bottom,width,1);
            int first=emptyColumns(row,width,1,width,false);
            if (first < width) {
                left=Math.min(left,first);
                right=emptyColumns(row,width,1,right,true);
                break;
            }
            bottom--;
        }

        // Only pixels outside the known horizontal bounds can enlarge the crop.
        // Batch both strips in the same scratch row. If two rows won't fit, one
        // full-width read costs fewer calls than fetching each edge separately.
        for (int y=top+1; y<bottom && (left>0 || right>0); ) {
            int rows=Math.min(bottom-y,width/Math.max(left,right));
            if (rows == 1) {
                bitmap.getPixels(row,0,width,0,y,width,1);
                left=emptyColumns(row,width,1,left,false);
                right=emptyColumns(row,width,1,right,true);
            } else {
                if (left > 0) {
                    bitmap.getPixels(row,0,left,0,y,left,rows);
                    left=emptyColumns(row,left,rows,left,false);
                }
                if (right > 0) {
                    bitmap.getPixels(row,0,right,width-right,y,right,rows);
                    right=emptyColumns(row,right,rows,right,true);
                }
            }
            y+=rows;
        }
        if (left == 0 && top == 0 && right == 0 && bottom == height-1) return bitmap;
        Bitmap crop=Bitmap.createBitmap(bitmap,left,top,width-left-right,bottom-top+1);
        if (crop != bitmap) bitmap.recycle();
        return crop;
    }

    /** Number of empty columns shared by these rows, up to the current margin. */
    private static int emptyColumns(int[] pixels, int stride, int rows, int margin, boolean fromRight) {
        int step=fromRight ? -1 : 1;
        for (int y=0; y<rows && margin>0; y++) {
            int index=y*stride+(fromRight ? stride-1 : 0);
            for (int x=0; x<margin; x++,index+=step) {
                if ((pixels[index]>>>24) > EMPTY_ALPHA) {
                    margin=x;
                    break;
                }
            }
        }
        return margin;
    }

    private static Size size(Context context, int[] span) {
        float density=context.getResources().getDisplayMetrics().density;
        int[] dp=WidgetPreviewSize.layoutSizeDp(span[0],span[1]);
        return sized(context,Math.max(1,Math.round(dp[0]*density)),Math.max(1,Math.round(dp[1]*density)));
    }

    private static Size sized(Context context, int width, int height) {
        DisplayMetrics metrics=context.getResources().getDisplayMetrics();
        float scale=Math.min(OVERSAMPLE,MAX_BITMAP_PX/(float)Math.max(width,height));
        return new Size(width,height,scale,metrics.densityDpi);
    }

    private static final class Size {
        final int width, height, densityDpi;
        final float scale;
        Size(int width, int height, float scale, int densityDpi) {
            this.width=width;this.height=height;this.scale=scale;this.densityDpi=densityDpi;
        }
        Bitmap bitmap() {
            return Bitmap.createBitmap(Math.max(1,Math.round(width*scale)),Math.max(1,Math.round(height*scale)),
                    Bitmap.Config.ARGB_8888);
        }
        /** Bitmap density set so the drawable still reports the full laid-out size. */
        Drawable drawable(Context context, Bitmap bitmap, int[] span) {
            bitmap.setDensity(Math.max(1,Math.round(densityDpi*scale)));
            Preview drawable=new Preview(context.getResources(),bitmap,span);
            drawable.setTargetDensity(densityDpi);
            return drawable;
        }
    }
}
