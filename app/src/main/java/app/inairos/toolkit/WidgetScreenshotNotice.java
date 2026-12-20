package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Separate visual-only surface: never part of the widget frame being captured. */
final class WidgetScreenshotNotice {
    /** Called only by the ordinary app after saving, never by the headless helper. */
    static int feedbackMode(Context context){
        try {
            return WidgetScreenshotFeedback.fromSetting(android.provider.Settings.Global.getString(
                    context.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE));
        } catch (RuntimeException unavailable) {
            if(BuildConfig.DIAGNOSTICS)android.util.Log.i("INAIRWidgetShot","Animation setting unavailable: "
                    +unavailable.getClass().getSimpleName());
            return WidgetScreenshotFeedback.TEXT;
        }
    }

    static Bitmap renderFlash(int alpha){
        Bitmap bitmap=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor((Math.max(0,Math.min(WidgetScreenshotFlash.MAX_ALPHA,alpha))<<24)|0xFFFFFF);
        new Canvas(bitmap).drawCircle(208f,208f,208f,paint);
        return bitmap;
    }

    static Bitmap render(Context context,boolean saved){
        return render(context,saved?"Screenshot saved":"Couldn’t save screenshot");
    }

    /** The Pod's notice bubble with one short fixed message (screenshots, USB Camera videos). */
    static Bitmap render(Context context,String text){
        Bitmap bitmap=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xF2242D36);canvas.drawRoundRect(new RectF(65,282,351,340),18,18,paint);
        SafeBitmapText.get(context).draw(canvas,paint,text,208,317,17,PodUi.TEXT,Paint.Align.CENTER,false);
        return bitmap;
    }
    private WidgetScreenshotNotice(){}
}
