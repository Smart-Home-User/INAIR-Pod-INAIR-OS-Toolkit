package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Ordinary-UID isolated emulator UI only: never activates remaps or real gestures. */
public final class ButtonGuideDesignInstrumentation extends Instrumentation {
    private Activity mappings,guideActivity;
    private String phase;
    private boolean remapOnly;
    private Boolean originalTouchMode;
    private int checks;
    private final List<String> issues=new ArrayList<>();
    @Override public void onCreate(Bundle args){
        super.onCreate(args);phase=args!=null&&"before".equals(args.getString("phase"))?"before":"after";
        remapOnly=args!=null&&"true".equals(args.getString("remap_only"));
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35
                    &&android.os.Process.myUid()>=10000&&"app.inairos.toolkit".equals(getTargetContext().getPackageName()),"Owned ordinary-UID API35 emulator only");
            check(getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit()
                    .putBoolean("controller_requested",false).putBoolean("start_on_boot",false).commit(),"Isolate auto-start");
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);start();
        }catch(Throwable error){Bundle b=new Bundle();b.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,b);}
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No protected backend");
            if("after".equals(phase)){
                var automation=getUiAutomation();var info=automation.getServiceInfo();
                info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                automation.setServiceInfo(info);
            }
            mappings=startActivitySync(new Intent(getTargetContext(),ButtonRemappingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
            dismissEmulatorFullscreenGuidance();
            main(()->{
                mappingSizes("remapping");
                bottomHoldSelectionState();
                // Own empty emulator preferences only; no policy push/click/connection.
                AppPreferences.setCenterHomeAction(mappings,true,AppPreferences.ShortcutAction.WINDOW_CONTROLS);
                AppPreferences.setCenterVolumeAction(mappings,true,AppPreferences.ShortcutAction.WINDOW_CONTROLS);
                AppPreferences.setStandaloneHomeAction(mappings,AppPreferences.HomeAction.SYSTEM_ASSISTANT);
                AppPreferences.setCenterHomeAction(mappings,false,AppPreferences.ShortcutAction.SYSTEM_ASSISTANT);
                invoke(mappings,"rebuild");mappingSizes("remapping-custom");
            });
            if("after".equals(phase))mappingCallbacks();
            if(remapOnly){check(issues.isEmpty(),"Mapping fit issues: "+issues);result.putString("result","PASS: "+checks+" remapping-only checks, six actual chooser Cancel paths, zero fit issues");finish(-1,result);return;}
            originalTouchMode=mappings.getWindow().getDecorView().isInTouchMode();
            setInTouchMode(false); // Real keyboard input exits touch mode; direct dispatch does not.
            guideActivity=startActivitySync(new Intent(getTargetContext(),GuideActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
            main(()->{
                View guide=(View)get(guideActivity,"guide");
                String[] modes=(String[])get(guide,"modes");
                check(modes.length==10,"All ten guide sections, Reader last (734)");
                guideCopy(guide);
                for(int[] size:new int[][]{{320,480},{440,720},{720,620},{1280,620},{840,300},{900,300},{920,620}}){
                    for(int section=0;section<modes.length;section++){
                        int current=(Integer)get(guide,"page");invoke(guide,"moveSelection",new Class[]{int.class},section-current);
                        check((Integer)get(guide,"page")==section,"Section selection wraps correctly");
                        layout(guide,guideActivity,size[0],size[1]);
                        if("after".equals(phase)){
                            fit(guide,"guide "+section+" "+size[0]);
                            ScrollView body=guide.findViewWithTag("guide-content-scroll");check(body!=null&&body.getHeight()>dp(guideActivity,85),"Independent readable guide viewport");
                            check(body.getChildAt(0).getRight()<=body.getWidth()-body.getPaddingRight()+1,"Reading column stays inside viewport and separate rail");
                            View reading=body.getChildAt(0);
                            boolean wide=size[0]>size[1]*1.5f;
                            int available=body.getWidth()-body.getPaddingLeft()-body.getPaddingRight();
                            check(reading.getWidth()==Math.min(available,dp(guideActivity,wide?800:680)),"Responsive reading cap matches available viewport");
                            if(wide)check(Math.abs(reading.getLeft()+reading.getWidth()/2f
                                    -(body.getPaddingLeft()+available/2f))<=1f,"Widescreen reading column is centred beside sidebar and rail");
                            else check(reading.getLeft()==body.getPaddingLeft(),"Non-widescreen reading alignment unchanged");
                            visibleGuideCopy(guide,section);
                            if(body.getChildAt(0).getHeight()>body.getHeight()){
                                body.scrollTo(0,body.getChildAt(0).getHeight());check(body.getScrollY()>0,"Long guide can scroll to end");body.scrollTo(0,0);
                            }
                        }
                        if((size[0]==320&&section==1)||(size[0]==440&&(section==1||section==6))
                                ||(size[0]==1280&&(section==0||section==1||section==2||section==6))){
                            save(guide,guideActivity,"guide-"+section+"-"+size[0],false);
                            saveReading(guide,"guide-reading-"+section+"-"+size[0]);
                        }
                    }
                }
                int initial=(Integer)get(guide,"page");
                guideActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN));
                guideActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_DOWN));
                check((Integer)get(guide,"page")==((initial+1)%modes.length),"Actual Activity Down selects next section once");
                guideActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP));
                guideActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_UP));
                check((Integer)get(guide,"page")==initial,"Actual Activity Up restores section");
                android.widget.Button[] buttons=(android.widget.Button[])get(guide,"navButtons");
                check(buttons[initial].requestFocus(),"Section button actually receives keyboard focus");
                guideActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN));
                guideActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_DOWN));
                check((Integer)get(guide,"page")==((initial+1)%modes.length),"Focused native section button cannot swallow Down");
                for(var button:buttons){
                    check(button.getHeight()>=dp(guideActivity,48),"Section target at least 48 units");
                    check("android.widget.Button".contentEquals(button.getAccessibilityClassName())
                            &&button.getText().length()>0,"Named native Button semantics");
                }
                guide.requestFocus();var button=buttons[0];button.setSelected(false);
                int resting=backgroundCenter(button);button.setHovered(true);
                check(backgroundCenter(button)!=resting,"Native section hover feedback differs from resting");
                button.setHovered(false);check(button.requestFocus(),"Native section keyboard focus available");
                int focused=backgroundCenter(button);guide.requestFocus();button.setSelected(true);
                int selected=backgroundCenter(button);
                check(selected!=resting&&selected!=focused,"Selection remains distinct without keyboard focus");
                button.setSelected((Integer)get(guide,"page")==0);
                android.widget.HorizontalScrollView strip=(android.widget.HorizontalScrollView)get(guide,"navStrip");
                // Own edge fades with chevrons replace the built-in fading edge.
                View nextEdge=(View)get(guide,"endEdge");
                check(!strip.isHorizontalFadingEdgeEnabled()&&nextEdge.getParent()==strip.getParent()&&nextEdge.getLayoutParams().width>=dp(guideActivity,40),"Overflow section strip has deliberate edge cue");
            });
            check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"Presentation never starts helper/service");
            if("after".equals(phase))check(issues.isEmpty(),"Visible text fit issues: "+issues.subList(0,Math.min(10,issues.size())));
            result.putString("result","PASS: "+checks+" remapping/guide checks; "+issues.size()+" fit observations; "+phase);finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
        finally{if(originalTouchMode!=null)setInTouchMode(originalTouchMode);runOnMainSync(()->{if(guideActivity!=null)guideActivity.finish();if(mappings!=null)mappings.finish();});}
    }
    /** Only the observed Android first-use tutorial, after the emulator-only guard. */
    private void dismissEmulatorFullscreenGuidance(){
        for(var window:getUiAutomation().getWindows()){
            var root=window.getRoot();if(root==null)continue;
            if(!("android".contentEquals(root.getPackageName())||"com.android.systemui".contentEquals(root.getPackageName())))continue;
            var title=exactText(root,"Viewing full screen");var confirm=exactText(root,"Got it");
            if(title!=null&&confirm!=null&&confirm.isClickable()){
                check(confirm.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK),"Acknowledge only emulator first-use fullscreen tutorial");
                waitForIdleSync();return;
            }
        }
    }
    private int backgroundCenter(View view){
        var drawable=view.getBackground();android.graphics.Rect bounds=new android.graphics.Rect(drawable.getBounds());
        Bitmap image=Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888);
        try{drawable.setBounds(0,0,64,48);drawable.draw(new Canvas(image));return image.getPixel(32,24);}
        finally{drawable.setBounds(bounds);image.recycle();}
    }
    private void guideCopy(View guide)throws Exception{
        check(CenterActionConfirmation.CONFIRM_MS==2500L&&CenterActionConfirmation.HOLD_MS==600L
                &&WidgetScreenshotShortcut.HOLD_MS==2000L,"Documented confirmation/screenshot timing matches live constants");
        View glyph=(View)get(guide,"glyph");
        check(glyph.getBackground()==null&&!glyph.isClickable()&&!glyph.isFocusable(),"Unboxed heading artwork is not a button");
        check(!ServiceShortcutHelp.HELP_TEXT.contains("Settings and Button remapping")&&!ServiceShortcutHelp.HELP_TEXT.contains("Change it in Button remapping"),"Help shown on Button remapping does not point back to it");
        for(int section=0;section<10;section++){
            int current=(Integer)get(guide,"page");invoke(guide,"moveSelection",new Class[]{int.class},section-current);
            visibleGuideCopy(guide,section);
        }
    }
    private void visibleGuideCopy(View guide,int section)throws Exception{
        View content=(View)get(guide,"lineHolder");
        String[][] required={
            {"center of the Pod touchscreen","separate assignments","Gesture mode controls","Release both.","haptic strength"},
            {"Current setup:","Your assigned shortcuts","Long-press Home","Hold center + tap Home","Hold center + tap Volume",
                    "does not start or stop Shizuku itself","when it is stopped","when it is running","No external display may be connected","without touching the screen"},
            {"Pointer controls","Tap the touchscreen once.","Press and hold the touchscreen.","top title bar","left to right",
                    "Swipe up or down","Shake the Pod","bottom of the touchscreen","hold to recenter the cursor","Press Home three times quickly.","No air mouse","INAIR’s native controls","assigned shortcut"},
            {"Slide one finger","Tap the touchscreen once.","then lift without moving","A two-finger tap also right-clicks","vertically or horizontally","Pod vibrates","Slide to drag","lift to release","Requires Hold to drag","Settings > Trackpad"},
            {"Vertical scrolling","multiple vertical scroll areas","left, middle, or right","direction stays selected until you lift","0.45 seconds","Move back toward the center or lift","Haptic ticks"},
            {"one finger in any direction","Move slowly","Flick quickly","Lift your finger to finish","depends on the app"},
            {"Slide up, down, left or right","Lift to stop","Tap center twice within 2.5 seconds","Holding two fingers does not activate it",
                    "Hold center for at least 0.6 seconds, then release","starting within 2.5 seconds of the first release","Release to go back","cancels a pending center confirmation"},
            {"Play or pause","Tap center twice within 2.5 seconds","Previous track","Swipe up.","Next track","Swipe down.","Drag left","Drag right","Lift to stop repeating",
                    "Stop playback","at least 0.6 seconds","within 2.5 seconds of the first release","app or media session","cancels a pending center confirmation"},
            {"Raise volume","Drag upward","Lower volume","Drag downward","Mute or unmute","Tap center twice within 2.5 seconds","single tap or hold does not mute","cancels a pending mute confirmation"},
            {"Next page","Swipe left.","Previous page","Swipe right.","Keep turning","gear beside Reader",
                    "Scroll the page","Swipe up or down. The page follows your finger.",
                    "Hold the center until the Pod vibrates","slide up to zoom in","Pinch two fingers apart or together",
                    "Tap the page","Tap center twice within 2.5 seconds","Hold center for at least 0.6 seconds, then release without sliding",
                    "Start swipes away from the edge shortcuts you set in Button & touch remapping","cancels a pending center confirmation"}
        };
        for(String text:required[section])check(countText(content,text)>0,"Visible structured instruction "+section+": "+text);
        if(section==3||section==5){
            check(countText(content,"Pinch two fingers apart or together")>0
                    &&countText(content,"focused window's center")>0
                    &&countText(content,"Lift both fingers to finish")>0,
                    "Trackpad and Swipe retain supported window-centered pinch instructions");
        }
        check(countText(content,"Safety:")==0&&countText(content,"Button Mapping")==0,"No obsolete guide wording");
        check(countText(content,"Tap to click")==0,"718: no guide asks for Tap to click (it is always on)");
        checkStaticRows(content,section!=1);
        if(section==3)checkEmphasis(content,"then lift without moving","lift without moving");
        if(section==6||section==7||section==8||section==9)checkEmphasis(content,"Tap center twice within 2.5 seconds","2.5 seconds");
        if(section==9){
            checkEmphasis(content,"Hold the center until the Pod vibrates","Hold the center");
            check(countText(content,"Tap the right side")==0&&countText(content,"Tap the left side")==0,"735: no tap page turns in the Reader guide");
        }
        if(section==6||section==7)checkEmphasis(content,"Hold center for at least 0.6 seconds","0.6 seconds");
    }
    private void checkStaticRows(View view,boolean prose)throws Exception{
        if(view.getClass().getSimpleName().equals("InfoRow")){
            check(!view.isClickable()&&!view.isFocusable()&&!view.isLongClickable(),"Information row never pretends to be a button");
            TextView label=(TextView)get(view,"label"),result=(TextView)get(view,"result");
            String name=label.getText().toString();
            int expected=name.equals("Requires")?PodUi.WARNING:
                    java.util.Set.of("Center","Assign shortcuts","Two setups","Volume hold","Settings","Setting","Popups and haptics").contains(name)?PodUi.TEXT:
                    android.graphics.Color.rgb(120,178,255);
            check(label.getCurrentTextColor()==expected,"Action/information/requirement label color: "+name);
            check(result.getCurrentTextColor()==PodUi.TEXT,"Main instruction remains primary white");
            check(!label.getText().toString().endsWith(":"),"Separated row labels have no redundant colon");
            check(!result.getText().toString().contains(";"),"Instruction clauses use plain sentences rather than semicolons");
            check(!result.getText().toString().contains("**"),"Native styled text contains no markdown markers");
            if((Boolean)get(view,"numbered")){
                check(((LinearLayout)view).getOrientation()==LinearLayout.HORIZONTAL,"Numbered steps remain inline at narrow widths");
                check(((TextView)get(view,"label")).getCurrentTextColor()==android.graphics.Color.rgb(120,178,255),"Small step numbers use the existing high-contrast focus blue");
            }
            if(prose)check(((TextView)get(view,"result")).getText().toString().endsWith("."),"Instruction sentences end with periods");
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)checkStaticRows(group.getChildAt(i),prose);
    }
    private void checkEmphasis(View view,String instruction,String phrase)throws Exception{
        if(view instanceof TextView text&&text.getText().toString().contains(instruction)){
            CharSequence value=text.getText();check(value instanceof android.text.Spanned,"Instruction retains native spans");
            int start=value.toString().toLowerCase(java.util.Locale.ROOT).indexOf(phrase.toLowerCase(java.util.Locale.ROOT));
            check(start>=0,"Expected emphasis phrase exists");
            boolean bold=false;
            for(var span:((android.text.Spanned)value).getSpans(start,start+phrase.length(),android.text.style.StyleSpan.class))
                if((span.getStyle()&android.graphics.Typeface.BOLD)!=0
                        &&((android.text.Spanned)value).getSpanStart(span)<=start
                        &&((android.text.Spanned)value).getSpanEnd(span)>=start+phrase.length())bold=true;
            check(bold,"Important phrase is selectively bold: "+phrase);return;
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)checkEmphasis(group.getChildAt(i),instruction,phrase);
    }
    private void saveReading(View guide,String name)throws Exception{
        View target=(View)get(guide,"column");float scale=PodUi.scale(guideActivity);
        int width=Math.round(target.getWidth()/scale),height=Math.round(target.getHeight()/scale);
        check(width>0&&height>0&&height<7000,"Bounded real reading-column render");
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try{Canvas canvas=new Canvas(image);canvas.drawColor(PodUi.BG);canvas.scale(1/scale,1/scale);target.draw(canvas);
            try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getCacheDir(),name+"-"+phase+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,file),"Save actual reading column");}}
        finally{image.recycle();}
    }
    private void mappingCallbacks()throws Exception{
        for(boolean external:new boolean[]{true,false})for(int source=0;source<3;source++){
            String title=new String[]{"Long-press Home","Center touch + Home tap","Center touch + Volume tap"}[source];
            String dialogTitle=new String[]{"Long-press Home","Center touch + Home","Center touch + Volume tap"}[source];
            int before=(Integer)invoke(mappings,"actionCode",new Class[]{boolean.class,int.class},external,source);
            main(()->{
                View context=mappings.findViewById(android.R.id.content).findViewWithTag(external?"remapping-external":"remapping-pod");
                View action=actionWithText(context,title);check(action!=null&&action.isFocusable(),"Accessible mapping action row: "+title);
                check(action.performClick(),"Actual mapping callback opens chooser");
            });
            waitForIdleSync();
            android.view.accessibility.AccessibilityNodeInfo root=null;
            String evidence="";int matches=0;
            long deadline=android.os.SystemClock.uptimeMillis()+3000;
            do {
                dismissEmulatorFullscreenGuidance();
                matches=0;StringBuilder dump=new StringBuilder();
                for(var window:getUiAutomation().getWindows()){
                    var node=window.getRoot();
                    if(node==null)continue;
                    dump.append("type=").append(window.getType()).append(" layer=").append(window.getLayer())
                            .append(" active=").append(window.isActive()).append(" focus=").append(window.isFocused())
                            .append(" package=").append(node.getPackageName()).append(" labels=");
                    labels(node,dump);dump.append("; ");
                    if(exactText(node,dialogTitle)!=null&&exactText(node,"Cancel")!=null){root=node;matches++;}
                }
                evidence=dump.toString();
                if(matches>0)break;
                android.os.SystemClock.sleep(60);
            }while(android.os.SystemClock.uptimeMillis()<deadline);
            check(matches==1&&root!=null&&("app.inairos.toolkit".contentEquals(root.getPackageName())
                    ||"android".contentEquals(root.getPackageName()))
                    &&exactText(root,dialogTitle)!=null&&exactText(root,"Cancel")!=null,
                    "Only one expected emulator chooser: "+evidence);
            var cancel=exactText(root,"Cancel");
            boolean canceled=cancel.isClickable()&&cancel.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
            check(canceled,"Dismiss chooser through Cancel only");waitForIdleSync();
            check(!mappings.isFinishing()&&!mappings.isDestroyed(),"Cancel retains Activity");
            int after=(Integer)invoke(mappings,"actionCode",new Class[]{boolean.class,int.class},external,source);
            check(before==after,"Cancel never saves/remaps");
        }
    }
    private android.view.accessibility.AccessibilityNodeInfo exactText(android.view.accessibility.AccessibilityNodeInfo node,String text){
        if(node.getText()!=null&&text.equalsIgnoreCase(node.getText().toString()))return node;
        for(int i=0;i<node.getChildCount();i++){var child=node.getChild(i);if(child!=null){var found=exactText(child,text);if(found!=null)return found;}}
        return null;
    }
    private void labels(android.view.accessibility.AccessibilityNodeInfo node,StringBuilder dump){
        if(dump.length()>1600)return;
        if(node.getText()!=null){String text=node.getText().toString();dump.append('[').append(text.substring(0,Math.min(100,text.length()))).append(']');}
        for(int i=0;i<node.getChildCount()&&dump.length()<1600;i++){var child=node.getChild(i);if(child!=null)labels(child,dump);}
    }
    private View actionWithText(View root,String title){
        if(root.isClickable()&&countText(root,title)>0)return root;
        if(root instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){View action=actionWithText(group.getChildAt(i),title);if(action!=null)return action;}
        return null;
    }
    private void bottomHoldSelectionState()throws Exception{
        // Since build 534 external edge holds are saved per window mode. The pre-split
        // bottom hold and its enable flag back the Pod-only path and seed unedited modes.
        boolean enabled=AppPreferences.getBottomCenterRecenter(mappings);
        AppPreferences.ShortcutAction saved=AppPreferences.getBottomHoldAction(mappings);
        android.content.SharedPreferences store=mappings.getSharedPreferences("inair_os_toolkit",android.content.Context.MODE_PRIVATE);
        String singleKey="bottom_hold_action_single",multiKey="bottom_hold_action_multi";
        String single=store.getString(singleKey,null),multi=store.getString(multiKey,null);
        int bottom=ExternalShortcutPolicy.BOTTOM_HOLD,none=AppPreferences.ShortcutAction.NONE.code;
        try{
            check(store.edit().remove(singleKey).remove(multiKey).commit(),"Isolate per-mode bottom hold");
            AppPreferences.setBottomHoldAction(mappings,AppPreferences.ShortcutAction.WINDOW_CONTROLS);
            AppPreferences.setBottomCenterRecenter(mappings,false);
            int liveMode=WindowSceneControl.currentMode(mappings);
            String guideLabel=GuideAssignments.read(mappings,true).bottomHold;
            check((Integer)invoke(mappings,"actionCode",new Class[]{boolean.class,int.class},false,bottom)==none
                            &&AppPreferences.getExternalActionCode(mappings,ExternalShortcutPolicy.SINGLE,bottom)==none
                            &&AppPreferences.getExternalActionCode(mappings,ExternalShortcutPolicy.MULTI,bottom)==none
                            &&(ExternalShortcutPolicy.validMode(liveMode)
                                    ?"No edge-hold shortcut".equals(guideLabel)
                                    :"Check Button & touch remapping".equals(guideLabel)),
                    "Legacy disabled bottom assignment presents as no edge-hold shortcut in both window modes");
            Class<?>[] save={boolean.class,int.class,int.class,AppPreferences.ShortcutAction.class};
            invoke(mappings,"saveAction",save,false,ExternalShortcutPolicy.SINGLE,bottom,
                    AppPreferences.ShortcutAction.RECENTER_VIEW);
            check(AppPreferences.getBottomCenterRecenter(mappings)
                            &&AppPreferences.getEffectiveBottomHoldAction(mappings)
                            ==AppPreferences.ShortcutAction.RECENTER_VIEW,
                    "Choosing Recenter view enables the bottom hold");
            invoke(mappings,"saveAction",save,false,ExternalShortcutPolicy.SINGLE,bottom,
                    AppPreferences.ShortcutAction.NONE);
            check(!AppPreferences.getBottomCenterRecenter(mappings)
                            &&AppPreferences.getEffectiveBottomHoldAction(mappings)
                            ==AppPreferences.ShortcutAction.NONE,
                    "Choosing No action disables the bottom hold");
            invoke(mappings,"saveAction",save,true,ExternalShortcutPolicy.MULTI,bottom,
                    AppPreferences.ShortcutAction.RECENTER_VIEW);
            check(AppPreferences.getExternalActionCode(mappings,ExternalShortcutPolicy.MULTI,bottom)
                            ==AppPreferences.ShortcutAction.RECENTER_VIEW.code
                            &&AppPreferences.getExternalActionCode(mappings,ExternalShortcutPolicy.SINGLE,bottom)==none
                            &&!AppPreferences.getBottomCenterRecenter(mappings),
                    "An external bottom-hold choice edits only its own window mode");
        }finally{
            AppPreferences.setBottomHoldAction(mappings,saved);
            AppPreferences.setBottomCenterRecenter(mappings,enabled);
            android.content.SharedPreferences.Editor restore=store.edit();
            if(single==null)restore.remove(singleKey);else restore.putString(singleKey,single);
            if(multi==null)restore.remove(multiKey);else restore.putString(multiKey,multi);
            restore.commit();
        }
    }
    private void mappingSizes(String name)throws Exception{
        View root=mappings.findViewById(android.R.id.content).findViewWithTag("remapping-page");
        ScrollView scroll=root.findViewWithTag("remapping-scroll");View header=root.findViewWithTag("remapping-header");
        MatchedMappingCards cards=root.findViewWithTag("remapping-contexts");
        ViewGroup edgeChoices=root.findViewWithTag("remapping-edge-hold-choices");
        View edgeCard=root.findViewWithTag("remapping-edge-holds");
        // Responsive card grids attach their stored cards during first measurement.
        layout(root,mappings,440,720);
        check(countText(root,ServiceShortcutHelp.INSTRUCTION)==1&&root.findViewWithTag("remapping-service-shortcut-status")!=null,
                "Compact service card shows the how-to and the live status, with details behind help");
        View serviceHelp=root.findViewWithTag("remapping-service-shortcut-help");
        check(serviceHelp!=null&&serviceHelp.isClickable()&&serviceHelp.getVisibility()==View.VISIBLE,
                "Detailed service help remains available");
        check(countText(root,WidgetScreenshotSettings.PRIVACY)==1,"Screenshot privacy disclosure retained");
        for(int[] size:new int[][]{{320,480},{440,720},{840,480},{1280,620},{840,300},{440,720}}){
            scroll.scrollTo(0,0);layout(root,mappings,size[0],size[1]);
            check(scroll.getTop()-header.getBottom()==dp(mappings,11),"Fixed header gap retained");
            check(scroll.getHeight()>=dp(mappings,130),"Remapping scroll body remains usable");
            boolean sideBySide=cards.getWidth()-cards.getPaddingLeft()-cards.getPaddingRight()>=dp(mappings,720);
            check(cards.getOrientation()==(sideBySide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL),"Measured mapping breakpoint");
            ViewGroup a=(ViewGroup)cards.getChildAt(0),b=(ViewGroup)cards.getChildAt(1);
            check(a.getHeight()==b.getHeight()&&a.getChildCount()==b.getChildCount(),"Context cards match");
            // The edge card sits in its own full-width alignment container (since build 535),
            // so compare page-relative positions rather than getLeft() in different parents.
            int[] edgeAt=new int[2],cardsAt=new int[2];
            edgeCard.getLocationInWindow(edgeAt);cards.getLocationInWindow(cardsAt);
            check(edgeCard.getWidth()==cards.getWidth()&&edgeAt[0]==cardsAt[0],
                    "Edge-hold card spans the full context-card row");
            ViewGroup edgeSurface=(ViewGroup)edgeCard;
            check(edgeSurface.getPaddingLeft()==a.getPaddingLeft()
                            &&edgeSurface.getPaddingRight()==a.getPaddingRight()
                            &&edgeSurface.getPaddingTop()==a.getPaddingTop()
                            &&edgeSurface.getPaddingBottom()==a.getPaddingBottom(),
                    "Hold card uses the same inner spacing as the external context card");
            for(int row=0;row<a.getChildCount();row++)check(a.getChildAt(row).getHeight()==b.getChildAt(row).getHeight(),"Corresponding mapping rows match");
            ViewGroup topHold=edgeChoices.findViewWithTag("remapping-top-hold");
            ViewGroup bottomHold=edgeChoices.findViewWithTag("remapping-bottom-hold");
            check(topHold!=null&&bottomHold!=null,"Both edge-hold selectors remain attached");
            check(topHold.getChildAt(0).getWidth()==bottomHold.getChildAt(0).getWidth(),
                    "Top and bottom edge-hold selectors have equal width at " + size[0]);
            check(topHold.getChildAt(0).getHeight()>=dp(mappings,48)
                            &&bottomHold.getChildAt(0).getHeight()>=dp(mappings,48),
                    "Edge-hold controls retain the shared full-size touch target");
            boolean paired=edgeChoices.getWidth()>=dp(mappings,720);
            check(edgeChoices.getChildCount()==(paired?2:1),"Edge-hold columns match measured width");
            if(paired){
                ViewGroup left=(ViewGroup)edgeChoices.getChildAt(0),right=(ViewGroup)edgeChoices.getChildAt(1);
                check(left.getChildAt(0)==topHold&&right.getChildAt(0)==bottomHold
                                &&left.findViewWithTag("remapping-left-hold")!=null
                                &&right.findViewWithTag("remapping-right-hold")!=null,
                        "Wide layout pairs Top/Bottom and Left/Right");
                check(left.getRight()+dp(mappings,12)<=right.getLeft()
                                &&Math.abs(topHold.getWidth()-bottomHold.getWidth())<=1,
                        "Side-by-side hold controls have equal width and a visible gap");
            }else{
                ViewGroup stack=(ViewGroup)edgeChoices.getChildAt(0);
                check(stack.getChildAt(0)==topHold&&stack.getChildAt(1)==bottomHold
                                &&stack.findViewWithTag("remapping-left-hold")!=null
                                &&stack.findViewWithTag("remapping-right-hold")!=null
                                &&topHold.getBottom()<bottomHold.getTop(),
                        "Narrow hold controls stack top first with a gap: "
                                +stack.getChildCount()+"/"+topHold.getBottom()+"/"
                                +bottomHold.getTop()+"/"+size[0]);
            }
            check(countText(topHold,"Top-center edge hold")==1
                            &&countText(bottomHold,"Bottom-center edge hold")==1
                            &&countText(bottomHold,"Bottom-center hold enabled")==0
                            &&countText(edgeCard,"Reset")==1,
                    "Both action selectors remain visible without a redundant enable switch");
            int bottomCode=(Integer)invoke(mappings,"actionCode",
                    new Class[]{boolean.class,int.class},true,3);
            check(bottomCode==AppPreferences.getEffectiveBottomHoldAction(mappings).code,
                    "Bottom selector reflects the effective on/off action");
            fit(root,name+" "+size[0]);
            if(size[0]==320||size[0]==1280)save(root,mappings,name+"-"+size[0],true);
        }
    }
    private void fit(View v,String where){
        if(v.getVisibility()!=View.VISIBLE)return;
        if(v instanceof TextView t&&t.length()>0&&t.getLayout()!=null){
            var layout=t.getLayout();int last=layout.getLineCount()-1;boolean okay=last>=0&&layout.getLineEnd(last)==t.length()
                    &&layout.getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom()+1;
            for(int i=0;i<=last;i++)okay&=layout.getEllipsisCount(i)==0;
            checks++;if(!okay&&issues.size()<60)issues.add(where+": "+t.getText());
        }
        if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)fit(g.getChildAt(i),where);
    }
    private int countText(View v,String text){if(v.getVisibility()!=View.VISIBLE)return 0;int found=v instanceof TextView t&&t.getText().toString().contains(text)?1:0;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)found+=countText(g.getChildAt(i),text);return found;}
    private int offsetWithin(View child,ViewGroup ancestor){int offset=0;View cursor=child;while(cursor!=ancestor){offset+=cursor.getLeft();cursor=(View)cursor.getParent();}return offset;}
    private void layout(View view,Activity a,int w,int h){view.measure(View.MeasureSpec.makeMeasureSpec(dp(a,w),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(dp(a,h),View.MeasureSpec.EXACTLY));view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());}
    private void save(View root,Activity a,String name,boolean full)throws Exception{
        View target=full?((ScrollView)root.findViewWithTag("remapping-scroll")).getChildAt(0):root;
        float scale=PodUi.scale(a);int w=Math.round(root.getWidth()/scale),h=Math.round(target.getHeight()/scale);
        check(w>0&&h>0&&h<7000,"Bounded synthetic image");Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try{Canvas canvas=new Canvas(image);canvas.drawColor(PodUi.BG);canvas.scale(1/scale,1/scale);if(full)canvas.translate(target.getLeft(),0);target.draw(canvas);
            try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name+"-"+phase+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Save synthetic preview");}}
        finally{image.recycle();}
    }
    private int dp(Activity a,float n){return PodUi.dp(a,n);}
    private static Object get(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static Object invoke(Object object,String name)throws Exception{return invoke(object,name,new Class[0]);}
    private static Object invoke(Object object,String name,Class<?>[] types,Object...args)throws Exception{Method m=object.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(object,args);}
    private interface Work{void run()throws Exception;}
    private void main(Work action)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{action.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}
