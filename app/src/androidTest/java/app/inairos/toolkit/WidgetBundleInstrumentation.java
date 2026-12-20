package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Guarded synthetic bundle tests. No debugging toggle/pair, real settings, sensor or raw-input reader. */
public final class WidgetBundleInstrumentation extends Instrumentation {
    private Context fixture;
    private String stage="setup";
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required before fixtures");
        AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{verify();}catch(Throwable t){failure.set(t);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
        actualHoldTest();
        result.putString("result","PASS: two independent orders/mode switches, stale/invalid requests, hide/show/recoverability, contextual hold release and scroll/modal ownership, min/max/tap/cancel volume steps, scoped awake policy, transparent circle/opaque black QR pixels, notice separation and scaled layouts");finish(-1,result);
    }catch(Throwable error){Throwable cause=error.getCause()==null?error:error.getCause();result.putString("result","FAIL at "+stage+": "+cause+" "+Arrays.toString(cause.getStackTrace()));finish(0,result);}}
    private void verify()throws Exception{
        fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("widget_bundle_fixture_"+name,mode);}
        };
        for(String name:new String[]{"inair_os_toolkit","widget_navigation","widget_display"})fixture.getSharedPreferences(name,0).edit().clear().commit();
        // AppPreferences' private file name is obtained from code metadata, never real preferences.
        Field f=AppPreferences.class.getDeclaredField("FILE");f.setAccessible(true);
        fixture.getSharedPreferences((String)f.get(null),0).edit().clear().commit();
        stage="policy";policy();stage="awake";awake();stage="screenshots";screenshots();stage="volume";volume();stage="UI";ui();stage="navigation self hide";selfHide();
    }
    private void policy(){
        WidgetNavigationState s=WidgetNavigationSettings.snapshot(fixture);int[] initial=s.enabled.clone();
        check(!s.independent&&Arrays.equals(initial,WidgetPages.defaultVisible()),"Default remains real page order (USB Camera shown)");
        check(WidgetNavigationState.parse(s.wire())!=null,"Canonical wire round trip");
        check(WidgetNavigationState.parse("{}") == null&&WidgetNavigationState.parse(s.wire().replace("\"v\":1","\"v\":2"))==null,"Malformed/version rejected");
        WidgetNavigationMenu actions = new WidgetNavigationMenu();
        actions.show(s,4);
        check(actions.rows.stream().noneMatch(row -> row.action()==WidgetNavigationState.HIDE_SHORTCUT)
                && actions.rows.stream().anyMatch(row -> row.action()==WidgetNavigationMenu.CONFIRM_HIDE),
                "Page order only offers the confirmed page hide");
        String old=s.wire();check(apply(s,1,-1,null),"Switch mode");s=state();check(s.independent&&Arrays.equals(initial,s.enabled),"Switch never reorders pages");
        check(!WidgetNavigationSettings.apply(fixture,old,2,-1,new int[]{4,0}),"Stale mode cannot mutate order");
        int[] buttons=s.buttons();int[] desired=WidgetShortcutOrder.move(buttons,4,0);
        check(apply(s,2,-1,desired),"Independent order accepted");s=state();check(s.buttons()[0]==4&&Arrays.equals(initial,s.enabled),"Only buttons move");
        check(!apply(s,2,-1,new int[]{0,0}),"Duplicate/nonpermutation rejected");
        actions.show(s,4);
        WidgetNavigationMenu.Row hide=actions.rows.stream().filter(row -> row.title().equals("Hide from list")).findFirst().orElseThrow(AssertionError::new);
        check(hide.action()==WidgetNavigationState.HIDE_SHORTCUT && hide.page()==4
                && actions.rows.stream().anyMatch(row -> row.title().equals("Hide widget page…")
                        && row.action()==WidgetNavigationMenu.CONFIRM_HIDE),
                "Shortcuts only separates the list action from confirmed page hiding");
        int[] remembered=s.shortcuts.clone();check(apply(s,hide.action(),hide.page(),null),"Hide from list");s=state();
        check(!WidgetNavigationState.contains(s.buttons(),4)&&WidgetNavigationState.contains(s.enabled,4),"Shortcut hidden, page preserved");
        check(apply(s,5,4,null),"Show shortcut");s=state();check(s.buttons()[0]==4,"Restored at remembered location");
        check(apply(s,4,5,null),"Hide page");s=state();check(!WidgetNavigationState.contains(s.enabled,5),"Actual page hidden");
        check(apply(s,6,5,null),"Show page");s=state();check(Arrays.equals(initial,s.enabled),"Page restores actual order");
        int[] full=s.full.clone();String beforeHide=s.wire();
        check(apply(s,WidgetNavigationState.HIDE_PAGE,WidgetPages.SHORTCUTS,null),"Navigation can hide its page");s=state();
        check(!WidgetNavigationState.contains(s.enabled,WidgetPages.SHORTCUTS)&&Arrays.equals(full,s.full),"Hidden Navigation retains saved page order");
        check(!WidgetNavigationSettings.apply(fixture,beforeHide,WidgetNavigationState.HIDE_PAGE,WidgetPages.SHORTCUTS,null),"Stale self-hide request refused");
        check(apply(s,WidgetNavigationState.SHOW_PAGE,WidgetPages.SHORTCUTS,null),"Navigation can be restored");s=state();
        check(Arrays.equals(initial,s.enabled)&&!apply(s,WidgetNavigationState.HIDE_SHORTCUT,WidgetPages.SHORTCUTS,null),"Restored Navigation keeps order and cannot hide a nonexistent shortcut");
        check(apply(s,1,-1,null),"Return to coupled");s=state();check(!s.independent&&Arrays.equals(initial,s.enabled),"No coupling side effect");
        desired=WidgetShortcutOrder.move(s.enabled,5,0);check(apply(s,2,-1,desired),"Coupled reorder accepted");s=state();
        check(s.enabled[0]==5&&Arrays.equals(remembered,s.shortcuts),"Real order changes, independent order retained");
        check(apply(s,7,-1,null),"Reset current real order");s=state();check(Arrays.equals(initial,s.enabled),"Default restored");
        for(int id:s.enabled)if(id!=0&&id!=8)check(apply(state(),4,id,null),"Hide other page");
        check(!apply(state(),4,0,null),"Last usable page cannot be hidden");
        check(apply(state(),WidgetNavigationState.HIDE_PAGE,WidgetPages.SHORTCUTS,null),"Navigation may hide while only one content page remains");
        check(!apply(state(),WidgetNavigationState.HIDE_PAGE,0,null),"Self-hide cannot bypass the last-page guard");
        check(apply(state(),WidgetNavigationState.SHOW_PAGE,WidgetPages.SHORTCUTS,null),"Restore Navigation with one content page");
        for(int id:initial)if(id!=0&&id!=8)apply(state(),6,id,null);
        apply(state(),1,-1,null);
        for(int id:state().buttons())check(apply(state(),3,id,null),"All shortcuts may be hidden");
        check(state().buttons().length==0&&state().enabled.length==initial.length,"Empty button list keeps all pages");
        for(int id:state().enabled)if(id!=8)apply(state(),5,id,null);
        apply(state(),1,-1,null);
    }
    private WidgetNavigationState state(){return WidgetNavigationSettings.snapshot(fixture);}
    private void selfHide()throws Exception{
        for(boolean independent:new boolean[]{false,true}){
            if(state().independent!=independent)check(apply(state(),WidgetNavigationState.SWITCH,-1,null),"Set tested navigation mode");
            int[] full=state().full.clone(),shortcuts=state().shortcuts.clone();
            final WidgetShortcutUi[] current={null};
            WidgetShortcutUi ui=new WidgetShortcutUi(fixture,new WidgetShortcutUi.Host(){
                public void open(int id){throw new AssertionError("Options must not open a widget");}public void navigate(int d){}
                public void reorder(int[] a,int[] b){}public void visual(boolean b){}public void haptic(){}
                public void request(String expected,int action,int page,int[] ordered){
                    check(WidgetNavigationSettings.apply(fixture,expected,action,page,ordered),"Confirmed self-hide accepted");current[0].navigation(state().wire());
                }
            });current[0]=ui;ui.navigation(state().wire());ui.preferred(AppPreferences.getPreferredHomeWidget(fixture).id);ui.visible(true);
            tap(ui,WidgetNavigationMenu.OPTIONS_X,WidgetNavigationMenu.OPTIONS_Y);
            chooseSelfHide(ui);check(ui.menu.confirm&&WidgetNavigationState.contains(state().enabled,WidgetPages.SHORTCUTS),"Hide requires confirmation");
            check(ui.menu.rows.get(0).description().contains("app's Widget Deck"),"Self-hide explains app restore");
            saveMenu(ui,independent?"navigation-hide-confirm-shortcuts.png":"navigation-hide-confirm-pages.png");
            tap(ui,180,367);check(!ui.menu.confirm&&WidgetNavigationState.contains(state().enabled,WidgetPages.SHORTCUTS),"Cancel keeps Navigation shown");
            chooseSelfHide(ui);tapOption(ui,WidgetNavigationState.HIDE_PAGE);
            check(!ui.modal()&&!WidgetNavigationState.contains(state().enabled,WidgetPages.SHORTCUTS),"Confirmed Navigation hide closes options");
            check(Arrays.equals(full,state().full)&&Arrays.equals(shortcuts,state().shortcuts),"Self-hide preserves both orders");
            check(state().enabled.length>0,"A usable widget remains");ui.visible(false);
            check(apply(state(),WidgetNavigationState.SHOW_PAGE,WidgetPages.SHORTCUTS,null),"Restore Navigation through shared app settings");
        }
        // The physical host uses this same page-list update after accepting a request.
        PodWidgetDeckWindowView physical=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int a){}public void onWidgetAction(int a){}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
        });
        try{
            physical.setEnabledPages(state().enabled);physical.showPage(WidgetPages.SHORTCUTS);
            check(apply(state(),WidgetNavigationState.HIDE_PAGE,WidgetPages.SHORTCUTS,null),"Physical fixture hides current page");
            physical.setEnabledPages(state().enabled);physical.setNavigationState(state().wire());
            check(physical.getPage()!=WidgetPages.SHORTCUTS&&WidgetNavigationState.contains(state().enabled,physical.getPage()),"Physical view moves to visible page");
        }finally{physical.release();}
        check(apply(state(),WidgetNavigationState.SHOW_PAGE,WidgetPages.SHORTCUTS,null),"Restore after physical fixture");
        PodWidgetDeckActivity.PodDeckView regular=new PodWidgetDeckActivity.PodDeckView(fixture,new PodWidgetDeckActivity.PodDeckView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int a){}
            public String privilegeStatus(){return "";}public String controllerStatus(){return "Native monitor";}
            public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}public int volumePercent(){return 50;}
        });
        regular.layout(0,0,416,416);regular.setPage(WidgetPages.SHORTCUTS);
        Field field=regular.getClass().getDeclaredField("shortcutUi");field.setAccessible(true);WidgetShortcutUi regularUi=(WidgetShortcutUi)field.get(regular);
        try{
            Bitmap first=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
            try{regular.draw(new Canvas(first));}finally{first.recycle();}
            tap(regularUi,WidgetNavigationMenu.OPTIONS_X,WidgetNavigationMenu.OPTIONS_Y);chooseSelfHide(regularUi);tapOption(regularUi,WidgetNavigationState.HIDE_PAGE);
            Field page=regular.getClass().getDeclaredField("page");page.setAccessible(true);int actual=page.getInt(regular);
            check(actual!=WidgetPages.SHORTCUTS&&WidgetNavigationState.contains(state().enabled,actual),"App-rendered deck also moves to a visible page");
        }finally{regularUi.visible(false);}
        check(apply(state(),WidgetNavigationState.SHOW_PAGE,WidgetPages.SHORTCUTS,null),"Restore after app-rendered fixture");
    }
    private void chooseSelfHide(WidgetShortcutUi ui)throws Exception{
        ui.event(0,180,312);ui.event(2,180,200);ui.event(1,180,200);
        int index=-1;for(int i=0;i<ui.menu.rows.size();i++){WidgetNavigationMenu.Row row=ui.menu.rows.get(i);
            if(row.action()==WidgetNavigationMenu.CONFIRM_HIDE&&row.page()==WidgetPages.SHORTCUTS)index=i;}
        check(index>=0,"Global options includes Hide Widget Navigation");
        saveMenu(ui,"navigation-hide-options.png");
        float above=ui.menu.rowTop(index-1)+ui.menu.rowHeight(index-1),below=ui.menu.rowTop(index);
        check(below-above==8f,"Divider gap is twice the ordinary button gap");
        tap(ui,180,(above+below)*.5f-ui.menu.offset);
        check(ui.modal()&&!ui.menu.confirm,"Divider gap does not activate either button");
        float y=ui.menu.rowTop(index)+25-ui.menu.offset;check(y>=145&&y<=335,"Self-hide action is reachable by scrolling");tap(ui,180,y);
    }
    private void actualHoldTest(){
        stage="actual delayed options hold";AtomicReference<WidgetShortcutUi> reference=new AtomicReference<>();
        runOnMainSync(()->{
            WidgetShortcutUi ui=new WidgetShortcutUi(fixture,new WidgetShortcutUi.Host(){
                public void open(int id){throw new AssertionError("Held row opened");}public void navigate(int d){}
                public void reorder(int[] a,int[] b){}public void visual(boolean i){}public void haptic(){}
            });reference.set(ui);ui.navigation(state().wire());ui.preferred(AppPreferences.getPreferredHomeWidget(fixture).id);ui.visible(true);ui.event(0,180,143);
        });
        android.os.SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout()+100L);
        AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{
            WidgetShortcutUi ui=reference.get();check(ui.modal()&&!ui.list.arranging(),"Actual timer opens menu");
            ui.event(1,180,170);check(ui.modal(),"Timed original release is consumed");ui.visible(false);
        }catch(Throwable error){failure.set(error);}finally{reference.get().visible(false);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }
    private boolean apply(WidgetNavigationState s,int action,int id,int[] order){return WidgetNavigationSettings.apply(fixture,s.wire(),action,id,order==null?new int[0]:order);}
    private void awake(){
        check(WidgetScreenAwakeSettings.enabled(fixture),"Awake option defaults on");
        check(WidgetScreenAwakeSettings.shouldHold(true,true,9,false,true,true,false),"Visible debugging eligible");
        for(int id=0;id<9;id++)check(!WidgetScreenAwakeSettings.shouldHold(true,true,id,false,true,true,false),"Other page released");
        check(!WidgetScreenAwakeSettings.shouldHold(false,true,9,false,true,true,false),"Off released");
        check(!WidgetScreenAwakeSettings.shouldHold(true,false,9,false,true,true,false),"Hidden released");
        check(!WidgetScreenAwakeSettings.shouldHold(true,true,9,true,true,true,false),"External released");
        check(!WidgetScreenAwakeSettings.shouldHold(true,true,9,false,false,true,false),"Manual sleep cannot wake");
        check(!WidgetScreenAwakeSettings.shouldHold(true,true,9,false,true,false,false),"Stop/privilege loss released");
        check(!WidgetScreenAwakeSettings.shouldHold(true,true,9,false,true,true,true),"Destroy released");
        WidgetScreenAwakeSettings.set(fixture,false);check(!WidgetScreenAwakeSettings.enabled(fixture),"Checkbox persisted");WidgetScreenAwakeSettings.set(fixture,true);
        PodDebuggingWidget.State s=new PodDebuggingWidget.State();check(s.shape().length==8&&PodDebuggingWidget.at(s.shape(),180,357)==310,"Checkbox target and appended shape");
        check(SafeBitmapText.get(fixture).width("Keep screen awake on this page",12,false)+28<244,"One centered checkbox line fits touch region");
        ArrayList<Integer> actions=new ArrayList<>();PodDebuggingWidget.Press press=new PodDebuggingWidget.Press();
        press.event(0,180,357,s.shape(),actions::add);press.event(1,180,357,s.shape(),actions::add);check(actions.equals(java.util.List.of(310)),"Checkbox clean tap only");
    }
    private void screenshots()throws Exception{
        WidgetScreenshotReceipt receipt=new WidgetScreenshotReceipt();int id=receipt.begin(100);
        check(receipt.current(id)&&receipt.accept(id,200)&&!receipt.accept(id,201),"One save feedback per capture");
        id=receipt.begin(300);receipt.invalidate();check(!receipt.accept(id,400),"Hidden/reopened deck rejects previous result");
        id=receipt.begin(500);int latest=receipt.begin(600);check(!receipt.accept(id,700)&&receipt.accept(latest,700),"New capture invalidates prior feedback");
        id=receipt.begin(800);check(!receipt.accept(id,10801)&&!receipt.accept(id,799),"Expired/invalid clock feedback rejected");
        Bitmap source=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);source.eraseColor(Color.WHITE);
        Canvas c=new Canvas(source);Paint p=new Paint();p.setColor(Color.BLACK);c.drawRect(145,145,170,170,p);
        Bitmap capture=WidgetScreenshotFrame.copy(null,source,4);
        check(capture.getPixel(0,0)==0&&capture.getPixel(415,415)==0,"Outside circle transparent");
        check(capture.getPixel(150,150)==Color.BLACK&&capture.getPixel(208,208)==Color.WHITE,"QR black and white untouched/opaque");
        boolean partial=false;for(int x=0;x<416;x++){int a=Color.alpha(capture.getPixel(x,10));if(a>0&&a<255)partial=true;}
        check(partial,"Antialiased alpha boundary");check(!source.isRecycled(),"Borrowed frame never recycled");save(capture,"screenshot-alpha.png");
        Bitmap notice=WidgetScreenshotNotice.render(fixture,true);check(notice.getPixel(208,310)!=0,"Visible notice");
        Bitmap again=WidgetScreenshotFrame.copy(null,source,4);check(again.sameAs(capture),"Separate notice never changes source capture");
        save(notice,"screenshot-notice.png");again.recycle();notice.recycle();capture.recycle();source.recycle();
    }
    private void volume(){
        ArrayList<Integer> values=new ArrayList<>();PodVolumeArc.Commit commit=new PodVolumeArc.Commit(){
            public void setPercent(int p){values.add(100+p);}public void toggleMute(){values.add(0);}public void step(int d){values.add(d);}};
        PodVolumeArc.Drag d=new PodVolumeArc.Drag();
        d.event(0,112,194,0,50,20,commit);d.event(1,112,194,100,50,20,commit);
        d.event(0,304,194,200,50,20,commit);d.event(1,304,194,300,50,20,commit);
        check(values.equals(java.util.List.of(-1,1)),"Clean discrete minus/plus");values.clear();
        for(int a:new int[]{2,3,5}){d.event(0,112,194,0,50,20,commit);d.event(a,140,194,30,50,20,commit);d.event(1,112,194,100,50,20,commit);}
        d.event(0,112,194,0,0,20,commit);d.event(1,112,194,100,0,20,commit);
        d.event(0,304,194,0,100,20,commit);d.event(1,304,194,100,100,20,commit);
        d.event(0,304,194,0,50,20,commit);d.event(1,304,194,700,50,20,commit);
        check(values.isEmpty(),"Drag/cancel/two-finger/limits/long hold never step");
        d.event(0,304,194,0,100,200,199,commit);d.event(1,304,194,100,100,200,199,commit);
        check(values.equals(java.util.List.of(1)),"Rounded percentage never disables a real remaining OS step");
    }
    private void ui()throws Exception{
        final WidgetShortcutUi[] holder={null};ArrayList<Integer> opens=new ArrayList<>();
        WidgetShortcutUi ui=new WidgetShortcutUi(fixture,new WidgetShortcutUi.Host(){
            public void open(int id){opens.add(id);}public void navigate(int d){opens.add(-d);}public void reorder(int[] a,int[] b){throw new AssertionError("Legacy route used");}
            public void request(String expected,int action,int page,int[] desired){WidgetNavigationSettings.apply(fixture,expected,action,page,desired);holder[0].navigation(state().wire());}
            public void visual(boolean immediate){}public void haptic(){}
        });holder[0]=ui;ui.navigation(state().wire());ui.preferred(AppPreferences.getPreferredHomeWidget(fixture).id);ui.visible(true);
        ui.event(0,180,143);check(ui.holdNow()&&ui.modal()&&!ui.list.arranging(),"Hold opens options, not Arrange");
        ui.event(1,180,169);check(opens.isEmpty()&&ui.modal(),"Original release cannot select mode or widget");
        saveMenu(ui,"navigation-options.png");tapOption(ui,WidgetNavigationMenu.ARRANGE);check(ui.list.arranging()&&!ui.modal(),"Explicit Reorder enters Arrange");
        ui.list.done();ui.navigation(state().wire());
        tap(ui,WidgetNavigationMenu.OPTIONS_X,WidgetNavigationMenu.OPTIONS_Y);check(ui.modal(),"Always-reachable options icon");tapOption(ui,WidgetNavigationState.SWITCH);check(state().independent&&!ui.list.showPageNumbers,"Mode action persists and hides badges");
        ui.event(0,180,143);check(ui.holdNow(),"Independent hold");ui.event(1,180,143);
        saveMenu(ui,"navigation-independent.png");
        ui.event(0,180,312);ui.event(2,180,200);ui.event(1,180,200);check(state().independent,"Menu scroll never chooses action");
        ui.visible(false);check(!ui.modal()&&!ui.list.arranging(),"Visibility loss clears menu/contact/timer");ui.visible(true);
        tap(ui,WidgetNavigationMenu.OPTIONS_X,WidgetNavigationMenu.OPTIONS_Y);tapOption(ui,WidgetNavigationMenu.HIDDEN);check(ui.menu.hiddenView,"Show hidden accessible");saveMenu(ui,"navigation-hidden.png");ui.visible(false);
        // Production physical frame + raw contact ownership, no native surfaces or input devices.
        PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public void onWidgetAction(int a){}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
        });
        byte[] sheetBytes=PodWidgetDeckActivity.renderDeck(fixture,null,"",PodWidgetDeckActivity.DeckState.empty());
        Bitmap sheet=android.graphics.BitmapFactory.decodeByteArray(sheetBytes,0,sheetBytes.length);
        try{
            view.setShakeClearEnabled(false);view.setSheet(sheet);view.setEnabledPages(state().enabled);view.setNavigationState(state().wire());view.layout(0,0,416,416);view.showPage(8);
            float mx=WidgetNavigationMenu.OPTIONS_X,my=WidgetNavigationMenu.OPTIONS_Y;
            view.handleRawPointer(0,mx,my);view.handleRawPointer(1,mx,my);view.handleRawGesture(mx,my,mx,my,80);
            view.volumeKey(1);check(view.getPage()==8,"Raw modal consumes replay and volume navigation");
            Bitmap frame=view.borrowPhysicalFrame(null);save(frame,"navigation-physical.png");
            for(int[] size:new int[][]{{416,416},{1080,1920},{1920,1080},{2560,1080},{3840,1080},{3840,2160},{960,1080},{1920,2160}}){
                Bitmap target=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);Canvas c=new Canvas(target);
                float scale=Math.min(size[0],size[1])/416f;c.translate((size[0]-416*scale)/2,(size[1]-416*scale)/2);c.scale(scale,scale);c.drawBitmap(frame,0,0,null);
                check(target.getPixel(size[0]/2,size[1]/2)!=0,"Scaled logical geometry populated");target.recycle();
            }
        }finally{view.release();sheet.recycle();}
        PodWidgetDeckActivity.DeckState ds=PodWidgetDeckActivity.DeckState.empty();ds.debugging=new PodDebuggingWidget.State();
        save(PodWidgetDeckActivity.renderPageBitmap(fixture,new String[0],"",ds,9),"debugging-awake.png");
        save(PodWidgetDeckActivity.renderPageBitmap(fixture,new String[0],"",ds.withVolume(new PodVolumeController.State(10,20,false)),2),"volume-steps.png");
        SafeBitmapText font=SafeBitmapText.get(fixture);
        for(String line:new String[]{"Switch to widget page order","Arrange buttons and pages together.","Restore pages or shortcut buttons."})
            check(font.width(line,line.startsWith("Switch")?14:11,false)<=230,"Options text fits row: "+line);
    }
    private void saveMenu(WidgetShortcutUi ui,String name)throws Exception{Bitmap b=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);b.eraseColor(PodUi.BG);
        WidgetShortcutArtwork.draw(fixture,new Canvas(b),ui,AppPreferences.getPreferredHomeWidget(fixture).id);save(b,name);b.recycle();}
    private static void tapOption(WidgetShortcutUi ui,int action){
        WidgetNavigationMenu menu=ui.menu;
        for(int i=0;i<menu.rows.size();i++)if(menu.rows.get(i).action()==action){
            float x=(menu.rowLeft(i)+menu.rowRight(i))/2f;
            float y=menu.rowTop(i)+menu.rowHeight(i)/2f-menu.offset;
            check(ui.modal()&&y>=115&&y<335,"Option is visible "+action);
            tap(ui,x,y);
            return;
        }
        throw new AssertionError("Missing menu option "+action);
    }
    private static void tap(WidgetShortcutUi ui,float x,float y){ui.event(0,x,y);ui.event(1,x,y);}
    private void save(Bitmap b,String name)throws Exception{File dir=new File(getTargetContext().getExternalFilesDir(null),"widget-bundle");if(!dir.isDirectory()&&!dir.mkdirs())throw new AssertionError("fixture dir");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(b.compress(Bitmap.CompressFormat.PNG,100,out),"Fixture export");}}
    private static void check(boolean test,String label){if(!test)throw new AssertionError(label);}
}
