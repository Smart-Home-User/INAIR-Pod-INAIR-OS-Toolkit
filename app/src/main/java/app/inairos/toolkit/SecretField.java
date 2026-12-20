package app.inairos.toolkit;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Password visibility is temporary UI state, never saved with the credential. */
final class SecretField extends FrameLayout {
    private final EditText field;
    private final View eye;
    private final int originalEnd;
    private boolean secret, shown;
    private String what = "password or key";
    private Window window;
    private final CredentialDisplay capture = new CredentialDisplay();
    void protectWith(Window host) { window = host; }
    /** What the eye's description says it shows or hides. */
    void describe(String name) { what = name; setShown(shown); }
    /** Back to dots, as it starts. */
    void hide() { if (shown) setShown(false); }
    SecretField(EditText field) {
        super(field.getContext()); this.field=field; originalEnd=field.getPaddingEnd();
        addView(field,new LayoutParams(-1,-1));
        eye=new View(getContext()) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path outline=new Path();
            @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
            @Override protected void onDraw(Canvas canvas) {
                float cx=getWidth()/2f,cy=getHeight()/2f,u=0.8f*PodUi.scale(getContext());
                paint.setColor(isPressed()?PodUi.TEXT:isHovered()||isFocused()?0xFFB9BFC7:0xFF858B94);paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.8f*u);paint.setStrokeCap(Paint.Cap.ROUND);
                outline.rewind();outline.moveTo(cx-10*u,cy);
                outline.quadTo(cx,cy-12*u,cx+10*u,cy);outline.quadTo(cx,cy+12*u,cx-10*u,cy);
                canvas.drawPath(outline,paint);canvas.drawCircle(cx,cy,3*u,paint);
                if(!shown)canvas.drawLine(cx-7*u,cy-7*u,cx+7*u,cy+7*u,paint);  // Just past the eye
            }
        };
        eye.setClickable(true);eye.setFocusable(true);
        eye.setBackground(null);eye.setDefaultFocusHighlightEnabled(false);
        eye.setOnClickListener(v->setShown(!shown));
        LayoutParams button=new LayoutParams(PodUi.dp(getContext(),48),-1,Gravity.END|Gravity.CENTER_VERTICAL);
        addView(eye,button);setSecret(true);
    }
    void setSecret(boolean enabled) {
        secret=enabled;eye.setVisibility(enabled?VISIBLE:GONE);
        field.setPaddingRelative(field.getPaddingStart(),field.getPaddingTop(),
                originalEnd+(enabled?PodUi.dp(getContext(),48):0),field.getPaddingBottom());
        setShown(false);
    }
    void setShown(boolean reveal) {
        shown=secret && reveal && capture.protect(window);
        if (secret && reveal && !shown) Toast.makeText(getContext(),
                "This display supports masked entry only.", Toast.LENGTH_SHORT).show();
        int start=field.getSelectionStart(),end=field.getSelectionEnd();
        field.setTransformationMethod(secret&&!shown?CredentialDisplay.MASK:null);
        if (!shown) capture.release();
        if(start>=0&&end>=0)field.setSelection(Math.min(start,field.length()),Math.min(end,field.length()));
        eye.setContentDescription((shown?"Hide ":"Show ")+what);eye.invalidate();
    }
    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible && shown) setShown(false);
    }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if(visibility!=VISIBLE&&field!=null&&eye!=null)setShown(false);
    }
    @Override protected void onDetachedFromWindow(){setShown(false);super.onDetachedFromWindow();}
}
