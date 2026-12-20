package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

/** Brief loading state only; the selected profile is opened without an extra tap. */
final class PodAccessEntry {
    static int actionAt(float x,float y){
        return 0;
    }
    static void draw(Context context,Canvas c){
        Paint p=new Paint(3);SafeBitmapText t=SafeBitmapText.get(context);
        // Same heading place as the controls page it opens, so the title does not jump when it loads.
        t.draw(c,p,"Shizuku & Root",208,WidgetPages.TITLE_BASELINE,WidgetPages.TITLE_SIZE,PodUi.TEXT,Paint.Align.CENTER,true);
        t.draw(c,p,"Loading controls…",208,214,16,PodUi.SECONDARY,Paint.Align.CENTER,false);
    }
    private PodAccessEntry(){}
}
