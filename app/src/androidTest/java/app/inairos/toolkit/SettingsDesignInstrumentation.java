package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic emulator-only Settings Hub rendering. Never activates permission/device actions. */
public final class SettingsDesignInstrumentation extends Instrumentation {
    private String phase;
    private Activity owner;
    private int checks;
    private final List<String> fitIssues=new ArrayList<>();
    private boolean dumpLabels, settingsSearch, trackpadFeel, inairSettings;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);dumpLabels=args!=null&&args.containsKey("dumpLabels");settingsSearch=args!=null&&args.containsKey("settingsSearch");trackpadFeel=args!=null&&args.containsKey("trackpadFeel");phase=args!=null&&"before".equals(args.getString("phase"))?"before":"after";
        inairSettings = args != null && args.containsKey("inairSettings");
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35
                    &&android.os.Process.myUid()>=10000&&"app.inairos.toolkit".equals(getTargetContext().getPackageName()),"Owned ordinary-UID API35 fixture only");
            check(getTargetContext().getSharedPreferences("inair_os_toolkit",android.content.Context.MODE_PRIVATE).edit()
                    .putBoolean("controller_requested",false).putBoolean("start_on_boot",false).commit(),"Isolate synthetic auto-start");
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);start();
        }catch(Throwable error){Bundle result=new Bundle();result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        if (inairSettings) {
            try {
                InairSettingsChecks.run(this);
                result.putString("result", "PASS: INAIR settings card, fan detection and native write contracts");
                finish(-1, result);
            } catch (Throwable error) {
                result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
                finish(0, result);
            }
            return;
        }
        if(settingsSearch){
            try{result.putString("result","PASS: "+SettingsSearchChecks.run(this));finish(-1,result);}
            catch(Throwable error){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}
            return;
        }
        if(trackpadFeel){
            // The real virtual-mouse chain, Classic vs PC-style pointer (TrackpadFeelChecks).
            try{String feel=TrackpadFeelChecks.run(this);result.putString("result",feel.startsWith("SKIPPED")?feel:"PASS: "+feel);finish(-1,result);}
            catch(Throwable error){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}
            return;
        }
        if(dumpLabels){
            // Development aid for the settings search: the labels each settings page shows.
            try{result.putString("result","PASS: "+SettingsLabelDump.run(this));finish(-1,result);}
            catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}
            return;
        }
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35,"Isolated API35 emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No live backend/controller allowed");
            owner=startActivitySync(new Intent(getTargetContext(),SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();setInTouchMode(false);
            main(()->{
                Field mode=SettingsHubActivity.class.getDeclaredField("renderedWindowClass");mode.setAccessible(true);
                String[] methods={"buildSettingsPage","buildPermissionsPage","buildResourcesPage"};
                String[] names={"settings","permissions","resources"};
                for(int p=0;p<methods.length;p++){
                    Method build=SettingsHubActivity.class.getDeclaredMethod(methods[p]);build.setAccessible(true);
                    mode.set(owner,PodUi.WindowClass.WIDE);View page=(View)build.invoke(owner);
                    layout(page,dp(1280),dp(600));
                    if(p==2){
                        check(hasText(page,"Other useful apps"),"Other useful apps card title");
                        check(hasText(page,"Easy Drawer"),"Easy Drawer resource title");
                        check(hasDescription(page,"Play Store for Easy Drawer")
                                &&hasDescription(page,"View setup guide on Reddit for Easy Drawer"),"Easy Drawer destinations accessible");
                        check(hasText(page,"DroidOS Launcher")&&hasText(page,"Display & remote apps"),"DroidOS remains in display resources");
                    }
                    saveFull(page,names[p]+"-"+phase+".png");
                    for(int[] size:new int[][]{{320,480},{440,720},{720,620},{1280,620}}){
                        float ratio=size[0]/(float)size[1];mode.set(owner,ratio<.9f?PodUi.WindowClass.PORTRAIT:ratio>1.5f?PodUi.WindowClass.WIDE:PodUi.WindowClass.LANDSCAPE);
                        View sample=(View)build.invoke(owner);layout(sample,dp(size[0]),dp(size[1]));fit(sample,names[p]+" "+size[0]);
                        ScrollView scroll=findScroll(sample);check(scroll!=null&&scroll.getHeight()>0,"Page retains scroll viewport");
                        if(size[0]==320)saveFull(sample,names[p]+"-narrow-"+phase+".png");
                    }
                }
                // Exercise real tab callbacks and fixed headers, not only detached page bodies.
                Field pending=SettingsHubActivity.class.getDeclaredField("responsiveRebuildPending");pending.setAccessible(true);pending.set(owner,true);
                Field tabField=SettingsHubActivity.class.getDeclaredField("tabs");tabField.setAccessible(true);
                List<TextView> tabViews=(List<TextView>)tabField.get(owner);
                ViewGroup actualContent=owner.findViewById(android.R.id.content);View root=actualContent.getChildAt(0);
                Field titleField=SettingsHubActivity.class.getDeclaredField("pageTitle");titleField.setAccessible(true);
                for(int width:new int[]{320,1280}){
                    mode.set(owner,width==320?PodUi.WindowClass.PORTRAIT:PodUi.WindowClass.WIDE);
                    for(int tab=0;tab<3;tab++){
                        check(tabViews.get(tab).performClick(),"Real tab callback");layout(root,dp(width),dp(620));
                        check(((TextView)titleField.get(owner)).getText().toString().equals(new String[]{"Settings","Permissions","Resources"}[tab]),"Tab title updates");
                        fit(root,"header "+names[tab]+" "+width);saveViewport(root,names[tab]+"-viewport-"+width+"-"+phase+".png");
                        ScrollView viewport=findScroll(root);check(viewport!=null&&viewport.getHeight()>dp(160),"Body below fixed header");
                        if(viewport.getChildAt(0).getHeight()>viewport.getHeight()){
                            viewport.scrollTo(0,viewport.getChildAt(0).getHeight());check(viewport.getScrollY()>0,"Overflow content reachable");viewport.scrollTo(0,0);
                        }
                        tabViews.get(tab).setHovered(true);check(tabViews.get(tab).isHovered(),"Hover state retained");tabViews.get(tab).setHovered(false);
                        check(tabViews.get(tab).isFocusable()&&tabViews.get(tab).isClickable(),"Tab focus/click affordance");
                    }
                }
                if(!"before".equals(phase)){
                    mode.set(owner,PodUi.WindowClass.PORTRAIT);
                    Method permissions=SettingsHubActivity.class.getDeclaredMethod("buildPermissionsPage");permissions.setAccessible(true);
                    View compact=(View)permissions.invoke(owner);layout(compact,dp(440),dp(220));layout(compact,dp(440),dp(220));
                    ScrollView compactScroll=findScroll(compact);
                    check(((android.widget.FrameLayout.LayoutParams)compactScroll.getLayoutParams()).rightMargin>0,"Overflow reserves separate rail");
                    View spacious=(View)permissions.invoke(owner);layout(spacious,dp(440),dp(4000));
                    ViewGroup padded=(ViewGroup)findScroll(spacious).getChildAt(0);
                    int fullHeight=padded.getChildAt(0).getHeight()+padded.getPaddingTop()+padded.getPaddingBottom();
                    layout(compact,dp(440),fullHeight+dp(1));layout(compact,dp(440),fullHeight+dp(1));
                    check(((android.widget.FrameLayout.LayoutParams)compactScroll.getLayoutParams()).rightMargin==0,"Resize to fitting content releases rail gutter");
                    layout(compact,dp(440),dp(220));layout(compact,dp(440),dp(220));
                    check(((android.widget.FrameLayout.LayoutParams)compactScroll.getLayoutParams()).rightMargin>0,"Resize back restores rail");
                    Method rowBuilder=SettingsHubActivity.class.getDeclaredMethod("navRow",String.class,String.class,int.class,View.OnClickListener.class);rowBuilder.setAccessible(true);
                    View status=(View)rowBuilder.invoke(owner,"Cast status","No accessible media notifications on Pod · Notification access adds phone-side sources",PodUi.SECONDARY,null);
                    status.measure(View.MeasureSpec.makeMeasureSpec(dp(248),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));status.layout(0,0,status.getMeasuredWidth(),status.getMeasuredHeight());fit(status,"Long Cast status");
                    View action=(View)rowBuilder.invoke(owner,"Paired devices","Add or manage",PodUi.BLUE,(View.OnClickListener)v->{});
                    check(action.createAccessibilityNodeInfo().getClassName().equals(android.widget.Button.class.getName()),"Composite action retains button role");
                    Method optionBuilder=SettingsHubActivity.class.getDeclaredMethod("optionRow",String.class,String.class,boolean.class);optionBuilder.setAccessible(true);
                    View option=(View)optionBuilder.invoke(owner,"Ask before closing","Default",true);
                    var node=option.createAccessibilityNodeInfo();check(node.isCheckable()&&node.isChecked()&&node.getClassName().equals(android.widget.RadioButton.class.getName()),"Policy row exposes radio state");
                    Method style=SettingsHubActivity.class.getDeclaredMethod("styleSwitchRow",android.widget.Switch.class);style.setAccessible(true);
                    android.widget.Switch toggle=new android.widget.Switch(owner);style.invoke(owner,toggle);
                    check(toggle.getTrackTintList().getColorForState(new int[]{android.R.attr.state_enabled,android.R.attr.state_checked},0)==PodUi.BLUE,"On switch uses clear blue track");
                    check(toggle.getTrackTintList().getColorForState(new int[]{android.R.attr.state_enabled},0)!=PodUi.BLUE,"Off track distinct from on");
                }
                mode.set(owner,PodUi.windowClass(owner));
            });
            check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(owner).isConnected(),"Rendering never starts protected controls");
            if(!"before".equals(phase))check(fitIssues.isEmpty(),"Visible text fit issues: "+fitIssues.subList(0,Math.min(8,fitIssues.size())));
            result.putString("result","PASS: "+checks+" synthetic Hub checks; "+fitIssues.size()+" baseline fit observations; "+phase);finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
        finally{if(owner!=null)runOnMainSync(owner::finish);}
    }
    private void saveFull(View page,String name)throws Exception{
        ScrollView scroll=findScroll(page);View content=scroll.getChildAt(0);
        int w=page.getWidth(),h=content.getHeight();check(w>0&&h>0&&h<dp(7000),"Bounded full-content render");
        float scale=PodUi.scale(owner);Bitmap image=Bitmap.createBitmap(Math.max(1,Math.round(w/scale)),Math.max(1,Math.round(h/scale)),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);canvas.drawColor(PodUi.BG);canvas.scale(1/scale,1/scale);content.draw(canvas);
        try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Preview saved");}finally{image.recycle();}
    }
    private void saveViewport(View view,String name)throws Exception{
        float scale=PodUi.scale(owner);Bitmap image=Bitmap.createBitmap(Math.round(view.getWidth()/scale),Math.round(view.getHeight()/scale),Bitmap.Config.ARGB_8888);
        try{Canvas canvas=new Canvas(image);canvas.drawColor(PodUi.BG);canvas.scale(1/scale,1/scale);view.draw(canvas);
            try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Viewport saved");}}
        finally{image.recycle();}
    }
    private ScrollView findScroll(View root){if(root instanceof ScrollView s)return s;if(root instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){ScrollView found=findScroll(group.getChildAt(i));if(found!=null)return found;}return null;}
    private boolean hasText(View view,String expected){
        if(view instanceof TextView text&&expected.contentEquals(text.getText()))return true;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)if(hasText(group.getChildAt(i),expected))return true;
        return false;
    }
    private boolean hasDescription(View view,String expected){
        CharSequence description=view.getContentDescription();
        if(description!=null&&expected.contentEquals(description))return true;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)if(hasDescription(group.getChildAt(i),expected))return true;
        return false;
    }
    private void fit(View v,String where){
        if(v.getVisibility()!=View.VISIBLE)return;
        if(v instanceof TextView t&&t.length()>0&&t.getLayout()!=null){
            android.text.Layout text=t.getLayout();int last=text.getLineCount()-1;
            boolean okay=last>=0&&text.getLineEnd(last)==t.length()&&text.getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom()+1;
            for(int i=0;i<=last;i++)okay&=text.getEllipsisCount(i)==0;
            checks++;if(!okay&&fitIssues.size()<60)fitIssues.add(where+": "+t.getText());
        }
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)fit(group.getChildAt(i),where);
    }
    private void layout(View view,int w,int h){view.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));view.layout(0,0,w,h);}
    private int dp(float v){return PodUi.dp(owner,v);}
    private interface Work{void run()throws Exception;}
    private void main(Work action)throws Exception{AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{action.run();}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
    private void check(boolean okay,String message){checks++;if(!okay)throw new AssertionError(message);}
}
