package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;

/** Detached views on the instrumented emulator. No providers, file imports, helper, or real input. */
final class ControlRenderChecks {
    private static final class Page extends MainActivity {
        Page(Context c) { attachBaseContext(c); }
    }
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    private static Field field(Object object, String name) throws Exception {
        Field f = object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private static void layout(View v, int width, int height) {
        v.forceLayout();
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.max(0, height),
                        height < 0 ? View.MeasureSpec.UNSPECIFIED : View.MeasureSpec.EXACTLY));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
    }
    private static final class Trace extends Canvas {
        final IdentityHashMap<RectF,Boolean> rectangles = new IdentityHashMap<>();
        Trace(Bitmap bitmap) { super(bitmap); }
        @Override public void drawRoundRect(RectF rect, float x, float y, Paint paint) {
            rectangles.put(rect, true);
            super.drawRoundRect(rect, x, y, paint);
        }
        @Override public void drawOval(RectF rect, Paint paint) {
            rectangles.put(rect, true);
            super.drawOval(rect, paint);
        }
        @Override public void drawArc(RectF rect, float start, float sweep, boolean center, Paint paint) {
            rectangles.put(rect, true);
            super.drawArc(rect, start, sweep, center, paint);
        }
    }
    private static final class Measure extends PathMeasure {
        int calls;
        @Override public boolean getPosTan(float d, float[] pos, float[] tan) {
            calls++;
            return super.getPosTan(d, pos, tan);
        }
    }
    private final StringBuilder pictures = new StringBuilder();
    private final StringBuilder bounds = new StringBuilder();
    private int temporary, rowChanges, rowChecks, measureCalls;
    private final boolean[] ready = {true};

    private void draw(View view, int w, int h) {
        layout(view,w,h);
        Bitmap bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            Trace canvas = new Trace(bitmap);
            view.draw(canvas);
            int initial = canvas.rectangles.size();
            for (int i=0;i<8;i++) {
                bitmap.eraseColor(Color.TRANSPARENT);
                view.draw(canvas);
            }
            temporary += canvas.rectangles.size()-initial;
            int[] pixels = new int[w*h];
            bitmap.getPixels(pixels,0,w,0,0,w,h);
            int hash=Arrays.hashCode(pixels);
            Arrays.fill(pixels,0);
            check(hash!=Arrays.hashCode(pixels),"Blank drawing");
            pictures.append(hash).append(',');
        } finally { bitmap.recycle(); }
    }
    private void mainControls(Context c) throws Exception {
        Page page = new Page(c);
        Class<?> glyph = Class.forName(MainActivity.class.getName()+"$ActionGlyphView");
        var ctor=glyph.getDeclaredConstructor(MainActivity.class,int.class);
        ctor.setAccessible(true);
        var active=glyph.getDeclaredMethod("setActive",boolean.class);
        active.setAccessible(true);
        for(int i=0;i<10;i++) {
            View icon=(View)ctor.newInstance(page,i);
            draw(icon,48,48);
            active.invoke(icon,false);
            draw(icon,61,56);
        }
        Class<?> toggle=Class.forName(MainActivity.class.getName()+"$ToggleIndicator");
        var build=toggle.getDeclaredConstructor(MainActivity.class);
        build.setAccessible(true);
        View indicator=(View)build.newInstance(page);
        var checked=toggle.getDeclaredMethod("setChecked",boolean.class);
        checked.setAccessible(true);
        for(boolean on:new boolean[]{false,true}){
            checked.invoke(indicator,on);
            indicator.setHovered(false);draw(indicator,62,32);
            indicator.setHovered(true);draw(indicator,74,46);
        }
    }
    private void gestures(Context c) throws Exception {
        Class<CircularGestureView.Input> type=CircularGestureView.Input.class;
        CircularGestureView.Input input=(CircularGestureView.Input)Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type},(obj,method,args)->{
                    if(method.getName().equals("isReady"))return ready[0];
                    throw new AssertionError("Unexpected input "+method.getName());
                });
        var v=new CircularGestureView(c,null,input,true,false);
        Field mode=field(v,"mode"), held=field(v,"held"), guide=field(v,"guideVisible");
        for(CircularGestureView.Mode value:CircularGestureView.Mode.values()){
            mode.set(v,value);
            ready[0]=true;held.setBoolean(v,false);guide.setBoolean(v,false);draw(v,416,416);
            ready[0]=false;held.setBoolean(v,true);draw(v,304,288);
            ready[0]=true;guide.setBoolean(v,true);draw(v,360,360);
        }
    }
    private void sample(Context c) throws Exception {
        Class<SketchpadSettingsView.Actions> type=SketchpadSettingsView.Actions.class;
        var actions=(SketchpadSettingsView.Actions)Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[]{type},(obj,method,args)->null);
        View page=new SketchpadSettingsView(c,new View(c),actions);
        View sample=page.findViewWithTag("sketch-setup-sample");
        var style=sample.getClass().getDeclaredMethod("set",int.class,int.class,int.class,int.class);
        var highlight=sample.getClass().getDeclaredMethod("setHighlighter",boolean.class);
        style.setAccessible(true);highlight.setAccessible(true);
        Measure measure=new Measure();
        boolean hasMeasure=true;
        try {field(sample,"measure").set(sample,measure);}
        catch(NoSuchFieldException old){hasMeasure=false;}
        int expected=0;
        for(int[] size:new int[][]{{360,62},{200,62},{200,88},{360,62}}){
            highlight.invoke(sample,true);
            style.invoke(sample,9,26,Color.CYAN,Color.BLACK);
            draw(sample,size[0],size[1]);
            if(hasMeasure)check(measure.calls==expected,"Highlighter measured eraser");
            highlight.invoke(sample,false);
            draw(sample,size[0],size[1]);
            expected++;
            style.invoke(sample,3,39,Color.MAGENTA,Color.WHITE);
            draw(sample,size[0],size[1]);
            if(hasMeasure)check(measure.calls==expected,"Repeated curve measurement");
            float[] actual=(float[])field(sample,"position").get(sample);
            Path curve=(Path)field(sample,"curve").get(sample);
            PathMeasure ref=new PathMeasure(curve,false);
            float[] pos=new float[2];
            check(ref.getPosTan(ref.getLength()*.62f,pos,null)&&Arrays.equals(actual,pos),"Incorrect eraser center");
        }
        measureCalls=hasMeasure?measure.calls:-1;
    }
    private void box(View v) {
        bounds.append(v.getLeft()).append(',').append(v.getTop()).append(',')
                .append(v.getRight()).append(',').append(v.getBottom()).append(';');
    }
    private static View block(Context c,int w,int h) {
        View v=new View(c);v.setMinimumWidth(w);v.setMinimumHeight(h);return v;
    }
    private void adaptive(Context c) throws Exception {
        var pair=new MatchedMappingCards(c);
        pair.setAdaptiveColumns(true);
        var left=new LinearLayout(c);var right=new LinearLayout(c);
        for(LinearLayout card:new LinearLayout[]{left,right}){
            card.setOrientation(LinearLayout.VERTICAL);
            card.addView(block(c,80,40));card.addView(block(c,80,30));pair.addView(card);
        }
        View a=block(c,122,42),b=block(c,158,42),title=block(c,150,64);
        var ctor=Class.forName(ButtonRemappingActivity.class.getName()+"$EdgeCardHead")
                .getDeclaredConstructor(Context.class,View.class,View.class,View.class);
        ctor.setAccessible(true);
        View head=(View)ctor.newInstance(c,title,a,b);
        GesturePopupPreview popup=new GesturePopupPreview(c);
        popup.show(AppPreferences.GesturePopupStyle.AUTOMATIC,AppPreferences.PopupDuration.BRIEF);
        popup.setViewportHeight(620);
        for(int direction:new int[]{View.LAYOUT_DIRECTION_LTR,View.LAYOUT_DIRECTION_RTL}){
            pair.setLayoutDirection(direction);head.setLayoutDirection(direction);popup.setLayoutDirection(direction);
            for(int dp:new int[]{940,400,168,94,400,940}){
                int width=PodUi.dp(c,dp), tall=dp==400?101:51;
                left.getChildAt(0).setMinimumHeight(tall);
                right.getChildAt(1).setMinimumHeight(tall+5);
                layout(pair,width,-1);
                check(pair.getOrientation()==(dp>=720?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL),"Wrong columns");
                for(int i=0;i<2;i++){
                    View l=left.getChildAt(i),r=right.getChildAt(i);
                    check(l.getHeight()==r.getHeight()&&l.getHeight()==tall+i*5,"Row did not shrink");
                    box(l);box(r);
                }
                box(left);box(right);
                layout(head,width,-1);box(title);box(a);box(b);
                check(a.getWidth()<=width&&b.getWidth()<=width,"Action width");
                if(dp>=400){
                    popup.setFramed(dp==400);
                    layout(popup,width,-1);
                    box(popup);box(popup.getChildAt(0));box(popup.getChildAt(1));
                }
            }
        }
    }
    private void library(Context c) throws Exception {
        ArrayList<AndroidWidgetPicker.Item> items=new ArrayList<>();
        int[] selected={0};
        for(int i=0;i<17;i++)items.add(new AndroidWidgetPicker.Item("Group "+i,"test."+i,"Panel "+i,
                "1 × 1","","","",true,new ColorDrawable(Color.BLUE),new ColorDrawable(Color.GRAY),
                ()->new ColorDrawable(Color.RED),()->selected[0]++));
        var picker=new AndroidWidgetPicker(c,items,null);
        try {
            var rows=picker.rows;
            for(int[] size:new int[][]{{1920,1080},{810,1080},{1080,810},{1920,1080}}){
                picker.resize(size[0],size[1]);
                int w=picker.getWindow().getAttributes().width,h=picker.getWindow().getAttributes().height;
                layout(picker.panel,w,h);
                int cols=rows.columns;
                check(cols==AndroidWidgetPicker.columnsForWindow(size[0],size[1]),"Columns");
                int base=(rows.groups.size()+cols-1)/cols;
                View[] headers=new View[base];
                for(int k=0;k<base;k++)headers[k]=rows.getChildAt(k);
                for(int index:new int[]{0,1,16,16,5,5}){
                    var group=rows.groups.get(index);
                    var before=rows.opened;
                    group.heading.performClick();
                    layout(picker.panel,w,h);
                    boolean open=before!=group;
                    check(rows.opened==(open?group:null),"Open group");
                    if(before!=null)check(before.grid.cards.isEmpty()&&before.details.getParent()==null,"Old preview retained");
                    check(rows.getChildCount()==base+(open?1:0),"Row count");
                    int slot=index/cols+1;
                    if(open){
                        check(rows.getChildAt(slot)==group.details&&group.details.getWidth()==rows.getWidth(),"Details row");
                        box(group.details);
                    }
                    for(int k=0;k<base;k++){
                        View row=rows.getChildAt(k+(open&&k>=slot?1:0));
                        if(row!=headers[k])rowChanges++;
                        rowChecks++;
                        check(row==rows.groups.get(k*cols).heading.getParent(),"Heading order");
                        box(row);
                    }
                }
            }
            var old=rows.groups.get(0);
            var filter=AndroidWidgetPicker.class.getDeclaredMethod("filter");
            filter.setAccessible(true);
            picker.search.setText("Group 16");filter.invoke(picker);layout(picker.panel,900,620);
            check(rows.groups.size()==1&&rows.opened==rows.groups.get(0),"Filter");
            var match=rows.opened;
            if(rowChanges==0){
                old.heading.performClick();layout(picker.panel,900,620);
                check(rows.opened==match&&old.grid.cards.isEmpty(),"Stale search heading");
            }
            picker.search.setText("nothing");filter.invoke(picker);layout(picker.panel,900,620);
            check(rows.groups.isEmpty()&&rows.opened==null&&rows.getChildCount()==1,"Empty results");
            check(selected[0]==0,"Unrequested selection");
        } finally {picker.dismiss();}
    }
    void run(Context c,Bundle result) throws Exception {
        mainControls(c);
        gestures(c);
        sample(c);
        adaptive(c);
        library(c);
        result.putString("controls",temporary+","+measureCalls+","+rowChanges+","+rowChecks);
        result.putString("drawings",pictures.toString());
        result.putString("layout",Integer.toString(bounds.toString().hashCode()));
        check(temporary==0&&measureCalls==4&&rowChanges==0&&rowChecks>100,"Repeated control allocations");
    }
}
