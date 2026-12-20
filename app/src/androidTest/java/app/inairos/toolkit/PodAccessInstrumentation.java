package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Real native controls, synthetic state only. Never presses an actual privileged action. */
public final class PodAccessInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&Build.VERSION.SDK_INT==35&&android.os.Process.myUid()>=10000,"Owned ordinary UID API35 emulator only");
        check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No real backend");
        Throwable[] failure={null};runOnMainSync(()->{try{layouts();}catch(Throwable t){failure[0]=t;}});
        if(failure[0]!=null)throw failure[0];
        check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"Rendering did not start service/helper");
        result.putString("result","PASS: "+checks+" native controls/state/layout/contact checks, no key editor or backend operations; synthetic renders only");finish(-1,result);
    }catch(Throwable t){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(t));finish(0,result);}}
    private void layouts()throws Exception{
        Context c=getTargetContext();ArrayList<Integer> actions=new ArrayList<>();
        for(int target:new int[]{PodAccessState.SHIZUKU,PodAccessState.ROOT}){
            android.content.Intent request=PodAccessActivity.request(c,false,WidgetPages.CONTROLS,target);
            check(request!=null&&request.getComponent()!=null&&request.getComponent().getClassName().equals(PodAccessActivity.class.getName()),"Fixed nonexported target only");
            check(request.getIntExtra(PodAccessActivity.TARGET,0)==target&&request.getIntExtra(PodAccessActivity.RETURN_PAGE,-1)==WidgetPages.CONTROLS,"Explicit profile and directory return");
            check((request.getFlags()&0x08100000)==0x08100000&&(request.getFlags()&0x08200000)!=0x08200000,"Matched physical routing mask, not virtual-display creation");
        }
        check(PodAccessActivity.request(c,false,10,999)==null,"Reject arbitrary target/action");
        check(PodAccessActivity.request(c,false,-1,PodAccessState.ROOT).getIntExtra(PodAccessActivity.RETURN_PAGE,-1)==10,"Clamp invalid return page");
        android.content.pm.ActivityInfo info=c.getPackageManager().getActivityInfo(new android.content.ComponentName(c,PodAccessActivity.class),0);
        check(!info.exported&&"app.inairos.toolkit.podaccess".equals(info.taskAffinity)&&info.launchMode==android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK,"Isolated physical task, no exported launcher");
        check(AppPreferences.WidgetPage.CONTROLS.label.equals("Shizuku & Root")&&WidgetShortcutList.label(10).equals("Shizuku & Root"),"Settings and directory label agree");
        for(int size:new int[]{416,624,832}){
            Bitmap entry=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(entry);canvas.scale(size/416f,size/416f);android.graphics.Paint bg=new android.graphics.Paint(3);bg.setShader(PodWidgetBackground.shader());canvas.drawCircle(208,208,208,bg);PodAccessEntry.draw(c,canvas);if(size==416)try(FileOutputStream file=new FileOutputStream(new File(c.getCacheDir(),"controls424-directory.png"))){entry.compress(Bitmap.CompressFormat.PNG,100,file);}entry.recycle();
        }
        for(float x:new float[]{80,208,336}){check(PodAccessEntry.actionAt(x,191)==0,"No intermediary Shizuku button");check(PodAccessEntry.actionAt(x,263)==0,"No intermediary Root button");}
        for(float y:new float[]{0,128,230,325,400})check(PodAccessEntry.actionAt(208,y)==0,"No invisible Open controls or gap action");
        check(PodAccessEntry.actionAt(Float.NaN,200)==0&&PodAccessEntry.actionAt(208,Float.POSITIVE_INFINITY)==0,"Reject malformed contacts");
        for(int size:new int[]{416,624,832})for(boolean root:new boolean[]{false,true})for(boolean ready:new boolean[]{false,true})for(int page=0;page<=3;page++){
            PodAccessState s=state(root,ready,page);PodAccessView view=new PodAccessView(c,actions::add);view.setState(s);layout(view,size,size);
            check(view.getChildCount()>=4,"Native controls exist");noSecrets(view);fit(view);
            if(page==PodAccessState.HOME){
                TextView heading=(TextView)view.getChildAt(1);
                check(heading.isAccessibilityHeading()&&heading.getText().toString().equals("Shizuku & Root"),"Controls heading matches widget name in either profile");
                check(heading.getLineCount()==1&&heading.getLayout().getEllipsisCount(0)==0,"Shared controls heading fits on one line");
            }
            for(int i=0;i<view.getChildCount();i++){
                View child=view.getChildAt(i);check(child.getLeft()>=0&&child.getTop()>=0&&child.getRight()<=size&&child.getBottom()<=size,"Bounded circular screen");
                if(child instanceof Button)check(child.getContentDescription()!=null,"Accessible action label");
            }
            if(size==416)save(view,"pod-"+(root?"root":"shizuku")+"-"+(ready?"ready":"lost")+"-"+page);
        }
        PodAccessView view=new PodAccessView(c,actions::add);PodAccessState s=state(false,false,0);view.setState(s);layout(view,416,416);
        Button start=find(view,"Start Shizuku");check(start!=null&&start.isEnabled(),"Start available with synthetic saved key");
        int before=actions.size();touch(view,MotionEvent.ACTION_DOWN,start.getLeft()+10,start.getTop()+20);
        PodAccessState running=state(false,false,0);running.running=true;running.authorized=true;view.setState(running);layout(view,416,416);
        touch(view,MotionEvent.ACTION_UP,start.getLeft()+10,start.getTop()+20);check(actions.size()==before,"Start contact cannot turn into Stop");
        check(find(view,"Stop Shizuku")==null&&find(view,"Return to widgets")==null,"Pod cannot stop its own host or show redundant Return");
        Button reconnect=find(view,"Reconnect Toolkit");check(reconnect!=null,"Running server offers Reconnect Toolkit");reconnect.performClick();check(actions.get(actions.size()-1)==PodAccessState.RECONNECT,"Reconnect dispatches connection action, not Stop");
        view.setState(state(false,false,0));view.setState(state(false,false,0));int count=view.getChildCount();View settled=view.getChildAt(0);view.setState(state(false,false,0));check(settled==view.getChildAt(0)&&view.getChildCount()==count,"Unchanged refresh does not rebuild/focus churn");
        PodAccessState missing=state(false,false,0);missing.keySaved=false;view.setState(missing);layout(view,416,416);check(!find(view,"Start Shizuku").isEnabled(),"Missing key blocks automation");
        PodAccessState other=state(true,false,0);other.selected=false;other.widgetsReady=true;other.recovery=false;
        view.setState(other);layout(view,416,416);fit(view);check(find(view,"Use Root")!=null&&find(view,"Use Root").isEnabled(),"Viewing Root offers explicit Use without selecting");
        int previous=actions.size();find(view,"Shizuku").performClick();check(actions.size()==previous+1&&actions.get(previous)==PodAccessState.SHIZUKU,"Profile tab emits view action only");
        other=state(false,false,0);other.selected=false;other.running=true;other.widgetsReady=true;other.recovery=false;view.setState(other);layout(view,416,416);fit(view);check(find(view,"Use Shizuku")!=null,"Inactive running profile has explicit Use action");
        for(int width:new int[]{280,320,440,720})for(int height:new int[]{310,560}){
            RootControlsView root=new RootControlsView(c);root.status.setText("Root access unavailable");root.detail.setText("Allow Toolkit in your root manager, then retry. A timeout does not prove access was denied.");root.bootStatus.setText("Waiting for Direct Root access");root.scroll.setMaximumHeight(PodUi.dp(c,height-100));layout(root,PodUi.dp(c,width),PodUi.dp(c,height));fit(root);noSecrets(root);check(!root.primary.isEnabled(),"Root request not enabled by construction");if(width==440&&height==560)save(root,"root-panel");
            BootRecoveryView boot=new BootRecoveryView(c);boot.status.setText("Boot recovery setup blocked");boot.detail.setText("A different file uses the helper's name. Toolkit will not overwrite or remove it.");boot.scroll.setMaximumHeight(PodUi.dp(c,height-100));layout(boot,PodUi.dp(c,width),PodUi.dp(c,height));fit(boot);check(!boot.enable.isEnabled()&&!boot.off.isEnabled(),"Boot actions start disabled");if(width==440&&height==560)save(boot,"boot-panel");
        }
        for(int i=0;i<4;i++){WidgetActionIcon icon=new WidgetActionIcon(i,PodUi.TEXT);icon.setBounds(0,0,40,40);Bitmap image=Bitmap.createBitmap(40,40,Bitmap.Config.ARGB_8888);icon.draw(new Canvas(image));image.recycle();checks++;}
        PodAccessView themed=new PodAccessView(c,actions::add);themed.setState(state(false,true,0));layout(themed,416,416);
        Bitmap rendered=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);themed.draw(new Canvas(rendered));
        Bitmap expected=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);Canvas background=new Canvas(expected);background.drawColor(android.graphics.Color.BLACK);
        android.graphics.Paint paint=new android.graphics.Paint(3);paint.setShader(new android.graphics.RadialGradient(208f,185f,250f,new int[]{android.graphics.Color.rgb(25,35,46),android.graphics.Color.rgb(8,12,17),android.graphics.Color.BLACK},new float[]{0f,.72f,1f},android.graphics.Shader.TileMode.CLAMP));background.drawCircle(208,208,208,paint);
        for(int[] point:new int[][]{{208,20},{30,208},{386,208},{208,412}})check(rendered.getPixel(point[0],point[1])==expected.getPixel(point[0],point[1]),"Controls matches existing widget background exactly");
        rendered.recycle();expected.recycle();
    }
    private PodAccessState state(boolean root,boolean ready,int page){
        PodAccessState s=new PodAccessState();s.root=root;s.ready=ready;s.rootReady=root&&ready;
        s.running=!root&&ready;s.authorized=s.running;s.keySaved=true;s.recovery=!ready;s.controllerRequested=true;
        s.page=page;s.position=11;s.count=11;s.status=root?ready?"Root connected":"Root unavailable":ready?"Shizuku running":"Shizuku not reachable";
        s.detail=ready?"":root?"Allow access in your root manager":"Reconnect Toolkit or open Shizuku";
        s.bootStatus=s.rootReady?"Enabled · automatic boot recovery":"Waiting for Direct Root access";
        s.bootDetail=s.rootReady?"Startup helper installed.":"Reconnect Direct Root to check the helper.";
        s.canEnableBoot=s.rootReady;s.canDisableBoot=s.rootReady;return s;
    }
    private Button find(View root,String label){if(root instanceof Button b&&b.getText().toString().equals(label))return b;if(root instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){Button b=find(g.getChildAt(i),label);if(b!=null)return b;}return null;}
    private void noSecrets(View root){check(!(root instanceof EditText),"No key or secret editor on Pod/Root panels");if(root instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)noSecrets(g.getChildAt(i));}
    private void fit(View root){if(root.getVisibility()!=View.VISIBLE)return;if(root instanceof TextView t&&t.getLayout()!=null){check(t.getLayout().getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom()+2,"Text height clipped: "+t.getText());if(t instanceof Button)for(int i=0;i<t.getLineCount();i++)check(t.getLayout().getEllipsisCount(i)==0,"Action label clipped: "+t.getText());}if(root instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)fit(g.getChildAt(i));}
    private void layout(View view,int w,int h){view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.AT_MOST));view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());}
    private void save(View view,String name)throws Exception{Bitmap image=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),"controls424-"+name+".png"))){image.compress(Bitmap.CompressFormat.PNG,100,out);}image.recycle();}
    private void touch(View view,int action,float x,float y){long now=android.os.SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,action,x,y,0);view.dispatchTouchEvent(e);e.recycle();}
    private void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
}
