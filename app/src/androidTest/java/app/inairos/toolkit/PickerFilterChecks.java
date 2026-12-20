package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Exercise many providers without a widget host, real packages or a keyboard. */
final class PickerFilterChecks {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private int loads,choices,samples,geometry=1;
    private Method filter;

    private void show(AndroidWidgetPicker p,String query,int width,int height,int groups) throws Exception {
        p.search.setText(query);
        filter.invoke(p);
        p.resize(width,height);
        var bounds=p.getWindow().getAttributes();
        p.panel.measure(View.MeasureSpec.makeMeasureSpec(bounds.width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(bounds.height,View.MeasureSpec.EXACTLY));
        p.panel.layout(0,0,bounds.width,bounds.height);
        check(p.rows.groups.size()==groups,"Wrong matches for "+query);
        check(p.rows.columns==AndroidWidgetPicker.columnsForWindow(width,height),"Column count");
        if(groups==0)check(p.rows.getChildCount()==1&&p.rows.getChildAt(0) instanceof TextView,"Empty result");
        samples++;
        for(var group:p.rows.groups){
            View v=group.heading,row=(View)v.getParent();
            check(row.getParent()==p.rows,"Detached result");
            geometry=31*geometry+group.key.hashCode();
            geometry=31*geometry+row.getTop();
            geometry=31*geometry+v.getLeft();
            geometry=31*geometry+v.getWidth();
        }
    }

    void run(Context c,Bundle result) throws Exception {
        filter=AndroidWidgetPicker.class.getDeclaredMethod("filter");
        filter.setAccessible(true);
        var items=new ArrayList<AndroidWidgetPicker.Item>();
        for(int i=79;i>=0;i--)for(int k=0;k<2;k++){
            String name=(i<40?"Alpha ":"Beta ")+(i<10?"0":"")+i;
            items.add(new AndroidWidgetPicker.Item(name,"test.app."+i,"Panel "+k,"1 × 1","","","",true,
                    new ColorDrawable(Color.BLUE),null,()->{loads++;return new ColorDrawable(Color.RED);},()->choices++));
        }
        var p=new AndroidWidgetPicker(c,items,null);
        try {
            show(p,"",810,1080,80);
            check(loads==0&&p.count.getText().toString().replace('\u00a0',' ').startsWith("160 widgets"),"Initial catalog");
            var initial=new ArrayList<>(p.rows.groups);
            Set<Object> rows=Collections.newSetFromMap(new IdentityHashMap<>());
            for(var g:initial)rows.add(g.heading.getParent());
            int headingsChanged=0,rowsChanged=0,focusLost=0;
            check(p.search.requestFocus(),"Search focus");
            for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080}}){
                for(String query:new String[]{"a","al"," ALPHA ","Alpha 0","al","a"}){
                    int matches=query.equals("Alpha 0")?10:40;
                    show(p,query,size[0],size[1],matches);
                    if(!p.search.isFocused()){focusLost++;p.search.requestFocus();}
                    check(p.count.getText().toString().replace('\u00a0',' ').equals(matches*2+" of 160 widgets"),"Search count "+p.count.getText());
                    check(p.rows.opened==p.rows.groups.get(0),"First match");
                    for(int i=0;i<matches;i++){
                        var group=p.rows.groups.get(i);
                        check(group.members.get(0).key.equals("test.app."+i)&&group.members.size()==2,"App order");
                        if(group.heading!=initial.get(i).heading)headingsChanged++;
                        if(!rows.contains(group.heading.getParent()))rowsChanged++;
                    }
                }
            }
            int stableLoads=loads;
            var old=p.rows.opened;
            var card=(AndroidWidgetPicker.Card)old.grid.cards.get(0);
            check(card.preview.getDrawable()!=null,"Preview missing");
            show(p,"Beta",1920,1080,40);
            var beta=p.rows.opened;
            old.heading.performClick();
            check(p.rows.opened==beta&&old.grid.cards.isEmpty(),"Removed heading changed selection");
            card.performClick();
            result.putString("focusLost",Integer.toString(focusLost));
            result.putString("pickerChanges",headingsChanged+","+rowsChanged+","+stableLoads+","+choices);
            result.putString("pickerGeometry",samples+","+geometry);
            check(choices==0,"Stale filtered widget selected");
            check(focusLost==0,"Search focus");
            check(card.preview.getDrawable()==null,"Removed preview still bound");
            check(headingsChanged==0&&rowsChanged==0&&stableLoads==2,"Rebuilt matching views");
            var manual=p.rows.groups.get(3);
            manual.heading.performClick();
            show(p,"Panel",1920,1080,0);
            show(p,"test.app.",1080,810,0);
            show(p,"Alpha",810,1080,40);
            check(p.rows.opened==initial.get(0),"Fallback selection");
            show(p,"",1080,810,80);
            check(p.rows.opened==manual,"Restore manual selection");
            var current=(AndroidWidgetPicker.Card)manual.grid.cards.get(0);
            p.search.setText("Alpha");
            current.performClick();
            check(choices==0,"Selection during pending filter");
            show(p,"Beta",1920,1080,40);
            check(p.rows.opened==manual&&manual.grid.cards.get(0)==current,"Retain current cards");
            current.performClick();current.performClick();
            check(choices==1&&current.preview.getDrawable()==null&&p.rows.getChildCount()==0
                    &&p.rows.groups.isEmpty()&&manual.grid.cards.isEmpty(),"Selection or cleanup");
        } finally {p.dismiss();}
    }
}
