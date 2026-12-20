package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.io.File;
import java.io.FileOutputStream;

/** Synthetic, unattached views only; never reads settings, secrets or a live screen. */
public final class ScrollThemeInstrumentation extends Instrumentation {
    private Context context;
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();int code=0;
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties")
                    .getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),
                    "Isolated emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No live backend permitted");
            Throwable[] failure={null};
            runOnMainSync(()->{try{
                context=new ContextThemeWrapper(getTargetContext(),R.style.Theme_INAIROSToolkit);
                paletteChecks();viewChecks();frameworkChecks();artworkChecks();preview();
            }catch(Throwable caught){failure[0]=caught;}});
            if(failure[0]!=null)throw failure[0];
            result.putString("result","PASS: "+checks+" scrollbar checks; themed palettes/contrast; transparent gutters; "
                    +"overflow/fit/dynamic height; thumb drag; content touch passthrough; hover-only color; "
                    +"native dialog drawable; scaled/clamped artwork; synthetic preview saved");code=-1;
        }catch(Throwable failure){result.putString("result",failure instanceof AssertionError
                ?"FAIL: "+failure.getMessage():"FAIL: "+failure.getClass().getSimpleName());}
        finish(code,result);
    }
    private void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    private void paletteChecks(){
        for(int surface:new int[]{PodUi.BG,PodUi.SURFACE_RAISED,PodUi.SURFACE,0})
            for(int accent:new int[]{PodUi.BLUE,PodUi.VIOLET,PodUi.SUCCESS,PodUi.SECONDARY,PodUi.CYAN,0xFF111111}){
                ScrollRailArtwork.Palette p=ScrollRailArtwork.palette(surface,PodUi.BORDER,accent);
                int bg=surface==0?PodUi.SURFACE:surface;
                check(ColorUtils.calculateContrast(p.thumb(),bg)>=3,"Thumb contrast");
                check(ColorUtils.calculateContrast(p.active(),bg)>=3,"Active thumb contrast");
                check(p.active()!=p.thumb(),"Active feedback missing");
            }
    }
    private void viewChecks()throws Exception{
        for(int[] size:new int[][]{{300,550},{600,350},{900,350}})
            for(int accent:new int[]{PodUi.BLUE,PodUi.VIOLET,PodUi.SUCCESS,PodUi.SECONDARY}){
                FrameLayout root=new FrameLayout(context);root.setBackgroundColor(PodUi.SURFACE_RAISED);
                ToolkitScrollView scroll=new ToolkitScrollView(context);scroll.setAdaptiveRailGutter(true);
                scroll.setPalette(0,PodUi.BORDER,accent);
                final int[] releases={0};
                View child=new View(context){@Override public boolean onTouchEvent(MotionEvent e){
                    if(e.getActionMasked()==MotionEvent.ACTION_UP)releases[0]++;return true;}};
                child.setMinimumHeight(dp(1000));
                scroll.addView(child,new ScrollView.LayoutParams(-1,dp(1000)));
                root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
                layout(root,dp(size[0]),dp(size[1]));
                check(scroll.getPaddingRight()==dp(ScrollRailMetrics.GUTTER),"Overflow gutter changed");
                check(!scroll.isVerticalScrollBarEnabled()&&scroll.canScrollVertically(1),"Native rail or overflow changed");
                float x=scroll.getWidth()-dp(ScrollRailMetrics.CENTER);
                float top,height;
                Bitmap normal=render(root); // Drawing computes the shared rail geometry.
                top=field(scroll,"thumbTop");height=field(scroll,"thumbHeight");
                ScrollRailArtwork.Palette p=ScrollRailArtwork.palette(0,PodUi.BORDER,accent);
                check(normal.getPixel(Math.round(x),Math.round(top+height*.5f))==p.thumb(),"Popup palette not used");
                check(normal.getPixel(scroll.getWidth()-dp(31),dp(45))==PodUi.SURFACE_RAISED,"Opaque rail slab remains");
                hover(scroll,x,top+height*.5f);
                Bitmap active=render(root);
                check(active.getPixel(Math.round(x),Math.round(top+height*.5f))==p.active(),"Hover color missing");
                check(active.getPixel(scroll.getWidth()-dp(31),dp(45))==PodUi.SURFACE_RAISED,"Hover added a box");
                hover(scroll,dp(15),dp(65));
                Bitmap quiet=render(root);
                check(quiet.getPixel(Math.round(x),Math.round(top+height*.5f))==p.thumb(),"Content hover lit rail");
                touch(scroll,MotionEvent.ACTION_DOWN,dp(15),dp(65));
                touch(scroll,MotionEvent.ACTION_UP,dp(15),dp(65));
                check(releases[0]==1,"Content touch intercepted");
                float contentEdge=scroll.getWidth()-dp(ScrollRailMetrics.GUTTER)-2;
                touch(scroll,MotionEvent.ACTION_DOWN,contentEdge,dp(65));
                touch(scroll,MotionEvent.ACTION_UP,contentEdge,dp(65));
                check(releases[0]==2,"Content edge touch intercepted by narrower gutter");
                touch(scroll,MotionEvent.ACTION_DOWN,x,top+height*.5f);
                touch(scroll,MotionEvent.ACTION_MOVE,x,scroll.getHeight()-dp(40));
                touch(scroll,MotionEvent.ACTION_UP,x,scroll.getHeight()-dp(40));
                check(scroll.getScrollY()>0,"Thumb drag stopped working");
                child.setMinimumHeight(dp(80));
                child.setLayoutParams(new ScrollView.LayoutParams(-1,dp(80)));scroll.scrollTo(0,0);
                layout(root,dp(size[0]),dp(size[1]));
                check(scroll.getPaddingRight()==0&&!scroll.canScrollVertically(1),"Fitting content retained rail gutter");
                Bitmap fitting=render(root);
                check(fitting.getPixel(scroll.getWidth()-dp(ScrollRailMetrics.CENTER),dp(45))==PodUi.SURFACE_RAISED,"Fitting content retained rail");
                for(Bitmap b:new Bitmap[]{normal,active,quiet,fitting})b.recycle();
            }
    }
    private void frameworkChecks(){
        ScrollView nativeScroll=new ScrollView(context);nativeScroll.setVerticalScrollBarEnabled(true);
        Drawable thumb=nativeScroll.getVerticalScrollbarThumbDrawable();
        check(thumb!=null,"Native dialog thumb missing");
        Bitmap b=Bitmap.createBitmap(18,70,Bitmap.Config.ARGB_8888);
        thumb.setBounds(6,4,12,66);thumb.draw(new Canvas(b));
        check(b.getPixel(9,30)==0xFF548BDD,"Native dialog thumb not themed");
        thumb.setState(new int[]{android.R.attr.state_pressed});b.eraseColor(0);thumb.draw(new Canvas(b));
        check(b.getPixel(9,30)==0xFF84ABE6,"Native dialog active state not themed");
        check(b.getPixel(0,30)==0,"Native dialog thumb has a box");b.recycle();
    }
    private void artworkChecks(){
        for(float scale:new float[]{.75f,1f,1.5f,2f,3f}){
            Bitmap b=Bitmap.createBitmap(200,340,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(b);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            ScrollRailArtwork.track(c,p,100,40,300,-400,60,scale,ScrollRailArtwork.PAGE,false);
            check(b.getPixel(100,50)==ScrollRailArtwork.PAGE.thumb(),"Thumb escaped top clamp");
            b.eraseColor(0);
            ScrollRailArtwork.track(c,p,100,40,300,800,800,scale,ScrollRailArtwork.POD,false);
            check(b.getPixel(100,50)==ScrollRailArtwork.POD.thumb()&&b.getPixel(100,290)==ScrollRailArtwork.POD.thumb(),
                    "Oversized thumb escaped bounds");
            check(b.getPixel(100,20)==0&&b.getPixel(100,320)==0,"Track escaped viewport");
            check(b.getPixel(100-Math.round(6*scale),160)==0,"Rail background painted");b.recycle();
        }
    }
    private void preview()throws Exception{
        Bitmap atlas=Bitmap.createBitmap(1360,560,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(atlas);c.drawColor(PodUi.BG);
        String[] titles={"Page · blue","Popup · violet","Setup · green","Picker · neutral"};
        int[] accents={PodUi.BLUE,PodUi.VIOLET,PodUi.SUCCESS,PodUi.SECONDARY};
        Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(PodUi.TEXT);label.setTextSize(18);
        for(int i=0;i<4;i++){
            c.drawText(titles[i],i*340+14,28,label);
            FrameLayout root=new FrameLayout(context);root.setBackgroundColor(PodUi.SURFACE_RAISED);
            ToolkitScrollView scroll=new ToolkitScrollView(context);scroll.setPalette(0,PodUi.BORDER,accents[i]);
            LinearLayout rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);
            for(int row=0;row<12;row++){
                TextView t=new TextView(context);t.setText("Example option "+(row+1));t.setTextColor(PodUi.TEXT);
                t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(16));t.setGravity(android.view.Gravity.CENTER_VERTICAL);
                t.setPadding(dp(14),0,0,0);t.setBackground(PodUi.roundRect(PodUi.SURFACE,PodUi.BORDER,12,context));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(54));lp.bottomMargin=dp(10);rows.addView(t,lp);
            }
            rows.setPadding(dp(12),dp(12),0,0);scroll.addView(rows);root.addView(scroll);
            layout(root,dp(320),dp(480));
            int save=c.save();c.translate(i*340+10,48);c.scale(1f/PodUi.scale(context),1f/PodUi.scale(context));root.draw(c);c.restoreToCount(save);
        }
        File output=new File(getTargetContext().getExternalFilesDir(null),"scrollbar410-preview.png");
        try(FileOutputStream stream=new FileOutputStream(output)){check(atlas.compress(Bitmap.CompressFormat.PNG,100,stream),"Preview write failed");}
        atlas.recycle();
    }
    private float field(Object owner,String name)throws Exception{
        java.lang.reflect.Field f=ToolkitScrollView.class.getDeclaredField(name);f.setAccessible(true);return f.getFloat(owner);
    }
    private int dp(float value){return PodUi.dp(context,value);}
    private void layout(View root,int width,int height){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));root.layout(0,0,width,height);}
    private Bitmap render(View view){Bitmap b=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));return b;}
    private void touch(View view,int action,float x,float y){long now=SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,action,x,y,0);
        view.dispatchTouchEvent(e);e.recycle();}
    private void hover(View view,float x,float y){long now=SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,MotionEvent.ACTION_HOVER_MOVE,x,y,0);
        e.setSource(InputDevice.SOURCE_MOUSE);view.dispatchGenericMotionEvent(e);e.recycle();}
}
