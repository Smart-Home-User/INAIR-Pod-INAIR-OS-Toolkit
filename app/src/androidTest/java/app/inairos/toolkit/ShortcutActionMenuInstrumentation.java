package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Synthetic/emulator picker UI only. Never selects a real remapping or backend. */
public final class ShortcutActionMenuInstrumentation extends Instrumentation {
    private int checks;private Activity activity;
    private boolean slots;
    private void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    @Override public void onCreate(Bundle args){super.onCreate(args);try{
        slots = "slots".equals(args.getString("fixture"));
        check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu"))&&android.os.Build.VERSION.SDK_INT==35,"Owned API35 emulator only");
        check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real controller/backend");
        getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit().putBoolean("start_on_boot",false).putBoolean("controller_requested",false).commit();
        BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);start();
    }catch(Throwable e){Bundle b=new Bundle();b.putString("result","FAIL: "+e);finish(0,b);}}
    @Override public void onStart(){Bundle result=new Bundle();try{
        if (slots) {
            var audit = new ShortcutSlotChecks(this);
            int total = audit.run();
            result.putString("result","PASS "+total+" slot, migration, restore and picker checks");
            finish(-1,result);
            return;
        }
        Throwable[] failure={null};runOnMainSync(()->{try{renders();externalModes();modeGroups();}catch(Throwable e){failure[0]=e;}});
        if(failure[0]!=null)throw failure[0];
        activity=startActivitySync(new Intent(getTargetContext(),ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runOnMainSync(()->{try{checks+=ActionMenuMappingChecks.verify(activity);callbacks();}catch(Throwable e){failure[0]=e;}});
        if(failure[0]!=null)throw failure[0];
        check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"No helper/service from picker");
        result.putString("result","PASS: "+checks+" responsive choice/selection/hover/accessibility/cancel/dismiss-before-callback checks; synthetic menu only");finish(-1,result);
    }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
    finally{runOnMainSync(()->{if(activity!=null)activity.finish();});}}
    private String[] labels(boolean external,boolean longName){
        return external?new String[]{"Native default","Gesture controls  ·  Default","Window controls","Toggle gestures",longName?"AI & Voice Assistant: An intentionally long synthetic assistant application name that must remain readable":"AI & Voice Assistant: Example assistant","Launch selected app","None"}
                :new String[]{"Native default","Preferred Widget  ·  Default","AI & Voice Assistant: Example assistant","None"};
    }
    private void renders()throws Exception{
        for(boolean external:new boolean[]{false,true})for(int width:new int[]{320,600,960})for(int height:new int[]{360,720})for(boolean longName:new boolean[]{false,true}){
            String[] labels=labels(external,longName);ArrayList<Integer> selected=new ArrayList<>();int[] cancel={0};
            View menu=ShortcutActionMenu.content(getTargetContext(),"Center touch + Volume tap",external,labels,1,selected::add,()->cancel[0]++);
            layout(menu,width,height);check(menu.getMeasuredWidth()<=d(width)&&menu.getMeasuredHeight()<=d(height),"Menu stays within current window");fit(menu);
            View row=find(menu,labels[1].replace("  ·  ",", "));check(row!=null&&row.isSelected()&&row.isFocusable(),"Selected row accessible/focusable");
            check(row.getHeight()>=d(44),"Choice target at least44dp");
            TextView selectedName=(TextView)((ViewGroup)row).getChildAt(0);
            check(selectedName.getCurrentTextColor()==PodUi.TEXT,"Selected choice remains bright white");
            TextView normalName=(TextView)((ViewGroup)find(menu,labels[0])).getChildAt(0);
            check(normalName.getCurrentTextColor()==android.graphics.Color.rgb(220,225,233),"Unselected choice uses softer off-white");
            check(heading(menu)!=null&&heading(menu).getCurrentTextColor()==PodUi.TEXT,"Title stays brighter than choices");
            View divider=menu.findViewWithTag("shortcut-menu-divider");
            check(divider!=null&&countDividers(menu)==1,"One divider above Cancel, not between choices");
            check(!divider.isClickable()&&!divider.isFocusable()&&divider.getHeight()==d(1),"Divider is subtle noninteractive decoration");
            var info=row.createAccessibilityNodeInfo();check(info.isCheckable()&&info.isChecked(),"Checked state exposed");info.recycle();
            int idle=paint(row);row.setHovered(true);int hover=paint(row);check(idle!=hover,"Selected hover visibly changes");row.setHovered(false);
            row.performClick();check(selected.size()==1&&selected.get(0)==1,"Exact index without backend action");
            clickText(menu,"Cancel");check(cancel[0]==1&&selected.size()==1,"Cancel callback does not select");
            if(external&&height==720&&((width==320&&!longName)||(width==600&&longName)))save(menu,width==320?"menu-narrow":"menu-long");
        }
    }
    private void callbacks(){
        ArrayList<Integer> selected=new ArrayList<>();AlertDialog[] dialog={null};boolean[] closed={false};
        String[] labels=labels(true,false);
        dialog[0]=ShortcutActionMenu.show(activity,"Long-press Home",true,labels,1,index->{closed[0]=!dialog[0].isShowing();selected.add(index);});
        View first=find(dialog[0].getWindow().getDecorView(),labels[0]);check(first!=null,"Actual shown menu has choices");first.performClick();
        check(closed[0]&&selected.size()==1&&selected.get(0)==0,"Dismiss precedes exact callback");first.performClick();check(selected.size()==1,"Detached double click ignored");
        AlertDialog canceled=ShortcutActionMenu.show(activity,"Center touch + Home",false,labels(false,false),0,selected::add);
        View stale=find(canceled.getWindow().getDecorView(),"Native default");canceled.cancel();stale.performClick();check(selected.size()==1,"Canceled dialog cannot replay detached action");
        ShortcutActionMenu.ModeList single = new ShortcutActionMenu.ModeList(
                new String[]{"Single default", "Single assistant"}, 0);
        ShortcutActionMenu.ModeList multi = new ShortcutActionMenu.ModeList(
                new String[]{"Multi default", "Recenter view"}, 0);
        ArrayList<String> committed = new ArrayList<>();
        AlertDialog external = ShortcutActionMenu.showExternal(activity, "Top-center edge hold",
                ExternalModeTabs.MODE_SINGLE, single, multi,
                (s, m, st, mt, tab) -> committed.add(s+":"+m+":"+st+":"+mt+":"+tab));
        View assistant = find(external.getWindow().getDecorView(), "Single assistant");
        assistant.performClick();
        check(external.isShowing() && committed.isEmpty(), "External row stays open and unsaved");
        clickText(external.getWindow().getDecorView(), "Multi window");
        find(external.getWindow().getDecorView(), "Recenter view").performClick();
        check(external.isShowing() && committed.isEmpty(), "Second mode also stages");
        clickText(external.getWindow().getDecorView(), "Done");
        check(!external.isShowing() && committed.size()==1
                        && "1:1:true:true:0".equals(committed.get(0)),
                "Done dismisses before reporting both staged assignments");
        AlertDialog aborted = ShortcutActionMenu.showExternal(activity, "Top-center edge hold",
                ExternalModeTabs.MODE_SINGLE, single, multi,
                (s, m, st, mt, tab) -> committed.add("unexpected"));
        find(aborted.getWindow().getDecorView(), "Single assistant").performClick();
        aborted.cancel();
        check(committed.size()==1, "Cancel discards staged external assignment");

        ArrayList<Runnable> deferred = new ArrayList<>();
        ShortcutActionMenu.ModeList launcher = new ShortcutActionMenu.ModeList(
                new String[]{"No action", "Launch selected app"}, 0);
        AlertDialog withApp = ShortcutActionMenu.showExternal(activity,
                "Right-center edge hold", ExternalModeTabs.MODE_SINGLE,
                launcher, launcher,
                (s, m, st, mt, tab) -> committed.add(s+":"+st),
                (mode, which, stage) -> {
                    if (which == 1) deferred.add(stage);
                    else stage.run();
                });
        View launch = find(withApp.getWindow().getDecorView(), "Launch selected app");
        launch.performClick();
        check(withApp.isShowing() && deferred.size() == 1 && !launch.isSelected(),
                "App row requests picker before staging or dismissing action menu");
        deferred.get(0).run();
        check(launch.isSelected(), "Chosen app stages the action in the same menu");
        clickText(withApp.getWindow().getDecorView(), "Done");
        check(!withApp.isShowing() && committed.size()==2
                        && "1:true".equals(committed.get(1)),
                "Done commits the app row only after dependent choice returns");

        AlertDialog canceledApp = ShortcutActionMenu.showExternal(activity,
                "Right-center edge hold", ExternalModeTabs.MODE_SINGLE,
                launcher, launcher,
                (s, m, st, mt, tab) -> committed.add("unexpected"),
                (mode, which, stage) -> deferred.add(stage));
        find(canceledApp.getWindow().getDecorView(), "Launch selected app").performClick();
        canceledApp.cancel();
        check(committed.size()==2, "Cancel after app-row request saves nothing");
    }
    private void externalModes() throws Exception {
        for (int width : new int[] {320, 600, 960}) for (int height : new int[] {360, 720}) {
            ArrayList<String> picks = new ArrayList<>();
            ShortcutActionMenu.ModeList single = new ShortcutActionMenu.ModeList(
                    new String[] {"Single default", "Single assistant", "No action"}, 0);
            ShortcutActionMenu.ModeList multi = new ShortcutActionMenu.ModeList(
                    new String[] {"Multi default", "Recenter view", "No action"}, 1);
            View menu = ShortcutActionMenu.externalContent(getTargetContext(),
                    "Bottom-center edge hold", ExternalModeTabs.MODE_SINGLE, single, multi,
                    (singleIndex, multiIndex, singleTouched, multiTouched, lastMode) ->
                            picks.add(singleIndex + ":" + multiIndex + ":" + singleTouched
                                    + ":" + multiTouched + ":" + lastMode), () -> { });
            layout(menu, width, height);
            check(menu.getMeasuredWidth() <= d(width) && menu.getMeasuredHeight() <= d(height),
                    "Tabbed picker stays within window");
            check(menu.findViewWithTag("shortcut-menu-mode-tabs") != null,
                    "Mode tabs are inside external action picker");
            check(find(menu, "Single default") != null && find(menu, "Recenter view") == null,
                    "Single mode list excludes Multi-only Recenter");
            check(find(menu, "Single default").isSelected(), "Single checked state");
            clickText(menu, "Multi window");
            layout(menu, width, height);
            check(find(menu, "Recenter view") != null && find(menu, "Single default") == null,
                    "Switching mode replaces list without saving");
            check(picks.isEmpty(), "Tab switch does not assign an action");
            check(find(menu, "Recenter view").isSelected(), "Multi checked state");
            find(menu, "No action").performClick();
            check(picks.isEmpty() && find(menu, "No action").isSelected(),
                    "Row tap stages Multi choice without saving");
            clickText(menu, "Single window");
            layout(menu, width, height);
            find(menu, "Single assistant").performClick();
            check(picks.isEmpty() && find(menu, "Single assistant").isSelected(),
                    "Row tap stages Single choice without saving");
            clickText(menu, "Multi window");
            layout(menu, width, height);
            check(find(menu, "No action").isSelected(), "Multi staged choice survives tab switch");
            clickText(menu, "Done");
            check(picks.size() == 1 && "1:2:true:true:0".equals(picks.get(0)),
                    "Done reports both staged choices and visible mode once");
            fit(menu);
            if (height == 720 && (width == 320 || width == 960))
                save(menu, width == 320 ? "external-menu-narrow" : "external-menu-wide");
        }
    }
    private void modeGroups() {
        ShortcutActionMenu.ModeList single = new ShortcutActionMenu.ModeList(
                new String[] {"Native default", "Window Controls"}, 0, 0,
                ExternalShortcutPolicy.SINGLE);
        ShortcutActionMenu.ModeList multi = new ShortcutActionMenu.ModeList(
                new String[] {"Toggle app fullscreen", "Recenter view", "Window Controls"},
                2, 2, ExternalShortcutPolicy.MULTI);
        ArrayList<String> picks = new ArrayList<>();
        View menu = ShortcutActionMenu.externalContent(getTargetContext(),
                "Left-center edge hold", ExternalModeTabs.MODE_MULTI, single, multi,
                (s, m, st, mt, tab) -> picks.add(s + ":" + m + ":" + st + ":" + mt),
                () -> { });
        layout(menu, 440, 720);
        check(hasText(menu, "Multi-window only") && !hasText(menu, "Works in both modes"),
                "The menu labels only the Multi-window group");
        check(find(menu, "Toggle app fullscreen") != null, "Short label has no description");
        find(menu, "Toggle app fullscreen").performClick();
        check(find(menu, "Toggle app fullscreen").isSelected(),
                "Group heading does not shift staged row index");
        clickText(menu, "Single window");
        layout(menu, 440, 720);
        check(!hasText(menu, "Multi-window only") && !hasText(menu, "Works in both modes")
                        && find(menu, "Toggle app fullscreen") == null,
                "Single-window omits the Multi-window group");
        clickText(menu, "Done");
        check(picks.size() == 1 && "0:0:false:true".equals(picks.get(0)),
                "Done preserves exact indices across grouped mode tabs");
    }
    private boolean hasText(View view, String text) {
        if (view instanceof TextView label && text.contentEquals(label.getText())) return true;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++)
            if (hasText(group.getChildAt(i), text)) return true;
        return false;
    }
    private int d(int value){return PodUi.dp(getTargetContext(),value);}
    private TextView heading(View view){if(view instanceof TextView text&&text.isAccessibilityHeading())return text;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){TextView found=heading(group.getChildAt(i));if(found!=null)return found;}return null;}
    private int countDividers(View view){int count="shortcut-menu-divider".equals(view.getTag())?1:0;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)count+=countDividers(group.getChildAt(i));return count;}
    private void layout(View view,int width,int height){view.measure(View.MeasureSpec.makeMeasureSpec(d(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(d(height),View.MeasureSpec.AT_MOST));view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());}
    private View find(View view,String description){if(view.getContentDescription()!=null&&description.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){View found=find(g.getChildAt(i),description);if(found!=null)return found;}return null;}
    private void clickText(View view,String text){if(view instanceof TextView t&&text.contentEquals(t.getText())&&view.isClickable()){view.performClick();return;}if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)clickText(g.getChildAt(i),text);}
    private void fit(View view){if(view instanceof TextView t&&t.getLayout()!=null){check(t.getLayout().getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom()+2,"Text not vertically clipped: "+t.getText());for(int i=0;i<t.getLineCount();i++)check(t.getLayout().getEllipsisCount(i)==0,"Choice not ellipsized");}if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)fit(g.getChildAt(i));}
    private int paint(View row){Bitmap b=Bitmap.createBitmap(100,48,Bitmap.Config.ARGB_8888);try{var background=row.getBackground();android.graphics.Rect before=new android.graphics.Rect(background.getBounds());background.setBounds(0,0,100,48);background.draw(new Canvas(b));int color=b.getPixel(50,24);background.setBounds(before);return color;}finally{b.recycle();}}
    private void save(View view,String name)throws Exception{Bitmap b=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);try{view.draw(new Canvas(b));try(var file=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name+"-"+BuildConfig.VERSION_CODE+".png"))){check(b.compress(Bitmap.CompressFormat.PNG,100,file),"Save synthetic menu");}}finally{b.recycle();}}
}
