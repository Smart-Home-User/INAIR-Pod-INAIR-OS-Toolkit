package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** Plain helper-owned view: no PhoneWindow or app-identity Settings provider calls. */
final class PreviousWindowPrompt extends View {
    private final Runnable keep, close;
    private final java.util.List<String> nameLines;
    private final Bitmap appIcon;
    private final RectF iconBox=new RectF();
    private final float warningY, nameX;
    private final String closeLabel;
    private final android.graphics.Shader background;
    private final DisplayModePanel renderer;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF card=new RectF(0,0,560,264);
    private final RectF keepBox=new RectF(24,192,274,240), closeBox=new RectF(286,192,536,240);
    private float scale=1, left, top;
    private int hovered=-1, pressed=-1;
    private Runnable redraw;
    PreviousWindowPrompt(Context context,String label,String packageName,Runnable keep,Runnable close,DisplayModePanel renderer) {
        super(context); this.keep=keep; this.close=close;
        this.renderer=renderer;
        String name=label==null || label.isBlank() ? "previous window" : label;
        appIcon=loadAppIcon(context,packageName);
        float iconX=32+renderer.measureTextWidth("Close",24,true)+7;
        iconBox.set(iconX,21,iconX+30,51);
        nameX=appIcon==null ? iconX : iconBox.right+7;
        nameLines=PromptAppName.lines(name+"?",card.right-32-nameX,s -> renderer.measureTextWidth(s,24,true));
        warningY=45+(nameLines.size()-1)*29+30;
        float buttonsY=warningY+48;
        String closeName="Close "+name;
        closeLabel=renderer.measureTextWidth(closeName,19,true)<=card.width()-80 ? closeName : "Close window";
        if(renderer.measureTextWidth(closeLabel,19,true)>closeBox.width()-32) {
            keepBox.set(24,buttonsY,536,buttonsY+52);
            closeBox.set(24,keepBox.bottom+10,536,keepBox.bottom+62);
        } else {
            keepBox.set(24,buttonsY,274,buttonsY+52);
            closeBox.set(286,buttonsY,536,buttonsY+52);
        }
        card.bottom=closeBox.bottom+24;
        background=WindowPromptStyle.background(card.top,card.bottom);
        setContentDescription("Close "+name+"? Unsaved work may be lost. Keep open or "+closeLabel
                +". No response keeps the window open.");
        setClickable(true);
        setBackgroundColor(0x01000000);
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        layoutPopup(w,h);
    }
    private void layoutPopup(int w,int h) {
        scale=PreviousWindowPromptLayout.scale(w,h,card.height());
        left=Math.round((w-card.width()*scale)/2); top=Math.round((h-card.height()*scale)/2);
    }
    @Override protected void onDraw(Canvas c) {
        drawPopup(c,getWidth(),getHeight());
    }
    void drawPopup(Canvas c,int width,int height) {
        layoutPopup(width,height);
        c.save(); c.translate(left,top); c.scale(scale,scale);
        paint.setStyle(Paint.Style.FILL); paint.setColor(0xFFFFFFFF); paint.setShader(background);
        c.drawRoundRect(card,22,22,paint); paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1f); paint.setColor(WindowPromptStyle.PANEL_BORDER);
        c.drawRoundRect(card,22,22,paint); paint.setStyle(Paint.Style.FILL);
        renderer.drawPromptText(c,paint,"Close",32,45,24,PodUi.TEXT,Paint.Align.LEFT,true);
        if(appIcon!=null) {
            paint.setColor(0xFFFFFFFF); paint.setFilterBitmap(true);
            c.drawBitmap(appIcon,null,iconBox,paint);
        }
        for(int i=0;i<nameLines.size();i++)
            renderer.drawPromptText(c,paint,nameLines.get(i),nameX,45+i*29,24,PodUi.TEXT,Paint.Align.LEFT,true);
        renderer.drawPromptText(c,paint,"Unsaved work may be lost.",32,warningY,18,PodUi.SECONDARY,Paint.Align.LEFT,false);
        renderer.drawPromptText(c,paint,"No response keeps the window open.",32,warningY+23,16,PodUi.SECONDARY,Paint.Align.LEFT,false);
        button(c,keepBox,"Keep open",0); button(c,closeBox,closeLabel,1);
        c.restore();
    }
    void setRedraw(Runnable value) { redraw=value; }
    boolean containsPointer(float x,float y,int width,int height) {
        layoutPopup(width,height);
        return Float.isFinite(x)&&Float.isFinite(y)&&card.contains((x-left)/scale,(y-top)/scale);
    }
    @Override public void invalidate() {
        super.invalidate();
        if(redraw!=null)redraw.run();
    }
    boolean pointer(MotionEvent event,int width,int height) {
        layoutPopup(width,height);
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_HOVER_ENTER || action==MotionEvent.ACTION_HOVER_MOVE
                || action==MotionEvent.ACTION_HOVER_EXIT) return onHoverEvent(event);
        if(action==MotionEvent.ACTION_BUTTON_PRESS || action==MotionEvent.ACTION_BUTTON_RELEASE) {
            MotionEvent normalized=MotionEvent.obtain(event);
            try {
                normalized.setAction(action==MotionEvent.ACTION_BUTTON_PRESS
                        ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP);
                return onTouchEvent(normalized);
            } finally { normalized.recycle(); }
        }
        return onTouchEvent(event);
    }
    void cancelContact() { hovered=-1;pressed=-1; }
    void release() {
        redraw=null;cancelContact();
        if(appIcon!=null&&!appIcon.isRecycled())appIcon.recycle();
    }
    static Bitmap loadAppIcon(Context context,String packageName) {
        Bitmap bitmap=null;
        try {
            Drawable drawable=context.getPackageManager().getApplicationIcon(packageName);
            bitmap=Bitmap.createBitmap(144,144,Bitmap.Config.ARGB_8888);
            int w=Math.max(1,drawable.getIntrinsicWidth()), h=Math.max(1,drawable.getIntrinsicHeight());
            float fit=144f/Math.max(w,h);
            int dw=Math.max(1,Math.round(w*fit)), dh=Math.max(1,Math.round(h*fit));
            drawable.setBounds((144-dw)/2,(144-dh)/2,(144+dw)/2,(144+dh)/2);
            drawable.draw(new Canvas(bitmap));
            return bitmap;
        } catch(android.content.pm.PackageManager.NameNotFoundException | RuntimeException failure) {
            if(bitmap!=null) bitmap.recycle();
            return null;
        }
    }
    private void button(Canvas c,RectF box,String text,int index) {
        boolean highlighted=hovered==index || pressed==index;
        boolean safe=index==0;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(safe ? (highlighted ? 0xff2e4b6c : WindowPromptStyle.ACTIVE)
                : highlighted ? WindowPromptStyle.CLOSE_ACTIVE : WindowPromptStyle.CLOSE);
        c.drawRoundRect(box,14,14,paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(highlighted || safe ? 2f : 1f);
        paint.setColor(safe || highlighted ? WindowPromptStyle.FOCUS : WindowPromptStyle.CLOSE_BORDER);
        c.drawRoundRect(box,14,14,paint); paint.setStyle(Paint.Style.FILL);
        renderer.drawPromptText(c,paint,text,box.centerX(),box.centerY()+7,19,
                safe ? WindowPromptStyle.BUTTON_TEXT : WindowPromptStyle.CLOSE_TEXT,Paint.Align.CENTER,true);
    }
    private int hit(MotionEvent e) {
        float x=(e.getX()-left)/scale,y=(e.getY()-top)/scale;
        return keepBox.contains(x,y)?0:closeBox.contains(x,y)?1:card.contains(x,y)?2:3;
    }
    @Override public boolean onHoverEvent(MotionEvent e) {
        hovered=e.getActionMasked()==MotionEvent.ACTION_HOVER_EXIT?-1:hit(e); invalidate(); return true;
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) { pressed=hit(e); invalidate(); return true; }
        if(action==MotionEvent.ACTION_CANCEL) { pressed=-1; invalidate(); return true; }
        if(action==MotionEvent.ACTION_UP) {
            int target=hit(e), start=pressed; pressed=-1;
            invalidate();
            if(target==start) { if(target==1) close.run(); else if(target==0||target==3) keep.run(); }
        }
        return true;
    }
}
