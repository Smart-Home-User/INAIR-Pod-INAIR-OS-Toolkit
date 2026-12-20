package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Off-screen real main-page hierarchy; isolated settings and fake helper only. */
public final class MainWidgetDeckInstrumentation extends Instrumentation {
    private final List<String> chevronInsets = new ArrayList<>();
    private boolean statusOnly;
    private boolean batteryOnly;
    private String fixture;
    private String previewRun;
    @Override public void onCreate(Bundle args){super.onCreate(args);statusOnly=args!=null&&Boolean.parseBoolean(args.getString("statusOnly","false"));batteryOnly=args!=null&&Boolean.parseBoolean(args.getString("batteryOnly","false"));fixture=args==null?null:args.getString("fixture");previewRun=args==null?null:args.getString("previewRun");start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real privilege/controller session");
        if("navigation1047".equals(fixture)){
            android.app.Activity page=startActivitySync(new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try{
                waitForIdleSync();
                main(()->{
                    View root=page.getWindow().getDecorView();
                    checkRowArrow(root,"Customize Widget Deck",PodUi.SECONDARY,PodUi.SELECTED_FOCUS);
                    checkRowArrow(root,"Battery & background",PodUi.SECONDARY,PodUi.SELECTED_FOCUS);
                    checkRowArrow(root,"Pod widget startup",PodUi.CYAN,PodUi.BLUE);
                });
            }finally{main(page::finish);}
            android.app.Activity settings=startActivitySync(new Intent(getTargetContext(),SettingsHubActivity.class).putExtra(SettingsSearch.EXTRA_HUB_PAGE,"SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try{
                waitForIdleSync();
                main(()->checkRowArrow(settings.getWindow().getDecorView(),"Browse all settings",PodUi.SECONDARY,PodUi.BLUE));
            }finally{main(settings::finish);}
            result.putString("result","PASS main and Settings navigation arrows follow row hover, D-pad focus, disabled and resting states");finish(-1,result);return;
        }
        if ("hubSpacing1003".equals(fixture) || "hubSpacing1003permissions".equals(fixture)) {
            result.putString("result","PASS: "+new HubSpacing1003(this).run(previewRun, "hubSpacing1003permissions".equals(fixture)));
            finish(-1,result);
            return;
        }
        if ("manageScreen1001".equals(fixture)) {
            new ManageScreenPreview(this).capture(previewRun);
            result.putString("result", "PASS: Android screen captures of both selected Manage links, visible focus, label and chevron");
            finish(-1, result);
            return;
        }
        if ("manage1000".equals(fixture)) {
            for (int width : new int[]{810, 1440, 1920}) main(() -> manage1000(width));
            result.putString("result", "PASS: both Manage links and legacy searches, device-local selection and access card geometry at three widths");
            finish(-1, result);
            return;
        }
        if ("accessChevron999".equals(fixture)) {
            for (int width : new int[]{810, 1440, 1920}) main(() -> serviceRow(width, 1080));
            result.putString("result", "PASS: visible chevron insets (access/settings in px): " + chevronInsets);
            finish(-1, result);
            return;
        }
        if ("mainSettingsSearch908".equals(fixture)) {
            check(Build.VERSION.SDK_INT == 35 && android.os.Process.myUid() >= 10000, "API35 app UID required");
            main(this::mainSettingsSearch);
            result.putString("result", "PASS: isolated MainActivity normal-page hierarchy, shared field and search icon, typed text, matching result, Clear and restored cards");
            finish(-1, result);return;
        }
        if ("buttonTouchShortcuts919".equals(fixture)) {
            main(this::buttonTouchShortcutSearch);
            android.app.Activity page = startActivitySync(new Intent(getTargetContext(), ButtonRemappingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                waitForIdleSync();
                main(() -> check(findText(page.getWindow().getDecorView(),
                                PodUi.keepLastTwoWords("Button & touch remapping").toString()) != null,
                        "Match the opened shortcuts page title to the main settings card"));
            } finally { main(page::finish); }
            result.putString("result", "PASS: Button & touch remapping card and page title, with old and new search terms");
            finish(-1, result);return;
        }
        if ("mainAutomationsShortcut915".equals(fixture)) {
            for (int[] size : new int[][]{{810,1080},{1440,1080},{1920,1080}}) {
                main(() -> mainAutomationsShortcut(size[0], size[1]));
            }
            result.putString("result", "PASS: main Automations link opens the saved list route; cyan with trailing chevron, centered on Pod experience heading and description, and stacks at narrow widths; app card access and battery rows open their own pages for the app");
            finish(-1, result);return;
        }
        if ("fixes989".equals(fixture)) {
            result.putString("result", "PASS: " + fixes989() + " (989 fixes)");
            finish(-1, result);return;
        }
        if ("fixes990".equals(fixture)) {
            result.putString("result", "PASS: " + fixes990() + " (990 fixes)");
            finish(-1, result);return;
        }
        if ("backgroundMockups".equals(fixture)) {
            // Design mockups only, never part of a release run: the real pages over replacement backdrop pictures.
            result.putString("result", "PASS: " + backgroundMockups());
            finish(-1, result);return;
        }
        if ("defaultSearchKeyboard916".equals(fixture)) {
            defaultSearchKeyboard();
            result.putString("result", "PASS: Compact built-in keyboard opens by default in App Drawer and main search; saved System keyboard & side keys is retained");
            finish(-1, result);return;
        }
        if ("sharedSearchKeyboard917".equals(fixture)) {
            sharedSearchKeyboard();
            result.putString("result", "PASS: the shared keyboard works in All Settings, app access, battery, window layout, position and AI 3D searches; Back preserves the query and both system modes remain available");
            finish(-1, result);return;
        }
        if ("startupFocus1033".equals(fixture)) {
            startupFocus();
            result.putString("result","PASS: D-pad focus, scroll, method, hints, Done, Back and rebuilt rows");
            finish(-1,result);return;
        }
        if ("headerAlpha1044".equals(fixture)) {
            main(() -> Header1044Checks.checkBackgrounds(getTargetContext()));
            result.putString("result", "PASS opaque header backgrounds");
            finish(-1, result);
            return;
        }
        if("header1044".equals(fixture)){
            try{main(()->Header1044Checks.verify(getTargetContext()));result.putString("result","PASS opaque header states and sampled gradient colors");finish(-1,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("standardMissing1205".equals(fixture)) {
            for (int width : new int[]{810, 1424, 1440, 3840, 1920})
                main(() -> startupLayout(width, 1080));
            result.putString("result", "PASS: missing overlay access with boot on and off");
            finish(-1, result); return;
        }
        if ("haptic888".equals(fixture)) {
            for (int[] size : new int[][]{{1440,1080},{1424,1080},{810,1080},{1920,1080},{3840,1080}})
                main(() -> startupLayout(size[0], size[1]));
            result.putString("result","PASS: four main layouts, setup hints, independent actions, app access and both searches");finish(-1,result);return;
        }
        if ("hapticPanelPreview1027".equals(fixture)) {
            File out = new File(getTargetContext().getExternalFilesDir(null), "audit/main1027");
            check(out.isDirectory() || out.mkdirs(), "Create the main screen preview directory");
            for (int width : new int[]{810, 1440, 1920})
                main(() -> mockMainPage(out, "packaged", width, 1080));
            result.putString("result", "PASS: three main screens with the packaged wallpaper");
            finish(-1, result); return;
        }
        if ("visual1029".equals(fixture)) {
            File out = new File(getTargetContext().getExternalFilesDir(null), "audit/visual1029");
            check(out.isDirectory() || out.mkdirs(), "Create the landscape screenshot directory");
            int[] origin = new int[2];
            int[] size = new int[2];
            android.app.Activity settings = startActivitySync(new Intent(getTargetContext(), SettingsHubActivity.class)
                    .putExtra(SettingsSearch.EXTRA_HUB_PAGE, "SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                waitForIdleSync();
                main(() -> {
                    View decor = settings.getWindow().getDecorView();
                    View strip = decor.findViewWithTag("settings-card-strip");
                    check(strip != null && strip.getBackground() instanceof android.graphics.drawable.ColorDrawable header
                            && header.getColor() == 0x3d789ab5, "Settings uses the approved slate-blue header");
                    check(strip.getParent() instanceof View card
                            && card.getBackground() instanceof android.graphics.drawable.GradientDrawable surface
                            && surface.getColor().getDefaultColor() == 0x971e1e1e, "Settings cards shade the wallpaper");
                    LinearLayout track = decor.findViewWithTag("settings-tab-track");
                    View selected = track.getChildAt(0);
                    check(selected.isSelected(), "Settings is selected");
                    android.graphics.drawable.InsetDrawable inset =
                            (android.graphics.drawable.InsetDrawable) selected.getBackground();
                    android.graphics.drawable.GradientDrawable pill =
                            (android.graphics.drawable.GradientDrawable) inset.getDrawable().getCurrent();
                    check(pill.getColor().getDefaultColor() == 0xff24586a, "The selected tab has the approved teal fill");
                    View background=strip;
                    while(!(background.getBackground() instanceof ToolkitStarfield)
                            && background.getParent() instanceof View parent) background=parent;
                    check(background.getBackground() instanceof ToolkitStarfield,"Settings shares Toolkit wallpaper");
                    ((ToolkitStarfield)background.getBackground()).setSingleWindow(true);
                    decor.getLocationOnScreen(origin);
                    size[0] = decor.getWidth();
                    size[1] = decor.getHeight();
                });
                waitForIdleSync();
                getUiAutomation().waitForIdle(200, 5000);
                Bitmap screen = getUiAutomation().takeScreenshot();
                check(screen != null, "Capture the composed Settings window");
                try {
                    Bitmap window = Bitmap.createBitmap(screen, origin[0], origin[1], size[0], size[1]);
                    try (FileOutputStream output = new FileOutputStream(new File(out, "landscape-Settings-1440.png"))) {
                        check(window.compress(Bitmap.CompressFormat.PNG, 100, output), "Save the Settings screenshot");
                    } finally {
                        if (window != screen) window.recycle();
                    }
                } finally {
                    screen.recycle();
                }
            } finally {
                main(settings::finish);
                waitForIdleSync();
            }
            result.putString("result", "PASS: landscape Settings screenshot, slate strips, darker cards and teal tabs");
            finish(-1, result); return;
        }
        if ("hapticHelp890".equals(fixture)) {
            hapticHelpDialog();
            result.putString("result","PASS: Haptic strength help opens, explains previews and Off, and closes without changing the selection");
            finish(-1,result);return;
        }
        if ("folderGlass888".equals(fixture)) {
            int checks=FolderPanels870Fixture.glass888(this);
            result.putString("result","PASS: "+checks+" Personal and Smart folder glass, controls and contrast checks");finish(-1,result);return;
        }
        if(batteryOnly){
            for(int[] size:new int[][]{{540,1080},{1080,810},{1920,1080},{3840,1080}})
                main(()->batteryCard(size[0],size[1]));
            result.putString("result","PASS: battery and background status labels fit portrait, landscape and wide main cards");finish(-1,result);return;
        }
        main(this::gestureStatus);
        if(statusOnly){result.putString("result","PASS: actual main status listener follows saved gesture changes, stale pre-save refresh, all custom modes, Native/start-stop labels and unregister/recreate without window-tracking changes");finish(-1,result);return;}
        // 4K windows (1620x2160, 2880x2160, 3840x2160) use 3x and lay out like their 1080p sizes.
        for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{2160,2160},{1620,2160},{2880,2160},{3840,2160},{3840,1080},{600,480},{540,1080}})
            main(()->{try{geometry(size[0],size[1]);}catch(AssertionError e){throw new AssertionError(size[0]+"x"+size[1]+": "+e.getMessage(),e);}});
        // Service row matches the Shizuku/Root halves and long status names stay on one line.
        for(int[] size:new int[][]{{540,1080},{720,1280},{810,1080},{1080,1920},{1080,810},{1440,1080},{1920,1080},{3840,1080}})
            main(()->serviceRow(size[0],size[1]));
        for(PrivilegeBridge.Backend backend:new PrivilegeBridge.Backend[]{PrivilegeBridge.Backend.ROOT,PrivilegeBridge.Backend.SHIZUKU})actions(backend);
        result.putString("result","PASS: actual saved-gesture status refresh/order/lifecycle, Gestures link with no tracking changes; real main-page split, portrait/landscape/wide/1080p/4K/SBS/narrow-card geometry, matching content-sized heights, full labels/rail clearance, resize and access order; disabled customization and single row/switch toggles with selected fake Root/Shizuku, no service/backend/native setting change");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(error));finish(0,result);}}

    private void gestureStatus()throws Exception{
        MainActivity page=activity(1920,1080);
        invoke(page,"buildContent");
        AppPreferences.setControllerState(page,AppPreferences.ControllerState.ACTIVE);
        AppPreferences.setGestureMode(page,"TRACKPAD");
        invoke(page,"refreshControllerState");
        TextView label=(TextView)field(page,"modeStatusValue");
        check("TRACKPAD".contentEquals(label.getText()),"Initial saved gesture status");
        TextView gestures=(TextView)field(page,"statusGestures");
        check("Gestures".contentEquals(gestures.getText().toString())&&gestures.getCompoundDrawablesRelative()[0]==null&&gestures.getCompoundDrawablesRelative()[2]!=null&&"main-status-gestures".equals(gestures.getTag()),"Landscape status card shows the Gestures text link with a chevron and no icon");
        check(gestures.getParent()==label.getParent().getParent(),"Gestures link sits inside the gesture status card");
        check("Open custom gestures".contentEquals(gestures.getContentDescription()),"Gestures link names its page");
        var listener=(SharedPreferences.OnSharedPreferenceChangeListener)field(page,"controllerStatePreferenceListener");
        AppPreferences.registerControllerStateListener(page,listener);
        try{
            for(String mode:new String[]{"SCROLL","SWIPE","DPAD","MEDIA","VOLUME","TRACKPAD","DPAD"}){
                // Reproduce Main refreshing first, before the service persists its mode.
                invoke(page,"refreshControllerState");
                set(page,"windowTrackingEnabled",true); // ACTIVE would turn this false if tracking sync ran.
                int flags=page.getWindow().getAttributes().flags;
                AppPreferences.setGestureMode(page,mode);
                check(mode.contentEquals(label.getText()),"Saved mode change must immediately refresh main status: "+mode);
                check(Boolean.TRUE.equals(field(page,"windowTrackingEnabled")),"Mode-only preference must not sync native tracking");
                check(page.getWindow().getAttributes().flags==flags,"Mode-only refresh preserves window flags");
                check(AppPreferences.getControllerState(page)==AppPreferences.ControllerState.ACTIVE,"Mode-only update preserves active service state");
            }
            set(page,"windowTrackingEnabled",true);
            AppPreferences.setControllerState(page,AppPreferences.ControllerState.NATIVE);
            check("NATIVE AIR MOUSE".contentEquals(label.getText()),"Native state label still updates");
            AppPreferences.setControllerState(page,AppPreferences.ControllerState.STOPPED);
            check("SERVICE OFF".contentEquals(label.getText()),"Stopped state label still updates");
            check("Open custom gestures".contentEquals(gestures.getContentDescription()),"Gestures link keeps its name in every service state");
            set(page,"windowTrackingEnabled",false);
            AppPreferences.setControllerState(page,AppPreferences.ControllerState.ACTIVE);
            check("DPAD".contentEquals(label.getText()),"Active state restores saved gesture name");
            AppPreferences.unregisterControllerStateListener(page,listener);
            AppPreferences.setGestureMode(page,"MEDIA");
            check("DPAD".contentEquals(label.getText()),"Removed listener cannot change old page");
            MainActivity recreated=activity(1080,1920);invoke(recreated,"buildContent");invoke(recreated,"refreshControllerState");
            check("MEDIA".contentEquals(((TextView)field(recreated,"modeStatusValue")).getText()),"Recreated page reads current saved mode");
            TextView portraitGestures=(TextView)field(recreated,"statusGestures");
            check("Gestures".contentEquals(portraitGestures.getText().toString())&&portraitGestures.getCompoundDrawablesRelative()[2]!=null&&"Open custom gestures".contentEquals(portraitGestures.getContentDescription()),"Portrait also shows the Gestures text link with its spoken name");
            ((Handler)field(recreated,"lifecycleHandler")).removeCallbacksAndMessages(null);
            AppPreferences.registerControllerStateListener(page,listener);
            AppPreferences.setGestureMode(page,"VOLUME");
            check("VOLUME".contentEquals(label.getText()),"Re-registered listener follows later mode");
        }finally{
            AppPreferences.unregisterControllerStateListener(page,listener);
            ((Handler)field(page,"lifecycleHandler")).removeCallbacksAndMessages(null);
            page.getBaseContext().getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
        }
    }
    private int chevronTipInset(View card, Runnable hideArrow, Runnable showArrow) {
        int width = card.getWidth(), height = card.getHeight();
        Bitmap shown = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Bitmap hidden = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            card.draw(new Canvas(shown));
            hideArrow.run();
            card.draw(new Canvas(hidden));
            for (int x = width - 1; x > width - PodUi.dp(card.getContext(), 36); x--) {
                for (int y = height / 4; y < height * 3 / 4; y++) {
                    int a = shown.getPixel(x, y), b = hidden.getPixel(x, y);
                    if (Math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)) > 24)
                        return width - 1 - x;
                }
            }
            throw new AssertionError("No drawn arrow contribution on " + card.getClass().getSimpleName()
                    + " of width " + width + " and end padding " + card.getPaddingEnd());
        } finally {
            showArrow.run();
            shown.recycle();
            hidden.recycle();
        }
    }

    private void serviceRow(int width,int height)throws Exception{
        MainActivity activity=activity(width,height);
        View root=(View)invoke(activity,"buildContent");
        TextView value=(TextView)field(activity,"modeStatusValue"),detail=(TextView)field(activity,"modeStatusDetail");
        View button=(View)field(activity,"serviceButton");
        ViewGroup privilege=(ViewGroup)field(activity,"privilegeButtons");
        String tag=" at "+width+"x"+height;
        for (int i = 0; i < privilege.getChildCount(); i++) {
            android.widget.Button access = (android.widget.Button) privilege.getChildAt(i);
            var arrow = access.getCompoundDrawablesRelative()[2];
            check(arrow != null && arrow.getBounds().width() > 0 && access.isFocusable()
                    && access.hasOnClickListeners() && access.isLongClickable(), "Access card navigation chevron" + tag);
        }
        if ("accessChevron999".equals(fixture)) {
            root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            layout(root, width, height);
            layout(root, width, height);
            TextView title = findText(root, "Customize Widget Deck");
            ViewGroup tile = (ViewGroup) ((View) title.getParent()).getParent();
            View tileArrow = tile.getChildAt(tile.getChildCount() - 1);
            int referenceInset = chevronTipInset(tile, () -> tileArrow.setVisibility(View.INVISIBLE),
                    () -> tileArrow.setVisibility(View.VISIBLE));
            for (int i = 0; i < privilege.getChildCount(); i++) {
                TextView access = (TextView) privilege.getChildAt(i);
                var arrow = access.getCompoundDrawablesRelative()[2];
                int inset = chevronTipInset(access, () -> arrow.setAlpha(0), () -> arrow.setAlpha(255));
                chevronInsets.add(width + " " + access.getTag() + " " + inset + "/" + referenceInset);
                check(Math.abs(inset - referenceInset) <= 2,
                        "Visible chevron inset " + inset + " px, settings cards " + referenceInset + " px" + tag);
            }
        }
        for(String[] state:new String[][]{{"NATIVE AIR MOUSE","Gesture service"},{"CONNECTING","Starting gesture service"},
                {"SERVICE OFF","Native Pod controls"},{"TRACKPAD","Gesture service"},{"VOLUME","Gesture service"}}){
            value.setText(state[0]);detail.setText(state[1]);
            layout(root,width,height);layout(root,width,height);
            ViewGroup row=(ViewGroup)button.getParent();
            View status=row.getChildAt(1),shizuku=privilege.getChildAt(0),rootButton=privilege.getChildAt(1);
            Rect b=bounds(root,button),st=bounds(root,status),sz=bounds(root,shizuku),rt=bounds(root,rootButton);
            if(((LinearLayout)row).getOrientation()==LinearLayout.HORIZONTAL){
                check(Math.abs(b.left-sz.left)<=2&&Math.abs(b.right-sz.right)<=2,"Start/Stop matches the Shizuku button edges"+tag);
                check(Math.abs(st.left-rt.left)<=2&&Math.abs(st.right-rt.right)<=2,"Gesture status matches the Root button edges"+tag);
            }
            android.text.Layout text=value.getLayout();
            check(text!=null&&text.getLineCount()==1&&text.getLineWidth(0)<=value.getWidth()-value.getTotalPaddingLeft()-value.getTotalPaddingRight()+1,
                    state[0]+" stays on one line"+tag);
            check(value.getTextSize()>=9.5f*PodUi.scale(activity)-1,state[0]+" stays readable"+tag);
            Rect v=bounds(root,value),d=bounds(root,detail),g=bounds(root,(View)field(activity,"statusGestures"));
            check(v.bottom<=d.top+1&&v.right<=g.left+1&&d.right<=g.left+1,state[0]+" text clears the detail line and Gestures link"+tag);
            // The link (and so its word and chevron) is vertically centred in the card.
            check(Math.abs((g.top+g.bottom)-(st.top+st.bottom))<=2&&g.top>=st.top&&g.bottom<=st.bottom,
                    "Gestures link is vertically centred inside the status card"+tag);
            TextView link=(TextView)field(activity,"statusGestures");
            android.graphics.drawable.Drawable chevron=link.getCompoundDrawablesRelative()[2];
            float gap=link.getCompoundDrawablePadding(),spaces=link.getPaint().measureText("  ");
            check(chevron!=null&&Math.abs(gap-spaces)<=1,"Chevron sits two spaces after Gestures"+tag);
            android.graphics.drawable.Drawable highlight=link.getBackground();
            Rect inset=new Rect();if(highlight!=null)highlight.getPadding(inset);
            check(highlight instanceof android.graphics.drawable.InsetDrawable
                    &&link.getHeight()-inset.top-inset.bottom<=PodUi.dp(activity,31)
                    &&link.getHeight()>=PodUi.dp(activity,44),"Compact hover highlight keeps a 44-unit target"+tag);
            check(link.getPaddingLeft()==PodUi.dp(activity,6)&&link.getPaddingRight()==PodUi.dp(activity,6),
                    "Gestures link keeps its side padding"+tag);
        }
    }
    private static Rect bounds(View root,View view){Rect r=new Rect(0,0,view.getWidth(),view.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(view,r);return r;}
    private static void checkRowArrow(View root,String name,int resting,int focus){
        TextView title=findText(root,name);
        check(title!=null,"Missing navigation row "+name);
        View row=title;
        while(!row.isClickable() && row.getParent() instanceof View parent)row=parent;
        check(row.isClickable(),"Missing click target "+name);
        TextView arrow=findText(row,"›");
        check(arrow!=null,"Missing arrow "+name);
        row.clearFocus();row.setHovered(true);
        check(arrow.getCurrentTextColor()==PodUi.HOVER_EDGE,"Navigation arrow did not follow hover: "+name);
        row.setHovered(false);row.setFocusableInTouchMode(true);
        check(row.requestFocus() && arrow.getCurrentTextColor()==focus,"Navigation arrow did not follow focus: "+name);
        row.setEnabled(false);
        check(arrow.getCurrentTextColor()==PodUi.DISABLED_TEXT,"Disabled arrow "+name);
        row.setEnabled(true);row.clearFocus();
        check(arrow.getTextColors().getDefaultColor()==resting && !arrow.isClickable(),"Resting decoration "+name);
    }
    private void manage1000(int width) throws Exception {
        MainActivity page = activity(width, 1080);
        View root = (View) invoke(page, "buildContent");
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ViewGroup cards = (ViewGroup) field(page, "privilegeButtons");
        var constructor = PrivilegeBridge.class.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        set(page, "privilege", constructor.newInstance(page.getApplicationContext()));
        SharedPreferences prefs = page.getSharedPreferences("inair_os_toolkit", 0);
        try {
            for (var mode : new AppPreferences.PrivilegeMode[]{AppPreferences.PrivilegeMode.SHIZUKU,
                    AppPreferences.PrivilegeMode.ROOT}) {
                int index = mode == AppPreferences.PrivilegeMode.ROOT ? 1 : 0;
                String title = index == 0 ? "Manage Shizuku" : "Manage root access";
                for (String query : new String[]{title, index == 0 ? "Shizuku controls" : "Root controls"}) {
                    var found = SettingsSearch.search(query);
                    check(found.stream().anyMatch(entry -> title.equals(entry.title())),
                            "Management search must show the current title");
                    check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals(title)
                                    && row.foundIn(found)), "All settings finds the same management page");
                }
                prefs.edit().putString("privilege_mode", mode.name()).commit();
                invoke(page, "refreshPrivilegeButtons");
                layout(root, width, 1080);
                layout(root, width, 1080);
                ViewGroup card = (ViewGroup) cards.getChildAt(index);
                TextView link = (TextView) card.getChildAt(1);
                check("Manage".contentEquals(link.getText()) && title.contentEquals(link.getContentDescription())
                                && link.getCurrentTextColor() == PodUi.CYAN && link.isFocusable() && link.isClickable()
                                && !card.isClickable() && !card.getChildAt(0).isClickable(),
                        "Only the selected card link is actionable");
                check(cards.getChildAt(1 - index).isClickable(), "Other card opens setup");
                ManageScreenPreview.verifyCentered(card);
                ManageScreenPreview.verifyCentered(cards.getChildAt(1 - index));
                var arrow = link.getCompoundDrawablesRelative()[2];
                check(link.getCompoundDrawables()[2] == arrow && link.getWidth() > 0 && link.getHeight() > 0
                                && link.getRight() == card.getWidth() - card.getPaddingEnd(),
                        "Resolved end arrow and link geometry: " + link.getWidth() + "x" + link.getHeight()
                                + " end " + link.getRight() + "/" + card.getWidth() + " direction " + link.getLayoutDirection());
                int inset = chevronTipInset(card, () -> arrow.setAlpha(0), () -> arrow.setAlpha(255));
                TextView other = (TextView) cards.getChildAt(1 - index);
                var otherArrow = other.getCompoundDrawablesRelative()[2];
                int expected = chevronTipInset(other, () -> otherArrow.setAlpha(0), () -> otherArrow.setAlpha(255));
                check(Math.abs(inset - expected) <= 2, "Manage arrow insets " + inset + "/" + expected);
            }
        } finally { prefs.edit().remove("privilege_mode").commit(); }
    }

    private MainActivity activity(int width,int height)throws Exception{
        Context fixture=geometryContext(width,height);
        MainActivity activity=new MainActivity();
        Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(activity,fixture);
        setFramework(activity,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),
                new android.view.ContextThemeWrapper(fixture,R.style.Theme_INAIROSToolkit)));
        setFramework(activity,"mWindowManager",fixture.getSystemService(Context.WINDOW_SERVICE));
        setFramework(activity,"mUiThread",Thread.currentThread());
        activity.setTheme(R.style.Theme_INAIROSToolkit);
        set(activity,"windowTrackingEnabled",true); // Do not run unrelated native-window tracking.
        return activity;
    }

    /**
     * 989: "Unofficial project" before the version on the main page (one line, the version's size, at three window
     * sizes); Resources' About line (the not-affiliated sentence and Open-source licenses, landscape and portrait); the
     * slate-blue title strips on Resources, Settings and Permissions; the black in-app logo tile; the black, larger launcher
     * icon; the strip icons' hover circle; the DejaVu fonts card; the search entries; and the drawn Pod picture for
     * screenshots. Pictures go to files/fixes989.
     */
    private String fixes989() throws Exception {
        int[] checks = {0};
        File folder = new File(getTargetContext().getExternalFilesDir(null), "fixes989");
        check(folder.isDirectory() || folder.mkdirs(), "Create the fixes989 folder");
        for (int[] size : new int[][]{{810, 1080}, {1440, 1080}, {1920, 1080}}) {
            main(() -> {
                MainActivity activity = activity(size[0], size[1]);
                setFramework(activity, "mInstrumentation", new CaptureLaunch());
                setFramework(activity, "mMainThread", org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
                        Class.forName("android.app.ActivityThread"), null, "currentActivityThread"));
                setFramework(activity, "mToken", new Binder());
                View root = (View) invoke(activity, "buildContent");
                root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                layout(root, size[0], size[1]);
                View tagged = root.findViewWithTag("main-unofficial");
                check(tagged instanceof TextView, "989: the main page says Unofficial project before the version");
                TextView label = (TextView) tagged;
                TextView version = findPrefix(root, "Ver: ");
                check(version != null && version.getParent() == label.getParent(), "989: the label shares the version's line");
                ViewGroup row = (ViewGroup) label.getParent();
                check(row.indexOfChild(label) < row.indexOfChild(version) && label.getRight() <= version.getLeft(),
                        "989: Unofficial project comes before the version at " + size[0]);
                check(label.getText().toString().startsWith(MainActivity.UNOFFICIAL_LABEL)
                                && "Unofficial project".equals(MainActivity.UNOFFICIAL_LABEL),
                        "989: the label reads Unofficial project");
                check(label.getTextSize() == version.getTextSize() && label.getCurrentTextColor() == version.getCurrentTextColor(),
                        "989: same size and grey as the version");
                check(label.getLayout() != null && label.getLayout().getLineCount() == 1
                                && label.getLayout().getEllipsisCount(0) == 0 && version.getRight() <= row.getWidth(),
                        "989: label and version fit on one line at " + size[0]);
                checks[0] += 6;
                save(root, size[0], size[1], new File(folder, "main-" + size[0] + ".png"));
            });
        }
        // The unofficial note sits above the two destination cards. All titles share the slate-blue strip.
        check(AllSettingsActivity.STRIP_FILL == android.graphics.Color.argb(61, 120, 154, 181),
                "989: the card title strip is slate blue");
        checks[0]++;
        resourcesPage(folder, "resources.png", false, checks);
        shell("wm size 810x1080");
        try {
            resourcesPage(folder, "resources-810.png", true, checks);
        } finally {
            shell("wm size 1440x1080");
        }
        // The Settings and Permissions tabs have the strips too.
        for (String tab : new String[]{"SETTINGS", "PERMISSIONS"}) {
            android.app.Activity shown = startActivitySync(new Intent(getTargetContext(), SettingsHubActivity.class)
                    .putExtra(SettingsSearch.EXTRA_HUB_PAGE, tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                waitForIdleSync();
                main(() -> {
                    View decor = shown.getWindow().getDecorView();
                    List<View> strips = new ArrayList<>();
                    collectTagged(decor, "settings-card-strip", strips);
                    check(strips.size() >= 2, "989: the " + tab + " tab's cards have title strips");
                    for (View strip : strips) checkStrip(strip, tab);
                    checks[0] += 1 + strips.size();
                    save(decor, decor.getWidth(), decor.getHeight(),
                            new File(folder, tab.toLowerCase(java.util.Locale.ROOT) + ".png"));
                });
            } finally { main(shown::finish); waitForIdleSync(); }
        }
        // The in-app logo: black tile inside the cyan border, black centre.
        Bitmap mark = Bitmap.createBitmap(92, 92, Bitmap.Config.ARGB_8888);
        ToolkitBrandMark.draw(new Canvas(mark), new android.graphics.Paint(), new android.graphics.Path(), 46, 46, 92);
        int tile = mark.getPixel(46 - 34, 46), centre = mark.getPixel(46 - 12, 46 - 12), border = mark.getPixel(46 - 42, 46);
        check(tile == android.graphics.Color.BLACK && centre == android.graphics.Color.BLACK,
                "989: the in-app logo's tile and centre are black (were grey and navy)");
        check(android.graphics.Color.green(border) > 150 && android.graphics.Color.blue(border) > 200,
                "989: the in-app logo keeps its cyan border");
        mark.recycle();
        checks[0] += 2;
        // The launcher icon: black background, the mark 1.6 times larger.
        check(getTargetContext().getColor(R.color.ic_launcher_background) == android.graphics.Color.BLACK,
                "989: the launcher icon's background is black (was navy)");
        android.graphics.drawable.Drawable foreground = getTargetContext().getDrawable(R.drawable.ic_launcher_foreground);
        Bitmap icon = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888);
        foreground.setBounds(0, 0, 108, 108);
        foreground.draw(new Canvas(icon));
        int ring = icon.getPixel(73, 35);  // on the 1.6x cyan arc; outside the old 1x ring
        check(android.graphics.Color.alpha(ring) > 200 && android.graphics.Color.green(ring) > 150
                && android.graphics.Color.blue(ring) > 200, "989: the launcher mark is drawn 1.6 times larger");
        icon.recycle();
        checks[0] += 2;
        // Icons on a strip: a faint light-grey circle on hover (the Widget Deck help icon and App Drawer folder buttons).
        android.graphics.drawable.Drawable circle = PodUi.stripIconHover(getTargetContext(), 4);
        circle.setBounds(0, 0, 66, 66);
        check(stateColor(circle, new int[]{}) == android.graphics.Color.TRANSPARENT
                        && stateColor(circle, new int[]{android.R.attr.state_hovered}) == PodUi.STRIP_ICON_HOVER
                        && stateColor(circle, new int[]{android.R.attr.state_pressed}) == PodUi.STRIP_ICON_PRESS
                        && android.graphics.Color.red(PodUi.STRIP_ICON_HOVER) == 255
                        && android.graphics.Color.blue(PodUi.STRIP_ICON_HOVER) == 255,
                "989: icons on a strip get a light-grey hover circle, nothing at rest");
        main(() -> {
            LinearLayout card = new LinearLayout(getTargetContext());
            WidgetHelpIcon help = new WidgetHelpIcon(getTargetContext());
            WidgetOptionCard.attach(card, new TextView(getTargetContext()), help);
            Field onStrip = WidgetHelpIcon.class.getDeclaredField("onStrip");
            onStrip.setAccessible(true);
            check(onStrip.getBoolean(help), "989: the Widget Deck options help icon uses the strip's hover look");
        });
        checks[0] += 2;
        // The licenses page has the DejaVu card with the license text.
        android.app.Activity licenses = startActivitySync(new Intent(getTargetContext(), OpenSourceLicensesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            main(() -> {
                View card = licenses.getWindow().getDecorView().findViewWithTag("licenses-dejavu");
                check(card != null && OpenSourceLicenses.DEJAVU_TEXT.contains("Bitstream Vera Fonts Copyright")
                                && OpenSourceLicenses.DEJAVU_TEXT.contains("Arev Fonts Copyright"),
                        "989: the licenses page has the DejaVu fonts card and its license text");
                checks[0]++;
            });
        } finally { main(licenses::finish); }
        // Search finds the note (Resources) and the fonts (licenses page).
        boolean note = false, fonts = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            note |= MainActivity.UNOFFICIAL_LABEL.equals(entry.title()) && "RESOURCES".equals(entry.hubPage())
                    && String.valueOf(entry.keywords()).contains("affiliated");
            fonts |= OpenSourceLicensesActivity.TITLE.equals(entry.title()) && String.valueOf(entry.keywords()).contains("dejavu");
        }
        check(note && fonts, "989: search finds the unofficial note and the DejaVu fonts");
        checks[0]++;
        // The matte body has a soft reflection; the aperture stays open for live pixels.
        Bitmap frame = PodScreenshotFrame.load(getTargetContext());
        check(frame != null && frame.getWidth() == PodScreenshotFrame.WIDTH && frame.getHeight() == PodScreenshotFrame.HEIGHT,
                "989: the Pod picture keeps its size");
        int hole = frame.getPixel(Math.round(PodScreenshotFrame.SCREEN_X), Math.round(PodScreenshotFrame.SCREEN_Y));
        int body = frame.getPixel(100, 1000), lower = frame.getPixel(272, 900);
        check(android.graphics.Color.alpha(hole) == 0, "989: the screen hole stays transparent");
        // One level of alpha rounding changes the composited housing by at most one channel level.
        check(android.graphics.Color.alpha(body) >= 254 && android.graphics.Color.alpha(lower) >= 254
                        && android.graphics.Color.red(lower) - android.graphics.Color.red(body) >= 4
                        && Math.abs(android.graphics.Color.blue(lower) - android.graphics.Color.red(lower)) <= 3,
                "Neutral matte housing shows a soft reflection");
        frame.recycle();
        checks[0] += 3;
        return checks[0] + " checks";
    }

    /**
     * 990: on Resources, the Open-source licenses link's hover highlight wraps its text with room above and below (it
     * sat low, starting below the text's top, in 989), in landscape and portrait. Pictures go to files/fixes990.
     */
    private String fixes990() throws Exception {
        int[] checks = {0};
        File folder = new File(getTargetContext().getExternalFilesDir(null), "fixes990");
        check(folder.isDirectory() || folder.mkdirs(), "Create the fixes990 folder");
        licensesHover(folder, "hover-1440.png", checks);
        shell("wm size 810x1080");
        try {
            licensesHover(folder, "hover-810.png", checks);
        } finally {
            shell("wm size 1440x1080");
        }
        // Center & recenter view unpins a window pinned at the top first (INAIR leaves a pinned window where it is); the
        // descriptions say so, and the App windows list's Position dropdown has one short line per choice.
        check(WindowPositionRules.HINT_CENTER.endsWith("If it was pinned at the top, it gets unpinned first.")
                        && WindowPositionRules.ACTION_DETAIL_CENTER.endsWith("If it was pinned at the top, it gets unpinned first."),
                "990: Center's descriptions say a pinned window gets unpinned first");
        check(WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, WindowPositionRules.CENTER, true).startsWith("Unpins then centers")
                        && WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, WindowPositionRules.CENTER, false).equals("Centers this window and the view")
                        && WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, WindowPositionRules.TOP_CENTER, false) != null
                        && WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, WindowPositionRules.BOTTOM_CENTER, false) != null,
                "990: the Position dropdown has one short line per choice (Center's says Unpins when pinned)");
        for (int rule : WindowPositionRules.ORDER)
            check(!WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, rule, false).contains(",") && !WindowPositionRules.menuLine(WindowPositionRules.THIS_WINDOW, rule, true).contains(",")
                    && !WindowPositionRules.MENU_WARNING_BOTTOM.contains(","), "990: no commas in the glasses dropdown's lines");
        checks[0] += 3;
        return checks[0] + " checks";
    }

    private void licensesHover(File folder, String picture, int[] checks) throws Exception {
        android.app.Activity hub = startActivitySync(new Intent(getTargetContext(), SettingsHubActivity.class)
                .putExtra(SettingsSearch.EXTRA_HUB_PAGE, "RESOURCES").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            View[] holder = new View[1];
            int[] box = new int[4];
            main(() -> {
                View card = hub.getWindow().getDecorView().findViewWithTag("resources-licenses");
                check(card != null && card.isFocusable() && card.isClickable(), "License card is interactive");
                TextView link = SettingsSearch.findLabel(card, "View licenses");
                check(link != null && !link.isFocusable(), "Card has one D-pad stop");
                holder[0] = link;
                link.setHovered(true);
                check(link.getCurrentTextColor() != PodUi.CYAN, "License link brightens on hover");
                check(card.getHeight() >= PodUi.dp(hub, 44), "License card keeps a 44-unit target");
                int[] where = new int[2];
                link.getLocationOnScreen(where);
                box[0] = where[0]; box[1] = where[1]; box[2] = link.getWidth(); box[3] = link.getHeight();
                checks[0] += 4;
            });
            waitForIdleSync();
            Thread.sleep(300);
            // A real screen capture of the hovered link, with some of the page around it.
            Bitmap screen = getUiAutomation().takeScreenshot();
            check(screen != null, "Capture the screen");
            int left = Math.max(0, box[0] - 160), top = Math.max(0, box[1] - 40);
            int right = Math.min(screen.getWidth(), box[0] + box[2] + 40), bottom = Math.min(screen.getHeight(), box[1] + box[3] + 40);
            Bitmap crop = Bitmap.createBitmap(screen, left, top, right - left, bottom - top);
            screen.recycle();
            try (FileOutputStream out = new FileOutputStream(new File(folder, picture))) {
                check(crop.compress(Bitmap.CompressFormat.PNG, 100, out), "Save " + picture);
            } finally {
                crop.recycle();
            }
            main(() -> holder[0].setHovered(false));
        } finally { main(hub::finish); waitForIdleSync(); }
    }

    /** Verify the Resources header, cards and spacing at the current window size. */
    private void resourcesPage(File folder, String picture, boolean stacked, int[] checks) throws Exception {
        android.app.Activity hub = startActivitySync(new Intent(getTargetContext(), SettingsHubActivity.class)
                .putExtra(SettingsSearch.EXTRA_HUB_PAGE, "RESOURCES").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            main(() -> {
                View decor = hub.getWindow().getDecorView();
                String at = " at " + decor.getWidth();
                SecurityGuideChecks.checkResourceCards(decor, stacked);
                List<View> strips = new ArrayList<>();
                collectTagged(decor, "settings-card-strip", strips);
                check(strips.size() >= 3, "989: Resources' cards have title strips");
                View guidesStrip = null;
                for (View strip : strips) {
                    checkStrip(strip, "Resources");
                    TextView title = (TextView) ((ViewGroup) strip).getChildAt(0);
                    if ("Guides".equals(title.getText().toString())) guidesStrip = strip;
                }
                check(guidesStrip != null, "989: the Guides card has its strip");
                View guides = (View) guidesStrip.getParent();
                int[] g = new int[2];
                guides.getLocationOnScreen(g);
                View licenses = decor.findViewWithTag("resources-licenses");
                int[] loc = new int[2];
                licenses.getLocationOnScreen(loc);
                int gap = g[1] - loc[1] - licenses.getHeight();
                check(gap >= PodUi.dp(hub, 8) && gap <= PodUi.dp(hub, 16), "Resource row gap" + at);
                // The Guides card's last link ends with the card's own bottom padding (the gap under its title strip's card).
                ViewGroup guidesCard = (ViewGroup) guides;
                TextView lastLink = (TextView) guidesCard.getChildAt(guidesCard.getChildCount() - 1);
                int[] c = new int[2], k = new int[2];
                guidesCard.getLocationOnScreen(c);
                lastLink.getLocationOnScreen(k);
                int lastTextBottom = k[1] + lastLink.getPaddingTop() + lastLink.getLayout().getHeight();
                int under = c[1] + guidesCard.getHeight() - lastTextBottom;
                check(Math.abs(under - guidesCard.getPaddingBottom()) <= 3,
                        "989: the Guides card's last link ends with the card's bottom padding" + at + " (" + under + " px)");
                checks[0] += 8 + strips.size();
                save(decor, decor.getWidth(), decor.getHeight(), new File(folder, picture));
            });
        } finally { main(hub::finish); waitForIdleSync(); }
    }

    /** A card's title strip: the slate-blue fill, reaching both card edges, the bold title at the left. */
    private static void checkStrip(View stripView, String where) {
        check(stripView instanceof LinearLayout && stripView.getBackground() instanceof android.graphics.drawable.ColorDrawable
                        && ((android.graphics.drawable.ColorDrawable) stripView.getBackground()).getColor()
                        == AllSettingsActivity.STRIP_FILL, "989: " + where + "'s card strips are slate blue");
        View card = (View) stripView.getParent();
        check(stripView.getLeft() == 0 && stripView.getRight() == card.getWidth() && stripView.getTop() == 0,
                "989: " + where + "'s strips span the card from edge to edge at its top");
        View title = ((ViewGroup) stripView).getChildAt(0);
        check(title instanceof TextView && (((TextView) title).getPaint().isFakeBoldText()
                        || (((TextView) title).getTypeface() != null && ((TextView) title).getTypeface().isBold()))
                        && (((TextView) title).getGravity() & android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) == android.view.Gravity.START,
                "989: " + where + "'s strip titles are bold and at the left");
    }

    private static void collectTagged(View view, String tag, List<View> out) {
        if (tag.equals(view.getTag())) out.add(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collectTagged(group.getChildAt(i), tag, out);
    }

    private static int stateColor(android.graphics.drawable.Drawable drawable, int[] state) {
        drawable.setState(state);
        Bitmap bitmap = Bitmap.createBitmap(66, 66, Bitmap.Config.ARGB_8888);
        drawable.draw(new Canvas(bitmap));
        int color = bitmap.getPixel(33, 33);
        bitmap.recycle();
        return color;
    }

    private void shell(String command) throws Exception {
        try (android.os.ParcelFileDescriptor out = getUiAutomation().executeShellCommand(command);
             java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(out)) {
            while (in.read() != -1) { /* wait for the command to finish */ }
        }
        Thread.sleep(1500);
    }

    private static boolean bottomAbove(View upper, View lower) {
        int[] a = new int[2], b = new int[2];
        upper.getLocationOnScreen(a);
        lower.getLocationOnScreen(b);
        return a[1] + upper.getHeight() <= b[1];
    }

    private static TextView findPrefix(View view, String prefix) {
        if (view instanceof TextView text && text.getText().toString().startsWith(prefix)) return text;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findPrefix(group.getChildAt(i), prefix);
                if (found != null) return found;
            }
        return null;
    }

    private static android.widget.ScrollView findScroll(View view) {
        if (view instanceof android.widget.ScrollView scroll) return scroll;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.ScrollView found = findScroll(group.getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }

    private static void save(View root, int width, int height, File file) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        try (FileOutputStream out = new FileOutputStream(file)) {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out), "Save " + file.getName());
        } finally {
            bitmap.recycle();
        }
    }

    private void mainAutomationsShortcut(int width, int height) throws Exception {
        MainActivity activity = activity(width, height);
        CaptureLaunch launches = new CaptureLaunch();
        setFramework(activity, "mInstrumentation", launches);
        setFramework(activity, "mMainThread", org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
                Class.forName("android.app.ActivityThread"), null, "currentActivityThread"));
        setFramework(activity, "mToken", new Binder());
        View root = (View) invoke(activity, "buildContent");
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        layout(root, width, height);
        TextView link = findText(root, "Open Automations");
        check(link != null, "Show Open Automations in Pod experience");
        check(link.getCompoundDrawablesRelative()[0] == null
                        && link.getCompoundDrawablesRelative()[2] != null
                        && link.getCompoundDrawables()[2] != null
                        && link.getCurrentTextColor() == PodUi.CYAN,
                "Use a cyan text link with a trailing chevron");
        check(link.isFocusable() && link.getHeight() >= PodUi.dp(activity, 48),
                "Keep a 48 dp target with keyboard focus");
        ViewGroup header = (ViewGroup) link.getParent();
        TextView heading = findText(header, "POD EXPERIENCE");
        TextView description = findText(header, width == 1920
                ? "Widgets and window controls" : "Widgets, window controls and buttons");
        check(heading != null && description != null, "Link shares the Pod experience header");
        View labels = (View) heading.getParent();
        check(labels.getWidth() > 0 && description.getLineCount() == 1,
                "Keep the description on one line when the link fits beside it in " + width);
        check(link.getLeft() == labels.getRight() && link.getRight() == header.getWidth()
                        && link.getPaddingStart() >= PodUi.dp(activity, 8),
                "Put the link at the far right in " + width + " (labels end=" + labels.getRight()
                        + ", link=" + link.getLeft() + "–" + link.getRight()
                        + ", header width=" + header.getWidth() + ")");
        check(Math.abs(link.getTop() + link.getBottom()
                        - (2 * labels.getTop() + heading.getTop() + description.getBottom())) <= 2,
                "Center the link vertically on the heading and description in " + width);
        verifyText(header);
        check(link.performClick() && launches.opened.size() == 1
                        && PerAppAutomationsActivity.class.getName().equals(
                                launches.opened.get(0).getComponent().getClassName())
                        && launches.opened.get(0).getExtras() == null,
                "Open the same Automations route as Settings");
        // An app card's access and battery rows open those pages for the app, not Automations.
        Method openAppPage = MainActivity.class.getDeclaredMethod("openAppPage", String.class, SettingsSearch.App.class);
        openAppPage.setAccessible(true);
        SettingsSearch.App sample = new SettingsSearch.App("qa.sample.reader", "Sample Reader", null);
        Class<?>[] expected = {RestrictedSettingsActivity.class, BatteryBackgroundActivity.class};
        String[] sections = {"access", "battery", "window-shape"};
        for (int i = 0; i < sections.length; i++) {
            openAppPage.invoke(activity, sections[i], sample);
            Intent opened = launches.opened.get(launches.opened.size() - 1);
            String target = opened.getComponent().getClassName();
            if (i < 2) check(expected[i].getName().equals(target)
                            && "qa.sample.reader".equals(opened.getStringExtra(PerAppAutomationsActivity.EXTRA_PACKAGE))
                            && "Sample Reader".equals(opened.getStringExtra(AppDrawerActivity.EXTRA_APP_SEARCH)),
                    "Open " + sections[i] + " on its own page for the app (" + target + ")");
            else check(PerAppAutomationsActivity.class.getName().equals(target)
                            && "window-shape".equals(opened.getStringExtra(PerAppAutomationsActivity.EXTRA_SECTION)),
                    "Window shape still opens the app's automation");
        }

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File previews = new File(getTargetContext().getExternalFilesDir(null), "audit/automations915");
        check(previews.isDirectory() || previews.mkdirs(), "Create the main Automations preview directory");
        File preview = new File(previews, "main-automations-" + width + ".png");
        try (FileOutputStream out = new FileOutputStream(preview)) {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out), "Capture the main Automations preview");
        } finally {
            bitmap.recycle();
        }

        int narrowWidth = link.getWidth() + PodUi.dp(activity, 8);
        header.measure(View.MeasureSpec.makeMeasureSpec(narrowWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        header.layout(0, 0, narrowWidth, header.getMeasuredHeight());
        check(link.getTop() >= labels.getBottom() && link.getRight() == narrowWidth,
                "Put the shortcut below the description at narrow widths: viewport=" + width
                        + " orientation=" + ((LinearLayout) header).getOrientation()
                        + " header=" + narrowWidth + "x" + header.getHeight()
                        + " labels=" + labels.getWidth() + "x" + labels.getHeight()
                        + " labelBottom=" + labels.getBottom() + " linkTop=" + link.getTop()
                        + " linkRight=" + link.getRight());
        verifyText(header);
    }

    /**
     * Design mockups (not a check): draws the real main page at the Pod's three window sizes, and a few real pages at
     * the display's size, over each PNG pushed to files/bg-mock/in in place of the shipped backdrop. Only this test
     * process's shared backdrop bitmap is swapped; the app and its resources stay as they are.
     */
    private String backgroundMockups() throws Exception {
        File base = new File(getTargetContext().getExternalFilesDir(null), "bg-mock");
        File in = new File(base, "in"), out = new File(base, "out");
        File[] pictures = in.listFiles((dir, name) -> name.endsWith(".png"));
        check(pictures != null && pictures.length > 0, "Push backdrop pictures to " + in);
        check(out.isDirectory() || out.mkdirs(), "Create " + out);
        java.util.Arrays.sort(pictures);
        // The backdrop keeps two shared copies (the picture and a half-size copy); both are swapped.
        Field shared = ToolkitStarfield.class.getDeclaredField("sharedFull");
        shared.setAccessible(true);
        Field sharedHalf = ToolkitStarfield.class.getDeclaredField("sharedHalf");
        sharedHalf.setAccessible(true);
        Bitmap shipped = (Bitmap) shared.get(null), shippedHalf = (Bitmap) sharedHalf.get(null);
        int made = 0;
        StringBuilder skipped = new StringBuilder();
        try {
            for (File picture : pictures) {
                android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
                options.inScaled = false;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap backdrop = android.graphics.BitmapFactory.decodeFile(picture.getPath(), options);
                check(backdrop != null, "Decode " + picture.getName());
                shared.set(null, backdrop);
                sharedHalf.set(null, Bitmap.createScaledBitmap(backdrop, backdrop.getWidth() / 2, backdrop.getHeight() / 2, true));
                String name = picture.getName().substring(0, picture.getName().length() - 4);
                for (int[] size : new int[][]{{1440, 1080}, {810, 1080}, {1920, 1080}}) {
                    main(() -> mockMainPage(out, name, size[0], size[1]));
                    made++;
                }
                for (String page : new String[]{"SettingsHubActivity", "AllSettingsActivity", "AppDrawerActivity"}) {
                    try {
                        mockRealPage(out, name, page);
                        made++;
                    } catch (Throwable failed) {
                        skipped.append(' ').append(name).append('/').append(page).append(": ").append(failed);
                    }
                }
            }
        } finally {
            shared.set(null, shipped);
            sharedHalf.set(null, shippedHalf);
        }
        return made + " pictures in " + out + (skipped.length() == 0 ? "" : "; skipped" + skipped);
    }

    private void mockMainPage(File out, String name, int width, int height) throws Exception {
        MainActivity activity = activity(width, height);
        setFramework(activity, "mInstrumentation", new CaptureLaunch());
        setFramework(activity, "mMainThread", org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(
                Class.forName("android.app.ActivityThread"), null, "currentActivityThread"));
        setFramework(activity, "mToken", new Binder());
        View root = (View) invoke(activity, "buildContent");
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        // Show both status lines in the release preview.
        if ("landscape-earth".equals(previewRun) || "packaged".equals(name)) {
            View battery = (View) field(activity, "batterySetting");
            Method bind = battery.getClass().getDeclaredMethod("setStatuses", boolean.class, String.class);
            bind.setAccessible(true);
            bind.invoke(battery, true, "allow");
        }
        layout(root, width, height);
        layout(root, width, height);
        savePicture(root, width, height, new File(out, name + "-main-" + width + ".png"));
        ((Handler) field(activity, "lifecycleHandler")).removeCallbacksAndMessages(null);
    }

    private void mockRealPage(File out, String name, String page) throws Exception {
        android.app.Activity opened = startActivitySync(new Intent(getTargetContext(),
                Class.forName("app.inairos.toolkit." + page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            android.os.SystemClock.sleep(700L);
            waitForIdleSync();
            main(() -> {
                View decor = opened.getWindow().getDecorView();
                savePicture(decor, decor.getWidth(), decor.getHeight(), new File(out,
                        name + "-" + page.replace("Activity", "") + "-" + decor.getWidth() + ".png"));
            });
        } finally {
            main(opened::finish);
            waitForIdleSync();
        }
    }

    private static void savePicture(View view, int width, int height, File file) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            view.draw(new Canvas(bitmap));
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream), "Save " + file.getName());
        } finally {
            bitmap.recycle();
        }
    }

    private void defaultSearchKeyboard() throws Exception {
        Context context = getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(DrawerPrefs.STORE, Context.MODE_PRIVATE);
        boolean hadChoice = prefs.contains(DrawerPrefs.SEARCH_KEYBOARD);
        int saved = prefs.getInt(DrawerPrefs.SEARCH_KEYBOARD, DrawerPrefs.KEYBOARD_SYSTEM);
        AppDrawerActivity drawer = null;
        try {
            check(prefs.edit().remove(DrawerPrefs.SEARCH_KEYBOARD).commit(), "Clear test keyboard choice");
            check(DrawerPrefs.searchKeyboard(context) == DrawerPrefs.KEYBOARD_COMPACT,
                    "Default to Compact built-in keyboard when no choice is saved");
            drawer = (AppDrawerActivity) startActivitySync(new Intent(context, AppDrawerActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppDrawerActivity activeDrawer = drawer;
            waitForIdleSync();
            main(() -> checkCompactSearch((android.widget.EditText) field(activeDrawer, "search"),
                    (DrawerKeypad) field(activeDrawer, "keypad")));
            check(!prefs.contains(DrawerPrefs.SEARCH_KEYBOARD), "Opening search leaves the default implicit");

            main(() -> {
                MainActivity mainPage = activity(1440, 1080);
                SharedPreferences mainPrefs = mainPage.getSharedPreferences(DrawerPrefs.STORE, Context.MODE_PRIVATE);
                check(mainPrefs.edit().remove(DrawerPrefs.SEARCH_KEYBOARD).commit(), "Clear main fixture choice");
                set(mainPage, "searchApps", java.util.List.of());
                View root = (View) invoke(mainPage, "buildContent");
                layout(root, 1440, 1080);
                android.widget.EditText search = root.findViewWithTag("main-settings-search");
                DrawerKeypad keypad = (DrawerKeypad) field(mainPage, "searchKeypad");
                checkCompactSearch(search, keypad);
                check(!mainPrefs.contains(DrawerPrefs.SEARCH_KEYBOARD), "Main search leaves the default implicit");
                try {
                    check(DrawerPrefs.setSearchKeyboard(mainPage, DrawerPrefs.KEYBOARD_KEYPAD), "Save Full built-in keyboard from another page");
                    invoke(mainPage, "applySearchKeyboard");
                    check(!keypad.compact() && !search.getShowSoftInputOnFocus(),
                            "Returning to an open main page refreshes Full built-in keyboard");
                    check(DrawerPrefs.setSearchKeyboard(mainPage, DrawerPrefs.KEYBOARD_COMPACT), "Save Compact built-in keyboard from another page");
                    invoke(mainPage, "applySearchKeyboard");
                    checkCompactSearch(search, keypad);
                } finally {
                    check(mainPrefs.edit().remove(DrawerPrefs.SEARCH_KEYBOARD).commit(), "Restore main fixture default");
                }
            });
            check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_SYSTEM)
                            && DrawerPrefs.searchKeyboard(context) == DrawerPrefs.KEYBOARD_SYSTEM,
                    "Keep an explicitly saved System keyboard & side keys choice");
        } finally {
            if (drawer != null) main(drawer::finish);
            SharedPreferences.Editor restore = prefs.edit();
            if (hadChoice) restore.putInt(DrawerPrefs.SEARCH_KEYBOARD, saved);
            else restore.remove(DrawerPrefs.SEARCH_KEYBOARD);
            check(restore.commit(), "Restore prior test keyboard choice");
        }
    }

    private static void checkCompactSearch(android.widget.EditText search, DrawerKeypad keypad) {
        check(search != null && keypad != null && keypad.compact() && !search.getShowSoftInputOnFocus(),
                "The search field uses the compact built-in layout");
        check(search.performClick() && keypad.getVisibility() == View.VISIBLE,
                "Tapping search opens the compact keyboard");
    }

    private void sharedSearchKeyboard() throws Exception {
        Context context = getTargetContext();
        SharedPreferences prefs = context.getSharedPreferences(DrawerPrefs.STORE, Context.MODE_PRIVATE);
        boolean hadChoice = prefs.contains(DrawerPrefs.SEARCH_KEYBOARD);
        int saved = DrawerPrefs.searchKeyboard(context);
        try {
            for (Class<? extends android.app.Activity> type : java.util.List.of(AllSettingsActivity.class,
                    RestrictedSettingsActivity.class, BatteryBackgroundActivity.class, WindowLayoutAppsActivity.class,
                    WindowPositionAppsActivity.class, Ai3dAppsActivity.class)) {
                check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_COMPACT), "Select Compact built-in keyboard");
                android.app.Activity page = startActivitySync(new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                try {
                    waitForIdleSync();
                    main(() -> {
                        View root = page.getWindow().getDecorView();
                        View keyboard = root.findViewWithTag(SearchKeyboard.TAG);
                        check(keyboard != null, "Attach shared search keyboard in " + type.getSimpleName());
                        android.widget.EditText search = (android.widget.EditText) field(keyboard, "search");
                        DrawerKeypad keypad = keyboard.findViewWithTag(DrawerKeypad.TAG);
                        checkCompactSearch(search, keypad);
                        check(keypad.findViewWithTag(DrawerKeypad.KEY_TAG + "s").performClick()
                                        && "s".contentEquals(search.getText()), "Built-in letters reach the existing search");
                        page.onBackPressed();
                        check(!page.isFinishing() && !keypad.isShown() && "s".contentEquals(search.getText()),
                                "Back hides the keypad and preserves the query in " + type.getSimpleName());
                        if (type == AllSettingsActivity.class) checkSharedKeyboardModes(context, keyboard, search, keypad);
                    });
                } finally {
                    main(page::finish);
                    waitForIdleSync();
                }
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            if (hadChoice) restore.putInt(DrawerPrefs.SEARCH_KEYBOARD, saved);
            else restore.remove(DrawerPrefs.SEARCH_KEYBOARD);
            check(restore.commit(), "Restore prior search choice");
        }
    }

    private static void checkSharedKeyboardModes(Context context, View keyboard, android.widget.EditText search,
            DrawerKeypad keypad) {
        View rail = keyboard.findViewWithTag("toolkit-search-side-keys");
        check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_KEYPAD), "Save Full built-in keyboard");
        keyboard.onWindowFocusChanged(true);
        check(search.performClick() && keypad.isShown() && !keypad.compact() && !search.getShowSoftInputOnFocus(),
                "Full mode uses the existing full layout");

        check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_SYSTEM), "Save System keyboard & side keys");
        keyboard.onWindowFocusChanged(true);
        check(!keypad.isShown() && rail.isShown() && search.getShowSoftInputOnFocus(),
                "System & side keys enables the IME and the typing rail");

        check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_SYSTEM_ONLY), "Save System keyboard");
        keyboard.onWindowFocusChanged(true);
        check(!keypad.isShown() && !rail.isShown() && search.getShowSoftInputOnFocus(),
                "System keyboard enables the IME on its own");
    }

    private void mainSettingsSearch() throws Exception {
        int width = 1440, height = 1080;
        MainActivity activity = activity(width, height);
        try {
            // Exercise the real Settings search without querying launcher packages or starting a backend.
            set(activity, "searchApps", java.util.List.of());
            View root = (View) invoke(activity, "buildContent");
            layout(root, width, height);
            ViewGroup box = root.findViewWithTag("main-settings-search-box");
            android.widget.EditText search = root.findViewWithTag("main-settings-search");
            View clear = root.findViewWithTag("main-settings-search-clear");
            View results = root.findViewWithTag("main-search-results");
            View cards = (View) field(activity, "mainScroll");
            check(box.getWidth() > 0 && box.getHeight() >= PodUi.dp(activity, 36)
                            && box.getBackground().getCurrent() instanceof android.graphics.drawable.GradientDrawable face
                            && face.getColor() != null && face.getColor().getDefaultColor() == AppDrawerActivity.SEARCH_FILL,
                    "Normal Settings shows its measured glass search field");
            check(search.getWidth() > 0 && search.getTextSize() == PodUi.dp(activity, 14)
                            && search.getCurrentTextColor() == PodUi.TEXT && search.getCurrentHintTextColor() == PodUi.SECONDARY
                            && "Search settings, apps & voice commands...".contentEquals(search.getHint()),
                    "Settings uses the shared search typography and hint");
            android.widget.ImageView icon = (android.widget.ImageView) box.getChildAt(0);
            int size = PodUi.dp(activity, 20);
            check(icon.getWidth() == size && icon.getHeight() == size && icon.getDrawable() != null,
                    "Settings has a 20 dp search icon");
            Bitmap actual = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Bitmap expected = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            try {
                android.graphics.drawable.Drawable drawn = icon.getDrawable();
                Rect bounds = new Rect(drawn.getBounds());
                drawn.setBounds(0, 0, size, size);
                drawn.draw(new Canvas(actual));
                drawn.setBounds(bounds);
                android.graphics.drawable.Drawable reference = activity.getDrawable(android.R.drawable.ic_menu_search).mutate();
                reference.setTint(PodUi.SECONDARY);
                reference.setBounds(0, 0, size, size);
                reference.draw(new Canvas(expected));
                check(actual.sameAs(expected), "Settings displays the shared tinted magnifying glass");
            } finally {
                actual.recycle();
                expected.recycle();
            }
            check(clear.getVisibility() == View.GONE && results.getVisibility() == View.GONE
                            && cards.getVisibility() == View.VISIBLE, "Empty search shows the settings cards");
            search.getText().append("hap");
            layout(root, width, height);
            View first = results.findViewWithTag("main-search-result:0");
            check(first != null && first.getHeight() > 0 && findText(first, "Haptic strength") != null
                            && results.getVisibility() == View.VISIBLE && cards.getVisibility() == View.GONE
                            && clear.getVisibility() == View.VISIBLE, "Typing finds Haptic strength and shows Clear");
            check(clear.performClick() && search.length() == 0 && clear.getVisibility() == View.GONE
                            && results.getVisibility() == View.GONE && cards.getVisibility() == View.VISIBLE,
                    "Clear empties the search and returns to the settings cards");
        } finally {
            ((Handler) field(activity, "lifecycleHandler")).removeCallbacksAndMessages(null);
        }
    }

    private void buttonTouchShortcutSearch() throws Exception {
        MainActivity activity = activity(1440, 1080);
        try {
            set(activity, "searchApps", java.util.List.of());
            View root = (View) invoke(activity, "buildContent");
            layout(root, 1440, 1080);
            View card = root.findViewWithTag("main-button-remapping");
            check(card != null && findText(card, "Button & touch remapping") != null
                            && findText(card, "Home and screen-edge holds, plus touch + button combos.") != null,
                    "Show Button & touch remapping on the main settings card");
            android.widget.EditText search = root.findViewWithTag("main-settings-search");
            View results = root.findViewWithTag("main-search-results");
            for (String query : new String[]{"button remapping", "touchscreen", "long press", "button combinations"}) {
                search.setText(query);
                layout(root, 1440, 1080);
                check(results.getVisibility() == View.VISIBLE && findText(results, "Button & touch remapping") != null,
                        "Show the renamed section in main settings search for " + query);
            }
        } finally {
            ((Handler) field(activity, "lifecycleHandler")).removeCallbacksAndMessages(null);
        }
    }

    private void batteryCard(int width,int height)throws Exception{
        MainActivity activity=activity(width,height);
        View root=(View)invoke(activity,"buildContent");
        View battery=(View)field(activity,"batterySetting");
        Method bind=battery.getClass().getDeclaredMethod("setStatuses",boolean.class,String.class);
        bind.setAccessible(true);
        try{
            for(boolean exempt:new boolean[]{true,false}){
                bind.invoke(battery,exempt,exempt?"allow":"ignore");
                layout(root,width,height);
                TextView optimization=(TextView)field(battery,"batteryStatus");
                TextView background=(TextView)field(battery,"backgroundStatus");
                verifyText(battery);
                check(optimization.getText().toString().equals("Battery optimization: "+(exempt?"Disabled":"Enabled")),"Complete optimization status without a symbol");
                check(background.getText().toString().equals("Run in background: "+(exempt?"Yes":"No")),"Run in background answers Yes or No");
                Spanned answer=(Spanned)background.getText();ForegroundColorSpan[] answerColors=answer.getSpans(answer.length()-1,answer.length(),ForegroundColorSpan.class);
                check(answerColors.length==1&&answerColors[0].getForegroundColor()==(exempt?PodUi.SUCCESS:PodUi.WARNING),"Run in background color");
                if(exempt){bind.invoke(battery,exempt,"default");layout(root,width,height);check(background.getText().toString().equals("Run in background: Yes"),"Android default counts as running in the background");verifyText(battery);bind.invoke(battery,exempt,"allow");layout(root,width,height);}
                Spanned colored=(Spanned)optimization.getText();
                ForegroundColorSpan[] valueColors=colored.getSpans(colored.length()-1,colored.length(),ForegroundColorSpan.class);
                check(valueColors.length==1&&valueColors[0].getForegroundColor()==(exempt?PodUi.SUCCESS:PodUi.WARNING),"Optimization status color");
                Bitmap image=Bitmap.createBitmap(battery.getWidth(),battery.getHeight(),Bitmap.Config.ARGB_8888);
                battery.draw(new Canvas(image));
                try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),
                        "battery-card-"+width+"x"+height+"-"+(exempt?"exempt":"restricted")+".png"))){
                    image.compress(Bitmap.CompressFormat.PNG,100,out);
                }finally{image.recycle();}
            }
        }finally{
            ((Handler)field(activity,"lifecycleHandler")).removeCallbacksAndMessages(null);
            activity.getBaseContext().getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
        }
    }
    private void startupLayout(int width, int height) throws Exception {
        MainActivity page = activity(width, height);
        SharedPreferences method = page.getSharedPreferences(WidgetStartup.STORE, 0);
        SharedPreferences settings = page.getSharedPreferences("inair_os_toolkit", 0);
        try {
            method.edit().putInt("method", WidgetStartupPolicy.STANDARD).commit();
            settings.edit().putBoolean("widget_deck_enabled", true).putBoolean("start_on_boot", true).commit();
            View root = (View) invoke(page, "buildContent");
            root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            View battery = (View) field(page, "batterySetting");
            Method bind = battery.getClass().getDeclaredMethod("setStatuses", boolean.class, String.class);
            bind.setAccessible(true);
            bind.invoke(battery, true, "allow");
            View bootToggle = (View)field(page, "bootSetting");
            View widgetToggle = (View)field(page, "widgetDeckSetting");
            Method bindToggle = bootToggle.getClass().getDeclaredMethod("setChecked", boolean.class, String.class);
            bindToggle.setAccessible(true);
            bindToggle.invoke(bootToggle, AppPreferences.isStartOnBootEnabled(page), "Restore Toolkit controls after a restart.");
            bindToggle.invoke(widgetToggle, AppPreferences.isWidgetDeckEnabled(page), "Show widgets on the Pod screen.");
            layout(root, width, height);
            layout(root, width, height);
            TextView remap = findText(root.findViewWithTag("main-button-remapping"), ButtonRemappingActivity.DESCRIPTION);
            check(remap != null && remap.getLayout() != null && remap.getLineCount() > 0
                    && remap.getLayout().getEllipsisCount(remap.getLineCount() - 1) == 0
                    && remap.getLayout().getLineEnd(remap.getLineCount() - 1) == remap.length(),
                    "Full remapping description fits at " + width);
            View row = root.findViewWithTag("pod-startup-row");
            check(row != null, "Main screen has the independent widget startup row");
            View access = root.findViewWithTag("restricted-settings-entry");
            check(access != null && access.isClickable() && access.isFocusable(), "App access is a focusable main tile");
            check(row.isClickable() && row.isFocusable() && row.getHeight() >= PodUi.dp(page,48), "Widget startup has an independent touch and focus target");
            check(findText(root,"Haptic strength") == null, "Haptic controls moved into Settings");
            Rect boot = bounds(root,(View)field(page,"bootSetting")), methodBox = bounds(root,row);
            Rect batteryBox = bounds(root,battery), accessBox = bounds(root,access);
            check(methodBox.top >= boot.bottom && accessBox.top >= batteryBox.bottom
                    && accessBox.left == batteryBox.left, "Widget method below switch and access below battery");
            if (width == 1440) check(batteryBox.left >= methodBox.right, "Landscape has two columns");
            if (width == 810) check(batteryBox.top >= methodBox.bottom, "Portrait stacks startup before app access");
            TextView hint = root.findViewWithTag("pod-startup-hint");
            TextView allow = root.findViewWithTag("pod-startup-allow");
            check(hint != null && hint.getVisibility() == View.GONE && allow.getVisibility() == View.VISIBLE
                    && allow.getCurrentTextColor() == PodUi.CYAN
                    && allow.getText().toString().replace(LastWords.NO_BREAK, ' ').equals("Allow display over other apps"),
                    "Standard has a cyan permission action without a duplicate warning");
            File folder = new File(getTargetContext().getExternalFilesDir(null),"audit/startup1030");
            check(folder.isDirectory() || folder.mkdirs(),"Create the startup screenshot directory");
            savePicture(root,width,height,new File(folder,"main-"+width+".png"));
            if ("standardMissing1205".equals(fixture)) {
                check(!android.provider.Settings.canDrawOverlays(page), "Require real missing overlay access");
                View card = (View) row.getParent();
                for (boolean bootOn : new boolean[]{true, false}) {
                    check(settings.edit().putBoolean("start_on_boot", bootOn).commit(), "Set boot fixture");
                    bindToggle.invoke(bootToggle, bootOn, "Restore Toolkit controls after a restart.");
                    invoke(page, "refreshPodStartup");
                    layout(root, width, height);
                    layout(root, width, height);
                    check(bootOn ? hint.getVisibility() == View.GONE :
                            hint.getCurrentTextColor() == PodUi.WARNING && hint.getVisibility() == View.VISIBLE
                            && hint.getText().toString().replace(LastWords.NO_BREAK, ' ').equals("Turn on Toolkit's Start on boot.")
                            && hint.getLayout().getEllipsisCount(hint.getLineCount()-1) == 0
                            && bounds(root, card).contains(bounds(root, hint)), "Only show other missing prerequisites");
                    View tail = ((android.view.ViewGroup) allow.getParent()).getChildAt(1);
                    check(!tail.isClickable() && bounds(root, card).contains(bounds(root, tail))
                            && !Rect.intersects(bounds(root, tail), bounds(root, allow)), "Separate passive suffix");
                    if (width == 1920) {
                        int linkBaseline = bounds(root, allow).top + allow.getBaseline();
                        int tailBaseline = bounds(root, tail).top + tail.getBaseline();
                        check(Math.abs(tailBaseline - linkBaseline) <= 1, "Inline permission action");
                        TextView methodLabel = root.findViewWithTag("pod-startup-method");
                        int methodBaseline = bounds(root, methodLabel).top + methodLabel.getBaseline();
                        if (bootOn) check(linkBaseline > methodBaseline && linkBaseline - methodBaseline <= PodUi.dp(page, 29),
                                "Closely grouped permission action");
                    }
                    check(allow != null && allow.getVisibility() == View.VISIBLE && allow.isFocusable()
                            && allow.isClickable() && allow.isEnabled() && allow.hasOnClickListeners()
                            && allow.getHeight() >= PodUi.dp(page, 48)
                            && bounds(root, allow).top >= bounds(root, row).bottom
                            && bounds(root, card).contains(bounds(root, allow))
                            && allow.getLayout().getEllipsisCount(allow.getLineCount()-1) == 0,
                            "Independent overlay action at " + width);
                    savePicture(card, card.getWidth(), card.getHeight(), new File(folder, "card-" + bootOn + ".png"));
                }
                for (int choice : new int[]{WidgetStartupPolicy.OFF, WidgetStartupPolicy.ROOT_SCRIPT}) {
                    check(method.edit().putInt("method", choice).commit(), "Select another method");
                    invoke(page, "refreshPodStartup");
                    check(root.findViewWithTag("pod-startup-allow").getVisibility() == View.GONE,
                            "No overlay action outside Standard");
                }
                return;
            }
            if(width==1440 && height==1080){
                ToolkitStarfield wallpaper=(ToolkitStarfield)root.getBackground();
                wallpaper.setSingleWindow(true);
                try {
                    android.graphics.drawable.LayerDrawable scene=new android.graphics.drawable.LayerDrawable(
                            new android.graphics.drawable.Drawable[]{new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK), wallpaper});
                    root.setBackground(scene);
                    savePicture(root,width,height,new File(folder,"main-brighter-feather.png"));
                } finally {wallpaper.setSingleWindow(false);root.setBackground(wallpaper);}
            }
            method.edit().putInt("method",WidgetStartupPolicy.OFF).commit();
            check("Off".equals(WidgetStartupControls.methodLabel(page)) && !WidgetStartupControls.needsAttention(page)
                    && WidgetStartupControls.hint(page).startsWith("Choose a startup method"), "Intentional Off has a neutral hint");
            method.edit().remove("method").commit();
            check("Current service setup".equals(WidgetStartupControls.methodLabel(page)) && WidgetStartupControls.hint(page).isEmpty(),
                    "Existing service setup does not acquire a new choice");
            invoke(page,"refreshPodStartup");
            check(hint.getVisibility()==View.VISIBLE && hint.getCurrentTextColor()==PodUi.SECONDARY
                    && hint.getText().toString().replace(LastWords.NO_BREAK,' ').contains("without an external display"),
                    "Main screen shows the normal startup description when no action is needed");
            if(width<=1920){
                android.widget.ScrollView scroll=(android.widget.ScrollView)field(page,"mainScroll");
                android.widget.LinearLayout sectionGroup=(android.widget.LinearLayout)scroll.getChildAt(0);
                int above=sectionGroup.getChildAt(0).getTop();
                check(above<=PodUi.dp(page,2),"Sections start directly below the header at "+width);
                Rect dividerBox=bounds(root,(View)field(page,"headerDivider"));
                Rect headingBox=bounds(root,findText(root,"POD EXPERIENCE"));
                int gap=headingBox.top-dividerBox.bottom;
                check(gap>=0 && gap<=PodUi.dp(page,20),"Divider to section heading at "+width+": "+gap+" px");
                String subtitle = width >= 1920 ? "Startup, app access and button shortcuts" : "Startup, battery and app access";
                check(findText(root,subtitle)!=null,"Startup description at "+width);
                if(width>=1400) check(remap.getLineCount()==1,"Remapping subtitle uses one line at "+width);
                // Render the real connected-state views with synthetic labels. No device or helper is contacted.
                android.widget.LinearLayout pair=(android.widget.LinearLayout)field(page,"privilegeButtons");
                android.widget.LinearLayout selected=(android.widget.LinearLayout)((java.util.Map<?,?>)field(page,"manageCards")).get(AppPreferences.PrivilegeMode.SHIZUKU);
                View first=pair.getChildAt(0);android.view.ViewGroup.LayoutParams slot=first.getLayoutParams();
                if(first!=selected){pair.removeViewAt(0);pair.addView(selected,0,slot);}
                android.text.SpannableString status=new android.text.SpannableString("Shizuku\n● Connected – Local service");
                status.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SUCCESS),8,status.length(),0);
                status.setSpan(new android.text.style.RelativeSizeSpan(.82f),8,status.length(),0);
                ((TextView)selected.getChildAt(0)).setText(status);
                android.text.SpannableString rootStatus = new android.text.SpannableString("Root\nDisconnected");
                rootStatus.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), 5, rootStatus.length(), 0);
                rootStatus.setSpan(new android.text.style.RelativeSizeSpan(.82f), 5, rootStatus.length(), 0);
                ((TextView)pair.getChildAt(1)).setText(rootStatus);
                android.widget.Button service=(android.widget.Button)field(page,"serviceButton");
                service.setText("Stop service");MainHeaderStyle.apply(service,MainHeaderStyle.Finish.STOP);
                TextView mode=(TextView)field(page,"modeStatusValue");mode.setText("NATIVE AIR MOUSE");mode.setTextColor(PodUi.BLUE);
                ((TextView)field(page,"modeStatusDetail")).setText("Gesture service ready");
                layout(root,width,height);savePicture(root,width,height,new File(folder,"header-"+width+".png"));
                if(width==1440){
                    ToolkitStarfield wallpaper=(ToolkitStarfield)root.getBackground();
                    wallpaper.setSingleWindow(true);
                    try{
                        root.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                                new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK), wallpaper}));
                        savePicture(root,width,height,new File(folder,"main-kvm-1045.png"));
                    }finally{wallpaper.setSingleWindow(false);root.setBackground(wallpaper);}
                }
            }
            method.edit().putInt("method",WidgetStartupPolicy.STANDARD).commit();
            settings.edit().putBoolean("start_on_boot",false).commit();
            check(WidgetStartupControls.hint(page).startsWith("Turn on Toolkit's Start on boot"), "Master switch takes priority over permission");
            method.edit().putInt("method",WidgetStartupPolicy.ROOT_SCRIPT).commit();
            settings.edit().putBoolean("start_on_boot",true).commit();
            check(WidgetStartupControls.hint(page).contains("Choose Root in Toolkit"), "Root method identifies the missing backend");
            for (String[] item : new String[][]{{"vibration feedback","Haptic strength"},{"allow restricted settings",RestrictedSettingsActivity.TITLE},{"pod widget startup","Pod widget startup"}}) {
                var found = SettingsSearch.search(item[0]);
                check(found.stream().anyMatch(e -> e.title().equals(item[1])) && AllSettingsCatalog.rows().stream().anyMatch(
                        r -> r.name().equals(item[1]) && r.foundIn(found)), "Both settings searches find "+item[1]);
            }
        } finally {
            ((Handler)field(page,"lifecycleHandler")).removeCallbacksAndMessages(null);
            method.edit().clear().commit();
            settings.edit().clear().commit();
        }
    }

    private View startupDialog(String tag) throws Exception {
        AtomicReference<View> result = new AtomicReference<>();
        long until = android.os.SystemClock.uptimeMillis() + 4000;
        while (result.get() == null && android.os.SystemClock.uptimeMillis() < until) {
            waitForIdleSync();
            main(() -> {
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
                    if (window.hasWindowFocus() && (window.findViewWithTag(tag) != null
                            || findText(window,tag) != null)) result.set(window);
            });
            if (result.get() == null) android.os.SystemClock.sleep(35);
        }
        check(result.get() != null,"Focused dialog with " + tag);
        return result.get();
    }

    private void startupFocus() throws Exception {
        Context c = getTargetContext();
        AppPreferences.setWidgetDeckEnabled(c,false);
        AppPreferences.setStartOnBootEnabled(c,false);
        check(WidgetStartup.save(c,WidgetStartupPolicy.STANDARD),"Seed Standard on the isolated emulator");
        setInTouchMode(false);
        SettingsHubActivity activity = (SettingsHubActivity) startActivitySync(new Intent(c,SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            View decor = activity.getWindow().getDecorView();
            android.widget.Switch boot = (android.widget.Switch) findText(decor,"Start on boot");
            View row = decor.findViewWithTag("pod-startup-row");
            android.widget.ScrollView scroll = (android.widget.ScrollView) field(activity,"pageScroll");
            main(() -> check(boot.requestFocus(),"Focus the startup switch"));
            waitForIdleSync();
            int y = scroll.getScrollY();
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            waitForIdleSync();
            main(() -> {
                check(boot == findText(decor,"Start on boot"), "Toggling Start on boot replaced its Settings switch");
                check(boot.hasFocus() && boot.isChecked() && AppPreferences.isStartOnBootEnabled(c),"Switch keeps D-pad focus and its saved value");
                check(scroll == field(activity,"pageScroll") && scroll.getScrollY()==y,"Toggling preserves the page and scroll offset");
                check(WidgetStartup.method(c)==WidgetStartupPolicy.STANDARD,"Switch preserves the widget method");
                TextView hint = decor.findViewWithTag("pod-startup-hint");
                check(hint.getVisibility()==View.VISIBLE && hint.getText().toString().startsWith("Turn on Widget Deck")
                        && hint.getCurrentTextColor()==PodUi.WARNING,"Hint now shows the next missing requirement");
                check(row.requestFocus(),"Focus widget startup");
            });
            waitForIdleSync();
            int methodScrollY = scroll.getScrollY();
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            View popup = startupDialog("widget-startup-method");
            main(()->{
                View methodButton=popup.findViewWithTag("widget-startup-method");
                View panel=(View)methodButton.getParent();
                check(panel instanceof WidgetStartupControls && panel.getBackground()==null,"one startup dialog surface");
                File folder=new File(c.getExternalFilesDir(null),"audit/startup1037");
                check(folder.isDirectory()||folder.mkdirs(),"startup dialog preview folder");
                savePicture(popup,popup.getWidth(),popup.getHeight(),new File(folder,"startup-dialog.png"));
            });
            main(() -> popup.findViewWithTag("widget-startup-method").performClick());
            View choices = startupDialog("Off");
            main(() -> {
                View off = findText(choices,"Off");
                while (off != null && !off.isClickable() && off.getParent() instanceof View parent) off = parent;
                check(off != null && off.performClick(),"Choose Off from the method list");
            });
            View updated = startupDialog("widget-startup-method");
            main(() -> check(findText(updated,"Done").performClick(),"Dismiss the startup editor with Done"));
            waitForIdleSync();
            main(() -> {
                check(row == decor.findViewWithTag("pod-startup-row") && row.hasFocus(),"Done returns to the same focused row");
                check(scroll == field(activity,"pageScroll") && scroll.getScrollY()==methodScrollY,"The editor preserves scroll position");
                TextView label = decor.findViewWithTag("pod-startup-method");
                check("Off".contentEquals(label.getText()) && row.getContentDescription().toString().endsWith("Off")
                        && WidgetStartup.method(c)==WidgetStartupPolicy.OFF && boot.isChecked(),"Visible and accessible method agree with the saved choice");
                check(decor.findViewWithTag("pod-startup-hint").getVisibility()==View.GONE,"Empty hint leaves no space");
            });
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            startupDialog("widget-startup-method");
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            waitForIdleSync();
            main(() -> {
                check(row.hasFocus() && row==decor.findViewWithTag("pod-startup-row"),"Back returns focus to the widget startup row");
                activity.refreshCurrentPage();
            });
            waitForIdleSync();
            main(() -> {
                View rebuilt = decor.findViewWithTag("pod-startup-row");
                check(rebuilt!=null && rebuilt!=row && rebuilt.hasFocus(),"A necessary page refresh restores the startup focus");
            });
        } finally {
            main(activity::finish);
        }
    }

    private void hapticHelpDialog() throws Exception {
        SettingsHubActivity activity=(SettingsHubActivity)startActivitySync(new Intent(getTargetContext(),SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AppPreferences.HapticStrength saved=AppPreferences.getHapticStrength(activity);
        try {
            waitForIdleSync();
            main(() -> {
                View decor = activity.getWindow().getDecorView();
                View card = decor.findViewWithTag("settings-haptic-card");
                RadioStops stops = decor.findViewWithTag("settings-haptic-levels");
                check(card != null && stops != null && stops.getChildCount()==4, "Settings shows the four Haptic choices");
                for (AppPreferences.HapticStrength value : AppPreferences.HapticStrength.values()) {
                    View stop = stops.stop(value.ordinal());
                    check(stop.isFocusable() && stop.performClick() && stops.checked()==value.ordinal()
                            && AppPreferences.getHapticStrength(activity)==value, "Select and save "+value.label);
                }
                stops.stop(saved.ordinal()).performClick();
                View help=activity.getWindow().getDecorView().findViewWithTag("settings-haptic-help");
                check(help!=null,"Haptic strength has a help button");
                check("Haptic strength help".contentEquals(help.getContentDescription())&&help.performClick(),
                        "The named help button opens its dialog");
            });
            waitForIdleSync();
            main(() -> {
                String explanation="Controls how strongly the Pod vibrates for Toolkit taps and gestures. "
                        +"Tap Low, Medium, or High to feel a sample. Off turns off Toolkit vibration.";
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    if (findText(window,explanation)==null) continue;
                    TextView done=findText(window,"Done");
                    check(findText(window,"Haptic strength")!=null&&done!=null&&done.performClick(),
                            "The help dialog has the setting title and a working Done button");
                    return;
                }
                throw new AssertionError("The help dialog explains the vibration and preview behavior");
            });
            waitForIdleSync();
            check(saved==AppPreferences.getHapticStrength(activity),"Opening and dismissing help preserves Haptic strength");
            int startupMethod = WidgetStartup.method(activity);
            long revision = WidgetStartup.revision(activity);
            boolean boot = AppPreferences.isStartOnBootEnabled(activity);
            main(() -> {
                View decor = activity.getWindow().getDecorView();
                View card = decor.findViewWithTag("settings-haptic-card");
                check(SettingsSearch.outlineTarget(findText(card,"Haptic strength")) == card,
                        "Settings search reveals the Haptic card");
                View row = decor.findViewWithTag("pod-startup-row");
                check(row != null && row.performClick(), "The Settings startup row opens the method selector");
            });
            // Activity idle can precede Android delivering focus to a newly added dialog window.
            long deadline = android.os.SystemClock.uptimeMillis() + 4000L;
            java.util.concurrent.atomic.AtomicBoolean focused = new java.util.concurrent.atomic.AtomicBoolean();
            do {
                waitForIdleSync();
                main(() -> {
                    for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                        if (window.hasWindowFocus() && window.findViewWithTag("widget-startup-method") != null) {
                            focused.set(true);
                            return;
                        }
                    }
                });
                if (!focused.get()) android.os.SystemClock.sleep(40);
            } while (!focused.get() && android.os.SystemClock.uptimeMillis() < deadline);
            main(() -> {
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    if (window.findViewWithTag("widget-startup-method") == null) continue;
                    check(window.hasWindowFocus(), "The modal owns focus for the overlay permission fallback");
                    View done = findText(window,"Done");
                    check(window.findViewWithTag("manage-root-startup-script") != null && done != null && done.performClick(),
                            "The selector has the method, explicit root management and Done");
                    return;
                }
                throw new AssertionError("The widget startup selector is visible");
            });
            waitForIdleSync();
            check(startupMethod == WidgetStartup.method(activity) && revision == WidgetStartup.revision(activity)
                    && boot == AppPreferences.isStartOnBootEnabled(activity), "Inspecting a method preserves the master switch and saved method");
        } finally {
            main(activity::finish);
        }
    }

    private void geometry(int width,int height)throws Exception{
        MainActivity activity=activity(width,height);
        View root=(View)invoke(activity,"buildContent");layout(root,width,height);
        check(findText(root,"SERVICE SHORTCUT")==null,"Duplicate main-page shortcut help removed in every layout");
        android.widget.ImageView update=(android.widget.ImageView)field(activity,"updateAction");
        TextView version=findText(root,"Ver: "+BuildConfig.VERSION_NAME);
        android.graphics.RectF image=new android.graphics.RectF(update.getDrawable().getBounds());update.getImageMatrix().mapRect(image);
        float visibleGap=update.getLeft()+update.getPaddingLeft()+image.left+image.width()/6f-version.getRight();
        check(Math.abs(visibleGap-version.getPaint().measureText("  "))<=1.5f,"Update glyph is two font spaces from version, with unchanged hit area");
        check(update.getWidth()==PodUi.dp(activity,25)&&Math.abs(update.getPivotX()-image.centerX())<=1,"Spinner stays centred on glyph, not widened touch area");
        WidgetDeckControlPair pair=findPair(root);check(pair!=null&&pair.getChildCount()==2,"Split lives inside real main UI");
        View toggle=pair.getChildAt(0),customize=pair.getChildAt(1);
        boolean portrait=width<height*.9f;
        // Since build 602 widescreen uses full-width rows, like portrait.
        boolean forcedStack=portrait||width>height*1.5f;
        boolean stacked=forcedStack||pair.getWidth()<PodUi.dp(activity,528);
        check(pair.stacked()==stacked,"Measured room, not merely display mode, chooses stacking");
        // Stacked portrait rows keep their own heights (64-unit minimum); others match.
        if(portrait)check(toggle.getHeight()>=PodUi.dp(activity,64)&&customize.getHeight()>=PodUi.dp(activity,64)&&Math.abs(toggle.getWidth()-customize.getWidth())<=1,"Portrait rows size to content with a 64-unit minimum");
        else check(toggle.getHeight()==customize.getHeight()&&Math.abs(toggle.getWidth()-customize.getWidth())<=1,"Equal controls without global equal-card height");
        if(stacked)check(customize.getTop()==toggle.getBottom()+PodUi.dp(activity,8),"Toggle above customization, balanced gap");
        else check(customize.getLeft()==toggle.getRight()+PodUi.dp(activity,8)&&toggle.getTop()==customize.getTop(),"Toggle left, customization right");
        check(findText(toggle,"Widget Deck")!=null&&findText(customize,"Customize Widget Deck")!=null,"Explicit separate titles");
        check(findText(toggle,"Show widgets on the Pod screen.")!=null,"Toggle describes visibility, not editor");
        check((toggle.getParent().getParent() instanceof android.widget.LinearLayout),"Same Pod Experience card");
        verifyText(pair);
        check(findText(root,"Haptic strength")==null,"Haptic strength lives in Settings");
        // Since build 629 Custom gestures opens from the status card's Gestures link, not a tile.
        check(countText(root,"Custom gestures")==0&&findText(root,"Gesture popup style")==null&&findText(root,"Popup duration")==null,
                "No Custom gestures tile or popup controls on the main page");
        TextView gestures=(TextView)field(activity,"statusGestures");
        Rect gestureBounds=new Rect(0,0,gestures.getWidth(),gestures.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(gestures,gestureBounds);
        check(gestures.getHeight()>=PodUi.dp(activity,44)&&gestureBounds.right<=width,"Gestures link has a full touch target inside the window");
        check(gestures.getLayout()!=null&&gestures.getLayout().getLineCount()==1&&gestures.getLayout().getLineWidth(0)<=gestures.getWidth()-gestures.getTotalPaddingLeft()-gestures.getTotalPaddingRight()+1,"Gestures text and chevron fit on one line");
        boolean wide=width>height*1.5f;
        String startupTitle=wide?"STARTUP & SHORTCUTS":"STARTUP & BACKGROUND";
        check(findText(root,startupTitle)!=null,"Startup section remains reachable");
        View boot=(View)field(activity,"bootSetting"),battery=(View)field(activity,"batterySetting");
        MainStartupControlPair startupPair=root.findViewWithTag("main-startup-controls");
        check(startupPair!=null && startupPair.findViewWithTag("pod-startup-row")!=null
                && startupPair.findViewWithTag("restricted-settings-entry")!=null, "Startup and app access share the responsive layout");
        check(findText(battery,"Battery & background")!=null, "Battery row is still present");
        verifyText((View)pair.getParent());verifyText(startupPair);verifyText(gestures);
        Rect toggleBounds=new Rect(0,0,toggle.getWidth(),toggle.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(toggle,toggleBounds);
        Rect customizeBounds=new Rect(0,0,customize.getWidth(),customize.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(customize,customizeBounds);
        // The rail's room is reserved only while the cards scroll; when they fit, the
        // cards' right gap matches their left gap, and so does the header line.
        android.widget.ScrollView mainScroll=(android.widget.ScrollView)field(activity,"mainScroll");
        ViewGroup cards=(ViewGroup)mainScroll.getChildAt(0);
        boolean scrolls=cards.getHeight()>mainScroll.getHeight()-mainScroll.getPaddingTop()-mainScroll.getPaddingBottom();
        if(scrolls)check(toggleBounds.right<=width-PodUi.dp(activity,55)&&customizeBounds.right<=width-PodUi.dp(activity,55),"Reserved main rail/gutter never overlap either control");
        // Beside the side keys ("System keyboard & side keys") the cards stop a short gap
        // before them instead of matching the left gap.
        boolean keys=activity.searchKeysShown();
        check(mainScroll.getPaddingRight()==(keys?PodUi.dp(activity,MainActivity.keysCardsPaddingDp(scrolls))
                        :scrolls?PodUi.dp(activity,ScrollRailMetrics.PAGE_GUTTER):cards.getPaddingLeft()),
                "733: rail room only while the cards scroll (scrolls="+scrolls+", keys="+keys+")");
        View firstCard=cards.getChildAt(0),lastCard=cards.getChildAt(cards.getChildCount()-1);
        Rect firstBounds=new Rect(0,0,firstCard.getWidth(),firstCard.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(firstCard,firstBounds);
        Rect lastBounds=new Rect(0,0,lastCard.getWidth(),lastCard.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(lastCard,lastBounds);
        int leftGap=firstBounds.left,rightGap=width-lastBounds.right;
        // The cards' own 14-unit inner padding is the visible gap to the keys.
        int keysRoom=PodUi.dp(activity,MainActivity.keysCardsPaddingDp(false))+PodUi.dp(activity,MainActivity.SEARCH_KEYS_WIDTH_DP)
                +PodUi.dp(activity,MainActivity.SEARCH_KEYS_END_DP);
        if(keys){
            // Tiles: 14 units before the keys when the cards fit; while they scroll, right at the rail.
            View keysView=root.findViewWithTag("main-search-keys");
            Rect keysBounds=new Rect(0,0,keysView.getWidth(),keysView.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(keysView,keysBounds);
            View edgeTile=battery;
            Rect edgeBounds=new Rect(0,0,edgeTile.getWidth(),edgeTile.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(edgeTile,edgeBounds);
            int tileGap=keysBounds.left-edgeBounds.right;
            int expected=scrolls?PodUi.dp(activity,ScrollRailMetrics.PAGE_RAIL+ScrollRailMetrics.PAGE_OUTER)
                    :PodUi.dp(activity,MainActivity.SEARCH_KEYS_GAP_DP);
            check(Math.abs(tileGap-expected)<=2,"743: tiles stop the set gap before the side keys ("+tileGap+"/"+expected+", scrolls="+scrolls+")");
        }
        if(!scrolls&&!keys)check(Math.abs(leftGap-rightGap)<=1,"733: cards that fit have equal side gaps ("+leftGap+"/"+rightGap+")");
        if(!scrolls&&keys)check(Math.abs(rightGap-keysRoom)<=2,"743: cards that fit stop a short gap before the side keys ("+rightGap+"/"+keysRoom+")");
        View divider=(View)field(activity,"headerDivider");
        Rect lineBounds=new Rect(0,0,divider.getWidth(),divider.getHeight());((ViewGroup)root).offsetDescendantRectToMyCoords(divider,lineBounds);
        if(!scrolls&&!keys)check(Math.abs(lineBounds.left-(width-lineBounds.right))<=1,
                "The header line is even when the cards fit without side keys");
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(new Canvas(bitmap));
        try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getCacheDir(),"main-widget-deck-"+width+"x"+height+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
        int originalWidth=pair.getWidth();pair.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(activity,460),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));pair.layout(0,0,pair.getMeasuredWidth(),pair.getMeasuredHeight());
        check(pair.stacked(),"Narrow card falls back safely even in wide mode");verifyText(pair);
        pair.measure(View.MeasureSpec.makeMeasureSpec(Math.max(originalWidth,PodUi.dp(activity,600)),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));pair.layout(0,0,pair.getMeasuredWidth(),pair.getMeasuredHeight());
        check(pair.stacked()==forcedStack,"Wider actual card restores horizontal layout except portrait and widescreen");verifyText(pair);
        ((Handler)field(activity,"lifecycleHandler")).removeCallbacksAndMessages(null);
        activity.getBaseContext().getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
    }
    private void actions(PrivilegeBridge.Backend backend)throws Exception{
        AtomicReference<MainActivity> owner=new AtomicReference<>();AtomicReference<PrivilegeBridge> bridgeRef=new AtomicReference<>();
        CaptureLaunch launches=new CaptureLaunch();
        ArrayList<Boolean> writes=new ArrayList<>();int[] hides={0};
        main(()->{
            MainActivity activity=activity(1920,1080);owner.set(activity);
            setFramework(activity,"mInstrumentation",launches);
            setFramework(activity,"mMainThread",org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(Class.forName("android.app.ActivityThread"),null,"currentActivityThread"));
            setFramework(activity,"mToken",new Binder());
            AppPreferences.setWidgetDeckEnabled(activity,false);AppPreferences.setControllerRequested(activity,false);
            var constructor=PrivilegeBridge.class.getDeclaredConstructor(Context.class);constructor.setAccessible(true);
            PrivilegeBridge bridge=constructor.newInstance(activity.getApplicationContext());bridgeRef.set(bridge);set(activity,"privilege",bridge);
            IPrivilegedService remote=(IPrivilegedService)Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),new Class<?>[]{IPrivilegedService.class},(proxy,method,args)->{
                switch(method.getName()){
                    case "asBinder":return new Binder();
                    case "setPodWidgetDeckEnabled":writes.add((Boolean)args[0]);return true;
                    case "setPodWidgetDeckPages":return true;
                    case "configurePodWidgetNavigation":case "configureWidgetKeepAwake":return null;
                    case "configureUtilitiesKeepAwake":
                    case "configureRemoteControlsKeepAwake":
                        check(args.length==1&&args[0] instanceof Boolean,"Widget wake policy has a boolean argument");return null;
                    case "hidePodWidgetDeck":hides[0]++;return true;
                    default:throw new AssertionError("Unexpected backend operation: "+method.getName());
                }
            });
            ((RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)field(bridge,"connection")).attach(remote,backend);
            View root=(View)invoke(activity,"buildContent");layout(root,1920,1080);WidgetDeckControlPair pair=findPair(root);
            pair.getChildAt(1).performClick();
            check(launches.opened.size()==1&&launches.opened.get(0).getComponent().getClassName().equals(WidgetDeckSettingsActivity.class.getName()),"Customize opens existing editor while disabled");
            check(!AppPreferences.isWidgetDeckEnabled(activity)&&!AppPreferences.isControllerRequested(activity),"Editor action enables/starts nothing");
            ((View)field(activity,"statusGestures")).performClick();
            check(launches.opened.size()==2&&launches.opened.get(1).getComponent().getClassName().equals(GestureModesActivity.class.getName()),"Gestures link opens Custom gestures (866: the modes page) without helper operation");
            pair.getChildAt(0).performClick();check(AppPreferences.isWidgetDeckEnabled(activity),"Row toggles on, does not navigate");
            View indicator=(View)field(pair.getChildAt(0),"indicator");indicator.performClick();
            check(!AppPreferences.isWidgetDeckEnabled(activity)&&launches.opened.size()==2,"Switch toggles off once without launching editor");
            check("Off".contentEquals(indicator.getStateDescription()),"Switch reports current accessible state");
            check(pair.getChildAt(1).isEnabled(),"Customization does not become disabled");
            check(!AppPreferences.isControllerRequested(activity),"Toggling deck does not start stopped service");
        });
        PrivilegeBridge bridge=bridgeRef.get();ExecutorService worker=(ExecutorService)field(bridge,"inputExecutor");
        try{worker.submit(()->{}).get(5,TimeUnit.SECONDS);waitForIdleSync();
            check(writes.contains(true)&&writes.contains(false)&&hides[0]==1,"Existing policy/close path preserved: "+backend);
        }finally{main(()->{
            ((Handler)field(owner.get(),"lifecycleHandler")).removeCallbacksAndMessages(null);
            ((RemoteConnection<?,?>)field(bridge,"connection")).detach();((Handler)field(bridge,"main")).removeCallbacksAndMessages(null);
            rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener)field(bridge,"binderReceivedListener"));
            rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener)field(bridge,"binderDeadListener"));
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener)field(bridge,"permissionListener"));
            for(String name:new String[]{"inputExecutor","bannerExecutor","wifiExecutor","rootBootExecutor","shizukuProviderExecutor"})((ExecutorService)field(bridge,name)).shutdownNow();
            owner.get().getBaseContext().getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
        });}
    }
    private Context geometryContext(int width,int height){
        Context base=getTargetContext();android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new android.content.res.Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}};
        WindowManager manager=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class<?>[]{WindowManager.class},(proxy,method,args)->{
            if(method.getName().equals("getCurrentWindowMetrics")||method.getName().equals("getMaximumWindowMetrics"))return new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED);
            throw new AssertionError("Unexpected window operation: "+method.getName());
        });
        return new ContextWrapper(base){
            @Override public Resources getResources(){return resources;}
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return base.getSharedPreferences("main_widget_fixture_"+name,mode);}
            @Override public Context createDeviceProtectedStorageContext(){return this;}
            @Override public Object getSystemService(String name){return Context.WINDOW_SERVICE.equals(name)?manager:Context.DISPLAY_SERVICE.equals(name)?null:super.getSystemService(name);}
            @Override public android.view.Display getDisplay(){throw new UnsupportedOperationException("Synthetic geometry only");}
        };
    }
    private static final class CaptureLaunch extends Instrumentation {
        final ArrayList<Intent> opened=new ArrayList<>();
        // Framework virtual method: capture only, never dispatch a real activity.
        public ActivityResult execStartActivity(Context who,android.os.IBinder thread,android.os.IBinder token,
                android.app.Activity target,Intent intent,int requestCode,Bundle options){opened.add(intent);return null;}
    }
    private static void verifyText(View view){
        if(view instanceof TextView text&&text.getText().length()>0){
            var layout=text.getLayout();check(layout!=null,"Text has measured layout");
            check(layout.getLineEnd(layout.getLineCount()-1)==text.length()&&layout.getEllipsisCount(layout.getLineCount()-1)==0,"Complete text fits: "+text.getText());
            check(layout.getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom(),
                    "No cropped text height: "+text.getText()+" layout="+layout.getHeight()
                            +" view="+text.getHeight()+" padding="+text.getCompoundPaddingTop()
                            +"/"+text.getCompoundPaddingBottom()+" width="+text.getWidth()+" measuredW="+text.getMeasuredWidth()+" layoutW="+layout.getWidth()+" lines="+layout.getLineCount()+parents(text));
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)verifyText(group.getChildAt(i));
    }
    /** Heights up the tree, so a cropped text says which parent limited it. */
    private static String parents(View view){
        StringBuilder out=new StringBuilder(" parents=");
        for(View v=view;v!=null&&out.length()<400;v=v.getParent() instanceof View p?p:null)
            out.append(v.getClass().getSimpleName()).append(':').append(v.getWidth()).append('x').append(v.getHeight()).append('/').append(v.getMeasuredHeight()).append(' ');
        return out.toString();
    }
    private static WidgetDeckControlPair findPair(View view){if(view instanceof WidgetDeckControlPair pair)return pair;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){var found=findPair(group.getChildAt(i));if(found!=null)return found;}return null;}
    private static int countText(View view,String content){int count=view instanceof TextView text&&content.contentEquals(text.getText())?1:0;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)count+=countText(group.getChildAt(i),content);return count;}
    private static TextView findText(View view,String content){if(view instanceof TextView text&&content.equals(text.getText().toString().replace('\u00a0', ' ')))return text;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){var found=findText(group.getChildAt(i),content);if(found!=null)return found;}return null;}
    private static void layout(View view,int width,int height){view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);}
    private interface Work{void run()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
    private static Object invoke(Object o,String name)throws Exception{Method m=MainActivity.class.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(o);}
    private static Object field(Object o,String name)throws Exception{Class<?> type=o.getClass();while(type!=null){try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(o);}catch(NoSuchFieldException missing){type=type.getSuperclass();}}throw new NoSuchFieldException(name);}
    private static void set(Object o,String name,Object value)throws Exception{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    private static void setFramework(Object o,String name,Object value)throws Exception{
        for(Field f:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(android.app.Activity.class))if(f.getName().equals(name)){f.setAccessible(true);f.set(o,value);return;}
        throw new NoSuchFieldException(name);
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
