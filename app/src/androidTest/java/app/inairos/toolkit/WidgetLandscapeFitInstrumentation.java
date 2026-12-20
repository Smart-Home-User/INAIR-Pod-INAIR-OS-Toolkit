package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.*;

/** Real widget editor layout in synthetic windows, no provider binding/device operations. */
public final class WidgetLandscapeFitInstrumentation extends Instrumentation {
    private int checks;
    private boolean mainFitOnly;
    private String stuckNote = "";
    @Override public void onCreate(Bundle args) { super.onCreate(args); mainFitOnly=args!=null&&"true".equals(args.getString("mainFitOnly")); start(); }
    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "isolated emulator only");
            Throwable[] problem = {null};
            runOnMainSync(() -> { try {
                if (mainFitOnly) {
                    for (int[] size : new int[][]{{1440,1080},{1080,810},{3840,1080},{1920,1080},{3840,2160},{960,440},{810,1080},{480,1080},{800,600}})
                        verifyMainSpacing(size[0],size[1]);
                    return;
                }
                for (int[] size : new int[][]{{1440,1080},{1080,810},{1920,1080},{3840,1080},{3840,2160},{810,1080},{960,440}})
                    try { verify(size[0],size[1]); } catch (AssertionError e) { throw new AssertionError(size[0]+"x"+size[1]+": "+e.getMessage(), e); }
                for (int[] size : new int[][]{{1440,1080},{810,1080},{3840,1080}})
                    verifyMainSpacing(size[0],size[1]);
                for (int[] size : new int[][]{{1440,1080},{810,1080},{3840,2160}})
                    verifyLoadingHelp(size[0],size[1]);
            } catch (Throwable error) { problem[0] = error; } });
            if (problem[0] != null) throw problem[0];
            out.putString("result", "PASS: " + checks + " actual editor fit, stable sizing, centered circle, accessible controls and unchanged widget settings checks" + stuckNote);
            finish(-1,out);
        } catch (Throwable e) { out.putString("result", "FAIL: " + android.util.Log.getStackTraceString(e)); finish(0,out); }
    }
    private void verify(int width,int height) throws Exception {
        Context c = context(width,height);
        AndroidWidgetSettingsActivity page = new AndroidWidgetSettingsActivity();
        Method attach = ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(page,c);
        framework(page,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),new ContextThemeWrapper(c,R.style.Theme_INAIROSToolkit)));
        framework(page,"mWindowManager",c.getSystemService(Context.WINDOW_SERVICE));framework(page,"mUiThread",Thread.currentThread());page.setTheme(R.style.Theme_INAIROSToolkit);
        AndroidWidgetStore store=AndroidWidgetStore.get(c);
        int id=store.id(),savedWidth=store.width(),savedHeight=store.height(),savedScale=store.scalePercent();
        Field field=AndroidWidgetSettingsActivity.class.getDeclaredField("store");field.setAccessible(true);field.set(page,store);
        Method build=AndroidWidgetSettingsActivity.class.getDeclaredMethod("build");build.setAccessible(true);build.invoke(page);
        View root=((android.view.ViewGroup)page.findViewById(android.R.id.content)).getChildAt(0);
        // The editor attaches its live preview lazily during the first measure.
        root.measure(exact(width),exact(height));root.layout(0,0,width,height);
        View frame=root.findViewWithTag("android-widget-preview-frame");
        check(frame != null,"preview attached after first measure");
        View circle=((ViewGroup)frame).getChildAt(0);
        int diameter=-1;
        for(int repeat=0;repeat<3;repeat++) {
            root.measure(exact(width),exact(height));root.layout(0,0,width,height);
            if(repeat>0)check(circle.getWidth()==diameter,"stable preview on repeated measure "+width);
            diameter=circle.getWidth();
        }
        Field editorField=AndroidWidgetSettingsActivity.class.getDeclaredField("editorLayout");editorField.setAccessible(true);
        WidgetEditorLayout editor=(WidgetEditorLayout)editorField.get(page);
        ScrollView scroll=(ScrollView)editor.getChildAt(0);
        int content=scroll.getChildAt(0).getHeight(),viewport=scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom();
        if(height>=800) {
            check(content<=viewport,"landscape content fits without scrolling "+width+"x"+height+" content="+content+" viewport="+viewport);
            check(frame.getWidth()==circle.getWidth(),"circle frame matches diameter");
            check(Math.abs(frame.getLeft()-( ((View)frame.getParent()).getWidth()-frame.getWidth())/2)<=1,"circle centered");
        }
        // Since 608 wide windows put the circle in its own column, limited by the window height.
        if(editor.getChildCount()==2)check(circle.getHeight()<=viewport,"side-by-side circle fits the window height "+width+"x"+height);
        else if(width==1440)check(circle.getWidth()<PodUi.dp(c,480),"real landscape circle shrinks");
        if(width<height)check(circle.getWidth()<=PodUi.dp(c,480),"portrait size fits available height");
        check(circle.getWidth()==circle.getHeight(),"preview remains circular");
        check(find(root,"Choose").getHeight()>=PodUi.dp(c,48),"action target retains height");
        // Measured with the page itself: since 715 a 4K page uses 3x, other contexts keep 2x.
        check(find(root,"Interact").getHeight()==PodUi.dp(page,48),"mode controls unchanged");
        check(store.id()==id&&store.width()==savedWidth&&store.height()==savedHeight&&store.scalePercent()==savedScale,"stored widget settings preserved");
        check(((ViewGroup)frame).getChildAt(0)==circle,"live preview retained");
        if(width==1440||width==810||width==3840&&height==2160) {
            Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(new Canvas(image));
            try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"widget-fit-"+width+"x"+height+".png"))){image.compress(Bitmap.CompressFormat.PNG,100,file);}image.recycle();
        }
    }
    private Context context(int width,int height) {
        Context base=getTargetContext();android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new android.content.res.Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}};
        WindowManager manager=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class[]{WindowManager.class},(p,m,a)->{
            if(m.getName().equals("getCurrentWindowMetrics")||m.getName().equals("getMaximumWindowMetrics"))return new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED);
            throw new AssertionError("Unexpected window operation "+m.getName());
        });
        return new ContextWrapper(base){
            @Override public Resources getResources(){return resources;}
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return base.getSharedPreferences("widget588_fixture_"+name,mode);}
            @Override public Object getSystemService(String name){return WINDOW_SERVICE.equals(name)?manager:DISPLAY_SERVICE.equals(name)?null:super.getSystemService(name);}
            @Override public Display getDisplay(){throw new UnsupportedOperationException("Synthetic window");}
        };
    }
    private void verifyMainSpacing(int width,int height) throws Exception {
        Context c=context(width,height);
        MainActivity page=new MainActivity();
        Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(page,c);
        framework(page,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),new ContextThemeWrapper(c,R.style.Theme_INAIROSToolkit)));
        framework(page,"mWindowManager",c.getSystemService(Context.WINDOW_SERVICE));framework(page,"mUiThread",Thread.currentThread());page.setTheme(R.style.Theme_INAIROSToolkit);
        Field tracking=MainActivity.class.getDeclaredField("windowTrackingEnabled");tracking.setAccessible(true);tracking.set(page,true);
        Method build=MainActivity.class.getDeclaredMethod("buildContent");build.setAccessible(true);View root=(View)build.invoke(page);
        // Initial window sizing may rebuild responsive rows; populate the attached rows afterward.
        root.measure(exact(width),exact(height));root.layout(0,0,width,height);
        if (mainFitOnly) {
            Object battery=member(page,"batterySetting");
            Method status=battery.getClass().getDeclaredMethod("setStatuses",boolean.class,String.class);status.setAccessible(true);status.invoke(battery,true,"checking"); // Longest status words: "Disabled" and "Checking".
            Object haptic=member(page,"hapticSetting");Method value=haptic.getClass().getDeclaredMethod("setValue",String.class,boolean.class);value.setAccessible(true);value.invoke(haptic,"Medium",true);
            ((Button)member(page,"serviceButton")).setText("Stop service");
            Method style=MainActivity.class.getDeclaredMethod("styleAction",Button.class,int.class,int.class,int.class,boolean.class);style.setAccessible(true);
            style.invoke(page,(Button)member(page,"serviceButton"),android.graphics.Color.rgb(55,25,33),PodUi.ERROR,PodUi.TEXT,true);
        }
        root.measure(exact(width),exact(height));root.layout(0,0,width,height);
        Field buttons=MainActivity.class.getDeclaredField("privilegeButtons");buttons.setAccessible(true);LinearLayout modes=(LinearLayout)buttons.get(page);
        Button shizuku=(Button)modes.getChildAt(0),directRoot=(Button)modes.getChildAt(1);
        int gap=directRoot.getLeft()-shizuku.getRight();
        check(gap==PodUi.dp(c,4)*2,"consistent access button gap "+width);
        check(Math.abs(shizuku.getWidth()-directRoot.getWidth())<=1,"access buttons retain equal widths");
        check(shizuku.getHeight()>=PodUi.dp(c,48),"access targets retain height");
        Field service=MainActivity.class.getDeclaredField("serviceButton");service.setAccessible(true);View stop=(View)service.get(page);
        ViewGroup row=(ViewGroup)stop.getParent();View status=row.getChildAt(1);
        if(width>height)check(gap==status.getLeft()-stop.getRight(),"gap matches service/status row");
        if(mainFitOnly && width<height) {
            TextView mode=(TextView)member(page,"modeStatusValue"),detail=(TextView)member(page,"modeStatusDetail");
            for(String[] state:new String[][]{{"SERVICE OFF","Native Pod controls"},{"CONNECTING","Connecting to Shizuku"},{"TRACKPAD","Custom gestures active"},{"NATIVE AIR MOUSE","Gesture service ready"},{"NATIVE AIR MOUSE","Privilege lost · Native controls restored"}}) {
                mode.setText(state[0]);detail.setText(state[1]);
                root.measure(exact(width),exact(height));root.layout(0,0,width,height);
                boolean together=((LinearLayout)row).getOrientation()==LinearLayout.HORIZONTAL;
                check(together==(width==810),"portrait service row adapts without clipping "+width+" "+state[1]);
                check(status.getHeight()>=stop.getHeight()&&stop.getHeight()>=PodUi.dp(c,48),"service/status keep target height");
                check(together?status.getLeft()-stop.getRight()==gap:status.getTop()-stop.getBottom()==gap,"service/status keep eight-unit gap");
                for(TextView text:new TextView[]{(TextView)stop,mode,detail}) {
                    android.text.Layout layout=text.getLayout();
                    boolean fits=layout!=null&&layout.getHeight()<=text.getHeight()-text.getPaddingTop()-text.getPaddingBottom();
                    if(layout!=null)for(int line=0;line<layout.getLineCount();line++)fits&=layout.getEllipsisCount(line)==0&&layout.getLineWidth(line)<=text.getWidth()-text.getPaddingLeft()-text.getPaddingRight()+1;
                    check(fits,"service text fits "+width+" "+text.getText());
                }
            }
            mode.setText("TRACKPAD");mode.setTextColor(PodUi.VIOLET);detail.setText("Custom gestures active");
            root.measure(exact(width),exact(height));root.layout(0,0,width,height);
            if(width==810) {
                // The status card carries the Gestures icon, so it can be the wider half; the action keeps its minimum.
                View gestures=(View)member(page,"statusGestures");
                check(stop.getWidth()>=PodUi.dp(c,160),"portrait action keeps its 160-unit minimum beside the status card");
                check(gestures.getVisibility()==View.VISIBLE&&gestures.getLeft()>=0&&gestures.getRight()<=((View)gestures.getParent()).getWidth(),"portrait Gestures icon fits inside the status card");
            }
        }
        shizuku.setText("Shizuku\nDisconnected");directRoot.setText("Root\nNot checked");
        root.measure(exact(width),exact(height));root.layout(0,0,width,height);
        for(Button button:new Button[]{shizuku,directRoot}) {
            android.text.Layout text=button.getLayout();check(text!=null&&text.getEllipsisCount(text.getLineCount()-1)==0,"access status text remains readable");
        }
        if (mainFitOnly) {
            ScrollView scroll=(ScrollView)member(page,"mainScroll");
            View body=scroll.getChildAt(0);
            boolean normalLandscape=width==1440||width==1080;
            if (normalLandscape||width==3840||width==1920)
                check(body.getHeight()<=scroll.getHeight(),"main content fits "+width+"x"+height+" content="+body.getHeight()+" viewport="+scroll.getHeight());
            else check(body.getHeight()>scroll.getHeight(),"small/portrait window retains necessary scrolling");
            View rail=(View)member(page,"scrollRail");Method refresh=rail.getClass().getDeclaredMethod("refresh");refresh.setAccessible(true);refresh.invoke(rail);
            check(rail.getVisibility()==(body.getHeight()>scroll.getHeight()?View.VISIBLE:View.GONE),"rail follows real overflow");
            if(width/(float)height>1.5f) {
                // Since build 629 Pod Experience has four rows (Custom gestures moved to the status card); startup has three.
                View[] left={(View)member(page,"widgetDeckSetting"),tile(root,"Customize Widget Deck"),tile(root,"Window controls"),tile(root,"Button & touch remapping")};
                View[] right={(View)member(page,"bootSetting"),(View)member(page,"batterySetting"),(View)member(page,"hapticSetting")};
                Rect priorLeft=null,priorRight=null;
                for(int index=0;index<left.length;index++) {
                    Rect l=bounds(root,left[index]);
                    check(l.height()>=PodUi.dp(c,72),"wide controls retain readable height");
                    check(left[index].hasOnClickListeners(),"wide controls retain actions");
                    if(priorLeft!=null)check(l.top-priorLeft.bottom==PodUi.dp(c,8)&&l.left==priorLeft.left,"consistent wide row gaps");
                    priorLeft=l;
                    if(index>=right.length)continue;
                    Rect r=bounds(root,right[index]);
                    if(height>=720)check(Math.abs(l.top-r.top)<=1&&Math.abs(l.bottom-r.bottom)<=1,"wide section row alignment "+width+" row"+index);
                    check(r.height()>=PodUi.dp(c,72),"wide controls retain readable height");
                    check(Math.abs(l.width()-r.width())<=1&&l.right<r.left,"equal separate wide columns");
                    check(right[index].hasOnClickListeners(),"wide controls retain actions");
                    if(priorRight!=null)check(r.top-priorRight.bottom==PodUi.dp(c,8)&&r.left==priorRight.left,"consistent wide row gaps");
                    priorRight=r;
                }
            }
        }
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(new Canvas(image));
        try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"main-gap-"+width+"x"+height+".png"))){image.compress(Bitmap.CompressFormat.PNG,100,file);}image.recycle();
    }
    private Object member(Object owner,String name)throws Exception {Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private Rect bounds(View root,View child){Rect r=new Rect(0,0,child.getWidth(),child.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(child,r);return r;}
    private View tile(View view,String label){if(view.getClass().getSimpleName().equals("ActionTile")&&String.valueOf(view.getContentDescription()).startsWith(label+","))return view;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){View found=tile(group.getChildAt(i),label);if(found!=null)return found;}return null;}
    /**
     * A widget stuck loading shows "Open <app> to load" on the actual page, and the
     * wait that follows shows "Stop waiting" instead. Binds the emulator's analog clock only after
     * "appwidget grantbind" for Toolkit; otherwise these checks are reported as skipped.
     */
    private void verifyLoadingHelp(int width,int height) throws Exception {
        Context c = context(width,height);
        AndroidWidgetStore store=AndroidWidgetStore.get(c);
        if(store.id()>=0){stuckNote="; loading banner skipped (a widget is already set)";return;}
        int id=store.host.allocateAppWidgetId();
        if(!store.manager.bindAppWidgetIdIfAllowed(id,new android.content.ComponentName(
                "com.google.android.deskclock","com.android.alarmclock.AnalogAppWidgetProvider"))){
            store.host.deleteAppWidgetId(id);
            stuckNote="; loading banner skipped (run appwidget grantbind for Toolkit)";return;
        }
        try {
            check(store.replace(id),"test widget saved");
            Field received=AndroidWidgetStore.class.getDeclaredField("receivedContent");received.setAccessible(true);
            Field waiting=AndroidWidgetStore.class.getDeclaredField("waitingSince");waiting.setAccessible(true);
            received.setBoolean(store,false);
            waiting.setLong(store,android.os.SystemClock.elapsedRealtime()-11_000L);
            check(store.loadingStuck(),"synthetic stuck widget");
            AndroidWidgetSettingsActivity page = new AndroidWidgetSettingsActivity();
            Method attach = ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(page,c);
            framework(page,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),new ContextThemeWrapper(c,R.style.Theme_INAIROSToolkit)));
            framework(page,"mWindowManager",c.getSystemService(Context.WINDOW_SERVICE));framework(page,"mUiThread",Thread.currentThread());page.setTheme(R.style.Theme_INAIROSToolkit);
            Field field=AndroidWidgetSettingsActivity.class.getDeclaredField("store");field.setAccessible(true);field.set(page,store);
            Method build=AndroidWidgetSettingsActivity.class.getDeclaredMethod("build");build.setAccessible(true);build.invoke(page);
            View root=((ViewGroup)page.findViewById(android.R.id.content)).getChildAt(0);
            root.measure(exact(width),exact(height));root.layout(0,0,width,height);
            String app=store.providerAppLabel();
            Button open=(Button)root.findViewWithTag("android-widget-open-to-load");
            check(open!=null,"stuck widget offers the fix "+width);
            check(("Open "+AndroidWidgetStatus.shortName(app)+" to load").contentEquals(open.getText()),"button names the app: "+open.getText());
            check(open.getHeight()>=PodUi.dp(c,48)&&open.getWidth()>PodUi.dp(c,160),"fix button is a full target");
            TextView note=(TextView)root.findViewWithTag("android-widget-loading-stuck");
            check(note!=null&&note.getText().toString().contains(app),"stuck note names the app");
            check(note.getLineCount()<=4,"stuck note stays short "+note.getLineCount());
            check(find(root,"Choose")==null&&find(root,"Replace")!=null,"Replace stays available");
            if(width==1440||width==810)save(root,width,height,"widget-stuck-");
            // While Toolkit waits for the opened app the fix is replaced by Stop waiting.
            Field waitPackage=AndroidWidgetSettingsActivity.class.getDeclaredField("waitPackage");waitPackage.setAccessible(true);
            Field waitProvider=AndroidWidgetSettingsActivity.class.getDeclaredField("waitProvider");waitProvider.setAccessible(true);
            Field waitLabel=AndroidWidgetSettingsActivity.class.getDeclaredField("waitLabel");waitLabel.setAccessible(true);
            waitPackage.set(page,store.providerPackage());waitProvider.set(page,store.info().provider.flattenToString());waitLabel.set(page,app);
            build.invoke(page);
            root=((ViewGroup)page.findViewById(android.R.id.content)).getChildAt(0);
            root.measure(exact(width),exact(height));root.layout(0,0,width,height);
            check(root.findViewWithTag("android-widget-open-to-load")==null,"no second fix while waiting");
            check(find(root,"Stop waiting")!=null,"waiting can be stopped");
            // Loaded widgets show neither.
            waitPackage.set(page,null);received.setBoolean(store,true);
            build.invoke(page);
            root=((ViewGroup)page.findViewById(android.R.id.content)).getChildAt(0);
            root.measure(exact(width),exact(height));root.layout(0,0,width,height);
            check(root.findViewWithTag("android-widget-open-to-load")==null&&find(root,"Stop waiting")==null,"loaded widget: no loading help");
        } finally {
            if(store.id()>=0)store.remove();
            if(store.manager.getAppWidgetInfo(id)!=null)store.host.deleteAppWidgetId(id);
        }
        check(store.id()<0,"test widget removed");
    }
    private void save(View root,int width,int height,String prefix)throws Exception{
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(new Canvas(image));
        try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),prefix+width+"x"+height+".png"))){image.compress(Bitmap.CompressFormat.PNG,100,file);}image.recycle();
    }
    private Button find(View view,String text){if(view instanceof Button b&&text.contentEquals(b.getText()))return b;if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){Button b=find(g.getChildAt(i),text);if(b!=null)return b;}return null;}
    private void framework(Activity a,String name,Object value)throws Exception{
        for(Field f:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(Activity.class))
            if(f.getName().equals(name)){f.setAccessible(true);f.set(a,value);return;}
        throw new NoSuchFieldException(name);
    }
    private static int exact(int size){return View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY);}
    private void check(boolean ok,String message){if(!ok)throw new AssertionError(message);checks++;}
}
