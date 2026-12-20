package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;

/** Compare repeated reflows of the same provider, keeping real widget hosts out of the test. */
final class ExpandedGridChecks {
    private static final int COUNT=17;
    private int rowChanges,rowParams,cardParams,focusLoss,loads,choices,samples,geometry=1;
    private final View[] rows=new View[COUNT];
    private final Object[] rowLayouts=new Object[COUNT],cardLayouts=new Object[COUNT];
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private void hash(int value){geometry=31*geometry+value;}

    private void measure(AndroidWidgetPicker.Grid grid,int width,boolean warm){
        Context c=grid.getContext();
        int gap=PodUi.dp(c,12),pad=PodUi.dp(c,12);
        grid.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c,width),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        grid.layout(0,0,grid.getMeasuredWidth(),grid.getMeasuredHeight());
        if(warm)check(grid.getChildCount()==COUNT,"Expected one column");
        hash(grid.columns);hash(grid.columnWidth);hash(grid.getHeight());
        int seen=0,bottom=0;
        for(int r=0;r<grid.getChildCount();r++){
            LinearLayout row=(LinearLayout)grid.getChildAt(r);
            if(warm){rows[r]=row;rowLayouts[r]=row.getLayoutParams();}
            if(row!=rows[r])rowChanges++;
            if(row.getLayoutParams()!=rowLayouts[r])rowParams++;
            check(row.getChildCount()>0&&row.getTop()==bottom+(r==0?0:gap),"Vertical spacing");
            bottom=row.getBottom();hash(bottom);
            boolean wraps=false;
            for(int j=0;j<row.getChildCount();j++){
                AndroidWidgetPicker.Card card=(AndroidWidgetPicker.Card)row.getChildAt(j);
                int id=grid.cards.indexOf(card);
                check(id>=0&&(seen&(1<<id))==0,"Duplicate card");seen|=1<<id;
                if(warm)cardLayouts[id]=card.getLayoutParams();
                if(cardLayouts[id]!=card.getLayoutParams())cardParams++;
                int start=((LinearLayout.LayoutParams)card.getLayoutParams()).getMarginStart();
                check(start==(j==0?0:gap)&&card.getLeft()>=0&&card.getRight()<=grid.getWidth(),"Card spacing");
                check(card.preview.getWidth()<=Math.max(0,card.getWidth()-2*pad)
                        &&card.preview.getHeight()<=PodUi.dp(c,150),"Preview overflow");
                int title=card.getWidth()-2*pad-(card.plus?PodUi.dp(c,24):0);
                wraps|=card.name.getPaint().measureText(card.name.getText().toString())>title;
                hash(id);hash(card.getLeft());hash(card.getWidth());hash(card.getHeight());
                hash(card.preview.getWidth());hash(card.preview.getHeight());hash(card.name.getMinLines());
            }
            for(int j=0;j<row.getChildCount();j++)
                check(((AndroidWidgetPicker.Card)row.getChildAt(j)).name.getMinLines()==(wraps?2:1),"Title wrap");
        }
        check(seen==(1<<COUNT)-1&&loads==COUNT&&choices==0,"Missing card, reload or selection");
        samples++;
    }

    void run(Context c,Bundle result){
        var items=new ArrayList<AndroidWidgetPicker.Item>();
        for(int i=0;i<COUNT;i++){
            int id=i,x=1+i%4,y=1+(i/3)%4;
            String label=i%5==0?"Long calendar title covering the next four weeks":"Time "+i;
            items.add(new AndroidWidgetPicker.Item("Example","example",label,"","","","",i!=6,null,
                    new ColorDrawable(Color.GRAY),()->{
                        loads++;
                        if(id%7==0)return null;
                        return new ColorDrawable(Color.BLUE){
                            @Override public int getIntrinsicWidth(){return 108*x-8;}
                            @Override public int getIntrinsicHeight(){return 124*y-8;}
                        };
                    },()->choices++).spans(x,y));
        }
        var picker=new AndroidWidgetPicker(c,items,null);
        try{
            var group=picker.rows.groups.get(0);
            group.heading.performClick();
            var grid=group.grid;
            measure(grid,235,true);
            View focus=grid.cards.get(3);
            focus.setFocusableInTouchMode(true);
            check(!grid.cards.get(6).isEnabled()&&focus.requestFocus(),"Initial focus");
            for(int direction:new int[]{View.LAYOUT_DIRECTION_LTR,View.LAYOUT_DIRECTION_RTL,View.LAYOUT_DIRECTION_LTR}){
                grid.setLayoutDirection(direction);
                for(int width:new int[]{272,340,610,612,613,690,780,915,1100,1300,820,680,400,271,235}){
                    measure(grid,width,false);
                    if(!focus.isFocused()){focusLoss++;check(focus.requestFocus(),"Refocus");}
                }
            }
            result.putString("expandedChanges",rowChanges+","+rowParams+","+cardParams+","+focusLoss);
            result.putString("expandedGeometry",samples+","+geometry+","+loads);
            check(rowChanges==0&&rowParams==0&&cardParams==0,"Expanded grid rebuilt rows or parameters");
            check(focusLoss==0,"Focused card lost during resize");
            for(int[] size:new int[][]{{810,1080},{1920,1080},{1080,810},{810,1080}}){
                picker.resize(size[0],size[1]);
                var bounds=picker.getWindow().getAttributes();
                picker.panel.measure(View.MeasureSpec.makeMeasureSpec(bounds.width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(bounds.height,View.MeasureSpec.EXACTLY));
                picker.panel.layout(0,0,bounds.width,bounds.height);
                check(focus.isFocused()&&picker.rows.opened==group,"Lost focus across app columns");
            }
            var old=(AndroidWidgetPicker.Card)focus;
            group.heading.performClick();
            check(grid.getChildCount()==0&&grid.cards.isEmpty()&&old.preview.getDrawable()==null,"Collapse release");
            for(View row:rows)check(row.getParent()==null&&((LinearLayout)row).getChildCount()==0,"Retained row content");
            group.heading.performClick();
            old.performClick();
            check(loads==2*COUNT&&choices==0&&grid.cards.get(3)!=old,"Reopen stale action");
            grid.cards.get(3).performClick();
            check(choices==1&&grid.cards.isEmpty(),"Selection and dismissal");
        }finally{picker.dismiss();}
    }
}
