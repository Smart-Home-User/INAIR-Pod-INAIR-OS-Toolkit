package app.inairos.toolkit;
import android.content.Context;
import android.graphics.*;
import android.view.View;
/** Read-only render of the actual Pod utility; never captures a display. */
final class UtilitiesLivePreview extends View {
    private Bitmap bitmap;private final Paint paint=new Paint(3);
    private final PreviewCircle circle = new PreviewCircle();
    UtilitiesLivePreview(Context context){super(context);setContentDescription("Live Pod utility preview. Controls are beside the preview.");setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
    void show(PodWidgetDeckActivity.DeckState state){Bitmap next=PodWidgetDeckActivity.renderPageBitmap(getContext(),null,"",state,3);Bitmap old=bitmap;bitmap=next;if(old!=null)old.recycle();invalidate();}
    void release(){if(bitmap!=null)bitmap.recycle();bitmap=null;invalidate();}
    @Override protected void onMeasure(int w,int h){int size=Math.min(MeasureSpec.getSize(w),PodUi.dp(getContext(),440));if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED)size=Math.min(size,MeasureSpec.getSize(h));setMeasuredDimension(size,size);}
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        circle.resize(w, h, w / 2f - 2);
    }
    @Override protected void onDraw(Canvas canvas) {
        circle.draw(canvas, bitmap, paint, PodUi.dp(getContext(), 1));
    }
    @Override protected void onDetachedFromWindow(){release();super.onDetachedFromWindow();}
}
