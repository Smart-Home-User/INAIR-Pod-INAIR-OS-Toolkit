package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises the production layouts and live preview in the guarded emulator fixture. */
final class CardDrawChecks {
    private final StringBuilder layouts = new StringBuilder(), pixels = new StringBuilder();
    private int placements, rows, paths, stacks, slots;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Tile extends LinearLayout {
        int height, releases;
        Tile(Context c, int height) {
            super(c);
            this.height = height;
            setClickable(true);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked()==MotionEvent.ACTION_UP) releases++;
            return super.onTouchEvent(e);
        }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), resolveSize(height, h));
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        var f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void layout(ViewGroup view, int width) {
        view.forceLayout();
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private int bounds(ViewGroup group) {
        int hash = group.getWidth() * 31 + group.getHeight();
        for (int i=0; i<group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            hash = 31*hash + child.getVisibility();
            if (child.getVisibility()==View.GONE) continue;
            hash = 31*hash + child.getLeft();
            hash = 31*hash + child.getTop();
            hash = 31*hash + child.getRight();
            hash = 31*hash + child.getBottom();
            if (child instanceof ViewGroup nested) hash = 31*hash + bounds(nested);
        }
        return hash;
    }

    private void sample(ViewGroup group, int width) {
        layout(group, width);
        layouts.append(bounds(group)).append(',');
    }

    private void cards(Context c) throws Exception {
        LinearLayout source = new LinearLayout(c);
        Tile a = new Tile(c,120), b = new Tile(c,60), tail = new Tile(c,35);
        source.addView(a); source.addView(b); source.addView(tail);
        SettingsCardsLayout grid = new SettingsCardsLayout(c, source);
        grid.setSpanLoneCard(true);
        Field placement = field(SettingsCardsLayout.class, "placement");
        sample(grid,1000);
        Object previous = placement.get(grid);
        View left = grid.getChildAt(0), right = grid.getChildAt(1);
        ViewGroup.LayoutParams params = tail.getLayoutParams();
        check(tail.getParent()==b.getParent(),"Right stack shorter");
        for (int i=0; i<112; i++) {
            a.height = i%2==0 ? 30 : 120;
            a.forceLayout();
            layout(grid,1000);
            check(tail.getParent()==(i%2==0 ? a : b).getParent(),"Stale placement");
            Object current = placement.get(grid);
            if (current!=previous) placements++;
            previous = current;
            if (left!=grid.getChildAt(0)) stacks++;
            if (right!=grid.getChildAt(1)) stacks++;
            if (params!=tail.getLayoutParams()) slots++;
            left=grid.getChildAt(0); right=grid.getChildAt(1); params=tail.getLayoutParams();
        }
        View stack = grid.getChildAt(0);
        for (int i=0; i<112; i++) layout(grid,1000);
        check(stack==grid.getChildAt(0),"Unchanged cards reparented");
        a.height=60; a.forceLayout(); sample(grid,1000);
        check(tail.getParent()==a.getParent(),"Equal columns prefer first");
        a.setVisibility(View.GONE); sample(grid,1000);
        check(b.getTop()==0 && tail.getTop()==0 && b.getParent()!=tail.getParent(),"Hidden gap");
        b.setVisibility(View.GONE); sample(grid,1000);
        check(tail.getWidth()==1000 && grid.getChildCount()==1,"Lone card");
        tail.setVisibility(View.GONE); sample(grid,1000);
        a.setVisibility(View.VISIBLE); b.setVisibility(View.VISIBLE); tail.setVisibility(View.VISIBLE);
        grid.setMatchRowHeights(true);
        a.height=140; a.forceLayout(); sample(grid,1000);
        check(b.getHeight()==140,"Pair expansion");
        a.height=12; a.forceLayout(); sample(grid,1000);
        check(b.getHeight()==60 && a.getHeight()==60,"Pair shrink");
        for (int w : new int[]{719,720,1440,1730,460,1000}) sample(grid,w);
        b.setVisibility(View.INVISIBLE); sample(grid,1000);
        check(b.getParent()!=a.getParent(),"Invisible card occupies slot");
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); sample(grid,1000);
        LinearLayout pair = new LinearLayout(c);
        for (int h : new int[]{48,92}) {
            LinearLayout box=new LinearLayout(c);
            box.addView(new Tile(c,h));
            pair.addView(box);
        }
        SettingsCardsLayout equal=new SettingsCardsLayout(c,pair);
        equal.setMatchPairHeights(true);
        for (int w : new int[]{920,490,920}) sample(equal,w);
        sample(new SettingsCardsLayout(c, new LinearLayout(c)),1000);
    }

    private void tiles(DrawGesturesActivity page) throws Exception {
        var type = Class.forName(DrawGesturesActivity.class.getName()+"$TileGrid");
        var ctor = type.getDeclaredConstructor(DrawGesturesActivity.class, Context.class);
        ctor.setAccessible(true);
        ViewGroup grid = (ViewGroup)ctor.newInstance(page,page);
        Field heights = field(type,"rowHeights"), create = field(DrawGesturesActivity.class,"newGesture");
        Object original = create.get(page);
        Tile first=new Tile(page,140), second=new Tile(page,36), add=new Tile(page,60);
        try {
            create.set(page,add);
            grid.addView(first); grid.addView(second); grid.addView(new Tile(page,47)); grid.addView(add);
            int tile=PodUi.dp(page,300), gap=PodUi.dp(page,10);
            int two=2*tile+gap, three=3*tile+2*gap, wide=three+60;
            sample(grid,wide);
            check(add.getLeft()+add.getRight()==wide,"Centered new gesture");
            Object last = heights.get(grid);
            for (int i=0; i<112; i++) {
                layout(grid,wide);
                Object now=heights.get(grid);
                if (now!=last) rows++;
                last=now;
            }
            first.height=20; first.forceLayout(); sample(grid,wide);
            check(first.getHeight()==47 && second.getHeight()==47,"Gesture row shrink");
            for (int w : new int[]{400,two-1,two,three-1,three,wide+200,wide}) sample(grid,w);
            for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                MotionEvent e=MotionEvent.obtain(5,10,action,wide/2f,add.getTop()+10,0);
                try { check(grid.dispatchTouchEvent(e),"Tap missed"); } finally { e.recycle(); }
            }
            check(add.releases==1 && second.releases==0,"Wrong gesture tile");
            grid.removeAllViews(); sample(grid,wide);
            check(grid.getHeight()==0,"Empty gestures");
            grid.addView(add); sample(grid,640);
        } finally { create.set(page,original); }
    }

    private static final class Trace extends Canvas {
        final Bitmap bitmap;
        final int[] argb;
        Path previous;
        int changed, draws;
        Trace(Bitmap bitmap) {
            super(bitmap);
            this.bitmap = bitmap;
            argb = new int[bitmap.getWidth()*bitmap.getHeight()];
        }
        @Override public void drawPath(Path path, Paint paint) {
            if (previous!=path) changed++;
            previous=path;
            draws++;
            super.drawPath(path,paint);
        }
        int hash() {
            bitmap.getPixels(argb,0,bitmap.getWidth(),0,0,bitmap.getWidth(),bitmap.getHeight());
            return Arrays.hashCode(argb);
        }
    }

    private void preview(Context c) throws Exception {
        Class<?> type=Class.forName(DrawGesturesActivity.class.getName()+"$ShapeView");
        var ctor=type.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        View view=(View)ctor.newInstance(c);
        var live=type.getDeclaredMethod("setLive",float[].class,float[][].class,int.class,boolean.class);
        var clear=type.getDeclaredMethod("clear");
        var saved=type.getDeclaredMethod("setShape",float[].class,int.class);
        live.setAccessible(true); clear.setAccessible(true); saved.setAccessible(true);
        view.layout(0,0,192,192);
        Trace out = new Trace(Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888));
        float[] a={0,0,88,98,116,124,144,150}, b={13,330,223,185,345,90};
        float[][] both={a,b};
        live.invoke(view,a,both,2,false);
        view.draw(out);
        out.draws=out.changed=0;
        for(int i=0;i<112;i++) {
            a[6]=144+i;
            live.invoke(view,a,both,2,false);
            view.draw(out);
        }
        check(out.draws==224,"Missing finger lines");
        paths=out.changed;
        float[] still={40,60,40,60,40,60}, tap={270,140}, edge={100,108,206,208,434,-50};
        float[] growing=new float[258];
        for (int i=0;i<growing.length;i++) growing[i]=(i*43)%416;
        for (float[][] data : new float[][][]{both,{growing,b},{growing},{tap,still},{edge,still,tap},{null,a},{a,a},{tap},{still},{edge},{b},{a},both}) {
            for(boolean done : new boolean[]{false,true}) {
                int before=Arrays.deepHashCode(data);
                out.bitmap.eraseColor(0);
                live.invoke(view,data[0]==null?a:data[0],data.length>1?data:null,data.length,done);
                view.draw(out);
                check(before==Arrays.deepHashCode(data),"Changed gesture input");
                pixels.append(out.hash()).append(',');
            }
        }
        saved.invoke(view,a,1); out.bitmap.eraseColor(0); view.draw(out); pixels.append(out.hash()).append(',');
        clear.invoke(view); out.bitmap.eraseColor(0); view.draw(out); pixels.append(out.hash());
        out.bitmap.recycle();
    }

    void run(Instrumentation inst, Bundle result) throws Exception {
        Context c=inst.getTargetContext();
        DrawGesturesActivity page=(DrawGesturesActivity)inst.startActivitySync(
                new Intent(c, DrawGesturesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure=new AtomicReference<>();
        inst.runOnMainSync(()->{
            try { cards(PodUi.podBitmapContext(page)); tiles(page); preview(page); }
            catch(Throwable e) { failure.set(e); }
            finally { page.finish(); }
        });
        if(failure.get()!=null) throw new AssertionError(failure.get());
        result.putString("cardDraw",placements+","+rows+","+paths+","+stacks+","+slots+"|"+layouts+"|"+pixels);
        int replacements = placements+rows+paths+stacks+slots;
        check(replacements==0,"repeated layout and preview objects "+replacements);
    }
}
