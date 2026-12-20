package app.inairos.toolkit;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.Drawable;

/**
 * Static orbital wallpaper with its dimming baked into two lossless WebP resources.
 * Windows up to 1920 x 1080 share the half-size bitmap. Larger windows use the
 * 3840 x 2160 bitmap. Both cover the window with the same centered crop.
 */
final class ToolkitStarfield extends Drawable {
    private static final int DIM_ALPHA=32;
    /** A window whose cover scale is at most this draws the half-size copy (at 1:1 or smaller). */
    static final float HALF_UP_TO=0.5005f;
    private static Bitmap sharedFull,sharedHalf;
    private static int pictureWidth,pictureHeight;
    private final Resources resources;
    /** The copy this window draws; chosen when its size is known. */
    private Bitmap texture;
    private final Paint image=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
    private final Paint base=new Paint(),shade=new Paint();
    private final RectF destination=new RectF();
    private final Paint singleImage=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
    private final ColorFilter singleDim=new LightingColorFilter(0xfff5f5f5,0);
    private boolean singleWindow;
    private int opacity=255;
    ToolkitStarfield(Context context){
        resources=context.getResources();size(resources);
        base.setColor(PodUi.BG);shade.setColor(Color.BLACK);shade.setAlpha(DIM_ALPHA);
        singleImage.setColorFilter(singleDim);
        ToolkitWallpaperMode.track(context,this);
    }
    /** The picture's size, read without decoding it. */
    private static synchronized void size(Resources resources){
        if(pictureWidth>0)return;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;options.inScaled=false;
        BitmapFactory.decodeResource(resources,R.drawable.toolkit_starfield,options);
        pictureWidth=options.outWidth;pictureHeight=options.outHeight;
    }
    private static Bitmap decode(Resources resources,int id){
        BitmapFactory.Options options=new BitmapFactory.Options();options.inScaled=false;options.inPreferredConfig=Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeResource(resources,id,options);
    }
    private static synchronized Bitmap full(Resources resources){
        if(sharedFull==null)sharedFull=decode(resources,R.drawable.toolkit_starfield);
        return sharedFull;
    }
    /**
     * The 1920 x 1080 copy: each pixel the average of the 2 x 2 it stands for (as the full picture drawn at half size).
     * Shipped ready-made (toolkit_starfield_half, the same pixels the scaling below gives, both pictures lossless
     * WebP), so a 1080-high window never decodes the 33 MB full picture; scaled from the full one only if it's missing.
     */
    private static synchronized Bitmap half(Resources resources){
        if(sharedHalf==null){
            Bitmap shipped=decode(resources,R.drawable.toolkit_starfield_half);
            if(shipped!=null&&shipped.getWidth()==Math.max(1,pictureWidth/2)&&shipped.getHeight()==Math.max(1,pictureHeight/2)){
                sharedHalf=shipped;
                return sharedHalf;
            }
            if(shipped!=null)shipped.recycle();
            Bitmap source=sharedFull!=null?sharedFull:decode(resources,R.drawable.toolkit_starfield);
            if(source==null)return null;
            sharedHalf=Bitmap.createScaledBitmap(source,Math.max(1,source.getWidth()/2),Math.max(1,source.getHeight()/2),true);
            if(source!=sharedFull)source.recycle();  // the full picture stays only if a bigger window needs it
        }
        return sharedHalf;
    }
    @Override protected void onBoundsChange(Rect bounds){
        destination.set(bounds);if(bounds.isEmpty()||pictureWidth<=0||pictureHeight<=0)return;
        float scale=Math.max(bounds.width()/(float)pictureWidth,bounds.height()/(float)pictureHeight);
        texture=scale<=HALF_UP_TO?half(resources):full(resources);
        float width=pictureWidth*scale,height=pictureHeight*scale;
        destination.set(bounds.exactCenterX()-width/2f,bounds.exactCenterY()-height/2f,
                bounds.exactCenterX()+width/2f,bounds.exactCenterY()+height/2f);
        if(singleWindow) updateFeather();
    }
    void setSingleWindow(boolean enabled){
        if(singleWindow==enabled)return;
        singleWindow=enabled;
        if(enabled)updateFeather();else singleImage.setShader(null);
        invalidateSelf();
    }
    private void updateFeather(){
        Rect r=getBounds();
        if(r.isEmpty()||texture==null){singleImage.setShader(null);return;}
        Shader.TileMode clamp=Shader.TileMode.CLAMP;
        BitmapShader photo=new BitmapShader(texture,clamp,clamp);
        Matrix matrix=new Matrix();
        matrix.setRectToRect(new RectF(0,0,texture.getWidth(),texture.getHeight()),destination,Matrix.ScaleToFit.FILL);
        photo.setLocalMatrix(matrix);
        // A clear outer band keeps the last pixels transparent after scaling on the external display.
        int[] fade={0x00ffffff,0x00ffffff,0x40ffffff,0xc0ffffff,-1,-1,0xc0ffffff,0x40ffffff,0x00ffffff,0x00ffffff};
        float density=resources.getDisplayMetrics().density;
        Shader horizontal=new LinearGradient(r.left,0,r.right,0,fade,
                edgeStops(Math.min(.035f,32f*density/r.width())),clamp);
        Shader vertical=new LinearGradient(0,r.top,0,r.bottom,fade,
                edgeStops(Math.min(.028f,20f*density/r.height())),clamp);
        Shader edges=new ComposeShader(horizontal,vertical,PorterDuff.Mode.DST_IN);
        singleImage.setShader(new ComposeShader(photo,edges,PorterDuff.Mode.DST_IN));
    }
    private static float[] edgeStops(float band){
        return new float[]{0,band*.06f,band*.30f,band*.68f,band,1-band,
                1-band*.68f,1-band*.30f,1-band*.06f,1};
    }
    @Override public void draw(Canvas canvas){
        Rect bounds=getBounds();if(bounds.isEmpty()||opacity==0)return;
        if(singleWindow && singleImage.getShader()!=null){canvas.drawRect(bounds,singleImage);return;}
        int save=canvas.save();canvas.clipRect(bounds);canvas.drawRect(bounds,base);
        if(texture!=null){canvas.drawBitmap(texture,null,destination,image);canvas.drawRect(bounds,shade);}
        canvas.restoreToCount(save);
    }
    @Override public void setAlpha(int value){int next=Math.max(0,Math.min(255,value));if(next==opacity)return;
        opacity=next;singleImage.setAlpha(next);base.setAlpha(next);image.setAlpha(next);shade.setAlpha(DIM_ALPHA*next/255);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){image.setColorFilter(filter);
        singleImage.setColorFilter(filter==null?singleDim:filter);invalidateSelf();}
    @Override public int getOpacity(){return !singleWindow&&opacity==255?PixelFormat.OPAQUE:PixelFormat.TRANSLUCENT;}
}
