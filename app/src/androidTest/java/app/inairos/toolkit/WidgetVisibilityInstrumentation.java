package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Actual app UI in an isolated emulator; no real backend, sensor or provider data. */
public final class WidgetVisibilityInstrumentation extends Instrumentation {
    private int checks;private Activity owner;private View root;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35,"Owned API35 emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real backend");
        for(String name:new String[]{"inair_os_toolkit","widget_navigation"})getTargetContext().getSharedPreferences(name,0).edit().clear().commit();
        // Isolate UI from the app's default-on asynchronous boot recovery.
        runOnMainSync(()->{AppPreferences.setStartOnBootEnabled(getTargetContext(),false);
            AppPreferences.setControllerRequested(getTargetContext(),false);
            getTargetContext().stopService(new Intent(getTargetContext(),ControlOverlayService.class));});
        waitForIdleSync();
        owner=startActivitySync(new Intent(getTargetContext(),WidgetDeckSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();setInTouchMode(false);root=((ViewGroup)owner.findViewById(android.R.id.content)).getChildAt(0);
        main(()->{
            layout(PodUi.dp(owner,320),PodUi.dp(owner,720));save("deck472-narrow.png");
            layout(1080,1920);save("deck472-portrait.png");layout(1920,1080);save("deck472-wide.png");
            check(find("widget-shortcut-section").getVisibility()==View.GONE,"No irrelevant shortcut controls in page-order mode");
            int qr=AppPreferences.WidgetPage.QR.id;int[] before=state().full;int shownBefore=state().enabled.length;
            find("widget-name-"+qr).performClick();check(AppPreferences.isWidgetPageEnabled(owner,AppPreferences.WidgetPage.QR),"Name cannot hide page");
            check(((WidgetDeckSettingsActivity)owner).previewDialog()==null,"Name alone does not open the preview");
            find("widget-preview-"+qr).performClick();check(AppPreferences.isWidgetPageEnabled(owner,AppPreferences.WidgetPage.QR),"Preview cannot hide page");
            WidgetPreviewDialog named=((WidgetDeckSettingsActivity)owner).previewDialog();
            check(named!=null&&named.isShowing()&&named.page()==AppPreferences.WidgetPage.QR,"Preview opens the floating preview");named.dismiss();
            click("widget-eye-"+qr);check(!AppPreferences.isWidgetPageEnabled(owner,AppPreferences.WidgetPage.QR),"Eye hides page");
            check(Arrays.equals(before,state().full),"Hiding keeps saved order");
            click("widget-filter-hidden");check(find("widget-page-"+qr)!=null&&find("widget-page-0")==null,"Hidden-only rows");
            check(!find("widget-up-"+qr).isEnabled()&&!find("widget-down-"+qr).isEnabled(),"Filtered reorder disabled");
            check(find("widget-eye-"+qr).isEnabled(),"Gray hidden eye remains actionable");
            click("widget-eye-"+qr);check(state().enabled.length==shownBefore&&Arrays.equals(before,state().full),"Restore retains position");
            check(((ViewGroup)find("widget-page-rows")).getChildCount()==1,"Empty filter message replaces rows");
            click("widget-filter-all");click("widget-eye-"+qr);click("widget-preferred-"+qr);
            check(AppPreferences.getPreferredHomeWidget(owner)==AppPreferences.WidgetPage.QR&&WidgetNavigationState.contains(state().enabled,qr),"Preferred shows hidden page");
            filterContract();
        });
        // Same preference transaction used by the Pod; verify live listener refresh, not reopening.
        main(()->check(WidgetNavigationSettings.apply(owner,state().wire(),WidgetNavigationState.SWITCH,-1,null),"Enter shortcuts-only"));
        Thread.sleep(150);waitForIdleSync();
        main(()->check(WidgetNavigationSettings.apply(owner,state().wire(),WidgetNavigationState.HIDE_SHORTCUT,AppPreferences.WidgetPage.QR.id,null),"Pod-style hide shortcut transaction"));
        Thread.sleep(150);waitForIdleSync();
        main(()->{
            int qr=AppPreferences.WidgetPage.QR.id;
            check(((WidgetPageRow)find("widget-shortcut-"+qr)).state.getText().toString().equals("Button hidden"),"Pod shortcut change updates open main page");
            check(WidgetNavigationState.contains(state().enabled,qr),"Pod shortcut hiding leaves page visible");
            check(WidgetNavigationSettings.apply(owner,state().wire(),WidgetNavigationState.SHOW_SHORTCUT,qr,null),"Pod-style show shortcut transaction");
        });
        Thread.sleep(150);waitForIdleSync();
        main(()->{
            check(find("widget-shortcut-section").getVisibility()==View.VISIBLE,"Live mode preference updates main page");
            int qr=AppPreferences.WidgetPage.QR.id;int[] pages=state().full;
            click("widget-shortcut-eye-"+qr);check(WidgetNavigationState.contains(state().hidden,qr)&&WidgetNavigationState.contains(state().enabled,qr),"Shortcut hides without hiding page");
            int[] enabled=state().enabled;String stale=state().wire();click("widget-shortcut-up-"+qr);
            check(Arrays.equals(pages,state().full)&&Arrays.equals(enabled,state().enabled),"Shortcut reorder leaves pages unchanged");
            check(!WidgetNavigationSettings.moveShortcut(owner,stale,qr,1),"Stale shortcut reorder rejected");
            int[] ordered=state().shortcuts;click("widget-shortcut-eye-"+qr);
            check(Arrays.equals(ordered,state().shortcuts)&&!WidgetNavigationState.contains(state().hidden,qr),"Restore preserves shortcut position");
            click("widget-eye-"+qr);check(!find("widget-shortcut-eye-"+qr).isEnabled(),"Hidden page shortcut cannot pretend to be available");
            click("widget-filter-hidden");layout(1080,1920);save("deck472-hidden.png");
            click("widget-eye-"+qr);check(WidgetNavigationState.contains(state().buttons(),qr),"Page restore also restores its shortcut as Pod does");
            click("widget-filter-all");layout(1920,1080);ToolkitScrollView scroll=root.findViewWithTag("widget-deck-scroll");scroll.scrollTo(0,Math.max(0,((View)find("widget-shortcut-section")).getTop()-16));save("deck472-shortcuts.png");scroll.scrollTo(0,0);
            click("widget-shortcut-eye-"+qr);click("widget-preferred-"+qr);
            check(WidgetNavigationState.contains(state().hidden,qr),"Preferred on an already visible page does not unhide its independent shortcut");
            for(int id:state().enabled){
                check(WidgetPages.isDeckPage(id)&&find("widget-eye-"+id)!=null,"Every enabled group has a row "+id);
                if(id!=AppPreferences.WidgetPage.CLOCK.id&&id!=WidgetPages.SHORTCUTS)click("widget-eye-"+id);
            }
            check(find("widget-eye-"+RemoteControlsLayout.MEDIA_PAGE)==null&&find("widget-eye-"+WidgetPages.DEBUGGING)==null,
                    "Media and Debugging use their parent visibility controls");
            check(!find("widget-eye-0").isEnabled()&&state().enabled.length==2,"Last content page protected");
            check(!AppPreferences.isControllerRequested(owner)&&!ControlOverlayService.isRunning(),"Customization does not start service");
        });
        main(()->check(WidgetNavigationSettings.apply(owner,state().wire(),WidgetNavigationState.SHOW_PAGE,AppPreferences.WidgetPage.QR.id,null),"Pod-style restore transaction"));
        Thread.sleep(150);waitForIdleSync();main(()->check(((WidgetPageRow)find("widget-page-"+AppPreferences.WidgetPage.QR.id)).state.getText().toString().startsWith("Page "),"Live external preference change visible"));
        result.putString("result","PASS: "+checks+" widget eye/filter/shortcut/ordering/live preference/last-page/accessibility checks; emulator only");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}finally{if(owner!=null)runOnMainSync(owner::finish);}}
    private WidgetNavigationState state(){return WidgetNavigationSettings.snapshot(owner);}
    private View find(String tag){return root.findViewWithTag(tag);}
    private void click(String tag){View v=find(tag);check(v!=null&&v.isEnabled(),"Action available: "+tag);v.performClick();}
    private void filterContract(){
        int[] calls={0};WidgetVisibilityFilter f=new WidgetVisibilityFilter(owner,value->calls[0]++);
        f.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(owner,240),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));f.layout(0,0,f.getMeasuredWidth(),f.getMeasuredHeight());
        f.select(2);check(calls[0]==0,"Programmatic selection no callback");f.findViewWithTag("widget-filter-shown").performClick();check(calls[0]==1,"One callback per change");
        for(int selection=0;selection<3;selection++){
            f.select(selection);
            f.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(owner,240),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));f.layout(0,0,f.getMeasuredWidth(),f.getMeasuredHeight());
            for(int i=0;i<f.getChildCount();i++){TextView t=(TextView)f.getChildAt(i);check(t.getWidth()>=PodUi.dp(owner,48)&&t.getHeight()>=PodUi.dp(owner,48),"Filter full targets at240");check(t.getPaint().measureText(t.getText().toString())<=t.getWidth()-t.getPaddingLeft()-t.getPaddingRight(),"Filter text fits");
                check(t.isSelected()==(selection==i),"Selected and unselected labels checked");
                check(t.getGravity()==android.view.Gravity.CENTER,"Filter labels centered horizontally and vertically");
                check(t.getLayout().getWidth()==t.getWidth()-t.getPaddingLeft()-t.getPaddingRight(),"Text layout uses actual segment width, not a scrolling surface");
                float textCenter=(t.getLayout().getLineLeft(0)+t.getLayout().getLineRight(0))*.5f;
                check(Math.abs(textCenter-t.getLayout().getWidth()*.5f)<1f,"Measured text centered within segment");}
        }
        WidgetPageRow hidden=new WidgetPageRow(owner,"Test",0,false,false,true,true,()->{},()->{},()->{},()->{});
        View eye=hidden.eye;int px=PodUi.dp(owner,48);eye.measure(View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY));eye.layout(0,0,px,px);
        Bitmap enabled=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888),disabled=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888),hover=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);
        eye.draw(new Canvas(enabled));eye.setHovered(true);eye.draw(new Canvas(hover));check(!enabled.sameAs(hover),"Hidden eye hover is visible");eye.setHovered(false);eye.setEnabled(false);eye.draw(new Canvas(disabled));
        int strongestEnabled=strongest(enabled),strongestDisabled=strongest(disabled);
        check(android.graphics.Color.alpha(strongestEnabled)==255&&android.graphics.Color.alpha(strongestDisabled)==255,"Hidden and unavailable eyes both draw solid strokes");
        double card=luminance(PodUi.DIALOG_FILL),live=luminance(strongestEnabled),off=luminance(strongestDisabled);
        check(contrast(off,card)>=3.0,"Unavailable eye reaches 3:1 on the card");
        check(contrast(live,off)>=1.4,"Unavailable eye stays clearly quieter than a live eye");
        View up=new WidgetPageRow(owner,"Test",0,false,false,false,true,()->{},()->{},()->{},()->{}).up;
        up.measure(View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(px,View.MeasureSpec.EXACTLY));up.layout(0,0,px,px);
        Bitmap arrow=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888);up.draw(new Canvas(arrow));
        check(!up.isEnabled()&&contrast(luminance(strongest(arrow)),card)>=3.0,"Unavailable arrow reaches 3:1 on the card");
        arrow.recycle();enabled.recycle();disabled.recycle();hover.recycle();
    }
    /** The most opaque, then brightest, stroke pixel. */
    private static int strongest(Bitmap image){
        int best=0;for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){int c=image.getPixel(x,y);
            if(android.graphics.Color.alpha(c)>android.graphics.Color.alpha(best)||(android.graphics.Color.alpha(c)==android.graphics.Color.alpha(best)&&luminance(c)>luminance(best)))best=c;}
        return best;
    }
    private static double luminance(int color){
        double[] channel={android.graphics.Color.red(color),android.graphics.Color.green(color),android.graphics.Color.blue(color)};
        for(int i=0;i<3;i++){double v=channel[i]/255.0;channel[i]=v<=.03928?v/12.92:Math.pow((v+.055)/1.055,2.4);}
        return .2126*channel[0]+.7152*channel[1]+.0722*channel[2];
    }
    private static double contrast(double a,double b){return (Math.max(a,b)+.05)/(Math.min(a,b)+.05);}
    private void layout(int w,int h){root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));root.layout(0,0,w,h);}
    private void save(String name)throws Exception{Bitmap image=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);root.draw(new Canvas(image));try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name))){image.compress(Bitmap.CompressFormat.PNG,100,out);}image.recycle();}
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private interface Work{void run()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new AssertionError(error.get());}
}
