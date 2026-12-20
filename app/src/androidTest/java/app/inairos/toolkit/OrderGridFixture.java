package app.inairos.toolkit;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.KeyEvent;
import android.widget.ScrollView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Exercises the visible ordering controls with the ordinary emulator's real window and preference stores. */
final class OrderGridFixture {
    private enum Section {
        MODES("Gesture modes", "gesture-mode-rows", "gesture-mode-", "gesture-", "order-modes"),
        PAGES("Widget pages", "widget-page-rows", "widget-page-", "widget-", "order-pages"),
        SHORTCUTS("Navigation shortcuts", "widget-shortcut-rows", "widget-shortcut-", "widget-shortcut-", "order-shortcuts");
        final String label, grid, row, action, shot;
        Section(String label, String grid, String row, String action, String shot) {
            this.label=label; this.grid=grid; this.row=row; this.action=action; this.shot=shot;
        }
    }

    private static final String[] STORES = {GestureModeSettings.STORE, "widget_navigation", "toolkit_shortcut"};
    private static final String[][] KEYS = {
            {GestureModeSettings.KEY_ORDER, GestureModeSettings.KEY_HIDDEN, GestureModeSettings.KEY_OPTED_IN,
             "widget_page_order", "hidden_widget_pages", "home_widget_page", "android_widget_page_enabled", "time_tools_enabled",
             AppPreferences.CAMERA_PAGE_ENABLED, AppPreferences.WALLPAPER_PAGE_ENABLED, WidgetPageGroups.MIGRATED,
             WidgetPageGroups.POD_SETTINGS_MIGRATED},
            {"order", "independent", "hidden", WidgetPageGroups.MIGRATED, WidgetPageGroups.POD_SETTINGS_MIGRATED},
            {"window_distance_popup"}
    };
    private final Instrumentation inst;
    private final Context context;
    private final SharedPreferences journal;
    private Activity page;
    private int checks;

    private OrderGridFixture(Instrumentation inst) {
        this.inst=inst;
        context=inst.getTargetContext();
        journal=context.getSharedPreferences("ordergrid_test_restore", Context.MODE_PRIVATE);
    }

    static int run(Instrumentation inst) throws Exception {
        OrderGridFixture test=new OrderGridFixture(inst);
        test.restore();
        test.snapshot();
        try {
            test.seed();
            test.open(GestureModesActivity.class);
            test.capture(Section.MODES);
            test.close();
            test.open(WidgetDeckSettingsActivity.class);
            test.capture(Section.PAGES);
            test.captureRemotePage();
            test.capture(Section.SHORTCUTS);
            test.close();
            test.open(GestureModesActivity.class);
            test.exercise(Section.MODES);
            test.close();
            test.open(WidgetDeckSettingsActivity.class);
            test.exercise(Section.PAGES);
            test.exercise(Section.SHORTCUTS);
        } finally {
            try { test.close(); } finally { test.restore(); }
        }
        return test.checks;
    }

    static int runWidgetOptions(Instrumentation inst) throws Exception {
        OrderGridFixture test=new OrderGridFixture(inst);
        test.restore();test.snapshot();
        try {
            test.check(test.context.getSharedPreferences(STORES[1],0).edit().putBoolean("independent",true).commit(),
                    "Make the navigation shortcuts section available for its help dialog");
            test.open(WidgetDeckSettingsActivity.class);
            return WidgetOptions872Fixture.run(inst,test.page);
        } finally {try {test.close();} finally {test.restore();}}
    }

    static int runVisibilityFilter(Instrumentation inst) throws Exception {
        OrderGridFixture test=new OrderGridFixture(inst);
        test.restore();test.snapshot();
        try {
            test.seed();
            test.check(AppPreferences.setWidgetPageEnabled(test.context,AppPreferences.WidgetPage.WALLPAPER,false),
                    "Seed a hidden widget page and navigation shortcut");
            test.check(GestureModeSettings.setShown(test.context,GestureModeOrder.ordinalOf("DRAW"),false),"Seed a hidden gesture mode");
            test.open(WidgetDeckSettingsActivity.class);
            test.checks+=VisibilityFilter872Fixture.run(inst,test.page,true);
            test.close();
            test.open(GestureModesActivity.class);
            test.checks+=VisibilityFilter872Fixture.run(inst,test.page,false);
        } finally {try {test.close();} finally {test.restore();}}
        return test.checks;
    }

    static int runWidgetGear(Instrumentation inst) throws Exception {
        OrderGridFixture test=new OrderGridFixture(inst);
        test.restore();test.snapshot();
        try{
            test.seed();test.open(WidgetDeckSettingsActivity.class);
            test.captureRemotePage();
            test.ui(()->{
                WidgetPageRow row=test.tag(Section.PAGES.row+WidgetPages.REMOTE_CONTROLS);
                WidgetPageRow clock=test.tag(Section.PAGES.row+AppPreferences.WidgetPage.CLOCK.id);
                boolean tiled=columns(test.tag(Section.PAGES.grid))>1;
                test.titleGear(row,tiled,"Remote Controls");
                if(tiled) {
                    test.tileTitle(Section.PAGES,row,Integer.toString(WidgetPages.REMOTE_CONTROLS));
                    test.tileControls(row,row.rowUp,row.rowDown,"Remote Controls");
                }
                float remoteStarInset=boundsIn(row,row.eye).right-glyphInk(row.favorite,boundsIn(row,row.favorite)).exactCenterX();
                float clockStarInset=boundsIn(clock,clock.eye).right-glyphInk(clock.favorite,boundsIn(clock,clock.favorite)).exactCenterX();
                test.check(Math.abs(remoteStarInset-clockStarInset)<=1.5f,"A settings gear leaves the star aligned with no-gear tiles");
            });
        }finally{
            try{test.close();}finally{test.restore();}
        }
        return test.checks;
    }

    static int runWindowDistance(Instrumentation inst, boolean checkHoldGuide) throws Exception {
        OrderGridFixture test = new OrderGridFixture(inst);
        test.restore();
        test.snapshot();
        try {
            SharedPreferences prefs = test.context.getSharedPreferences(GestureModeSettings.STORE, 0);
            test.check(prefs.edit().remove(GestureModeSettings.KEY_ORDER).remove(GestureModeSettings.KEY_HIDDEN)
                    .remove(GestureModeSettings.KEY_OPTED_IN).commit(), "Stage default gesture visibility");
            test.check(test.context.getSharedPreferences("toolkit_shortcut", 0).edit().remove("window_distance_popup").commit(),
                    "Stage the default popup choice");
            test.open(GestureModesActivity.class);
            test.exerciseWindowDistance(checkHoldGuide);
        } finally {
            try { test.close(); } finally { test.restore(); }
        }
        return test.checks;
    }

    private void exerciseWindowDistance(boolean checkHoldGuide) throws Exception {
        String id = "WINDOW_DISTANCE";
        ui(() -> {
            View distance = tag("gesture-mode-" + id);
            check(distance != null, "Window distance is available in Custom gestures");
            ViewGroup rows = tag("gesture-mode-rows");
            int at = rows.indexOfChild(distance);
            check(at > 0 && at + 1 < rows.getChildCount()
                    && rows.getChildAt(at - 1) == tag("gesture-mode-MEDIA")
                    && rows.getChildAt(at + 1) == tag("gesture-mode-VOLUME"), "Window distance sits between Media and Volume");
            check(hasReadingText(distance, "Shown · #7 in cycle · Multi-window only"),
                    "Window distance is shown by default for Multi-window");
            check(tag("gesture-settings-WINDOW_DISTANCE") != null, "Window distance offers settings for the live distance popup");
            View gear = tag("gesture-settings-WINDOW_DISTANCE");
            gear.requestFocus();
            ScrollView scroll = scrollFor(distance);
            int[] rowAt = new int[2], scrollAt = new int[2];
            distance.getLocationInWindow(rowAt);
            scroll.getLocationInWindow(scrollAt);
            scroll.scrollBy(0, rowAt[1] - scrollAt[1] - (scroll.getHeight() - distance.getHeight()) / 2);
        });
        settle();
        ui(() -> {
            View distance = tag("gesture-mode-WINDOW_DISTANCE");
            Rect visible = new Rect();
            check(distance.getGlobalVisibleRect(visible) && visible.height() >= distance.getHeight() - 1,
                    "The complete Window distance card is visible before its screenshot: " + visible + " of " + distance.getHeight());
        });
        saveDistanceScreen("distance873-settings", false);
        float savedDistance = AppPreferences.getPreferredWindowDistance(context);
        int[] savedOrder = GestureModeSettings.fullOrder(context);
        click("gesture-settings-WINDOW_DISTANCE");
        ui(() -> {
            android.widget.Switch popup = liveDistanceSwitch();
            check(popup != null && popup.isShown() && popup.isChecked() && popup.getText().toString().equals("Show live distance popup")
                    && popup.getHeight() >= PodUi.dp(context, 48), "The popup switch starts on");
        });
        saveDistanceScreen("distance873-popup-settings", true);
        ui(() -> {
            android.widget.Switch popup = liveDistanceSwitch();
            popup.performClick();
            check(!popup.isChecked(), "Turn off just the live popup");
            check(popup.getRootView().findViewById(android.R.id.button1).performClick(), "Close Window distance settings");
        });
        settle();
        check(!WindowDistanceFeedbackSettings.enabled(context) && AppPreferences.getPreferredWindowDistance(context) == savedDistance
                && java.util.Arrays.equals(savedOrder, GestureModeSettings.fullOrder(context)) && GestureModeSettings.isShown(context, 8),
                "Disabling feedback preserves gesture order, visibility and preferred distance");
        int[] normal = {0, 1, 2, 3, 4, 5, 6};
        int[] defaultShown = {0, 1, 2, 3, 4, 8, 5, 6};
        check(GestureModeOrder.ordinalOf(id) == 8 && GestureModeIcon.typeFor(8).name().equals(id)
                && java.util.Arrays.equals(GestureModeSettings.cycle(context).shown(), defaultShown),
                "Fresh cycle includes Window distance after Media and keeps all prior IDs");
        check(java.util.Arrays.equals(GestureModeOrder.of(new int[]{8, 8}).shown(), defaultShown)
                && java.util.Arrays.equals(GestureModeOrder.of(null).shown(), defaultShown),
                "Invalid configuration restores the visible defaults");
        GestureModeOrder configured = GestureModeOrder.of(new int[]{8});
        GestureModeOrder nativeOnly = configured.without(8);
        check(nativeOnly.positions() == 1 && nativeOnly.first() == -1 && nativeOnly.last() == -1
                && nativeOnly.fallback(8) == -1 && nativeOnly.step(-1, 1) == -1 && nativeOnly.step(8, -1) == -1
                && !GestureModeOrder.valid(nativeOnly.shown()) && configured.isShown(8),
                "Single or unknown mode can skip the sole custom option without mutating the saved nonempty cycle");
        click("gesture-eye-WINDOW_DISTANCE");
        click("widget-filter-hidden");
        ui(() -> check(tag("gesture-mode-WINDOW_DISTANCE") != null && tag("gesture-mode-DRAW") != null
                && tag("gesture-mode-MEDIA") == null, "Hidden filter includes both optional modes"));
        click("gesture-eye-WINDOW_DISTANCE");
        check(java.util.Arrays.equals(GestureModeSettings.cycle(context).shown(), defaultShown),
                "Showing Window distance adds it immediately after Media and leaves Draw hidden");
        close();
        open(GestureModesActivity.class);
        click("widget-filter-shown");
        ui(() -> check(hasReadingText(tag("gesture-mode-WINDOW_DISTANCE"), "Shown · #7 in cycle · Multi-window only") && tag("gesture-mode-DRAW") == null,
                "Window distance remains shown after reopening"));
        click("gesture-settings-WINDOW_DISTANCE");
        ui(() -> {
            android.widget.Switch popup = liveDistanceSwitch();
            check(popup != null && !popup.isChecked(), "Popup remains off when the gesture is shown and the page reopens");
            popup.performClick();
            check(popup.isChecked(), "Re-enable just the live popup");
            check(popup.getRootView().findViewById(android.R.id.button1).performClick(), "Finish the popup settings");
        });
        settle();
        check(WindowDistanceFeedbackSettings.enabled(context) && GestureModeSettings.isShown(context, 8)
                && AppPreferences.getPreferredWindowDistance(context) == savedDistance, "Changing the popup preserves an enabled gesture");
        click("gesture-eye-WINDOW_DISTANCE");
        check(java.util.Arrays.equals(GestureModeSettings.cycle(context).shown(), normal), "Hiding Window distance restores the original cycle");
        close();
        page = inst.startActivitySync(GuideActivity.intentFor(context, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle();
        ui(() -> {
            android.widget.TextView heading = tag("guide-heading");
            check(heading.getText().toString().equals("Window distance") && GuideActivity.sectionFor("VOLUME") == 9
                    && GuideActivity.sectionFor("READER") == 10, "Opening the active mode guide preserves distinct neighboring sections");
            View content = tag("guide-content-scroll");
            check(hasReadingText(content, "Spread two fingers apart on the Pod.") && hasReadingText(content, "Pinch two fingers together on the Pod.")
                    && hasReadingText(content, "Use Multi-window mode on your external display.")
                    && hasReadingText(content, "Your saved preferred distance stays the same.")
                    && hasReadingText(content, "Multi-window only") && hasReadingText(content, "appears in the gesture cycle only in Multi-window.")
                    && hasReadingText(content, "Spread to bring windows closer · Pinch to move them farther away"),
                    "The real guide explains both directions and availability");
            if (checkHoldGuide) {
                check(hasReadingText(content, "Hold both fingers in place after pinching or spreading to keep adjusting.")
                                && hasReadingText(content, "Lift either finger to stop."),
                        "The Window distance guide explains holding to keep adjusting");
            }
        });
        saveDistanceScreen("distance873-guide", false);
        GestureNoticePolicy.Content notice = GestureNoticePolicy.content("mode_window_distance");
        check(notice != null && "Window distance".equals(notice.title())
                && "Spread closer · Pinch farther · Multi-window only".equals(notice.hint()),
                "The compact notice names both directions");
        SafeBitmapText font = SafeBitmapText.get(context);
        check(font.ellipsize(notice.hint(), 626f, 23f, false).equals(notice.hint()),
                "Both compact directions fit the real Android font without truncation");
        byte[] compact = ControllerFeedbackAssets.compactNotice(context, "mode_window_distance");
        check(compact != null && compact.length > 0 && compact.length < CompactGestureNoticePolicy.MAX_PNG,
                "The compact window guide renders within the existing transport size limit");
        try (FileOutputStream out = new FileOutputStream(new File(context.getExternalFilesDir(null), "audit/ordergrid/distance873-compact.png"))) {
            out.write(compact);
        }
        check(GestureNoticePolicy.content(ShortcutReleaseHint.key(id, 3)).held()
                && GestureNoticePolicy.content(GestureNoticePolicy.popupReturnKey(id)).action().equals(id),
                "Held and returning notices retain the Window distance identity");
    }

    private void saveDistanceScreen(String name, boolean dialog) throws Exception {
        var frame = new java.util.concurrent.CountDownLatch(1);
        ui(() -> {
            View decor = dialog ? liveDistanceSwitch().getRootView() : page.getWindow().getDecorView();
            Runnable afterPresent = () -> decor.postOnAnimation(() -> decor.postOnAnimation(frame::countDown));
            if (decor.isHardwareAccelerated()) decor.getViewTreeObserver().registerFrameCommitCallback(afterPresent);
            else afterPresent.run();
            decor.postInvalidateOnAnimation();
        });
        check(frame.await(10, java.util.concurrent.TimeUnit.SECONDS), "Ready to capture " + name);
        saveScreen(name);
    }

    private static android.widget.Switch liveDistanceSwitch() {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            android.widget.Switch popup = window.findViewWithTag("window-distance-live-popup");
            if (popup != null && popup.isShown()) return popup;
        }
        return null;
    }

    private static boolean hasReadingText(View view, String expected) {
        if (view instanceof android.widget.TextView text && text.getText().toString().replace('\u00a0', ' ').contains(expected)) return true;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            if (hasReadingText(group.getChildAt(i), expected)) return true;
        }
        return false;
    }

    private void snapshot() {
        SharedPreferences.Editor edit=journal.edit().clear();
        for(int i=0;i<STORES.length;i++){
            Map<String,?> before=context.getSharedPreferences(STORES[i],0).getAll();
            for(String key:KEYS[i]) if(before.containsKey(key)) write(edit,i+"/"+key,before.get(key));
        }
        check(edit.putInt("stores",STORES.length).putBoolean("ready",true).commit(),"Save the original ordering preferences before changing them");
    }

    private void restore() {
        if(!journal.getBoolean("ready",false)) return;
        Map<String,?> originals=journal.getAll();
        int storeCount = journal.getInt("stores", 2); // Earlier journals saved only the first two stores.
        for(int i=0;i<storeCount;i++){
            SharedPreferences prefs=context.getSharedPreferences(STORES[i],0);
            SharedPreferences.Editor edit=prefs.edit();
            for(String key:KEYS[i]) write(edit,key,originals.get(i+"/"+key));
            check(edit.commit(),"Restore "+STORES[i]);
            Map<String,?> restored=prefs.getAll();
            for(String key:KEYS[i]) check(Objects.equals(restored.get(key),originals.get(i+"/"+key)), "Restore "+key);
        }
        check(journal.edit().clear().commit(),"Clear the completed recovery journal");
    }

    private static void write(SharedPreferences.Editor edit,String key,Object value) {
        if(value==null) edit.remove(key);
        else if(value instanceof String text) edit.putString(key,text);
        else if(value instanceof Boolean flag) edit.putBoolean(key,flag);
        else if(value instanceof Integer number) edit.putInt(key,number);
        else if(value instanceof Set<?> list){
            Set<String> copy=new HashSet<>();
            for(Object item:list) copy.add((String)item);
            edit.putStringSet(key,copy);
        } else throw new AssertionError("Unexpected preference type for "+key);
    }

    private void seed(){
        check(GestureModeSettings.resetOrder(context)&&GestureModeSettings.showAll(context),"Prepare shown gesture modes");
        check(WidgetNavigationSettings.resetPageOrder(context)&&WidgetNavigationSettings.showAllPages(context),"Prepare shown widget pages");
        check(context.getSharedPreferences(STORES[1],0).edit().putBoolean("independent",true).remove("order").remove("hidden").commit(),
                "Prepare independent navigation shortcuts");
        check(WidgetNavigationSettings.resetShortcutOrder(context)&&WidgetNavigationSettings.showAllShortcuts(context),
                "Prepare shown shortcuts");
    }

    private void open(Class<? extends Activity> type){
        inst.setInTouchMode(false);
        page=inst.startActivitySync(new Intent(context,type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle();
    }

    private void close(){
        if(page!=null && !page.isFinishing()) ui(page::finish);
        inst.waitForIdleSync();
        page=null;
    }

    private void ui(Runnable work){
        Throwable[] failure={null};
        inst.runOnMainSync(()->{try{work.run();}catch(Throwable e){failure[0]=e;}});
        if(failure[0]!=null) throw new AssertionError("Order grid UI: "+failure[0].getMessage(),failure[0]);
    }

    private void settle(){inst.waitForIdleSync();SystemClock.sleep(120);inst.waitForIdleSync();}
    private <T extends View> T tag(String name){return page.getWindow().getDecorView().findViewWithTag(name);}

    private List<String> ids(Section section){
        List<String> result=new ArrayList<>();
        if(section==Section.MODES){
            result.add("NATIVE");
            for(int mode:GestureModeSettings.fullOrder(context)) result.add(GestureModeOrder.NAMES[mode]);
        } else if(section==Section.PAGES){
            for(AppPreferences.WidgetPage item:AppPreferences.getWidgetPageOrder(context)) result.add(Integer.toString(item.id));
        } else {
            for(int id:WidgetNavigationSettings.snapshot(context).shortcuts) if(id!=WidgetPages.SHORTCUTS) result.add(Integer.toString(id));
        }
        return result;
    }

    private static int columns(ViewGroup grid){
        int first=grid.getChildAt(0).getTop(), n=0;
        while(n<grid.getChildCount()&&grid.getChildAt(n).getTop()==first)n++;
        return n;
    }

    private int expectedColumns(){
        int width=page.getWindow().getDecorView().getWidth();
        if(width==810)return 1;
        if(width==1440)return 2;
        if(width==1920)return 3;
        throw new AssertionError("Expected an 810, 1440 or 1920 px QA window, got "+width);
    }

    private void capture(Section section) throws Exception {
        ui(()->{
            ViewGroup grid=tag(section.grid);
            View first=grid.getChildAt(0);
            if(section==Section.SHORTCUTS){
                View heading=tag("widget-shortcut-section");
                ScrollView scroll=scrollFor(heading);
                int[] headingAt=new int[2],scrollAt=new int[2];
                heading.getLocationInWindow(headingAt);scroll.getLocationInWindow(scrollAt);
                scroll.scrollBy(0,headingAt[1]-scrollAt[1]-scroll.getPaddingTop());
            }else first.requestRectangleOnScreen(new Rect(0,0,first.getWidth(),first.getHeight()),true);
        });
        settle();
        saveScreen(section.shot);
        ui(()->{
            ViewGroup grid=tag(section.grid);
            int count=grid.getChildCount(), cols=columns(grid), height=grid.getHeight();
            ScrollView scroll=scrollFor(grid);
            int range=scroll.getChildCount()==0 ? 0 : Math.max(0,scroll.getChildAt(0).getHeight()
                    -(scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom()));
            int one=grid.getPaddingTop()+grid.getPaddingBottom();
            int full=grid.getWidth()-grid.getPaddingLeft()-grid.getPaddingRight();
            for(int i=0;i<count;i++){
                View child=grid.getChildAt(i);
                int width=child.getMeasuredWidth();
                child.measure(View.MeasureSpec.makeMeasureSpec(full,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                one+=child.getMeasuredHeight();
                child.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            }
            grid.requestLayout();
            Bundle info=new Bundle();
            info.putString("order_grid",section.name()+" width="+grid.getWidth()+" columns="+cols+" rows="+((count+cols-1)/cols)
                    +" items="+count+" height="+height+" single_column_items_height="+one+" scroll_range="+range);
            inst.sendStatus(0,info);
            if(cols>1) check(height<one,section.label+" uses less vertical space than these same items in one column");
        });
        settle();
    }

    private void captureRemotePage() throws Exception {
        ui(()->{
            View row=tag(Section.PAGES.row+WidgetPages.REMOTE_CONTROLS);
            row.requestRectangleOnScreen(new Rect(0,0,row.getWidth(),row.getHeight()),true);
        });
        settle();saveScreen("order-remote");
    }

    private void saveScreen(String name) throws Exception {
        Bitmap image=inst.getUiAutomation().takeScreenshot();
        check(image!=null,"Capture "+name);
        try{
            File dir=new File(context.getExternalFilesDir(null),"audit/ordergrid");
            if(!dir.isDirectory()&&!dir.mkdirs()) throw new AssertionError("Create order grid image directory");
            try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){
                check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Save "+name);
            }
        }finally{image.recycle();}
    }

    private static ScrollView scrollFor(View item){
        for(View v=item;v!=null;v=v.getParent() instanceof View parent?parent:null) if(v instanceof ScrollView scroll)return scroll;
        throw new AssertionError("The arrangement has no scroll viewport");
    }

    private void exercise(Section section){
        ui(()->geometry(section));
        if(section==Section.PAGES&&expectedColumns()>1) reflowWithArrowFocus();
        if(section!=Section.SHORTCUTS) recreateWithFilterFocus(section);
        List<String> initial=ids(section);
        int cols=expectedColumns(), first=section==Section.MODES?1:0;
        if(cols==1){
            move(section,first+1,1);
            move(section,first+2,-1);
            move(section,first+1,-1);
            move(section,first,1);
            move(section,initial.size()-2,1);
            move(section,initial.size()-1,-1);
        }else{
            // Skip Native's unpaired neighbor in a two-column first row and a lone final tile.
            int start=first%cols==cols-1?first+1:first;
            int last=initial.size()-1;
            int end=last%cols==0?last-1:last;
            move(section,start,1);
            move(section,start+1,-1);
            move(section,end-1,1);
            move(section,end,-1);
            moveVertically(section,first,cols);
            moveVertically(section,first+cols,-cols);
        }
        check(initial.equals(ids(section)),section.label+" restores its exact initial order with the reverse moves");
        filter(section,initial.get(first+1));
    }

    private void reflowWithArrowFocus(){
        List<String> before=ids(Section.PAGES);
        int normalColumns=expectedColumns();
        int[] normalWidth=new int[1];
        ui(()->{
            View grid=tag(Section.PAGES.grid);
            normalWidth[0]=grid.getLayoutParams().width;
        });
        try{
            String first=before.get(0);
            focusArrow("widget-row-down-"+first);
            sizePageGrid(PodUi.dp(page,360),1);
            ui(()->{
                check(tag("widget-row-down-"+first)==null,"Single-column page rows detach their vertical arrows");
                check(page.getCurrentFocus()==tag("widget-down-"+first),
                        "Collapsing a focused row-down arrow keeps focus on Later for the same page: "+focusState(page));
            });
            if(normalColumns==3){
                String third=before.get(2);
                sizePageGrid(PodUi.dp(page,650),2);
                focusArrow("widget-row-up-"+third);
                sizePageGrid(normalWidth[0],3);
                ui(()->{
                    arrow(tag("widget-row-up-"+third),false,"page now in the first row");
                    check(page.getCurrentFocus()==tag("widget-row-down-"+third),
                            "Changing from two to three columns keeps focus on the opposite same-page row arrow: "+focusState(page));
                });
            }
        }finally{
            sizePageGrid(normalWidth[0],normalColumns);
        }
        check(before.equals(ids(Section.PAGES)),"Resizing the live grid preserves the saved page order");
    }

    private void focusArrow(String name){
        ui(()->{
            View action=tag(name);
            check(action!=null&&action.isShown()&&action.isEnabled()&&!action.isInTouchMode()
                            &&action.requestFocus()&&page.getCurrentFocus()==action,
                    "Focus attached "+name+" before the grid changes width");
        });
    }

    private void sizePageGrid(int width,int count){
        ui(()->{
            View grid=tag(Section.PAGES.grid);
            ViewGroup.LayoutParams params=grid.getLayoutParams();
            params.width=width;
            grid.setLayoutParams(params);
        });
        settle();
        ui(()->check(columns(tag(Section.PAGES.grid))==count,"The attached page grid lays out "+count+" columns after resize"));
    }

    private void recreateWithFilterFocus(Section section){
        List<String> order=ids(section);
        ui(()->{
            View all=tag("widget-filter-all");
            check(!all.isInTouchMode()&&all.isSelected()&&all.requestFocus(),section.label+" starts in D-pad mode on All");
        });
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        settle();
        ui(()->check(page.getCurrentFocus()==tag("widget-filter-hidden")&&!tag("widget-filter-hidden").isSelected(),
                section.label+" D-pad reaches Hidden while All is selected: "+focusState(page)));
        Activity old=page;
        List<String> trace=new ArrayList<>();
        Application.ActivityLifecycleCallbacks observer=new Application.ActivityLifecycleCallbacks(){
            @Override public void onActivitySaveInstanceState(Activity activity,Bundle state){
                if(activity==old) trace.add("savedTag="+state.getString("order_focus")+" savedFilter="+state.getInt("visibility_filter",-1)
                        +" save="+focusState(activity));
            }
            @Override public void onActivityPostCreated(Activity a,Bundle state){
                if(a!=old&&a.getClass()==old.getClass()){
                    trace.add("createdTag="+(state==null?null:state.getString("order_focus")));
                    a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener(
                            (from,to)->trace.add("focus:"+controlName(from)+"->"+controlName(to)));
                }
            }
            @Override public void onActivityPostResumed(Activity a){
                if(a!=old&&a.getClass()==old.getClass()) trace.add("resumed="+focusState(a));
            }
            @Override public void onActivityCreated(Activity a,Bundle b){}
            @Override public void onActivityStarted(Activity a){}
            @Override public void onActivityResumed(Activity a){}
            @Override public void onActivityPaused(Activity a){}
            @Override public void onActivityStopped(Activity a){}
            @Override public void onActivityDestroyed(Activity a){}
        };
        ui(()->{trace.add("before="+focusState(old));old.getApplication().registerActivityLifecycleCallbacks(observer);});
        Instrumentation.ActivityMonitor monitor=inst.addMonitor(old.getClass().getName(),null,false);
        try {
            ui(old::recreate);
            Activity replacement=inst.waitForMonitorWithTimeout(monitor,7000);
            check(replacement!=null&&replacement!=old,section.label+" reopens in a new activity instance");
            page=replacement;
            boolean[] ready={false};
            long until=SystemClock.uptimeMillis()+3000;
            do{
                settle();
                ui(()->ready[0]=page.hasWindowFocus()&&page.getWindow().getDecorView().isLaidOut());
            }while(!ready[0]&&SystemClock.uptimeMillis()<until);
            ui(()->{
                List<String> actualOrder=ids(section);
                String detail=String.join(" | ",trace)+" | after="+focusState(page)
                        +" | orderExpected="+order+" orderActual="+actualOrder;
                Bundle status=new Bundle();status.putString("order_focus",section.name()+" "+detail);inst.sendStatus(0,status);
                check(ready[0]&&tag("widget-filter-all").isSelected()&&!tag("widget-filter-hidden").isSelected()
                                &&page.getCurrentFocus()==tag("widget-filter-hidden")&&order.equals(actualOrder),
                        section.label+" restores the focused unselected filter, selected filter and order after recreation: "+detail);
            });
        } finally {
            inst.removeMonitor(monitor);
            ui(()->old.getApplication().unregisterActivityLifecycleCallbacks(observer));
        }
    }

    private static String focusState(Activity page){
        View root=page.getWindow().getDecorView();
        String selection="none";
        for(String name:List.of("all","shown","hidden")){
            View tab=root.findViewWithTag("widget-filter-"+name);
            if(tab!=null&&tab.isSelected())selection=name;
        }
        return controlName(page.getCurrentFocus())+"/selected="+selection+"/touch="+root.isInTouchMode()+"/window="+page.hasWindowFocus();
    }

    private static String controlName(View view){return view==null?"none":view.getClass().getSimpleName()+"["+view.getTag()+"]";}

    private void geometry(Section section){
        ViewGroup grid=tag(section.grid);
        List<String> expected=ids(section);
        int cols=expectedColumns();
        check(columns(grid)==cols,section.label+" use "+cols+" columns at this window width");
        check(grid.getChildCount()==expected.size(),"Every "+section.label+" item has a cell");
        android.view.accessibility.AccessibilityNodeInfo.CollectionInfo collection=grid.createAccessibilityNodeInfo().getCollectionInfo();
        check(collection!=null&&collection.getColumnCount()==cols
                        &&collection.getRowCount()==(expected.size()+cols-1)/cols,
                section.label+" exposes its displayed grid dimensions to accessibility");
        for(int i=0;i<expected.size();i++){
            View cell=grid.getChildAt(i);
            check((section.row+expected.get(i)).equals(cell.getTag()),section.label+" follows the saved order at "+i);
            check(cell.getWidth()>0&&cell.getLeft()>=0&&cell.getRight()<=grid.getWidth(),section.label+" fits cell "+i);
            if(i>=cols)check(cell.getTop()>=grid.getChildAt(i-cols).getBottom(),section.label+" starts the next row below the preceding one");
            if(i%cols>0){
                View previous=grid.getChildAt(i-1);
                check(previous.getTop()==cell.getTop()&&previous.getRight()<=cell.getLeft(),section.label+" advances left to right");
            }
            String id=expected.get(i);
            WidgetPageRow row=(WidgetPageRow)cell;
            boolean nativeMode=section==Section.MODES&&i==0;
            if(section==Section.MODES)modeIdentity(row,nativeMode);
            if(cols>1&&!nativeMode)tileTitle(section,row,id);
            View rowUp=tag(section.action+"row-up-"+id), rowDown=tag(section.action+"row-down-"+id);
            if(section==Section.MODES&&i==0){
                check(!row.up.isShown()&&!row.down.isShown()&&!row.eye.isShown()
                                &&(rowUp==null||!rowUp.isShown())&&(rowDown==null||!rowDown.isShown()),
                        "Native Air Mouse is first and fixed");
                continue;
            }
            int first=section==Section.MODES?1:0;
            String item=section.label+" "+id;
            if(cols==1&&row.settings!=null)titleGear(row,false,item);
            boolean earlier=i>first&&(cols==1||grid.getChildAt(i-1).getTop()==cell.getTop());
            boolean later=i+1<expected.size()&&(cols==1||grid.getChildAt(i+1).getTop()==cell.getTop());
            arrow(row.up,earlier,item+" earlier");
            arrow(row.down,later,item+" later");
            if(cols>1){
                if(!earlier)noHorizontalClick(row.up,item+" toward the left edge or fixed Native tile");
                if(!later)noHorizontalClick(row.down,item+" past the last movable tile in its row");
            }
            arrow(rowUp,cols>1&&i-cols>=first,item+" row up");
            arrow(rowDown,cols>1&&i+cols<expected.size(),item+" row down");
            touchTarget(row.eye,item+" visibility");
            if(section==Section.PAGES)touchTarget(row.favorite,item+" preferred");
            if(cols>1){
                tileControls(row,rowUp,rowDown,item);
                if(i%cols>0){
                    WidgetPageRow previous=(WidgetPageRow)grid.getChildAt(i-1);
                    View left=previous.up.isShown()?previous.up:previous.down;
                    View right=row.up.isShown()?row.up:row.down;
                    if(left.isShown()&&right.isShown()){
                        int leftY=boundsIn(previous,left).centerY(), rightY=boundsIn(row,right).centerY();
                        check(Math.abs(leftY-rightY)<=2,item+" aligns its move row with its neighbor: "+leftY+" vs "+rightY);
                    }
                }
            }
        }
    }

    private void modeIdentity(WidgetPageRow row,boolean fixed){
        if(fixed)check(row.state.getText().toString().replace('\u00a0',' ').equals("Always available · First in cycle"),
                "Native Air Mouse explains availability and its fixed cycle position");
        Rect title=boundsIn(row,row.name),state=boundsIn(row,row.state);
        check(row.modeIcon!=null&&row.modeIcon.isShown()&&row.name.getCompoundPaddingLeft()==0
                        &&title.left==state.left,"Gesture mode title and status start at the same text edge");
        Rect icon=boundsIn(row,row.modeIcon);
        check(icon.right<title.left&&icon.width()>0,"Gesture mode artwork has its own leading column");
        if(!fixed)return;
        Rect group=new Rect(icon);group.union(boundsIn(row,row.nameTarget));
        check(Math.abs(group.exactCenterX()-row.getWidth()/2f)<=2&&Math.abs(group.exactCenterY()-row.getHeight()/2f)<=2,
                "Native Air Mouse centers its icon and left-aligned labels together ("+group+" in "+row.getWidth()+"x"+row.getHeight()+")");
        check(row.name.getCurrentTextColor()==PodUi.TEXT&&row.state.getCurrentTextColor()==PodUi.SECONDARY
                        &&row.nameTarget.getContentDescription().toString().contains("Always available"),
                "Fixed mode keeps its ordinary title contrast and an accessible status");
        Bitmap image=Bitmap.createBitmap(row.modeIcon.getWidth(),row.modeIcon.getHeight(),Bitmap.Config.ARGB_8888);
        try{
            row.modeIcon.draw(new android.graphics.Canvas(image));
            int grey=0;
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
                int pixel=image.getPixel(x,y);
                if(android.graphics.Color.alpha(pixel)>220&&Math.abs(android.graphics.Color.red(pixel)-android.graphics.Color.red(PodUi.SECONDARY))<=2)grey++;
            }
            check(grey>0,"Fixed mode artwork paints the muted secondary color");
        }finally{image.recycle();}
    }

    private void tileTitle(Section section,WidgetPageRow row,String id){
        Rect name=boundsIn(row,row.name);
        int inset=PodUi.dp(page,13);
        boolean aligned=Math.abs(name.top-inset)<=1;
        check(aligned,section.label+" "+id+" keeps the Wallpaper title inset ("
                +name.top+" vs "+inset+" px)"+(aligned?"":titleGeometry(row)));
        if(section!=Section.PAGES)return;
        WidgetPageRow wallpaper=tag(section.row+WidgetPages.WALLPAPER);
        int baseline=name.top+row.name.getBaseline();
        int wallpaperBaseline=boundsIn(wallpaper,wallpaper.name).top+wallpaper.name.getBaseline();
        check(Math.abs(baseline-wallpaperBaseline)<=1,section.label+" "+id
                +" aligns its first title baseline with Wallpaper ("+baseline+" vs "+wallpaperBaseline+" px)");
        if(!id.equals(Integer.toString(WidgetPages.REMOTE_CONTROLS))
                ||page.getWindow().getDecorView().getWidth()!=1440
                ||Math.abs(page.getResources().getConfiguration().fontScale-1f)>.01f)return;
        android.text.Layout layout=row.name.getLayout();
        CharSequence text=row.name.getText();
        float desired=android.text.Layout.getDesiredWidth(text,row.name.getPaint());
        int room=row.name.getWidth()-row.name.getCompoundPaddingLeft()-row.name.getCompoundPaddingRight();
        check(text.toString().replace('\u00a0',' ').equals("Remote Controls")&&layout!=null
                        &&layout.getLineCount()==1&&layout.getEllipsisCount(0)==0&&layout.getLineEnd(0)==text.length(),
                "Remote Controls fits in one complete tile title line at 1440 (room="+room
                        +" px, desired="+desired+" px, lines="+row.name.getLineCount()+")");
        Rect original=new Rect(row.getLeft(),row.getTop(),row.getRight(),row.getBottom());
        int exact=View.MeasureSpec.EXACTLY,free=View.MeasureSpec.UNSPECIFIED;
        float originalTextSize=row.name.getTextSize();
        try{
            row.measure(View.MeasureSpec.makeMeasureSpec(413,exact),View.MeasureSpec.makeMeasureSpec(0,free));
            row.layout(0,0,413,row.getMeasuredHeight());
            check(row.name.getLineCount()==1&&row.name.getLayout().getEllipsisCount(0)==0,
                    "Remote Controls fits the photographed 413px Landscape tile (room="+row.name.getWidth()+", desired="+desired+")");
            titleGear(row,true,"413px Remote Controls");
            row.name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,originalTextSize*1.5f);
            row.measure(View.MeasureSpec.makeMeasureSpec(413,exact),View.MeasureSpec.makeMeasureSpec(0,free));
            row.layout(0,0,413,row.getMeasuredHeight());
            android.text.Layout enlarged=row.name.getLayout();int last=enlarged.getLineCount()-1;
            check(last>=1&&enlarged.getEllipsisCount(last)==0&&enlarged.getLineEnd(last)==row.name.length(),
                    "A larger tile title wraps naturally without losing the final word");
            titleGear(row,true,"413px Remote Controls with 150% title text");
        }finally{
            row.name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,originalTextSize);
            row.measure(View.MeasureSpec.makeMeasureSpec(original.width(),exact),View.MeasureSpec.makeMeasureSpec(original.height(),exact));
            row.layout(original.left,original.top,original.right,original.bottom);
            row.requestLayout();
        }
    }

    private static String titleGeometry(WidgetPageRow row){
        StringBuilder details=new StringBuilder(" tile scale=").append(PodUi.scale(row.getContext()));
        for(View v=row.name;v!=row;v=(View)v.getParent()){
            details.append(' ').append(v.getClass().getSimpleName()).append("(top=").append(v.getTop())
                    .append(",scroll=").append(v.getScrollY()).append(",height=").append(v.getHeight())
                    .append(",measured=").append(v.getMeasuredHeight());
            if(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams p)details.append(",margin=").append(p.topMargin);
            details.append(')');
        }
        return details.toString();
    }

    private void arrow(View action,boolean available,String label){
        if(!available){
            check(action==null||(!action.isShown()&&!action.isEnabled()&&!action.isFocusable()&&!action.isClickable()),
                    "Hide unavailable "+label+" arrow from sight, focus and clicks");
            return;
        }
        touchTarget(action,label);
        check(action.isEnabled()&&action.isFocusable()&&action.isClickable(),label+" arrow can receive input");
    }

    private void noHorizontalClick(View action,String label){
        check(!action.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,null),
                label+" offers no accessibility click");
    }

    private void touchTarget(View action,String label){
        int minimum=PodUi.dp(page,48)-1;
        check(action!=null&&action.isShown()&&action.getWidth()>=minimum&&action.getHeight()>=minimum,
                label+" has a visible 48-unit target");
    }

    private static Rect boundsIn(View parent,View child){
        // Measure the square touch slots. The horizontal arrow artwork rotates about its slot center.
        Rect result=new Rect(0,0,child.getWidth(),child.getHeight());
        for(View current=child;current!=parent;){
            View ancestor=(View)current.getParent();
            result.offset(current.getLeft()-ancestor.getScrollX(),current.getTop()-ancestor.getScrollY());
            current=ancestor;
        }
        return result;
    }

    private void titleGear(WidgetPageRow row,boolean tiled,String item){
        View gear=row.settings;
        check(gear!=null&&gear.getParent()==row.name.getParent(),"Settings gear follows the widget title");
        Rect slot=boundsIn(row,gear),name=boundsIn(row,row.name);
        int minimum=PodUi.dp(page,48)-1;
        check(gear.isShown()&&gear.isEnabled()&&gear.isFocusable()&&gear.isClickable()
                        &&gear.getContentDescription()!=null&&!row.name.isClickable()
                        &&slot.width()>=minimum&&slot.height()>0&&(!tiled||slot.height()>=minimum)
                        &&slot.left>=0&&slot.right<=row.getWidth()&&slot.top>=0&&slot.bottom<=row.getHeight()
                        &&!Rect.intersects(slot,boundsIn(row,row.favorite))&&!Rect.intersects(slot,boundsIn(row,row.eye)),
                item+" keeps a separate settings target inside the row and clear of the star and eye: "+slot);
        android.text.Layout lines=row.name.getLayout();
        check(lines!=null&&lines.getLineCount()>0,item+" has a laid-out widget name");
        int last=lines.getLineCount()-1;
        boolean rtl=row.name.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;
        float lineOrigin=name.left+row.name.getCompoundPaddingLeft()-row.name.getScrollX();
        float lineEnd=lineOrigin+(rtl?lines.getLineLeft(last):lines.getLineRight(last));
        float lineCenter=name.top+row.name.getBaseline()-lines.getLineBaseline(0)-row.name.getScrollY()
                +(lines.getLineTop(last)+lines.getLineBottom(last))/2f;
        Rect ink=glyphInk(gear,slot);
        float gap=rtl?lineEnd-ink.right:ink.left-lineEnd;
        float twoSpaces=row.name.getPaint().measureText("  ");
        check(Math.abs(gap-twoSpaces)<=2,item+" paints its gear two title-font spaces after the last line: "
                +"gap="+gap+" expected="+twoSpaces+" titleEnd="+lineEnd+" gear="+ink);
        check(Math.abs(ink.exactCenterY()-lineCenter)<=2,item+" centers its gear on the last title line: "
                +"line="+last+" center="+lineCenter+" gear="+ink);
    }

    private void tileControls(WidgetPageRow row,View rowUp,View rowDown,String item){
        Rect eye=boundsIn(row,row.eye);
        Rect star=row.favorite.isShown()?boundsIn(row,row.favorite):null;
        int middle=row.getWidth()/2, inset=PodUi.dp(row.getContext(),24);
        int rightmost=star==null?eye.right:Math.max(eye.right,star.right);
        check(eye.centerX()>middle&&eye.top>=0&&eye.top<=inset&&rightmost<=row.getWidth()
                        &&row.getWidth()-rightmost<=inset,item+" has its visibility controls at the upper right");
        Rect eyeInk=glyphInk(row.eye,eye), endSlot=boundsIn(row,row.down);
        check(endSlot.width()>=PodUi.dp(page,48)-1&&Math.abs(eyeInk.exactCenterX()-endSlot.exactCenterX())<=1.5f,
                item+" centers its eye over the reserved right-arrow slot ("+eyeInk.exactCenterX()+" vs "+endSlot.exactCenterX()+")");
        if(row.down.isShown()){
            Rect arrowInk=glyphInk(row.down,endSlot);
            check(Math.abs(eyeInk.exactCenterX()-arrowInk.exactCenterX())<=1.5f,item+" aligns its visible eye and right-arrow ink");
        }
        if(star!=null){
            check(star.centerX()>middle&&Math.abs(star.centerY()-eye.centerY())<=2
                    &&!Rect.intersects(star,eye),item+" keeps its star and eye beside each other");
            Rect starInk=glyphInk(row.favorite,star);
            int gap=star.left<eye.left?eyeInk.left-starInk.right:starInk.left-eyeInk.right;
            float space=row.name.getPaint().measureText(" ");
            boolean cog=row.settings!=null;
            int edgeInset=row.favorite.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?starInk.left-star.left:star.right-starInk.right;
            check(Math.abs(edgeInset-space)<=2,item+" keeps the star one name-font space inside its trailing target edge: "
                    +edgeInset+" expected="+space);
            if(cog){
                titleGear(row,true,item);
                Rect gear=boundsIn(row,row.settings);
                if(row.preview.isShown()){
                    Rect link=boundsIn(row,row.preview);
                    check(row.preview.getLineCount()==1&&row.preview.getLayout().getEllipsisCount(0)==0
                                    &&!Rect.intersects(link,gear)&&!Rect.intersects(link,star)&&!Rect.intersects(link,eye)
                                    &&link.left>=0&&link.right<=row.getWidth()&&row.preview.isClickable(),
                            item+" shows a complete Preview link with its own target below the controls");
                }
            }
            check(gap>=2*space+PodUi.dp(page,4),item+" leaves more than two name-font spaces between the star and eye ("
                    +gap+" vs "+(2*space)+" px)");
        }
        View[] directions={row.up,rowUp,rowDown,row.down};
        Rect previous=null, up=null, down=null;
        for(int i=0;i<directions.length;i++){
            View button=directions[i];
            if(button==null||!button.isShown())continue;
            Rect r=boundsIn(row,button);
            check(r.left>=0&&r.right<=row.getWidth()&&r.top>=eye.bottom-1
                            &&r.bottom<=row.getHeight()&&row.getHeight()-r.bottom<=inset,
                    item+" keeps "+button.getTag()+" in the lower row: slot="+r+" tile="+row.getWidth()+"x"
                            +row.getHeight()+" eye="+eye+" maxInset="+inset);
            if(previous!=null)check(previous.right<=r.left+1&&Math.abs(previous.centerY()-r.centerY())<=2,
                    item+" places the move targets in left, up, down, right order without overlap");
            if(i==0)check(r.left<=inset&&r.centerX()<middle,item+" anchors earlier at the lower left");
            if(i==3)check(row.getWidth()-r.right<=inset&&r.centerX()>middle,item+" anchors later at the lower right");
            if(i==1||i==2)check(Math.abs(r.centerX()-middle)<=r.width()/2+PodUi.dp(row.getContext(),12),
                    item+" keeps its same-column move targets centered");
            if(i==1)up=r;
            if(i==2)down=r;
            previous=r;
        }
        if(up!=null||down!=null){
            Rect first=up!=null?up:down, last=down!=null?down:up;
            float center=(first.left+last.right)/2f, tileCenter=row.getWidth()/2f;
            String arrows=up==null?"its lone down arrow":down==null?"its lone up arrow":"its up/down pair";
            check(Math.abs(center-tileCenter)<=1.5f,item+" centers "+arrows+" in the tile ("
                    +center+" vs "+tileCenter+")");
        }
    }

    private static Rect glyphInk(View glyph,Rect slot){
        Bitmap ink=Bitmap.createBitmap(glyph.getWidth(),glyph.getHeight(),Bitmap.Config.ARGB_8888);
        try{
            android.graphics.Canvas canvas=new android.graphics.Canvas(ink);
            canvas.concat(glyph.getMatrix());
            glyph.draw(canvas);
            Rect bounds=new Rect();
            for(int y=0;y<ink.getHeight();y++)for(int x=0;x<ink.getWidth();x++){
                if(android.graphics.Color.alpha(ink.getPixel(x,y))>=80)bounds.union(x,y,x+1,y+1);
            }
            if(bounds.isEmpty())throw new AssertionError("Missing visible glyph ink on "+glyph.getTag());
            bounds.offset(slot.left,slot.top);
            return bounds;
        }finally{ink.recycle();}
    }

    private void move(Section section,int at,int direction){
        List<String> expected=new ArrayList<>(ids(section));
        String id=expected.get(at), action=direction>0?"down":"up", opposite=direction>0?"up":"down";
        String tag=section.action+action+"-"+id;
        ui(()->{
            ViewGroup grid=tag(section.grid);
            if(expectedColumns()>1)check(grid.getChildAt(at).getTop()==grid.getChildAt(at+direction).getTop(),
                    section.label+" horizontal control exchanges two cells in the same rendered row");
            View arrow=tag(tag);
            check(arrow.isEnabled()&&arrow.isFocusable()&&arrow.requestFocus(),section.label+" focuses "+tag);
            check(arrow.performClick(),section.label+" invokes the real move action");
        });
        settle();
        Collections.swap(expected,at,at+direction);
        check(expected.equals(ids(section)),section.label+" persists only the requested adjacent swap");
        ui(()->{
            ViewGroup grid=tag(section.grid);
            View moved=grid.getChildAt(at+direction);
            check((section.row+id).equals(moved.getTag()),section.label+" displays the moved item at its saved position");
            int first=section==Section.MODES?1:0;
            int following=at+2*direction;
            boolean canContinue=following>=first&&following<expected.size()
                    &&(expectedColumns()==1||grid.getChildAt(following).getTop()==moved.getTop());
            String focus=section.action+(canContinue?action:opposite)+"-"+id;
            check(page.getCurrentFocus()==tag(focus),section.label+" keeps keyboard focus on "+focus);
        });
    }

    private void moveVertically(Section section,int at,int offset){
        List<String> expected=new ArrayList<>(ids(section));
        String id=expected.get(at), control=offset>0?"row-down-":"row-up-";
        String name=section.action+control+id;
        int sentinel=section==Section.SHORTCUTS?shortcutSentinel():-1;
        ui(()->{
            View button=tag(name);
            check(button!=null&&button.isShown()&&button.requestFocus()&&button.performClick(),
                    section.label+" invokes "+name);
        });
        settle();
        Collections.swap(expected,at,at+offset);
        check(expected.equals(ids(section)),section.label+" swaps only the two cards in the same column");
        if(section==Section.SHORTCUTS)check(sentinel>=0&&shortcutSentinel()==sentinel,
                "Same-column shortcut swap preserves the saved navigation sentinel slot");
        ui(()->{
            ViewGroup grid=tag(section.grid);
            for(int i=0;i<expected.size();i++)check((section.row+expected.get(i)).equals(grid.getChildAt(i).getTag()),
                    section.label+" displays the exact saved positions after "+name);
            ViewGroup moved=(ViewGroup)grid.getChildAt(at+offset);
            View focused=page.getCurrentFocus(), same=tag(name);
            String other=offset>0?"row-up-":"row-down-";
            View opposite=tag(section.action+other+id);
            View preferred=same!=null&&same.isShown()?same:opposite;
            check(focused!=null&&focused.isShown()&&focused.isEnabled()&&moved.findFocus()==focused
                            &&(preferred==null||!preferred.isShown()||preferred==focused),
                    section.label+" keeps focus on the moved card's available direction");
        });
    }

    private int shortcutSentinel(){
        int[] order=WidgetNavigationSettings.snapshot(context).shortcuts;
        for(int i=0;i<order.length;i++)if(order[i]==WidgetPages.SHORTCUTS)return i;
        return -1;
    }

    private void filter(Section section,String id){
        List<String> before=ids(section);
        click(section.action+"eye-"+id);
        click("widget-filter-shown");
        ui(()->{
            check(tag(section.row+id)==null,section.label+" removes the hidden item from Shown");
            checkLocked(section);
        });
        click("widget-filter-hidden");
        ui(()->{
            check(tag(section.row+id)!=null,section.label+" includes the hidden item under Hidden");
            checkLocked(section);
        });
        click("widget-filter-all");
        click(section.action+"eye-"+id);
        check(before.equals(ids(section)),section.label+" visibility filters preserve order");
    }

    private void checkLocked(Section section){
        ViewGroup grid=tag(section.grid);
        int count=0;
        for(int i=0;i<grid.getChildCount();i++){
            WidgetPageRow row=(WidgetPageRow)grid.getChildAt(i);
            String rowTag=(String)row.getTag();
            if("gesture-mode-NATIVE".equals(rowTag))continue;
            String id=rowTag.substring(section.row.length());
            arrow(row.up,false,section.label+" filtered earlier");
            arrow(row.down,false,section.label+" filtered later");
            arrow(tag(section.action+"row-up-"+id),false,section.label+" filtered row up");
            arrow(tag(section.action+"row-down-"+id),false,section.label+" filtered row down");
            count++;
        }
        check(count>0,section.label+" checks at least one filtered item");
    }

    private void click(String name){
        ui(()->{View view=tag(name);check(view!=null&&view.isEnabled()&&view.performClick(),"Use "+name);});
        settle();
    }
    private void check(boolean value,String message){if(!value)throw new AssertionError(message);checks++;}
}
