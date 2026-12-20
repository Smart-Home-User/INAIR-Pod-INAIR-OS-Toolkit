package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;

/** Ordinary status content. Its only repeating work is a visible presentation pulse. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic only: requires the owning Activity's Close action.
final class WidgetStartupWaitingView extends FrameLayout {
    private final Button close;
    private final View artwork;
    private WidgetStartupProgress progress=WidgetStartupProgress.WAIT_SERVICE;
    private boolean root;
    private static final long DOT_STEP_MS=350L;
    private int dotCount=3;
    private boolean animationScheduled;
    private final Runnable advanceDots=this::advanceAnimationDots;
    private void advanceAnimationDots(){
        animationScheduled=false;
        if(!canPulse()){updateAnimation();return;}
        dotCount=dotCount%3+1;
        artwork.invalidate();
        animationScheduled=postDelayed(this.advanceDots,DOT_STEP_MS);
    }

    WidgetStartupWaitingView(Context context, Runnable dismiss) {
        super(context);
        artwork = new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float size = Math.min(getWidth(), getHeight());
                canvas.save();
                canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
                canvas.scale(size / 416f, size / 416f);
                WidgetStartupWaitingArtwork.draw(getContext(), canvas, paint,progress,root,dotCount);
                canvas.restore();
            }
        };
        artwork.setContentDescription(description());
        artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        artwork.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(artwork, new LayoutParams(-1, -1));
        close = new Button(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float scale = getWidth() / 48f;
                float x = getWidth() / 2f, y = getHeight() / 2f;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.4f * scale);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(isPressed() || isFocused() || isHovered() ? PodUi.TEXT : PodUi.SECONDARY);
                canvas.drawLine(x - 6f * scale, y - 6f * scale, x + 6f * scale, y + 6f * scale, paint);
                canvas.drawLine(x + 6f * scale, y - 6f * scale, x - 6f * scale, y + 6f * scale, paint);
            }
        };
        close.setTag("startup-wait-close");
        close.setContentDescription("Close widgets");
        close.setBackground(null);
        close.setPadding(0, 0, 0, 0);
        close.setMinWidth(0); close.setMinimumWidth(0);
        close.setMinHeight(0); close.setMinimumHeight(0);
        close.setStateListAnimator(null);
        close.setDefaultFocusHighlightEnabled(false);
        close.setOnClickListener(v -> dismiss.run());
        addView(close, new LayoutParams(48, 48));
    }

    void setProgress(WidgetStartupProgress next,boolean root) {
        if(next==null||this.progress==next&&this.root==root)return;
        this.progress=next;this.root=root;
        artwork.setContentDescription(description());
        updateAnimation();
    }
    private String description(){return progress.title+". "+progress.line1()+". "+progress.line2;}

    static boolean shouldAnimate(WidgetStartupProgress progress,boolean attached,
            boolean visible,boolean motionEnabled){
        return progress!=null&&progress.animatedRow()>=0&&attached&&visible&&motionEnabled;
    }
    private boolean canPulse(){
        // INAIR can show this waiting screen before granting it input focus. Cosmetic
        // progress must not depend on focus; the host's real handoff still does.
        return shouldAnimate(progress,isAttachedToWindow(),getWindowVisibility()==VISIBLE&&isShown(),
                android.animation.ValueAnimator.areAnimatorsEnabled());
    }
    private void stopAnimation(){removeCallbacks(advanceDots);animationScheduled=false;}
    private void updateAnimation(){
        if(artwork==null)return;
        stopAnimation();
        dotCount=progress.animatedRow()<0?0:3;
        if(canPulse()){dotCount=1;animationScheduled=postDelayed(advanceDots,DOT_STEP_MS);}
        // Only pixels change on a tick; accessibility announces real status changes, not dots.
        artwork.invalidate();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();updateAnimation();}
    @Override protected void onDetachedFromWindow(){stopAnimation();super.onDetachedFromWindow();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);updateAnimation();}
    @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);updateAnimation();}

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        float size = Math.min(getWidth(), getHeight()), scale = size / 416f;
        int x = Math.round((getWidth() - size) / 2f + 296f * scale);
        int y = Math.round((getHeight() - size) / 2f + 30f * scale);
        int target = Math.max(1, Math.round(48f * scale));
        int spec = MeasureSpec.makeMeasureSpec(target, MeasureSpec.EXACTLY);
        close.measure(spec, spec);
        close.layout(x, y, x + target, y + target);
    }
}
