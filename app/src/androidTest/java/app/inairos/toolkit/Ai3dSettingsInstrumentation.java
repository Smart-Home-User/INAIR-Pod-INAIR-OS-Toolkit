package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ScrollView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Synthetic owned UI only. Never runs a native AI3D command or launches Toolkit. */
public final class Ai3dSettingsInstrumentation extends Instrumentation {
    private int checks, opened, closed;
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }
    @Override public void onStart() {
        Bundle out=new Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk"),"Owned emulator only");
            check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No live backend");
            Throwable[] error={null};
            runOnMainSync(()->{try{ui();windowPositionUi();popup();backup();freshSnapshots();checks+=RendererClockRecoveryFixture.run();}catch(Throwable e){error[0]=e;}});
            if(error[0]!=null)throw error[0];
            attachedRender();
            windowLayoutSaveStaysOpen();
            check(new Ai3dReadback().apply(90,2,"com.android.settings",true,()->true,()->true,()->true)==Ai3dReadPolicy.DENIED,"Exclude before native access");
            check(new Ai3dReadback().apply(90,2,"com.example.safe",true,()->false,()->true,()->true)==Ai3dReadPolicy.UNAVAILABLE,"Lost source refused");
            check(new Ai3dReadback().apply(90,2,"com.example.safe",true,
                    ()->true,()->true,()->true,()->false)
                    ==Ai3dReadPolicy.WINDOW_MODE_NOT_SELECTED,
                    "Disallowed window mode refused before native access");
            check(new Ai3dReadback().apply(90,2,"com.example.safe",true,()->true,()->true,()->true)==Ai3dReadPolicy.UNSUPPORTED,"Unknown firmware refused");
            check(new Ai3dReadback().apply(90,2,"com.example.safe",true,()->true,()->true,()->false)==Ai3dReadPolicy.REQUIRES_3D,"2D or unknown format refused before native access");
            check(new Ai3dReadback().apply(90,2,"com.example.safe",false,()->true,()->true,()->{throw new AssertionError("Disable queried format");})==Ai3dReadPolicy.UNSUPPORTED,"Disable reaches firmware check without requiring 3D");
            check(new Ai3dReadback().toggle(90,2,"com.android.settings",()->true,()->true)==Ai3dReadPolicy.DENIED,"Toggle excludes system app before native access");
            check(new Ai3dReadback().toggle(90,2,"com.example.safe",()->false,()->true)==Ai3dReadPolicy.UNAVAILABLE,"Toggle refuses cancelled source");
            check(new Ai3dReadback().toggle(90,2,"com.example.safe",()->true,()->true)==Ai3dReadPolicy.UNSUPPORTED,"Toggle refuses unknown firmware");
            out.putString("result","PASS: "+checks+" synthetic AI3D UI, backup, popup shortcut and refusal checks");finish(-1,out);
        }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
    }
    private void ui()throws Exception {
        var context=getTargetContext();Map<String,Integer> rules=new LinkedHashMap<>();int[] actions={0}, clears={0};int[] scope={Ai3dWindowScope.SINGLE};
        Ai3dAppsView[] box={null};
        box[0]=new Ai3dAppsView(context,new Ai3dAppsView.Actions(){
            public void back(){}public void save(){}
            public void changeScope(int next){scope[0]=next;box[0].setScope(next);}
            public void change(String pkg,int rule){actions[0]++;if(rule<0)rules.remove(pkg);else rules.put(pkg,rule);box[0].setRules(rules);}
            public void clearRules(){clears[0]++;rules.clear();box[0].setRules(rules);}
        });
        Ai3dAppsView view=box[0];
        view.setScope(scope[0]);
        List<Ai3dAppsActivity.App> apps=new ArrayList<>();
        apps.add(new Ai3dAppsActivity.App("com.example.browser","Example Browser",new ColorDrawable(PodUi.BLUE),false));
        apps.add(new Ai3dAppsActivity.App("com.android.settings","Android Settings",new ColorDrawable(PodUi.SECONDARY),true));
        for(int i=0;i<16;i++)apps.add(new Ai3dAppsActivity.App("com.example.item"+i,
                i==0?"A deliberately very long application title to test safe ellipsis":"Example app "+i,new ColorDrawable(PodUi.SECONDARY),false));
        render(view,320,540,"ai-loading");view.setApps(apps,false);
        for(int[] size:new int[][]{{320,540},{720,620},{1280,620}})render(view,size[0],size[1],"ai-"+size[0]);
        @SuppressWarnings("unchecked")
        List<View> ordered=(List<View>)get(view,"orderedRows");
        View browser=ordered.get(0);
        PodUi.Selector browserRule=(PodUi.Selector)get(browser,"control");
        View browserTrigger=(View)get(browserRule,"trigger");
        ViewGroup browserMenu=(ViewGroup)get(browserRule,"menu");
        check(browserRule.selectedIndex()==0,"Leave unchanged is the initial rule");
        check(actions[0]==0,"Rendering rule selector does not stage a change");
        browserMenu.getChildAt(1).performClick();
        check(actions[0]==1&&rules.get("com.example.browser")==1
                &&browserRule.selectedIndex()==1&&!browserRule.isOpen(),"Rule selection stages once and updates trigger");
        PodUi.Selector scopeSelector=(PodUi.Selector)get(view,"scopeSelector");
        View scopeTrigger=(View)get(scopeSelector,"trigger");
        check(scopeTrigger.getContentDescription().toString().contains("Single-window only"),"Single-window default is visible");
        // Since 609 the card sits in a header that is pinned above the list when there is room.
        ViewGroup scopeHeader=view.findViewWithTag("ai3d-apps-header");
        check(scopeHeader!=null&&within(scopeSelector,scopeHeader.getChildAt(0)),
                "Window scope selector is inside Automatic AI 3D information card");
        View both=((ViewGroup)get(scopeSelector,"menu")).getChildAt(2);
        check(both.getContentDescription().toString().contains("Both modes"),"Scope choices include both modes");
        both.performClick();check(scope[0]==Ai3dWindowScope.BOTH,"Scope change callback");
        view.setSaving(true);browserTrigger.performClick();
        check(actions[0]==1&&!browserTrigger.isEnabled()&&!browserRule.isOpen(),"Saving blocks edits");view.setSaving(false);
        check(get(ordered.get(1),"control")==null,"Excluded row has no mutation target");
        PodUi.Selector filter=(PodUi.Selector)get(view,"filterSelector");
        View filterTrigger=(View)get(filter,"trigger");
        ViewGroup filterMenu=(ViewGroup)get(filter,"menu");
        check(filterTrigger!=null,"Filter selector exists");
        filterMenu.getChildAt(1).performClick();
        check(filter.selectedIndex()==1&&browser.getVisibility()==View.VISIBLE,"Enabled rule remains visible");
        filterMenu.getChildAt(3).performClick();
        check(filter.selectedIndex()==3&&browser.getVisibility()==View.GONE,"Unchanged filter hides enabled rule");
        filterMenu.getChildAt(0).performClick();
        check(findDescription(view,"More AI 3D actions")==null,"Single-item overflow is removed");
        View clear=findDescription(view,"Clear all automatic AI 3D app rules; window mode stays unchanged");
        check(clear!=null&&clear.getVisibility()==View.VISIBLE&&clear.isEnabled(),
                "Clear action stays visible and available for draft rules");
        clear.performClick();
        check(clears[0]==1&&rules.isEmpty()&&scope[0]==Ai3dWindowScope.BOTH,
                "Clear removes only draft app rules, preserving window scope");
        check(clear.getVisibility()==View.VISIBLE&&!clear.isEnabled(),
                "Clear action stays visible but disabled when there are no rules");
        EditText search=find(view,EditText.class);
        search.setText("ex");check(browser.getVisibility()==View.VISIBLE
                &&ordered.get(1).getVisibility()==View.GONE,"AI 3D search matches app-name prefix only");
        search.setText("rowser");check(browser.getVisibility()==View.GONE,"AI 3D search rejects interior app-name matches");
        search.setText("com.example");check(browser.getVisibility()==View.GONE,"AI 3D search ignores package names");
        search.setText("EX");check(browser.getVisibility()==View.VISIBLE,"AI 3D prefix search ignores case");
        view.setRules(rules);check(search.getText().toString().equals("EX"),"Rule refresh preserves search");
        // A real Activity is recreated when its window changes size. Give
        // narrow empty/error states their own Activity-sized view fixture.
        Ai3dAppsView narrow = new Ai3dAppsView(context,new Ai3dAppsView.Actions() {
            public void back(){} public void save(){} public void changeScope(int next){}
            public void change(String pkg,int rule){} public void clearRules(){}
        });
        narrow.setApps(List.of(),false);render(narrow,320,540,"ai-empty");
        narrow.setApps(List.of(),true);render(narrow,320,540,"ai-error");
    }
    private void attachedRender()throws Exception {
        Activity activity=startActivitySync(new Intent(getTargetContext(),Ai3dAppsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            Throwable[] overlayError={null};
            runOnMainSync(()->{try{
                Ai3dAppsView page=(Ai3dAppsView)get(activity,"content");
                PodUi.Selector filter=(PodUi.Selector)get(page,"filterSelector");
                PodUi.Selector scope=(PodUi.Selector)get(page,"scopeSelector");
                View scroller=(View)get(filter,"scroller");
                View trigger=(View)get(filter,"trigger");
                int pageHeight=page.getHeight(),triggerHeight=filter.getHeight();
                filter.setOpen(true);
                ViewGroup host=activity.findViewById(android.R.id.content);
                host.measure(View.MeasureSpec.makeMeasureSpec(host.getWidth(),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(host.getHeight(),View.MeasureSpec.EXACTLY));
                host.layout(0,0,host.getWidth(),host.getHeight());
                check(filter.isOpen()&&scroller.getWidth()==trigger.getWidth(),
                        "Attached AI 3D filter floats at trigger width");
                check(page.getHeight()==pageHeight&&filter.getHeight()==triggerHeight,
                        "AI 3D filter does not grow its card or page");
                scope.setOpen(true);
                check(!filter.isOpen()&&scope.isOpen(),"One AI 3D menu at a time");
                page.closeMenus();
                check(!scope.isOpen(),"AI 3D lifecycle menu cleanup");
            }catch(Throwable e){overlayError[0]=e;}});
            if(overlayError[0]!=null)throw new AssertionError(overlayError[0]);
            Bitmap image=getUiAutomation().takeScreenshot();
            check(image!=null,"Attached AI 3D settings render captured");
            try {save(image,"ai-attached");} finally {image.recycle();}
            View save=findDescription(activity.findViewById(android.R.id.content),
                    "Save per-app AI 3D rules");
            check(save!=null,"AI 3D Save control exists");
            java.lang.reflect.Method unsaved=activity.getClass().getDeclaredMethod("hasUnsavedChanges");unsaved.setAccessible(true);
            check(save.isEnabled()==(boolean)unsaved.invoke(activity),"AI 3D Save is available only with unsaved changes");
            runOnMainSync(save::performClick);
            for(int i=0;i<100&&(boolean)get(activity,"saving");i++)Thread.sleep(50);
            waitForIdleSync();
            check(!(boolean)get(activity,"saving")&&!activity.isFinishing()&&!activity.isDestroyed(),
                    "AI 3D Save commits and leaves the rule page open");
        } finally {runOnMainSync(activity::finish);}
    }
    private void windowLayoutSaveStaysOpen()throws Exception {
        Activity activity=startActivitySync(new Intent(getTargetContext(),WindowLayoutAppsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            View save=findDescription(activity.findViewById(android.R.id.content),
                    "Save app window layout rules and Toolkit default");
            check(save!=null,"Window layout Save control exists");
            check(!save.isEnabled(),"Window layout Save greys out with no changes");
            runOnMainSync(save::performClick);
            waitForIdleSync();
            check(!activity.isFinishing()&&!activity.isDestroyed(),
                    "Window layout Save commits and leaves the app list open");
        } finally {runOnMainSync(activity::finish);}
    }
    private void render(View view,int width,int height,String name)throws Exception {
        int w=PodUi.dp(getTargetContext(),width),h=PodUi.dp(getTargetContext(),height);
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));view.layout(0,0,w,h);
        view.getViewTreeObserver().dispatchOnPreDraw();
        check(find(view,ScrollView.class).getHeight()>0,"Positive scroll viewport");fit(view);
        PodUi.Selector filter=(PodUi.Selector)get(view,"filterSelector");
        View trigger=(View)get(filter,"trigger");
        EditText search=find(view,EditText.class);
        View scope=(View)get(view,"scopeSelector");
        View clear=(View)get(view,"clearRules");
        check(filter.getWidth()>0&&trigger.getWidth()>0,"AI 3D filter stays visible");
        check(width>=600 ? search.getTop()==filter.getTop() : search.getBottom()<filter.getTop(),
                "AI 3D Search/filter orientation matches viewport");
        check(width>=600
                ? filter.getLeft()-search.getRight()>=PodUi.dp(getTargetContext(),8)
                : filter.getTop()-search.getBottom()>=PodUi.dp(getTargetContext(),8),
                "AI 3D Search/filter outlines have a visible gap at "+width);
        check(!filter.isOpen(),"Detached visual fixture does not create an Activity overlay");
        check(width>=600
                ? clear.getLeft()-scope.getRight()>=PodUi.dp(getTargetContext(),12)
                        && Math.abs(clear.getBottom()-scope.getBottom())<=PodUi.dp(getTargetContext(),2)
                : clear.getTop()-scope.getBottom()>=PodUi.dp(getTargetContext(),8),
                "AI 3D clear placement at width="+width);
        ViewGroup grid=(ViewGroup)get(view,"rowsHost");
        checkRowGrid(grid,"ai3d "+width);
        if(width>=1280)check(((AppRowGrid)grid).twoColumns(grid.getWidth()-grid.getPaddingLeft()-grid.getPaddingRight()),"Wide AI 3D list uses two columns at "+width);
        @SuppressWarnings("unchecked")
        List<View> ordered=(List<View>)get(view,"orderedRows");
        if (!ordered.isEmpty()&&ordered.get(0).getVisibility()==View.VISIBLE) {
            PodUi.Selector appRule=(PodUi.Selector)get(ordered.get(0),"control");
            View appTrigger=(View)get(appRule,"trigger");
            check(appTrigger.getWidth()>0&&appTrigger.getHeight()>=PodUi.dp(getTargetContext(),48),"App rule has usable trigger");
            View head=(View)get(ordered.get(0),"head");
            check(width<620 || appRule.getLeft()-head.getRight()>=PodUi.dp(getTargetContext(),8),
                    "AI 3D app rule has a visible gap at "+width);
            check(!appRule.isOpen(),"Detached app row has no floating overlay");
        }
        float scale=PodUi.scale(getTargetContext());Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try {Canvas canvas=new Canvas(image);canvas.scale(1/scale,1/scale);view.draw(canvas);save(image,name);}finally{image.recycle();}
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
    private void fit(View view) {
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            View child=group.getChildAt(i);if(child.getVisibility()!=View.VISIBLE)continue;
            check(child.getLeft()>=-2&&child.getRight()<=view.getWidth()+2,"No horizontal overflow: "+child.getClass().getSimpleName());fit(child);
        }
    }
    private boolean within(View child,View ancestor) {
        for(View current=child;current!=null;) {
            if(current==ancestor)return true;
            current=current.getParent() instanceof View parent?parent:null;
        }
        return false;
    }
    private void popup()throws Exception {
        var context=getTargetContext();
        var panel=new DisplayModePanel(context,new DisplayModePanel.Host(){
            public int[] getTargetDisplayInfo(){return new int[]{90,1920,1080};}
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities(){throw new AssertionError();}
            public List<DisplayModePanel.WindowTarget> getAppWindows(){return List.of();}
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target){return 0;}
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target,int layout){throw new AssertionError();}
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target){throw new AssertionError();}
            public boolean isDpadNavigationEnabled(){return false;}
            public void onDpadNavigationRequested(boolean enabled){throw new AssertionError("Gap hit toggle");}
            public void onDismissRequested(DisplayModePanel.DismissReason reason){closed++;}
            public void onHaptic(int type){}public void onDpadSelectArmed(){}public void onResultReady(String title,String detail){}
            public void onOpenToolkitRequested(){opened++;}
        });
        try {
            panel.setNativePointerView(new View(context));
            var actual=new DisplayModePanel.ModeState(0,false,true,"1920x1080x60",true);
            set(panel,"actual",actual);set(panel,"draft",actual.copy());set(panel,"visible",true);set(panel,"page",1);
            set(panel,"panelWidth",1920);set(panel,"panelHeight",1080);
            float scale=PopupSizing.controls(1920,1080),top=(1080-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2;
            // Title row: the link ends before the close X; a point just left of its chevron.
            float contentRight=(1920+760*scale)/2-32*scale,linkX=contentRight-(46+PopupControlLayout.TITLE_LINK_GAP+30)*scale,linkY=top+PopupControlLayout.TITLE_LINK_CENTER_Y*scale;
            panel.handlePointer(linkX,linkY,false);check((boolean)get(panel,"openToolkitFocused"),"Shortcut hover");
            panel.handlePointer(linkX,linkY,true);check(opened==1&&closed==0,"Clean shortcut callback");
            panel.handlePointer(contentRight-52*scale,linkY,true);check(opened==1&&closed==0,"Gap before X inert");
            panel.handlePointer((1920-760*scale)/2+120*scale,linkY,true);check(opened==1&&closed==0,"Title inert");
            panel.handlePointer(960,top+233*scale,true);check(opened==1&&closed==0,"Gap above tabs inert");
            set(panel,"draft",new DisplayModePanel.ModeState(3,true,true,"1920x1080x60",true));
            panel.handlePointer(linkX,linkY,true);check(opened==1&&(boolean)get(panel,"discardConfirmation"),"Dirty state prompts first");
            invoke(panel,"finishOutsideDismiss",new Class[]{boolean.class},false);check(opened==1,"Keep editing cancels launch");
            panel.handlePointer(linkX,linkY,true);invoke(panel,"finishOutsideDismiss",new Class[]{boolean.class},true);check(opened==2&&closed==0,"Confirmed discard opens Toolkit");
            set(panel,"draft",actual.copy());set(panel,"discardConfirmation",false);set(panel,"openToolkitFocused",false);set(panel,"focus",0);
            panel.navigate(RawPodInputController.MENU_UP);check((boolean)get(panel,"inputToggleFocused"),"Tabs up reach D-pad row");
            panel.navigate(RawPodInputController.MENU_UP);check((boolean)get(panel,"closeFocused"),"D-pad row up reaches X");
            panel.navigate(RawPodInputController.MENU_LEFT);check((boolean)get(panel,"openToolkitFocused"),"Dpad reaches shortcut");
            panel.navigate(RawPodInputController.MENU_RIGHT);check((boolean)get(panel,"closeFocused"),"Shortcut right returns to X");
            panel.navigate(RawPodInputController.MENU_LEFT);panel.select();check(opened==3,"Dpad opens shortcut");
            Bitmap image=(Bitmap)invoke(panel,"drawPanel",new Class[]{int.class,int.class},1920,1080);
            try{check(image.getHeight()<=1080,"Panel fits");save(image,"popup-shortcut");}finally{image.recycle();}
        }finally{panel.destroy();}
    }
    private void backup()throws Exception {
        SettingsBackup.Snapshot source=new SettingsBackup.Snapshot(Map.of("toolkit_ai3d/rules",Set.of("com.example.app\u001f1")));
        SettingsBackup.Snapshot restored=SettingsBackup.decode(SettingsBackup.encode(source));
        check(restored.summary().contains("AI 3D"),"Backup includes rule group");
        boolean rejected=false;
        try{SettingsBackup.decode(SettingsBackup.encode(new SettingsBackup.Snapshot(Map.of("toolkit_ai3d/rules",Set.of("com.example.app\u001f2")))));}
        catch(SettingsBackup.Invalid invalid){rejected=true;}check(rejected,"Malformed restored rules rejected");
    }
    /** Build 700 window position page: synthetic apps only, no helper or window command. */
    private void windowPositionUi()throws Exception {
        var context=getTargetContext();Map<String,Integer> rules=new LinkedHashMap<>();int[] actions={0},clears={0};
        WindowPositionAppsView[] box={null};
        box[0]=new WindowPositionAppsView(context,new WindowPositionAppsView.Actions(){
            public void back(){}public void save(){}
            public void change(String pkg,int rule){actions[0]++;if(rule<0)rules.remove(pkg);else rules.put(pkg,rule);box[0].setRules(rules);}
            public void clearRules(){clears[0]++;rules.clear();box[0].setRules(rules);}
        });
        WindowPositionAppsView view=box[0];
        List<WindowPositionAppsActivity.App> apps=new ArrayList<>();
        apps.add(new WindowPositionAppsActivity.App("com.example.browser","Example Browser",new ColorDrawable(PodUi.BLUE),false));
        apps.add(new WindowPositionAppsActivity.App("com.duoping.launcher","INAIR Launcher",new ColorDrawable(PodUi.SECONDARY),true));
        for(int i=0;i<10;i++)apps.add(new WindowPositionAppsActivity.App("com.example.item"+i,"Example app "+i,new ColorDrawable(PodUi.SECONDARY),false));
        view.setApps(apps,false);
        for(int[] size:new int[][]{{320,540},{720,620},{1280,620}})positionRender(view,size[0],size[1],"position-"+size[0]);
        @SuppressWarnings("unchecked") List<View> ordered=(List<View>)get(view,"orderedRows");
        View browser=ordered.get(0);
        PodUi.Selector rule=(PodUi.Selector)get(browser,"control");
        ViewGroup menu=(ViewGroup)get(rule,"menu");
        check(rule.selectedIndex()==0&&actions[0]==0,"INAIR default is the initial window position");
        check(menu.getChildCount()==4,"Four window position choices");
        // Top center, Bottom center, then Center.
        menu.getChildAt(1).performClick();
        check(rules.get("com.example.browser")==WindowPositionRules.TOP_CENTER,"Top center stages once");
        menu.getChildAt(2).performClick();
        check(rules.get("com.example.browser")==WindowPositionRules.BOTTOM_CENTER,"Bottom center stages once");
        menu.getChildAt(3).performClick();
        check(rules.get("com.example.browser")==WindowPositionRules.CENTER&&actions[0]==3,"Center stages");
        check(get(ordered.get(1),"control")==null,"INAIR launcher row has no rule control");
        android.widget.TextView summary=(android.widget.TextView)get(view,"summary");
        check(summary.getText().toString().contains("Multi-window only"),"Summary names multi-window scope");
        PodUi.Selector filter=(PodUi.Selector)get(view,"filterSelector");ViewGroup filterMenu=(ViewGroup)get(filter,"menu");
        filterMenu.getChildAt(1).performClick();check(browser.getVisibility()==View.GONE,"Top center filter hides a center rule");
        filterMenu.getChildAt(2).performClick();check(browser.getVisibility()==View.GONE,"Bottom center filter hides a center rule");
        filterMenu.getChildAt(3).performClick();check(browser.getVisibility()==View.VISIBLE,"Center filter shows it");
        filterMenu.getChildAt(4).performClick();check(browser.getVisibility()==View.GONE,"INAIR default filter hides a rule");
        filterMenu.getChildAt(0).performClick();
        View clear=(View)get(view,"clearRules");
        check(clear.isEnabled(),"Clear available with a rule");clear.performClick();
        check(clears[0]==1&&rules.isEmpty()&&!clear.isEnabled(),"Clear empties draft rules");
        SettingsBackup.Snapshot source=new SettingsBackup.Snapshot(Map.of("toolkit_window_position/rules",Set.of("com.example.app2")));
        check(SettingsBackup.decode(SettingsBackup.encode(source)).summary().contains("window position"),"Backup includes window position rules");
        boolean rejected=false;
        try{SettingsBackup.decode(SettingsBackup.encode(new SettingsBackup.Snapshot(Map.of("toolkit_window_position/rules",Set.of("com.example.app0")))));}
        catch(SettingsBackup.Invalid invalid){rejected=true;}check(rejected,"Invalid window position rule rejected");
    }
    private void positionRender(View view,int width,int height,String name)throws Exception {
        int w=PodUi.dp(getTargetContext(),width),h=PodUi.dp(getTargetContext(),height);
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));view.layout(0,0,w,h);
        view.getViewTreeObserver().dispatchOnPreDraw();
        check(find(view,ScrollView.class).getHeight()>0,"Window position list has a viewport");fit(view);
        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try{view.draw(new Canvas(image));save(image,name);}finally{image.recycle();}
    }
    /** Synthetic monitor state only: no process, settings query or renderer command is started. */
    private void freshSnapshots()throws Exception {
        var monitor=new StartupChooserMonitor(new android.os.Handler(android.os.Looper.getMainLooper()),()->{});
        long now=android.os.SystemClock.elapsedRealtime();
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,"No observer refuses fresh evidence");
        java.lang.Process fake=new java.lang.Process(){
            public java.io.OutputStream getOutputStream(){throw new AssertionError();}
            public java.io.InputStream getInputStream(){throw new AssertionError();}
            public java.io.InputStream getErrorStream(){throw new AssertionError();}
            public int waitFor(){throw new AssertionError();}
            public int exitValue(){throw new AssertionError();}
            public void destroy(){}
        };
        set(monitor,"process",fake);
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,"Observer without configuration refuses");
        long epoch=System.currentTimeMillis(),at=epoch-1000;
        var layout=new InairFeedbackLayout(epoch-10000);
        String event=(at/1000)+"."+String.format(java.util.Locale.ROOT,"%03d",at%1000)
                +" 42 43 I Unity : Config params : ScreenWidth=3840,ScreenHeight=1080,display_type=1,IsMultiWindow=False,Is3dMode=True,";
        check(layout.accept(event,epoch),"Synthetic renderer configuration");
        set(monitor,"rendererLayout",layout);
        set(monitor,"snapshotAt",now);set(monitor,"lastSnapshotStartedAt",now);
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.READY,"Current operation sample accepted");
        set(monitor,"snapshotAt",now-1);set(monitor,"snapshotInFlight",true);
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.PENDING,"Old sample cannot satisfy a new read");
        set(monitor,"snapshotInFlight",false);
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,"Failed fresh read not retried");
        set(monitor,"snapshotAt",now-2001);
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,"Expired sample rejected");
        set(monitor,"snapshotAt",now+60000);
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,"Future sample rejected");
        long revision=monitor.evidenceRevision();monitor.setActive(false);
        check(monitor.evidenceRevision()!=revision,"Deactivation revokes worker token");
        check(monitor.freshSnapshot(now)==StartupChooserMonitor.FreshSnapshot.UNAVAILABLE,"Inactive monitor refuses");
        check(monitor.snapshotSampledAt()==-1,"Deactivation clears sampled timestamp");
        set(monitor,"process",null);
    }
    private void save(Bitmap image,String name)throws Exception {try(var out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Render saved");}}
    private static <T> T find(View view,Class<T> type){if(type.isInstance(view))return type.cast(view);if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){T found=find(g.getChildAt(i),type);if(found!=null)return found;}return null;}
    private static View findDescription(View view,String text){if(text.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;if(view instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){View found=findDescription(g.getChildAt(i),text);if(found!=null)return found;}return null;}
    private static Object get(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
    private static void set(Object o,String n,Object v)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);f.set(o,v);}
    private static Object invoke(Object o,String n,Class<?>[] types,Object...args)throws Exception{Method m=o.getClass().getDeclaredMethod(n,types);m.setAccessible(true);return m.invoke(o,args);}
    private void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
}
