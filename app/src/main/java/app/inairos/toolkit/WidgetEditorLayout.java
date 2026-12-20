package app.inairos.toolkit;

import android.content.Context;
import android.view.*;
import android.widget.*;

/**
 * Reflows on measured window width, without recreating the hosted widget.
 * Narrow windows stack title/tabs, the circle and the actions in one column; from 720 units the
 * circle gets its own left column sized to the window height and everything else sits beside it.
 */
final class WidgetEditorLayout extends LinearLayout {
    static final int MAX_WIDTH_DP = 1224;
    /** The preview itself caps at 480, like the other setup pages' previews. */
    static final int MAX_CIRCLE_DP = 480;
    static final int MIN_CIRCLE_DP = 280;
    static final int MIN_SIDE_DP = 340;
    static final int COLUMN_GAP_DP = 24;
    private final View head,frame,tail,controls;
    private final LinearLayout previewColumn,circleColumn,sideColumn;
    private final LayoutParams stackedFrame,sideControls,stackedControls;
    private final LayoutParams titleParams=new LayoutParams(-1,-2),tailParams=new LayoutParams(-1,-2);
    private final LayoutParams columnFrame=new LayoutParams(0,-2);
    private ToolkitScrollView stackScroll,circleScroll,sideScroll;
    private LinearLayout stack;
    private Boolean split;
    private final boolean sizing;
    private int[] pendingScroll;
    int[] scrollPositions(){
        if(pendingScroll!=null)return pendingScroll.clone();
        return new int[]{getChildCount()>0?getChildAt(0).getScrollY():0,getChildCount()>1?getChildAt(1).getScrollY():0};
    }
    void restoreScroll(int[] positions){pendingScroll=positions.clone();requestLayout();}
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);
        if(pendingScroll!=null){
            int[] saved=pendingScroll;pendingScroll=null;
            for(int i=0;i<getChildCount()&&i<saved.length;i++)getChildAt(i).scrollTo(0,saved[i]);
        }
    }
    /** {@code frame} may be null when the preview failed to load; the page then always stacks. */
    WidgetEditorLayout(Context c,View head,View frame,View tail,View controls,boolean sizing){
        super(c);this.head=head;this.frame=frame;this.tail=tail;this.controls=controls;this.sizing=sizing;
        setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);int inset=sideInset();setPadding(inset,0,inset,0);
        previewColumn=column(c,Gravity.CENTER_HORIZONTAL);previewColumn.setPadding(0,0,0,PodUi.dp(c,16));
        circleColumn=column(c,Gravity.CENTER_HORIZONTAL);
        sideColumn=column(c,Gravity.CENTER_HORIZONTAL);sideColumn.setPadding(0,0,0,PodUi.dp(c,16));
        stackedFrame=PodSetupLayout.previewMargins(c);
        stackedControls=new LayoutParams(-1,-2);stackedControls.topMargin=PodUi.dp(c,24);
        sideControls=new LayoutParams(-1,-2);sideControls.topMargin=PodUi.dp(c,16);
    }
    private static LinearLayout column(Context c,int gravity){LinearLayout l=new LinearLayout(c);l.setOrientation(VERTICAL);l.setGravity(gravity);return l;}
    /** Same side margin as other subpages, so narrow windows never put controls on the edge. */
    private int sideInset(){return PodUi.dp(getContext(),24);}
    static boolean useColumns(int width,Context c){return width>=PodUi.dp(c,720);}
    /** Circle diameter beside the controls: as tall as the window allows, leaving the side column readable. */
    static int columnCircle(int width,int viewport,Context c){
        int widest=Math.min(PodUi.dp(c,MAX_CIRCLE_DP),width-PodUi.dp(c,COLUMN_GAP_DP+MIN_SIDE_DP));
        int byHeight=viewport>0?viewport-PodUi.dp(c,8):widest;
        return Math.max(PodUi.dp(c,MIN_CIRCLE_DP),Math.min(widest,byHeight));
    }
    private static void detach(View v){if(v!=null&&v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);}
    private ToolkitScrollView scroller(View v,boolean adaptive){ToolkitScrollView scroll=new ToolkitScrollView(getContext());scroll.setFillViewport(false);if(adaptive)scroll.setAdaptiveRailGutter(true);scroll.addView(v);return scroll;}
    /** Keep one host per arrangement. Only the widget and its controls move between them. */
    private void arrange(boolean columns){
        View focus=findFocus();
        // Give the old host a chance to undo temporary spacing before its children move.
        for(int i=0;i<getChildCount();i++)((ToolkitScrollView)getChildAt(i)).restoreLayoutGaps();
        detach(head);detach(frame);detach(tail);detach(controls);
        removeAllViews();
        split=columns;
        setOrientation(columns?HORIZONTAL:VERTICAL);
        if(columns){
            if(circleScroll==null){
                circleScroll=scroller(circleColumn,true);
                LayoutParams left=new LayoutParams(0,-1);
                left.setMarginEnd(PodUi.dp(getContext(),COLUMN_GAP_DP));
                circleScroll.setLayoutParams(left);
                sideScroll=scroller(sideColumn,!sizing);
                sideScroll.setLayoutParams(new LayoutParams(0,-1,1));
            }
            circleColumn.addView(frame,columnFrame);
            sideColumn.addView(head,titleParams);
            // In the stack the circle already separates the tabs and actions.
            tailParams.topMargin=PodUi.dp(getContext(),16);
            sideColumn.addView(tail,tailParams);
            if(sizing)sideColumn.addView(controls,sideControls);
            addView(circleScroll);addView(sideScroll);
        }else{
            if(stackScroll==null){
                stack=column(getContext(),Gravity.NO_GRAVITY);
                stack.addView(previewColumn,new LayoutParams(-1,-2));
                stackScroll=scroller(stack,!sizing);
                stackScroll.setLayoutParams(new LayoutParams(-1,-1));
            }
            previewColumn.addView(head,titleParams);
            if(frame!=null)previewColumn.addView(frame,stackedFrame);
            tailParams.topMargin=0;
            previewColumn.addView(tail,tailParams);
            if(sizing)stack.addView(controls,stackedControls);
            addView(stackScroll);
        }
        // Reused panels start at the top. Explicit saved positions still win in onLayout.
        for(int i=0;i<getChildCount();i++)getChildAt(i).scrollTo(0,0);
        if(focus!=null && focus.getRootView()==getRootView())focus.requestFocus();
    }
    @Override protected void onMeasure(int w,int h){
        int inset=getPaddingLeft()+getPaddingRight();
        int available=Math.max(0,MeasureSpec.getSize(w)-inset);
        boolean columns=frame!=null&&useColumns(Math.min(available,PodUi.dp(getContext(),MAX_WIDTH_DP)),getContext());
        int width=Math.min(available,PodUi.dp(getContext(),columns||sizing?MAX_WIDTH_DP:600));
        int viewport=MeasureSpec.getMode(h)==MeasureSpec.UNSPECIFIED?0
                :MeasureSpec.getSize(h)-getPaddingTop()-getPaddingBottom();
        if(split==null||split!=columns)arrange(columns);
        if(columns){
            int circle=columnCircle(width,viewport,getContext());
            View left=getChildAt(0);LayoutParams leftParams=(LayoutParams)left.getLayoutParams();
            if(leftParams.width!=circle){leftParams.width=circle;left.setLayoutParams(leftParams);}
            ViewGroup.LayoutParams frameParams=frame.getLayoutParams();
            if(frameParams.width!=circle){frameParams.width=circle;frame.setLayoutParams(frameParams);}
        }else fitInteractionPreview(width,viewport);
        super.onMeasure(MeasureSpec.makeMeasureSpec(width+inset,MeasureSpec.EXACTLY),h);
    }

    private void fitInteractionPreview(int columnWidth, int viewport) {
        if (frame == null) return;
        int targetWidth = LayoutParams.MATCH_PARENT;
        if (!sizing && viewport > 0) {
            // Measure the actual title, tabs, buttons, margins and wrapped help text.
            // Only the circle's frame shrinks; provider layout and widget scale stay saved.
            previewColumn.measure(MeasureSpec.makeMeasureSpec(columnWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int chrome = Math.max(0, previewColumn.getMeasuredHeight() - frame.getMeasuredHeight());
            int available = viewport - chrome - PodUi.dp(getContext(), 8);
            int preferred = Math.min(columnWidth, PodUi.dp(getContext(), 480));
            // Very short windows retain scrolling rather than making the widget unreadable.
            targetWidth = Math.min(preferred, Math.max(PodUi.dp(getContext(), 180), available));
        }
        ViewGroup.LayoutParams params = frame.getLayoutParams();
        if (params.width != targetWidth) {
            params.width = targetWidth;
            frame.setLayoutParams(params);
        }
    }
}
