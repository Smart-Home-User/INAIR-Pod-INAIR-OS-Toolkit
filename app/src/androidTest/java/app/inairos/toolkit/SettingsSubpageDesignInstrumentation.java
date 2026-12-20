package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/** Detached, never-resumed emulator layouts: no discovery, pairing, keys or file actions. */
public final class SettingsSubpageDesignInstrumentation extends Instrumentation {
    private Activity owner;
    private String phase;
    private int checks;
    private final List<Activity> detached=new ArrayList<>();
    private final List<String> issues=new ArrayList<>();
    @Override public void onCreate(Bundle args){
        super.onCreate(args);phase=args!=null&&"before".equals(args.getString("phase"))?"before":"after";
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35
                    &&android.os.Process.myUid()>=10000&&"app.inairos.toolkit".equals(getTargetContext().getPackageName()),"Owned ordinary-UID API35 fixture only");
            check(getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit()
                    .putBoolean("controller_requested",false).putBoolean("start_on_boot",false).commit(),"Isolate auto-start");
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);start();
        }catch(Throwable e){Bundle b=new Bundle();b.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,b);}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No protected backend");
            owner=startActivitySync(new Intent(getTargetContext(),SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
            main(()->{
                TvRemoteSetupActivity tv=(TvRemoteSetupActivity)create(TvRemoteSetupActivity.class);
                AdbDevicesActivity adb=(AdbDevicesActivity)create(AdbDevicesActivity.class);
                BackupRestoreActivity backup=(BackupRestoreActivity)create(BackupRestoreActivity.class);
                WindowLayoutAppsActivity apps=(WindowLayoutAppsActivity)create(WindowLayoutAppsActivity.class);
                check(!((Boolean)get(tv,"resumed"))&&!((Boolean)get(tv,"scanning")),"TV activity never resumed/scanned");
                check(((Set<?>)get(TvRemoteDevices.class,"owners")).isEmpty(),"No network discovery owners");
                check(TvRemoteDevices.devices().isEmpty()&&AdbMediaDevices.devices().isEmpty(),"Disposable fixture begins empty");
                renderAll(tv,"paired-empty");renderAll(adb,"adb-empty");renderAll(backup,"backup");
                Map<String,TvRemoteDevices.Device> tvSaved=map(TvRemoteDevices.class,"saved");
                Map<String,AdbMediaDevices.Device> adbSaved=map(AdbMediaDevices.class,"saved");
                try{
                    String longName="Living room Android TV with an intentionally long descriptive display name";
                    tvSaved.put("tv:fixture",new TvRemoteDevices.Device("fixture",longName,"192.0.2.1",6466,"fixture-not-a-key","","fixture"));
                    adbSaved.put("adb:fixture",new AdbMediaDevices.Device("fixture",longName,"192.0.2.2",5555,"fixture-not-a-key"));
                    ((List<TvRemoteDevices.Found>)get(tv,"scanResults")).add(new TvRemoteDevices.Found("fixture-other","Another Google TV with a longer name for narrow layouts","192.0.2.3",6466));
                    invoke(tv,"renderLists");invoke(adb,"render");
                    renderAll(tv,"paired-saved");renderAll(adb,"adb-saved");
                    ((TextView)get(tv,"scanStatus")).setText("Scanning · 19s");render(tv,"paired-scanning",320,540,true);
                    check(!((Boolean)get(tv,"scanning")),"Scan status is visual-only");
                    ((TextView)get(adb,"status")).setText("Authorization canceled. No new device saved.");
                    render(adb,"adb-error",440,720,true);
                    invoke(backup,"setBusy",new Class[]{boolean.class,String.class},true,"Checking backup…");
                    check(!((Button)get(backup,"backup")).isEnabled()&&!((Button)get(backup,"restore")).isEnabled()
                            &&!((Button)get(backup,"reset")).isEnabled()&&!((Button)get(backup,"erase")).isEnabled(),
                            "Busy backup, restore and reset actions stay disabled");
                    render(backup,"backup-busy",440,720,true);
                    invoke(backup,"setBusy",new Class[]{boolean.class,String.class},false,"Cancelled. Settings unchanged.");
                    check(((Button)get(backup,"backup")).isEnabled()&&((Button)get(backup,"restore")).isEnabled()
                            &&((Button)get(backup,"reset")).isEnabled()&&((Button)get(backup,"erase")).isEnabled(),
                            "Busy state restores controls");
                }finally{tvSaved.clear();adbSaved.clear();}
                List<Object> list=(List<Object>)get(apps,"apps");list.clear();
                Class<?> entry=Class.forName("app.inairos.toolkit.WindowLayoutAppsActivity$LaunchApp");
                Constructor<?> ctor=entry.getDeclaredConstructors()[0];ctor.setAccessible(true);
                for(int i=0;i<9;i++)list.add(ctor.newInstance("example.fixture.app"+i,i==0?"A deliberately very long application name that needs safe narrow-layout treatment":"Example app "+(i+1),new ColorDrawable(PodUi.BLUE)));
                invoke(apps,"renderApps");renderAll(apps,"apps");
                ScrollView appScroll=scroll(apps.findViewById(android.R.id.content));
                appScroll.scrollTo(0,PodUi.dp(apps,220));
                render(apps,"apps-list",320,540,true);
                appScroll.scrollTo(0,0);
                @SuppressWarnings("unchecked")
                Map<String,AppPreferences.WindowLayout> draft=
                        (Map<String,AppPreferences.WindowLayout>)get(apps,"draftRules");
                ViewGroup rows=(ViewGroup)get(apps,"rowsHost");
                Object first=rows.getChildAt(0);
                PodUi.Selector appSelector=(PodUi.Selector)get(first,"selector");
                TextView choice=(TextView)get(appSelector,"trigger");
                ViewGroup options=(ViewGroup)get(appSelector,"menu");
                choice.performClick();
                check(options.getVisibility()==View.VISIBLE,"App choices expand without applying");
                View portrait=options.getChildAt(2);portrait.performClick();
                check(draft.get("example.fixture.app0")==AppPreferences.WindowLayout.PORTRAIT,
                        "Portrait selection remains a draft");
                var node=portrait.createAccessibilityNodeInfo();
                check(node.isCheckable()&&node.isChecked()
                        &&node.getClassName().equals(android.widget.RadioButton.class.getName()),
                        "Selected app option exposes radio role and state");
                check(choice.getContentDescription().toString().contains("deliberately very long"),
                        "Full app name retained for accessibility despite ellipsis");
                PodUi.Selector filter=(PodUi.Selector)get(apps,"filterSelector");
                TextView filterTrigger=(TextView)get(filter,"trigger");
                ViewGroup filterOptions=(ViewGroup)get(filter,"menu");
                filterTrigger.performClick();filterOptions.getChildAt(1).performClick();
                check(((View)first).getVisibility()==View.VISIBLE&&filter.selectedIndex()==1,
                        "Portrait filter follows the draft rule");
                filterTrigger.performClick();filterOptions.getChildAt(2).performClick();
                check(((View)first).getVisibility()==View.GONE,
                        "Landscape filter excludes a portrait draft");
                filterTrigger.performClick();filterOptions.getChildAt(0).performClick();
                choice.performClick();options.getChildAt(0).performClick();
                check(!draft.containsKey("example.fixture.app0"),"Toolkit default removes explicit draft rule");
                android.widget.EditText appSearch=(android.widget.EditText)get(apps,"search");
                appSearch.setText("EXAM");
                check(((View)rows.getChildAt(0)).getVisibility()==View.GONE
                        &&((View)rows.getChildAt(1)).getVisibility()==View.VISIBLE,
                        "Window layout search matches app-name prefix, ignoring case");
                appSearch.setText("ample");
                check(((View)rows.getChildAt(1)).getVisibility()==View.GONE,
                        "Window layout search rejects interior app-name matches");
                appSearch.setText("example.fixture");
                check(((View)rows.getChildAt(1)).getVisibility()==View.GONE,
                        "Window layout search ignores package names");
                appSearch.setText("");
                // INAIR Space: Widescreen or Ultrawide, its PC stream's own two layouts.
                list.add(ctor.newInstance("com.duoping.light","INAIR Space",new ColorDrawable(PodUi.BLUE)));
                invoke(apps,"renderApps");
                Object spaceRow=rows.getChildAt(rows.getChildCount()-1);
                AppPreferences.WindowLayout[] spaceChoices=
                        (AppPreferences.WindowLayout[])get(spaceRow,"choices");
                check(spaceChoices.length==4&&spaceChoices[0]==AppPreferences.WindowLayout.DEFAULT
                        &&spaceChoices[1]==AppPreferences.WindowLayout.FOLLOW
                        &&spaceChoices[2]==AppPreferences.WindowLayout.WIDE
                        &&spaceChoices[3]==AppPreferences.WindowLayout.ULTRAWIDE,
                        "INAIR Space offers Toolkit default, INAIR default, Widescreen and Ultrawide");
                AppPreferences.WindowLayout[] otherChoices=
                        (AppPreferences.WindowLayout[])get(rows.getChildAt(1),"choices");
                check(otherChoices.length==5&&otherChoices[4]==AppPreferences.WindowLayout.WIDE,
                        "Other apps keep Portrait, Landscape and Widescreen without Ultra-wide");
                check("Widescreen".equals(WindowLayoutAppsActivity.choiceLabel("com.duoping.light",
                                AppPreferences.WindowLayout.WIDE))
                        &&"Widescreen".equals(WindowLayoutAppsActivity.choiceLabel("example.fixture.app1",
                                AppPreferences.WindowLayout.WIDE)),
                        "INAIR Space's 1920 x 1080 is called Widescreen, as for every app (993)");
                check(hasText((View)spaceRow,"Set when a PC stream starts \u00b7 Multi-window only")
                        &&!hasText((View)rows.getChildAt(1),"Set when a PC stream starts \u00b7 Multi-window only"),
                        "Only the INAIR Space row explains when its rule applies");
                PodUi.Selector spaceSelector=(PodUi.Selector)get(spaceRow,"selector");
                ViewGroup spaceOptions=(ViewGroup)get(spaceSelector,"menu");
                ((TextView)get(spaceSelector,"trigger")).performClick();
                check(spaceOptions.getChildCount()==4,"INAIR Space menu shows four choices");
                spaceOptions.getChildAt(3).performClick();
                check(draft.get("com.duoping.light")==AppPreferences.WindowLayout.ULTRAWIDE,
                        "Ultra-wide selection remains a draft");
                filterTrigger.performClick();
                check(hasText(filterOptions.getChildAt(4),"Ultrawide"),"Ultrawide filter offered");
                filterOptions.getChildAt(4).performClick();
                check(((View)spaceRow).getVisibility()==View.VISIBLE
                        &&((View)rows.getChildAt(1)).getVisibility()==View.GONE,
                        "Ultra-wide filter shows INAIR Space only");
                // Wide first: the next render below is narrow, as in the original flow.
                render(apps,"apps-space",1280,620,true);render(apps,"apps-space",320,540,true);
                filterTrigger.performClick();filterOptions.getChildAt(0).performClick();
                AppPreferences.WindowLayout[] legacy=
                        WindowLayoutAppsActivity.spaceChoices(AppPreferences.WindowLayout.PORTRAIT);
                check(legacy.length==5&&legacy[4]==AppPreferences.WindowLayout.PORTRAIT,
                        "An older Portrait rule for INAIR Space stays visible");
                check(AppPreferences.validAppWindowLayout("com.duoping.light",AppPreferences.WindowLayout.ULTRAWIDE)
                        &&!AppPreferences.validAppWindowLayout("com.android.chrome",AppPreferences.WindowLayout.ULTRAWIDE),
                        "Ultra-wide is valid only for INAIR Space");
                ((TextView)get(spaceSelector,"trigger")).performClick();spaceOptions.getChildAt(0).performClick();
                check(!draft.containsKey("com.duoping.light"),"INAIR Space back to Toolkit default");
                ((android.widget.EditText)get(apps,"search")).setText("no-match-fixture");
                render(apps,"apps-empty",320,540,true);
                check(((TextView)get(apps,"empty")).getVisibility()==View.VISIBLE,
                        "Empty search remains visible");
                check(get(TvRemoteDevices.class,"wire")==null&&get(AdbMediaDevices.class,"wire")==null,"No remote wire created");
                attachedSelector(owner);
            });
            check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(owner).isConnected(),"No service or helper starts");
            if(!"before".equals(phase))check(issues.isEmpty(),"Subpage fit issues: "+issues.subList(0,Math.min(12,issues.size())));
            result.putString("result","PASS: "+checks+" detached subpage checks; "+issues.size()+" fit observations; "+phase);
            finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
        finally{runOnMainSync(()->{for(Activity a:detached)callActivityOnDestroy(a);if(owner!=null)owner.finish();});}
    }
    private static boolean hasText(View view,String text){
        if(view instanceof TextView t&&text.contentEquals(t.getText()))return true;
        if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)if(hasText(g.getChildAt(i),text))return true;
        return false;
    }
    private Activity create(Class<? extends Activity> type)throws Exception{
        Intent intent=new Intent(getTargetContext(),type);
        var info=getTargetContext().getPackageManager().getActivityInfo(new ComponentName(getTargetContext(),type),0);
        Activity a=newActivity(type,owner,new Binder(),owner.getApplication(),intent,info,"Synthetic fixture",null,null,null);
        detached.add(a);callActivityOnCreate(a,null);return a;
    }
    private void renderAll(Activity a,String name)throws Exception{
        for(int[] size:new int[][]{{320,540},{440,720},{720,620},{1280,620},{1920,620}})
            render(a,name,size[0],size[1],size[0]==320||size[0]==1280||size[0]==1920);
    }
    private void render(Activity a,String name,int width,int height,boolean save)throws Exception{
        ViewGroup content=a.findViewById(android.R.id.content);View root=content.getChildAt(0);
        int w=PodUi.dp(a,width),h=PodUi.dp(a,height);
        content.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));content.layout(0,0,w,h);
        fit(root,name+" "+width);
        check(root.getWidth()==w,"Exact viewport width");
        ScrollView scroll=scroll(root);check(scroll!=null&&scroll.getHeight()>0,"Usable scroll viewport");
        if(a instanceof TvRemoteSetupActivity||a instanceof AdbDevicesActivity){
            View bounded=scroll.getChildAt(0);check(Math.abs(bounded.getLeft()-(scroll.getWidth()-scroll.getPaddingRight()-bounded.getWidth())/2)<=1,"Device scroll content centered in usable viewport");
        }
        if(a instanceof WindowLayoutAppsActivity){
            ViewGroup headerFrame=(ViewGroup)((ViewGroup)root).getChildAt(0);
            ViewGroup headerRow=(ViewGroup)headerFrame.getChildAt(0);
            View back=headerRow.getChildAt(0), titleBox=headerRow.getChildAt(1);
            check(headerRow.getLeft()==0&&headerRow.getWidth()==w
                            &&back.getLeft()==PodUi.dp(a,16)
                            &&titleBox.getLeft()-back.getRight()==PodUi.dp(a,16),
                    "App header stays left with balanced chevron space at "+width);
            checkTitle(root);
            PodUi.Selector filter=(PodUi.Selector)get(a,"filterSelector");
            View trigger=(View)get(filter,"trigger");
            View search=(View)get(a,"search");
            check(filter.getWidth()>0&&trigger.getWidth()>0,"Filter stays visible after layout");
            check(width>=600 ? search.getTop()==filter.getTop() : search.getBottom()<filter.getTop(),
                    "Search/filter orientation matches viewport");
            View searchRow=filter.getParent() instanceof View ? (View)filter.getParent() : null;
            check(searchRow instanceof PodUi.SearchFilterRow,"Search and filter share a responsive row");
            check(width>=600
                    ? filter.getLeft()-search.getRight()>=PodUi.dp(a,8)
                    : filter.getTop()-search.getBottom()>=PodUi.dp(a,8),
                    "Search and filter outlines have a visible gap at "+width);
            View defaultRow=ancestor((View)get(a,"defaultSelector"),"DefaultRow");
            check(defaultRow.getHeight()>0,"Default layout card measured at each viewport");
            LinearLayout choice=(LinearLayout)get(defaultRow,"choice");
            View text=(View)get(defaultRow,"text");
            check(choice.getOrientation()==(width>=600?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL),
                    "Default layout controls follow app width at "+width+" orientation="+choice.getOrientation()+" rowWidth="+defaultRow.getWidth());
            View picker=(View)get(defaultRow,"picker");
            View clear=(View)get(defaultRow,"clear");
            check(width>=600
                    ? clear.getLeft()-picker.getRight()>=PodUi.dp(a,8)
                    : clear.getTop()-picker.getBottom()>=PodUi.dp(a,8),
                    "Default selector and Clear outlines have a visible gap at "+width);
            check(width<600 || (choice.getTop()-text.getBottom()<=PodUi.dp(a,16)
                    &&defaultRow.getBottom()-choice.getBottom()<=PodUi.dp(a,16)),
                    "Default layout card has no oversized empty area at "+width
                    +"; gap="+(choice.getTop()-text.getBottom())
                    +" tail="+(defaultRow.getBottom()-choice.getBottom()));
            ViewGroup rows=(ViewGroup)get(a,"rowsHost");
            checkRowGrid(rows,""+width);
            if(width>=1280)check(((AppRowGrid)rows).twoColumns(rows.getWidth()),"Wide app list uses two columns at "+width);
            if(rows.getChildCount()>0&&rows.getChildAt(0).getVisibility()==View.VISIBLE){
                Object first=rows.getChildAt(0);
                LinearLayout appMain=(LinearLayout)get(first,"main");
                if(appMain.getOrientation()==LinearLayout.HORIZONTAL){
                    View head=(View)get(first,"head");
                    View selector=(View)get(first,"selector");
                    check(selector.getLeft()-head.getRight()>=PodUi.dp(a,8),
                            "App row selector has a visible gap at "+width);
                }
            }
        }
        if(save){float scale=PodUi.scale(a);Bitmap image=Bitmap.createBitmap(Math.round(w/scale),Math.round(h/scale),Bitmap.Config.ARGB_8888);
            try{Canvas canvas=new Canvas(image);canvas.drawColor(PodUi.BG);canvas.scale(1/scale,1/scale);root.draw(canvas);
                try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name+"-"+width+"-"+phase+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Save synthetic preview");}}
            finally{image.recycle();}
        }
    }
    /** Since 608: visible app rows pair up in two columns from 1100 units, otherwise one column. */
    private void checkRowGrid(ViewGroup rows,String where){
        java.util.List<View> shown=new java.util.ArrayList<>();
        for(int i=0;i<rows.getChildCount();i++)if(rows.getChildAt(i).getVisibility()==View.VISIBLE)shown.add(rows.getChildAt(i));
        if(shown.size()<2)return;
        View first=shown.get(0),second=shown.get(1);
        if(((AppRowGrid)rows).twoColumns(rows.getWidth()-rows.getPaddingLeft()-rows.getPaddingRight())){
            check(first.getTop()==second.getTop()&&second.getLeft()>first.getRight()&&first.getHeight()==second.getHeight(),
                    "App rows pair side by side with equal height at "+where);
        }else check(second.getTop()>first.getBottom()&&second.getLeft()==first.getLeft(),"App rows stack in one column at "+where);
    }
    private void checkTitle(View v){
        if(v instanceof TextView t&&t.getText().toString().equals("App window layouts")){
            check(t.getLayout()!=null&&t.getLayout().getLineEnd(t.getLayout().getLineCount()-1)==t.length(),"Full picker title visible");
            for(int i=0;i<t.getLayout().getLineCount();i++)check(t.getLayout().getEllipsisCount(i)==0,"Title never elided");
        }
        if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)checkTitle(g.getChildAt(i));
    }
    private void fit(View v,String where){
        if(v.getVisibility()!=View.VISIBLE)return;
        if(v instanceof TextView t&&t.length()>0&&t.getLayout()!=null){
            var layout=t.getLayout();boolean okay=layout.getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom()+1;
            int last=layout.getLineCount()-1;boolean elided=false;for(int i=0;i<=last;i++)elided|=layout.getEllipsisCount(i)>0;
            okay&=last>=0&&(elided||layout.getLineEnd(last)==t.length());
            checks++;if(!okay&&issues.size()<60)issues.add(where+": "+t.getText());
        }
        if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)fit(g.getChildAt(i),where);
    }
    private ScrollView scroll(View v){if(v instanceof ScrollView s)return s;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){ScrollView s=scroll(g.getChildAt(i));if(s!=null)return s;}return null;}
    private void attachedSelector(Activity activity)throws Exception{
        FrameLayout host=activity.findViewById(android.R.id.content);
        LinearLayout harness=new LinearLayout(activity);harness.setOrientation(LinearLayout.VERTICAL);
        int width=PodUi.dp(activity,260);
        host.addView(harness,new FrameLayout.LayoutParams(width,-2));
        int[] calls={0};
        PodUi.Selector first=new PodUi.Selector(activity,"Test layout",index->calls[0]++);
        first.setOptions(new String[]{"INAIR default","Portrait","Landscape","Widescreen"});
        harness.addView(first,new LinearLayout.LayoutParams(-1,-2));
        PodUi.Selector second=new PodUi.Selector(activity,"Test filter",index->calls[0]++);
        second.setOptions(new String[]{"All","Portrait"});
        harness.addView(second,new LinearLayout.LayoutParams(-1,-2));
        host.measure(View.MeasureSpec.makeMeasureSpec(host.getWidth(),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(host.getHeight(),View.MeasureSpec.EXACTLY));
        host.layout(0,0,host.getWidth(),host.getHeight());
        check(first.isShown()&&first.getWidth()>0,"Attached selector visible");
        int closedHeight=first.getHeight(),childCount=host.getChildCount();
        first.setOpen(true);
        host.measure(View.MeasureSpec.makeMeasureSpec(host.getWidth(),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(host.getHeight(),View.MeasureSpec.EXACTLY));
        host.layout(0,0,host.getWidth(),host.getHeight());
        View scroller=(View)get(first,"scroller");
        check(first.isOpen()&&host.getChildCount()==childCount+1,"Menu uses one in-Activity overlay");
        check(scroller.getWidth()==((View)get(first,"trigger")).getWidth(),"Floating menu matches trigger width");
        check(first.getHeight()==closedHeight&&calls[0]==0,"Opening does not grow trigger or select a rule");
        ((ViewGroup)get(first,"menu")).getChildAt(1).performClick();
        check(!first.isOpen()&&calls[0]==1&&host.getChildCount()==childCount,"Selection fires once and removes overlay");
        first.setOpen(true);
        View scrim=(View)get(first,"scrim");
        scrim.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_ESCAPE));
        check(!first.isOpen()&&calls[0]==1,"Escape dismisses without selecting");
        first.setOpen(true);second.setOpen(true);
        check(!first.isOpen()&&second.isOpen()&&host.getChildCount()==childCount+1,
                "Opening another selector leaves only one floating menu");
        second.close();
        first.setOpen(true);
        scrim=(View)get(first,"scrim");
        long now=android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,
                android.view.MotionEvent.ACTION_DOWN,host.getWidth()-4,host.getHeight()-4,0);
        android.view.MotionEvent up=android.view.MotionEvent.obtain(now,now+20,
                android.view.MotionEvent.ACTION_UP,host.getWidth()-4,host.getHeight()-4,0);
        try{scrim.dispatchTouchEvent(down);scrim.dispatchTouchEvent(up);}finally{down.recycle();up.recycle();}
        check(!first.isOpen()&&calls[0]==1,"Outside tap dismisses without selecting");
        host.removeView(harness);
    }
    private View ancestor(View v,String simple){for(android.view.ViewParent p=v.getParent();p instanceof View;p=((View)p).getParent())if(p.getClass().getSimpleName().equals(simple))return (View)p;throw new AssertionError("Missing ancestor "+simple);}
    private static Object get(Object object,String name)throws Exception{Class<?> type=object instanceof Class<?> c?c:object.getClass();Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(object instanceof Class<?>?null:object);}
    @SuppressWarnings("unchecked")private static <T>Map<String,T> map(Class<?> type,String name)throws Exception{return (Map<String,T>)get(type,name);}
    private static Object invoke(Object o,String name)throws Exception{return invoke(o,name,new Class[0]);}
    private static Object invoke(Object o,String name,Class<?>[]types,Object...args)throws Exception{Method m=o.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(o,args);}
    private interface Work{void run()throws Exception;}
    private void main(Work action)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{action.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}
