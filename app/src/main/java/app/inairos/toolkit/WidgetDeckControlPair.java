package app.inairos.toolkit;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Main-page Widget Deck controls only; never changes other cards or window scale. */
final class WidgetDeckControlPair extends ViewGroup {
    private final boolean portrait;
    private final int gap,minimumWidth,minimumHeight;
    private boolean stacked,independent;
    private int tileHeight,firstHeight,secondHeight;

    WidgetDeckControlPair(Context context,View toggle,View customize,boolean portrait){
        this(context,toggle,customize,portrait,78);
    }

    WidgetDeckControlPair(Context context,View toggle,View customize,boolean portrait,int minimumHeightDp){
        super(context);this.portrait=portrait;
        gap=PodUi.dp(context,8);minimumWidth=PodUi.dp(context,260);minimumHeight=PodUi.dp(context,minimumHeightDp);
        addView(toggle,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));
        addView(customize,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=resolveSize(minimumWidth*2+gap,widthSpec);
        int available=Math.max(0,width-getPaddingLeft()-getPaddingRight());
        stacked=portrait||available<minimumWidth*2+gap;
        int childWidth=stacked?available:Math.max(0,(available-gap)/2);
        int exactWidth=MeasureSpec.makeMeasureSpec(childWidth,MeasureSpec.EXACTLY);
        tileHeight=minimumHeight;
        for(int i=0;i<2;i++){
            getChildAt(i).measure(exactWidth,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            tileHeight=Math.max(tileHeight,getChildAt(i).getMeasuredHeight());
        }
        // Stacked portrait rows keep their own heights; side-by-side and widescreen rows match.
        boolean own=stacked&&independent;
        firstHeight=own?Math.max(minimumHeight,getChildAt(0).getMeasuredHeight()):tileHeight;
        secondHeight=own?Math.max(minimumHeight,getChildAt(1).getMeasuredHeight()):tileHeight;
        getChildAt(0).measure(exactWidth,MeasureSpec.makeMeasureSpec(firstHeight,MeasureSpec.EXACTLY));
        getChildAt(1).measure(exactWidth,MeasureSpec.makeMeasureSpec(secondHeight,MeasureSpec.EXACTLY));
        int height=getPaddingTop()+getPaddingBottom()+(stacked?firstHeight+secondHeight+gap:tileHeight);
        setMeasuredDimension(width,resolveSize(height,heightSpec));
    }

    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        View toggle=getChildAt(0),customize=getChildAt(1);
        int x=getPaddingLeft(),y=getPaddingTop(),w=toggle.getMeasuredWidth();
        if(stacked){
            toggle.layout(x,y,x+w,y+firstHeight);
            customize.layout(x,y+firstHeight+gap,x+w,y+firstHeight+gap+secondHeight);
        }else{
            int second=x+w+gap;
            if(getLayoutDirection()==LAYOUT_DIRECTION_RTL){int swap=x;x=second;second=swap;}
            toggle.layout(x,y,x+w,y+tileHeight);
            customize.layout(second,y,second+w,y+tileHeight);
        }
    }
    boolean stacked(){return stacked;}
    /** Portrait only: stacked rows size to their own content instead of the taller row. */
    void setIndependentHeights(boolean value){independent=value;requestLayout();}
}
