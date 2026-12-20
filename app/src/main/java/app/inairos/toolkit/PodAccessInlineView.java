package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

/** Same artwork/contact contract for the ordinary in-app Pod deck; no window launch. */
final class PodAccessInlineView extends View {
    interface Action{void accept(Object owner,long session,long revision,int action);}
    private final Action action;private final Paint paint=new Paint(3);private final Rect destination=new Rect();private final PodAccessFrame.Press press=new PodAccessFrame.Press();
    private Bitmap bitmap;private int[] targets;private Object owner;private long session,revision;
    PodAccessInlineView(Context context,Action action){super(context);this.action=action;setVisibility(GONE);}
    PodAccessInlineView(Context context){this(context,(owner,session,revision,id)->{});}
    void frame(Object owner,long session,long revision,int[] targets,byte[] png){
        Bitmap image=BitmapFactory.decodeByteArray(png,0,png.length);if(image==null)return;
        Bitmap old=bitmap;bitmap=image;this.owner=owner;this.session=session;this.revision=revision;this.targets=targets.clone();
        if(old!=null&&!old.isRecycled())old.recycle();setVisibility(VISIBLE);invalidate();
    }
    void clear(){press.cancel();setVisibility(GONE);if(bitmap!=null&&!bitmap.isRecycled())bitmap.recycle();bitmap=null;targets=null;owner=null;revision=0;}
    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(bitmap==null||bitmap.isRecycled())return;
        int size=Math.min(getWidth(),getHeight()),x=(getWidth()-size)/2,y=(getHeight()-size)/2;
        destination.set(x,y,x+size,y+size);
        // Reveal the deck's own live status row; keep action-frame revisions
        // unchanged when only battery/Wi-Fi status refreshes underneath.
        int saved=canvas.save();android.graphics.Rect header=PodStatusArtwork.HEADER;
        canvas.clipOutRect(x+header.left*size/416f,y+header.top*size/416f,
                x+header.right*size/416f,y+header.bottom*size/416f);
        canvas.drawBitmap(bitmap,null,destination,paint);canvas.restoreToCount(saved);
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        float size=Math.max(1,Math.min(getWidth(),getHeight())),x=(event.getX()-(getWidth()-size)/2)*416/size,y=(event.getY()-(getHeight()-size)/2)*416/size;
        int type=event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked();
        press.event(type,x,y,revision,targets,(token,id)->action.accept(owner,session,token,id));if(type==MotionEvent.ACTION_UP)performClick();return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
