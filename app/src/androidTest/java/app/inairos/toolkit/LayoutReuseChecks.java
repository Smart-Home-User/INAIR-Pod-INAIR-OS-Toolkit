package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.Arrays;
import java.util.IdentityHashMap;

/** Detached, synthetic views. Warm each arrangement and then alternate the same window sizes. */
final class LayoutReuseChecks {
    private final IdentityHashMap<Object,Boolean> seen=new IdentityHashMap<>();
    private final int[] created=new int[5];
    private int samples, hash=1;
    private boolean warm;

    private static void require(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
    }
    private void item(int area,Object object){
        require(object!=null,"Missing measured object");
        if(seen.put(object,Boolean.TRUE)==null && warm)created[area]++;
    }
    private void box(View v){
        require(v.getWidth()>0 && v.getHeight()>0,"Missing bounds, sample "+samples+" "+v.getClass().getSimpleName()+" "+v.getWidth()+"x"+v.getHeight()+" parent "+(v.getParent()==null?"root":v.getParent().getClass().getSimpleName())+" "+new Throwable().getStackTrace()[1].getLineNumber());
        hash=31*hash+v.getLeft();hash=31*hash+v.getTop();
        hash=31*hash+v.getRight();hash=31*hash+v.getBottom();
    }
    private void measure(View v,int w,int h){
        v.forceLayout();
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.max(h,0),h<0?View.MeasureSpec.UNSPECIFIED:View.MeasureSpec.EXACTLY));
        v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());
        box(v);samples++;
    }
    private static View card(Context c,int height){
        return new View(c){
            @Override protected void onMeasure(int w,int h){
                setMeasuredDimension(MeasureSpec.getSize(w),resolveSize(height,h));
            }
        };
    }
    private void windows(Context c,int direction) throws Exception {
        var columns=Class.forName(BackupRestoreActivity.class.getName()+"$BackupColumns")
                .getDeclaredConstructor(Context.class,View.class,View.class,View.class,View.class);
        columns.setAccessible(true);
        View[] cards={card(c,121),card(c,173),card(c,234),card(c,98)};
        LinearLayout page=(LinearLayout)columns.newInstance(c,cards[0],cards[1],cards[2],cards[3]);
        var row=Class.forName(BackupRestoreActivity.class.getName()+"$BackupActions")
                .getDeclaredConstructor(Context.class,Button.class,Button.class);
        row.setAccessible(true);
        LinearLayout buttons=(LinearLayout)row.newInstance(c,new Button(c),new Button(c));
        View status=card(c,143),notes=card(c,982),actions=card(c,120);
        var update=new UpdateActivity.UpdateColumns(c,status,notes,actions,16);
        BatteryBackgroundActivity host=new BatteryBackgroundActivity();
        var attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);
        attach.setAccessible(true);attach.invoke(host,c);
        var type=Class.forName(BatteryBackgroundActivity.class.getName()+"$RuleBox");
        var rule=type.getDeclaredConstructor(BatteryBackgroundActivity.class,int.class);
        rule.setAccessible(true);
        LinearLayout battery=(LinearLayout)rule.newInstance(host,156);
        battery.getChildAt(0).setMinimumHeight(68);
        var set=type.getDeclaredMethod("setAction",View.class);
        set.setAccessible(true);set.invoke(battery,card(c,49));
        View header=card(c,134);
        header.setFocusableInTouchMode(true);
        var pin=new PinnedHeaderScroll(c,header,card(c,1180),new ToolkitScrollView(c));
        LinearLayout form=new LinearLayout(c);form.setOrientation(LinearLayout.VERTICAL);
        LinearLayout slot=new LinearLayout(c);
        form.addView(slot,new LinearLayout.LayoutParams(-1,-2));
        form.addView(card(c,848),new LinearLayout.LayoutParams(-1,-2));
        View preview=card(c,240);
        PodSetupLayout setup=new PodSetupLayout(c,preview,form);
        setup.setStackedSlot(slot);
        ScrollView wrap=new ScrollView(c);wrap.addView(setup);
        for(View v:new View[]{page,buttons,update,battery,pin,wrap})v.setLayoutDirection(direction);
        for(int pass=0;pass<=8;pass++){
            warm=pass>0;
            for(int width:new int[]{359,360,719,720,931,932,1100,1500,933,720,359}){
                boolean wide=width>=720, split=width>=932, stack=width<360;
                measure(page,width,-1);
                require(page.getChildCount()==(wide?2:4),"Backup column count");
                for(int k=0;k<4;k++){
                    ViewGroup parent=wide?(ViewGroup)page.getChildAt(k==1?1:0):page;
                    int ordinal=wide?(k<2?0:k-1):k;
                    require(parent.getChildAt(ordinal)==cards[k],"Backup order");
                    box(cards[k]);item(0,cards[k].getLayoutParams());item(0,parent);
                }
                measure(buttons,width,-1);
                require((buttons.getOrientation()==LinearLayout.VERTICAL)==stack,"Action orientation");
                for(int k=0;k<2;k++){
                    View button=buttons.getChildAt(k);
                    var lp=(LinearLayout.LayoutParams)button.getLayoutParams();
                    require(button.getHeight()==48 && lp.topMargin==(stack&&k==1?8:0)
                            && lp.getMarginStart()==(!stack&&k==1?8:0),"Action margins");
                    box(button);item(0,lp);
                }
                measure(update,width,488);
                require(split==update.split() && update.getChildCount()==(split?2:1),"Update split");
                ViewGroup first=(ViewGroup)status.getParent(),last=(ViewGroup)notes.getParent();
                require(first.getChildAt(0)==status && first.getChildAt(split?1:2)==actions
                        && last.getChildAt(split?0:1)==notes && (first!=last)==split,"Release order");
                for(View v:new View[]{status,notes,actions,first,last}){
                    box(v);item(1,v);item(1,v.getLayoutParams());
                }
                ScrollView scroll=(ScrollView)last.getParent();
                require(scroll==update.findViewWithTag(split?"update-release-scroll":"update-scroll"),"Release scroll");
                require(scroll.getScrollY()==0,"Stale update position");
                for(int k=0;k<update.getChildCount();k++){
                    View col=update.getChildAt(k);box(col);item(1,col);item(1,col.getLayoutParams());
                }
                if(width==931 || width==933){
                    scroll.scrollTo(0,116);
                    require(scroll.getScrollY()==116,"Release notes scroll");
                }
                measure(battery,width,-1);
                require((battery.getOrientation()==LinearLayout.VERTICAL)==stack,"Battery rule orientation");
                for(int k=0;k<2;k++){
                    View v=battery.getChildAt(k);box(v);item(2,v.getLayoutParams());
                }
                measure(pin,620,wide?650:300);
                require(pin.pinned()==wide && pin.divided()==wide,"Header pin");
                box(header);item(3,header.getLayoutParams());
                int h=width==932?146:520;
                setup.setViewport(h);
                measure(wrap,width,h);
                boolean pinned=wide&&h==520;
                require(preview.getParent()==(wide?setup:slot),"Stacked preview");
                require((form.getParent() instanceof ToolkitScrollView)==pinned,"Setup pin");
                box(preview);box(form);
                item(4,preview.getLayoutParams());item(4,form.getLayoutParams());
                if(pinned)item(4,((View)form.getParent()).getLayoutParams());
            }
        }
        require(header.requestFocus(),"Header focus");
        measure(pin,620,650);
        require(!pin.pinned() && header.hasFocus(),"Keep focused header");
        header.clearFocus();measure(pin,620,650);
        require(pin.pinned(),"Resume pinning");
    }
    private void checkSpacing(Context c,Bundle result){
        LinearLayout status=new LinearLayout(c);status.setOrientation(LinearLayout.VERTICAL);
        status.addView(card(c,120),new LinearLayout.LayoutParams(-1,-2));
        var inside=new LinearLayout.LayoutParams(-1,-2);
        inside.topMargin=12;
        status.addView(card(c,120),inside);
        var page=new UpdateActivity.UpdateColumns(c,status,card(c,220),card(c,120),16);
        measure(page,800,634);
        int compact=inside.topMargin;
        measure(page,1024,780);
        int full=inside.topMargin;
        var form=new LinearLayout(c);form.setOrientation(LinearLayout.VERTICAL);
        form.addView(card(c,185),new LinearLayout.LayoutParams(-1,-2));
        var below=new LinearLayout.LayoutParams(-1,-2);below.topMargin=16;
        form.addView(card(c,185),below);
        var setup=new PodSetupLayout(c,card(c,174),form);
        ScrollView wrap=new ScrollView(c);wrap.addView(setup);
        setup.setViewport(400);measure(wrap,932,400);
        int pinned=below.topMargin;
        setup.setViewport(760);measure(wrap,620,760);
        result.putString("spacing",compact+","+full+","+pinned+","+below.topMargin);
        require(compact<12 && pinned<16,"Fixture did not tighten gaps");
        for(int n:created)require(n==0,"Replaced layout objects");
        require(full==12 && below.topMargin==16,"Tight margins survived reparenting");
    }
    void run(Context base,Bundle result) throws Exception{
        Context c=PodUi.podBitmapContext(base);
        windows(c,View.LAYOUT_DIRECTION_LTR);
        windows(c,View.LAYOUT_DIRECTION_RTL);
        result.putString("allocations",Arrays.toString(created));
        result.putString("arrangements",samples+","+hash);
        checkSpacing(c,result);
    }
}
