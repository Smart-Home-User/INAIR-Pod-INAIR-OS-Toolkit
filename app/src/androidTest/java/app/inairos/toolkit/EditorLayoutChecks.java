package app.inairos.toolkit;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.Arrays;
import java.util.IdentityHashMap;

/** Exercise real layout transitions without a provider, app data or physical input. */
final class EditorLayoutChecks {
    private final IdentityHashMap<Object,Boolean> seen=new IdentityHashMap<>();
    private final int[] created=new int[3]; // Editor containers, editor params, deck params.
    private int samples, hash=1;
    private boolean warm;

    private static void require(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }
    private void track(int area,Object object){
        require(object!=null,"Unbound object");
        if(seen.put(object,Boolean.TRUE)==null && warm)created[area]++;
    }
    private void box(View v){
        require(v.getWidth()>0 && v.getHeight()>0,"No bounds at "+samples);
        hash=31*hash+v.getLeft();hash=31*hash+v.getTop();
        hash=31*hash+v.getRight();hash=31*hash+v.getBottom();
    }
    private void layout(View v,int w,int h){
        v.forceLayout();
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());
        box(v);samples++;
    }
    private static View card(Context c,int height){
        return new View(c){
            @Override protected void onMeasure(int w,int h){
                int width=MeasureSpec.getSize(w);
                setMeasuredDimension(width,resolveSize(height==0?Math.min(480,width):height,h));
            }
        };
    }
    private static LinearLayout column(Context c){
        LinearLayout group=new LinearLayout(c);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }
    private void editor(Context c,int dir,boolean sizing,boolean loaded){
        View head=card(c,120),frame=loaded?card(c,0):null,tail=card(c,100);
        View controls=sizing?card(c,460):null;
        var page=new WidgetEditorLayout(c,head,frame,tail,controls,sizing);
        page.setLayoutDirection(dir);
        int[][] sizes={{480,350},{767,900},{768,440},{1120,620},{540,340},{1920,860},{768,220},{480,350}};
        for(int pass=0;pass<=8;pass++){
            warm=pass>0;
            for(int[] size:sizes){
                int width=size[0],height=size[1];
                boolean split=loaded && width>=768;
                layout(page,width,height);
                require(page.getChildCount()==(split?2:1),"Editor columns");
                for(int i=0;i<page.getChildCount();i++){
                    ScrollView scroll=(ScrollView)page.getChildAt(i);
                    box(scroll);track(0,scroll);track(0,scroll.getChildAt(0));track(1,scroll.getLayoutParams());
                }
                for(View v:new View[]{head,frame,tail,controls})if(v!=null){
                    box(v);track(1,v.getLayoutParams());
                    require(v.getRootView()==page,"Lost hosted view");
                }
                if(split)require(frame.getWidth()==WidgetEditorLayout.columnCircle(page.getWidth()-48,height,c),"Circle size");
            }
        }
        page.restoreScroll(new int[]{0,37});
        layout(page,980,150);
        if(loaded)require(page.scrollPositions()[1]==37,"Side scroll restore");
        layout(page,480,150);
        page.restoreScroll(new int[]{41,0});
        layout(page,480,150);
        require(page.scrollPositions()[0]==41,"Stacked scroll restore");
        if(loaded){
            layout(page,980,150);
            require(page.scrollPositions()[1]==0,"Stale side scroll");
            layout(page,480,150);
            require(page.scrollPositions()[0]==0,"Stale stack scroll");
        }
    }
    private void deck(Context c,int dir){
        LinearLayout list=column(c), options=column(c);
        list.addView(card(c,650));
        View toggle=card(c,660);toggle.setFocusableInTouchMode(true);options.addView(toggle);
        var header=new PinnedHeaderScroll(c,card(c,86),list,new ToolkitScrollView(c));
        var page=new WidgetDeckSettingsActivity.DeckPanes(c,header,list,options);
        page.setLayoutDirection(dir);
        int[][] sizes={{530,780},{1920,560},{1350,820},{698,260},{1650,440},{530,780}};
        for(int pass=0;pass<=8;pass++){
            warm=pass>0;
            for(int[] size:sizes){
                layout(page,size[0],size[1]);
                boolean split=size[0]>=1350;
                require(options.getParent()==(split?page.getChildAt(1):list),"Deck options location");
                if(warm)require(page.findFocus()==toggle,"Deck focus lost");
                else require(toggle.requestFocus(),"Focus fixture");
                track(2,options.getLayoutParams());
                box(header);box(list);box(options);box(toggle);
            }
        }
    }
    private static LinearLayout.LayoutParams pair(Context c,LinearLayout group){
        group.addView(card(c,120));
        var gap=new LinearLayout.LayoutParams(-1,-2);gap.topMargin=16;
        group.addView(card(c,120),gap);
        return gap;
    }
    private void spacing(Context c,Bundle result){
        LinearLayout head=column(c);
        var a=pair(c,head);
        var editor=new WidgetEditorLayout(c,head,card(c,0),card(c,80),card(c,140),true);
        // 256 header + 16 gap + 80 tail + 16 gap + 140 controls + 16 padding.
        layout(editor,1440,523);
        int tightHead=a.topMargin;
        layout(editor,480,1400);
        LinearLayout list=column(c),options=column(c);
        list.addView(card(c,210));
        var gap=pair(c,options);
        var header=new PinnedHeaderScroll(c,card(c,64),list,new ToolkitScrollView(c));
        var deck=new WidgetDeckSettingsActivity.DeckPanes(c,header,list,options);
        layout(deck,1920,255);
        int tightOptions=gap.topMargin;
        layout(deck,560,1200);
        result.putString("editorGaps",tightHead+","+a.topMargin+","+tightOptions+","+gap.topMargin);
        require(tightHead<16 && tightOptions<16,"Fixture did not tighten both gaps");
        for(int n:created)require(n==0,"Replaced editor objects");
        require(a.topMargin==16 && gap.topMargin==16,"Tight gaps persisted across layouts");
    }
    void run(Context base,Bundle result){
        Context c=PodUi.podBitmapContext(base);
        for(int dir:new int[]{View.LAYOUT_DIRECTION_LTR,View.LAYOUT_DIRECTION_RTL}){
            for(boolean sizing:new boolean[]{true,false}){
                editor(c,dir,sizing,true);
                editor(c,dir,sizing,false);
            }
            deck(c,dir);
        }
        result.putString("editorChanges",Arrays.toString(created));
        result.putString("editorGeometry",samples+","+hash);
        spacing(c,result);
    }
}
