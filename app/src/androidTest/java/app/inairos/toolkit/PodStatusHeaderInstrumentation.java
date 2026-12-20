package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import java.io.FileOutputStream;

/** Synthetic rendering/contact checks only; never operate a real backend. */
public final class PodStatusHeaderInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu"))
                &&android.os.Build.VERSION.SDK_INT==35,"Owned API35 emulator only");
        check(!ControlOverlayService.isRunning()&&!PodShizukuAction.running(),"No real backend or input ownership");
        Throwable[] error={null};runOnMainSync(()->{try{exercise();}catch(Throwable e){error[0]=e;}});if(error[0]!=null)throw error[0];
        result.putString("result","PASS: "+checks+" shared status/header geometry/composition/live refresh/contact checks");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}}
    private void exercise()throws Exception{
        var context=getTargetContext();
        for(boolean root:new boolean[]{false,true})for(boolean ready:new boolean[]{false,true})for(int page=0;page<4;page++){
            PodAccessState state=new PodAccessState();state.root=root;state.ready=ready;state.rootReady=root&&ready;
            state.page=page;state.keySaved=true;state.status=ready?"Connected":"Not connected";state.detail="";
            state.inline=true;state.controllerRequested=true;
            PodAccessView view=new PodAccessView(context);view.setState(state);layout(view,416);
            check(PodAccessFrame.valid(view.targetBounds()),"Round-safe controls on every page/state");
            boolean back=false,close=false;int[] shape=view.targetBounds();
            for(int i=3;i<shape.length;i+=5){
                if(shape[i]==PodAccessState.BACK)back=96>=shape[i+1]&&96<=shape[i+3]&&54>=shape[i+2]&&54<=shape[i+4];
                if(shape[i]==PodAccessState.CLOSE)close=320>=shape[i+1]&&320<=shape[i+3]&&54>=shape[i+2]&&54<=shape[i+4];
            }
            check(back&&close,"Back and Close match widget glyph positions and hit targets");
            if(page==0&&root&&ready)save(view,"root-controls");
            if(page==0&&!root&&!ready)save(view,"shizuku-controls");
        }
        Bitmap panel=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);panel.eraseColor(Color.BLUE);
        Bitmap sheet=Bitmap.createBitmap(416,416*WidgetPages.COUNT,Bitmap.Config.ARGB_8888);sheet.eraseColor(Color.GREEN);
        int[] actions={0};
        PodWidgetDeckWindowView physical=new PodWidgetDeckWindowView(context,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int a){}public void onWidgetAction(int a){}
            public void onAccessAction(long revision,int action){check(revision==77&&action==402,"Stable typed action after status refresh");actions[0]++;}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
        });
        physical.setEnabledPages(new int[]{0, WidgetPages.POD_SETTINGS});
        check(physical.showPage(WidgetPages.POD_SETTINGS), "Pod Settings available");
        layout(physical,416);
        float[] access = PodSettingsLayout.bounds(PodSettingsLayout.OPEN_ACCESS);
        float x = (access[0] + access[2]) / 2, y = (access[1] + access[3]) / 2;
        physical.handleRawPointer(MotionEvent.ACTION_DOWN, x, y);
        physical.handleRawPointer(MotionEvent.ACTION_UP, x, y);
        check(physical.getPage() == WidgetPages.CONTROLS, "Shizuku & Root opens Controls");
        Bitmap empty=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);physical.draw(new Canvas(empty));empty.recycle();
        check(physical.borrowPhysicalFrame(null)==null,"Controls before its first sheet/panel does not draw null bitmap");
        physical.setSheet(sheet);
        int[] targets={1,0,1,402,76,244,340,288};physical.setAccessPanel(77,targets);
        Bitmap first=physical.borrowPhysicalFrame(panel);
        check(first.getPixel(208,37)==Color.GREEN&&first.getPixel(208,200)==Color.BLUE,"Physical layer borrows live header only");
        check(first.getPixel(320,54)==Color.BLUE,"Status crop does not replace control icons");
        physical.handleRawPointer(0,200,266);sheet.eraseColor(Color.RED);physical.setSheet(sheet);
        Bitmap next=physical.borrowPhysicalFrame(panel);
        check(next==first&&next.getPixel(208,37)==Color.RED,"Frame reused and status updated without panel revision");
        physical.handleRawPointer(1,200,266);check(actions[0]==1,"Status-only refresh does not cancel a held tap");
        int[] inlineActions={0};PodAccessInlineView inline=new PodAccessInlineView(context,(o,s,r,a)->inlineActions[0]++);
        java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();panel.compress(Bitmap.CompressFormat.PNG,100,bytes);
        inline.frame(new Object(),1,77,targets,bytes.toByteArray());layout(inline,416);
        Bitmap output=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);output.eraseColor(Color.GREEN);inline.draw(new Canvas(output));
        check(output.getPixel(208,37)==Color.GREEN&&output.getPixel(208,200)==Color.BLUE,"Ordinary deck reveals the same live header region");
        long now=android.os.SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(now,now,0,200,266,0),up=MotionEvent.obtain(now,now+10,1,200,266,0);
        inline.onTouchEvent(down);inline.invalidate();inline.onTouchEvent(up);down.recycle();up.recycle();
        check(inlineActions[0]==1,"Ordinary status redraw retains typed contact");inline.clear();physical.release();
        output.recycle();sheet.recycle();panel.recycle();
        PodAccessView standalone=new PodAccessView(context);PodAccessState state=new PodAccessState();state.status="Connected";state.ready=true;
        standalone.setState(state);layout(standalone,416);save(standalone,"standalone-controls");
        View child=standalone.getChildAt(0);standalone.setState(state);check(child==standalone.getChildAt(0),"Standalone status refresh does not rebuild buttons");
    }
    private void layout(View view,int size){int exact=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY);view.measure(exact,exact);view.layout(0,0,size,size);}
    private void save(View view,String name)throws Exception{
        Bitmap image=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);view.draw(canvas);
        // Synthetic final composition uses the exact shared row, not a Pod capture.
        android.graphics.Paint background=new android.graphics.Paint(3);background.setShader(PodWidgetBackground.shader());canvas.drawRect(PodStatusArtwork.HEADER,background);
        new PodStatusArtwork(getTargetContext()).draw(canvas,100,true,true,false,new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,6300));
        try(FileOutputStream out=new FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir("header475"),name+".png"))){image.compress(Bitmap.CompressFormat.PNG,100,out);}image.recycle();
    }
    private void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
}
