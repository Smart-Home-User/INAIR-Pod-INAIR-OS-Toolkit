package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Use a test emulator only. This fixture uses offline views and synthetic preferences. */
public final class WidgetArrangeInstrumentation extends Instrumentation {
    private Context fixture;
    private PodWidgetDeckWindowView window;
    private PodWidgetDeckActivity.PodDeckView regular;
    private Bitmap fixtureSheet;
    private int moves, opens, visuals, haptics, exits;
    private int[] expected, desired;
    private boolean accept = true;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String qemu = (String) Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu) && (Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")),"An isolated emulator is mandatory");
            main(this::create);
            main(() -> raw(MotionEvent.ACTION_DOWN,180,center(0)));
            settleHold();
            main(() -> {
                WidgetShortcutList list = ui(window).list;
                check(list.arranging() && list.moving() == 0 && list.count() == AppPreferences.getEnabledWidgetPageIds(fixture).length,"Real delayed raw hold selects and includes directory");
                check(haptics == 1,"Exactly one entry haptic");
                raw(MotionEvent.ACTION_UP,180,center(0)); window.handleRawGesture(180,center(0),180,center(0),700);
                check(moves == 0 && opens == 0 && list.moving() == 0,"Original hold release neither opens nor reorders");
                save(window.borrowPhysicalFrame(null),"arrange-selected.png");
                Bitmap selectedFrame = window.borrowPhysicalFrame(null);
                for(int y=66;y<=83;y++)for(int x=302;x<=329;x++) {
                    int pixel=selectedFrame.getPixel(x,y);
                    check(android.graphics.Color.red(pixel)<200 || android.graphics.Color.green(pixel)<200
                            || android.graphics.Color.blue(pixel)<200,"Arrange fully clears the longer normal title");
                }
                tap(180,center(2));
                check(moves == 1 && list.pending(),"Destination dispatches one pending order change");
                check(Arrays.equals(desired,WidgetShortcutOrder.move(expected,0,7)),"Tap shifts rows instead of swapping");
                save(window.borrowPhysicalFrame(null),"arrange-saving.png");
                check(AppPreferences.applyWidgetShortcutOrder(fixture,expected,desired),"Accepted move persists through existing deck preferences");
                int[] full = ids(AppPreferences.getWidgetPageOrder(fixture));
                check(full[3] == 1 && full[5] == 3,"Hidden media/utilities retain their original full-order slots");
                check(!AppPreferences.isWidgetPageEnabled(fixture,AppPreferences.WidgetPage.MEDIA)
                        && !AppPreferences.isWidgetPageEnabled(fixture,AppPreferences.WidgetPage.SENSORS),"Hidden widgets are not enabled");
                check(AppPreferences.getPreferredHomeWidget(fixture).id == 5,"Preferred mapping retains stable ID");
                check(!AppPreferences.applyWidgetShortcutOrder(fixture,expected,desired),"Stale request cannot overwrite the accepted order");
                window.setEnabledPages(AppPreferences.getEnabledWidgetPageIds(fixture));
                check(!list.pending() && list.pageNumber(8) == 1 && list.pageNumber(0) == 3 && list.pageNumber(2) == 4,
                        "Acknowledgement updates every actual page badge and releases save gate");
                save(window.borrowPhysicalFrame(null),"arrange-ready.png");
                int before = moves; accept = false;
                tap(180,center(0)); tap(180,center(2));
                check(moves == before+1 && !list.pending() && Arrays.equals(list.deck(),AppPreferences.getEnabledWidgetPageIds(fixture)),"Failed transport rolls back optimistic order");
                accept = true; before = moves;
                raw(MotionEvent.ACTION_DOWN,180,314); raw(MotionEvent.ACTION_MOVE,180,148); raw(MotionEvent.ACTION_UP,180,148);
                window.handleRawGesture(180,314,180,148,400);
                check(moves == before && window.getPage() == 8,"Vertical scroll does not choose or open");
                raw(MotionEvent.ACTION_DOWN,180,210); raw(MotionEvent.ACTION_MOVE,280,210); raw(MotionEvent.ACTION_UP,280,210);
                window.handleRawGesture(180,210,280,210,300);
                check(list.arranging() && window.getPage() == 8 && moves == before,"Horizontal drag cannot navigate or finish arranging");
                tap(274,367); check(!list.arranging(),"Done exits with normal navigation restored");
                window.showPage(8); raw(MotionEvent.ACTION_DOWN,180,center(0)); raw(MotionEvent.ACTION_CANCEL,180,center(0));
            });
            settleHold();
            main(() -> {
                check(!ui(window).list.arranging(),"Cancelled raw contact removes delayed hold");
                window.handleRawGesture(180,center(0),180,center(0),700);
                raw(MotionEvent.ACTION_DOWN,180,center(0)); raw(MotionEvent.ACTION_MOVE,180,center(0)+24);
            });
            settleHold();
            main(() -> {
                check(!ui(window).list.arranging(),"Scroll motion prevents Arrange activation"); raw(MotionEvent.ACTION_UP,180,center(0)+24);
                touch(window,MotionEvent.ACTION_DOWN,180,center(0)); touch(window,MotionEvent.ACTION_POINTER_DOWN,180,center(0));
                touch(window,MotionEvent.ACTION_UP,180,center(0));
            });
            settleHold();
            main(() -> {
                check(!ui(window).list.arranging() && window.getPage()==8,"Multiple fingers cancel both hold and row selection");
                raw(MotionEvent.ACTION_DOWN,180,center(0)); window.showPage(0);
            });
            settleHold();
            main(() -> {
                check(!ui(window).list.arranging(),"Page change cannot run a stale hold");
                regular.layout(0,0,416,416); regular.setPage(8);
                touch(regular,MotionEvent.ACTION_DOWN,180,center(0));
            });
            settleHold();
            main(() -> {
                check(ui(regular).modal(),"Regular app hold opens options before explicit Reorder");
                touch(regular,MotionEvent.ACTION_UP,180,center(0));
                touch(regular,MotionEvent.ACTION_DOWN,180,center(2)); touch(regular,MotionEvent.ACTION_UP,180,center(2));
                check(!ui(regular).list.pending() && ui(regular).list.arranging(),"Regular app saves and acknowledges without leaving Arrange");
                check(Arrays.equals(ui(regular).list.deck(),AppPreferences.getEnabledWidgetPageIds(fixture)),"Both UI and setup page use same persistent order");
                check(WidgetShortcutArtwork.wiggle(0,0) == -6f && WidgetShortcutArtwork.wiggle(330,0) == 6f,"Noticeable icon-only wiggle, unchanged cadence");
                WidgetShortcutList animationList=ui(regular).list;
                Bitmap first=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                Bitmap second=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                WidgetShortcutArtwork.draw(fixture,new Canvas(first),animationList,5,0);
                WidgetShortcutArtwork.draw(fixture,new Canvas(second),animationList,5,330);
                int iconChanges=0;
                for(int y=0;y<416;y++)for(int x=0;x<416;x++)if(first.getPixel(x,y)!=second.getPixel(x,y)) {
                    check(x>=66&&x<=110&&y>=WidgetShortcutList.TOP&&y<WidgetShortcutList.BOTTOM,
                            "Labels, cards, footer and scrollbar remain steady during animation");
                    iconChanges++;
                }
                check(iconChanges>50,"Wiggle changes enough native-size icon pixels to be visible");
                save(first,"arrange-wiggle-left.png");save(second,"arrange-wiggle-right.png");
                first.recycle();second.recycle();
                SafeBitmapText text = SafeBitmapText.get(fixture);
                for(int number=1;number<=WidgetPages.COUNT;number++) {
                    Bitmap badge=Bitmap.createBitmap(64,32,Bitmap.Config.ARGB_8888);
                    android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    text.draw(new Canvas(badge),paint,"Pg "+number,0,24,12,PodUi.SECONDARY,android.graphics.Paint.Align.LEFT,false);
                    int ink=0,left=(int)(text.width("Pg ",12,false)+12*.08f);
                    for(int y=0;y<32;y++)for(int x=left;x<64;x++)if(android.graphics.Color.alpha(badge.getPixel(x,y))>0)ink++;
                    check(ink>3,"Page-number glyph remains visible: "+number);badge.recycle();
                }
                for (int[] size : new int[][]{{416,416},{320,480},{840,480},{1280,480},{960,1080},{1920,1080},{1920,2160},{3840,1080},{3840,2160}}) {
                    regular.layout(0,0,size[0],size[1]); Bitmap frame=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                    regular.draw(new Canvas(frame)); frame.recycle();
                }
                exitTests();
                viewportTests();
                ui(regular).visible(false); window.release();
            });
            int count = visuals; SystemClock.sleep(160); main(() -> check(visuals == count,"No animation or hold callbacks survive release"));
            result.putString("result","PASS: raw/app hold-retap viewport stability, actual delayed holds, selected/blank Done, deferred save ACK/rollback/cancellation, X/rail preservation, no release replay, multi-touch/scroll ownership, ordering/persistence, lifecycle cleanup and scaled rendering");
            finish(-1,result);
        } catch (Throwable error) {
            result.putString("result","FAIL: " + error); finish(0,result);
        } finally {
            if (fixture != null) main(() -> { if(window!=null)window.release(); if(regular!=null)ui(regular).visible(false);
                if(fixtureSheet!=null&&!fixtureSheet.isRecycled())fixtureSheet.recycle();
                fixture.getSharedPreferences("",0).edit().clear().commit(); });
        }
    }
    private void create() {
        fixture=new ContextWrapper(getTargetContext()) {
            @Override public SharedPreferences getSharedPreferences(String name,int mode) { return getBaseContext().getSharedPreferences("widget_arrange_fixture",mode); }
        };
        fixture.getSharedPreferences("",0).edit().clear().commit();
        AppPreferences.setWidgetPageEnabled(fixture,AppPreferences.WidgetPage.MEDIA,false);
        AppPreferences.setWidgetPageEnabled(fixture,AppPreferences.WidgetPage.SENSORS,false);
        AppPreferences.setPreferredHomeWidget(fixture,AppPreferences.WidgetPage.SKETCHPAD);
        byte[] png=PodWidgetDeckActivity.renderDeck(fixture,null,"",PodWidgetDeckActivity.DeckState.empty());
        fixtureSheet=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
        window=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host() {
            public void onExit(){exits++;} public void onMediaAction(String token,int a){opens++;} public void onVolume(int d){}
            public void onWidgetAction(int a){opens++;} public void onHaptic(){haptics++;}
            public void onPageChanged(){} public void onVisualChanged(){visuals++;}
            public boolean onWidgetOrderChanged(int[] before,int[] after){moves++;expected=before.clone();desired=after.clone();return accept;}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean erased){}
        });
        window.setShakeClearEnabled(false);window.setSheet(fixtureSheet);window.setEnabledPages(AppPreferences.getEnabledWidgetPageIds(fixture));window.setPreferredPage(5);window.layout(0,0,416,416);window.showPage(8);
        regular=new PodWidgetDeckActivity.PodDeckView(fixture,new PodWidgetDeckActivity.PodDeckView.Host(){
            public void onExit(){exits++;}public void onMediaAction(String token,int a){}public void onVolume(int d){}
            public String privilegeStatus(){return "";} public String controllerStatus(){return "";}
            public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}
            public int volumePercent(){return 50;}
        });
    }
    private void enterWindowArrange() {
        ui(window).visible(false); window.setEnabledPages(new int[]{0,8,7,2});
        window.showPage(8);ui(window).visible(true);
        raw(MotionEvent.ACTION_DOWN,180,center(0));check(ui(window).holdNow(),"Fixture hold enters Arrange");
        raw(MotionEvent.ACTION_UP,180,center(0));window.handleRawGesture(180,center(0),180,center(0),700);
        check(ui(window).list.arranging(),"Original hold release cannot count as Done");
    }
    private void exitTests() {
        enterWindowArrange();WidgetShortcutList list=ui(window).list;int before=moves;
        tap(180,center(0));
        check(!list.arranging()&&window.getPage()==8&&moves==before,"Selected raw row exits without moving or opening a widget");
        for(float[] point:new float[][]{{45,208},{370,208},{208,94},{208,403}}) {
            enterWindowArrange();before=moves;tap(point[0],point[1]);
            check(!list.arranging()&&window.getPage()==8&&moves==before,"Safe blank raw tap finishes without footer/contact replay");
        }
        enterWindowArrange();tap(338,150);tap(326,150);
        check(list.arranging(),"Visible scrollbar and its gutter are not blank exit targets");
        raw(MotionEvent.ACTION_DOWN,180,center(0));raw(MotionEvent.ACTION_MOVE,370,center(0));
        raw(MotionEvent.ACTION_UP,370,center(0));window.handleRawGesture(180,center(0),370,center(0),300);
        check(list.arranging()&&window.getPage()==8,"Row drift outside does not finish or navigate");
        raw(MotionEvent.ACTION_DOWN,370,208);raw(MotionEvent.ACTION_POINTER_DOWN,370,208);
        raw(MotionEvent.ACTION_UP,370,208);window.handleRawGesture(370,208,370,208,100);
        check(list.arranging(),"Multiple fingers cancel blank Done");
        raw(MotionEvent.ACTION_DOWN,370,208);raw(MotionEvent.ACTION_MOVE,370,260);raw(MotionEvent.ACTION_UP,370,260);
        window.handleRawGesture(370,208,370,260,300);
        check(list.arranging(),"Outside vertical drag cannot finish");
        enterWindowArrange();before=exits;tap(320,75);
        check(exits==before+1&&list.arranging(),"Close target retains its normal exit action, not Arrange Done");

        enterWindowArrange();tap(180,center(2));check(list.pending(),"Save is pending");
        int feedback=haptics;tap(370,208);
        check(list.arranging()&&list.doneRequested()&&list.pending()&&haptics==feedback,
                "Deferred Done waits and does not claim completed save with a haptic");
        save(window.borrowPhysicalFrame(null),"arrange-finishing-save.png");
        SafeBitmapText text=SafeBitmapText.get(fixture);
        check(text.width(WidgetShortcutArtwork.arrangeHint(list),11f,false)
                <=WidgetShortcutArtwork.HEADER_RIGHT-WidgetShortcutArtwork.HEADER_LEFT-16f,"Saving-before-Done hint fits");
        window.setEnabledPages(desired);
        check(!list.arranging()&&!list.pending()&&!list.doneRequested()&&haptics==feedback+1&&window.getPage()==8,
                "Confirmed save finishes once, with directory still open");
        window.setEnabledPages(desired);check(haptics==feedback+1,"Duplicate ACK has no extra Done feedback");

        enterWindowArrange();int[] original=list.deck();tap(180,center(2));tap(274,367);
        check(list.doneRequested()&&list.arranging(),"Explicit Done also waits for pending save");
        window.setEnabledPages(original);
        check(!list.arranging()&&Arrays.equals(list.deck(),original),"Rollback completes before Done without committing optimistic order");
        enterWindowArrange();tap(180,center(2));tap(370,208);int[] old=desired.clone();
        window.showPage(0);window.setEnabledPages(old);window.showPage(8);
        check(!list.arranging()&&!list.doneRequested(),"Leaving the page cancels queued exit intent");
        enterWindowArrange();window.setEnabledPages(list.deck());
        check(list.arranging(),"Late ACK cannot close a new Arrange session");
        check(text.width(WidgetShortcutArtwork.arrangeHint(list),11f,false)
                <=WidgetShortcutArtwork.HEADER_RIGHT-WidgetShortcutArtwork.HEADER_LEFT-16f,"Selected-row exit hint fits");
        ui(window).visible(false);

        regular.layout(0,0,416,416);regular.setPage(8);ui(regular).visible(false);ui(regular).visible(true);
        touch(regular,MotionEvent.ACTION_DOWN,180,center(0));check(ui(regular).holdNow(),"Regular app Arrange fixture");
        touch(regular,MotionEvent.ACTION_UP,180,center(0));
        int selected=ui(regular).list.moving();int index=WidgetShortcutOrder.indexOf(ui(regular).list.deck(),selected);
        float y=ui(regular).list.rowTop(index)+25;
        touch(regular,MotionEvent.ACTION_DOWN,180,y);touch(regular,MotionEvent.ACTION_UP,180,y);
        check(!ui(regular).list.arranging()&&regularPage()==8,"Regular selected-row Done cannot open a widget");
        for(float[] blank:new float[][]{{370,208},{208,403}}) {
            touch(regular,MotionEvent.ACTION_DOWN,180,center(0));check(ui(regular).holdNow(),"Regular reentry");
            touch(regular,MotionEvent.ACTION_UP,180,center(0));
            touch(regular,MotionEvent.ACTION_DOWN,blank[0],blank[1]);touch(regular,MotionEvent.ACTION_UP,blank[0],blank[1]);
            check(!ui(regular).list.arranging()&&regularPage()==8,"Regular blank Done consumes its complete contact");
        }
        touch(regular,MotionEvent.ACTION_DOWN,180,center(0));check(ui(regular).holdNow(),"Regular X fixture");
        touch(regular,MotionEvent.ACTION_UP,180,center(0));before=exits;
        touch(regular,MotionEvent.ACTION_DOWN,320,75);touch(regular,MotionEvent.ACTION_UP,320,75);
        check(exits==before+1&&ui(regular).list.arranging(),"Regular X remains separate from Done");
    }
    private int regularPage() {
        try { Field page=regular.getClass().getDeclaredField("page");page.setAccessible(true);return page.getInt(regular); }
        catch(Exception failure){throw new AssertionError(failure);}
    }
    private void viewportTests() {
        WidgetShortcutList list=ui(window).list;
        for(boolean direct:new boolean[]{false,true})for(float scroll:new float[]{0,90,204}) {
            ui(window).visible(false);window.setEnabledPages(new int[]{0,8});
            window.setEnabledPages(WidgetPages.defaultOrder());window.showPage(8);ui(window).visible(true);
            if(scroll>0) {
                if(direct){touch(window,MotionEvent.ACTION_DOWN,180,300);touch(window,MotionEvent.ACTION_MOVE,180,300-scroll);touch(window,MotionEvent.ACTION_UP,180,300-scroll);}
                else{raw(MotionEvent.ACTION_DOWN,180,300);raw(MotionEvent.ACTION_MOVE,180,300-scroll);raw(MotionEvent.ACTION_UP,180,300-scroll);window.handleRawGesture(180,300,180,300-scroll,300);}
            }
            float offset=list.offset();int index=(int)(offset/WidgetShortcutList.STEP)+1;
            int selected=list.pageAt(index);float top=list.rowTop(index),y=top+25;int before=moves;
            int[] order=list.deck();
            if(direct)touch(window,MotionEvent.ACTION_DOWN,180,y);else raw(MotionEvent.ACTION_DOWN,180,y);
            check(ui(window).holdNow(),"Hold the second visible row, not only Clock");
            check(list.moving()==selected,"Held row has stable identity");
            if(direct)touch(window,MotionEvent.ACTION_UP,180,y);else{raw(MotionEvent.ACTION_UP,180,y);window.handleRawGesture(180,y,180,y,700);}
            check(Math.abs(list.rowTop(WidgetShortcutOrder.indexOf(list.deck(),selected))-top)<.01f,"Held row stays fixed when edit-only row is added");
            if(!direct&&scroll==0)save(window.borrowPhysicalFrame(null),"arrange-anchor-before.png");
            if(direct){touch(window,MotionEvent.ACTION_DOWN,180,y);touch(window,MotionEvent.ACTION_UP,180,y);}else tap(180,y);
            check(!list.arranging()&&window.getPage()==8&&moves==before&&Arrays.equals(list.deck(),order),"Retap finishes without opening or changing order");
            check(Math.abs(list.offset()-offset)<.01f&&Math.abs(list.rowTop(index)-top)<.01f,"Raw/window retap keeps original viewport at top, middle and bottom");
            if(!direct&&scroll==0)save(window.borrowPhysicalFrame(null),"arrange-anchor-after.png");
        }
        fixture.getSharedPreferences("",0).edit().clear().commit();
        regular.layout(0,0,416,416);regular.setPage(0);regular.setPage(8);
        list=ui(regular).list;
        touch(regular,MotionEvent.ACTION_DOWN,180,300);touch(regular,MotionEvent.ACTION_MOVE,180,90);touch(regular,MotionEvent.ACTION_UP,180,90);
        float offset=list.offset();int index=(int)(offset/WidgetShortcutList.STEP)+1;
        float top=list.rowTop(index),y=top+25;int[] order=list.deck();
        touch(regular,MotionEvent.ACTION_DOWN,180,y);check(ui(regular).holdNow(),"Scrolled regular app hold");
        touch(regular,MotionEvent.ACTION_UP,180,y);touch(regular,MotionEvent.ACTION_DOWN,180,y);touch(regular,MotionEvent.ACTION_UP,180,y);
        check(!list.arranging()&&regularPage()==8&&Arrays.equals(list.deck(),order),"Regular retap keeps page/order");
        check(Math.abs(list.offset()-offset)<.01f&&Math.abs(list.rowTop(index)-top)<.01f,"Regular app retap keeps scroll position");
    }
    private void save(Bitmap frame,String name) {
        try { File dir=new File(getTargetContext().getExternalFilesDir(null),"widget-arrange-test");if(!dir.isDirectory()&&!dir.mkdirs())throw new Exception("Fixture directory");
            try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(frame.compress(Bitmap.CompressFormat.PNG,100,out),"Fixture image");}
        } catch(Exception error){throw new AssertionError(error);}
    }
    private static WidgetShortcutUi ui(Object view) {
        try { Field field=view.getClass().getDeclaredField("shortcutUi");field.setAccessible(true);return (WidgetShortcutUi)field.get(view); }
        catch(Exception error){throw new AssertionError(error);}
    }
    private void main(Runnable task) {
        AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{task.run();}catch(Throwable failure){error.set(failure);}});
        if(error.get()!=null)throw new AssertionError(error.get());
    }
    private static float center(int row){return WidgetShortcutList.TOP+row*WidgetShortcutList.STEP+WidgetShortcutList.ROW_HEIGHT/2f;}
    private void settleHold(){SystemClock.sleep(ViewConfiguration.getLongPressTimeout()+100L);waitForIdleSync();}
    private void raw(int action,float x,float y){window.handleRawPointer(action,x,y);}
    private void tap(float x,float y){raw(MotionEvent.ACTION_DOWN,x,y);raw(MotionEvent.ACTION_UP,x,y);window.handleRawGesture(x,y,x,y,100);}
    private static void touch(View view,int action,float x,float y){
        event(view,action,x,y);
        // The existing Arrange regressions now explicitly choose Reorder after releasing the options-opening hold.
        if(view instanceof PodWidgetDeckActivity.PodDeckView&&action==MotionEvent.ACTION_UP&&ui(view).modal()){
            check(!ui(view).list.arranging(),"Original hold release does not enter Arrange");
            event(view,MotionEvent.ACTION_DOWN,180,224);event(view,MotionEvent.ACTION_UP,180,224);
        }
    }
    private static void event(View view,int action,float x,float y){long t=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(t,t,action,x,y,0);try{view.onTouchEvent(event);}finally{event.recycle();}}
    private static int[] ids(java.util.List<AppPreferences.WidgetPage> pages){return pages.stream().mapToInt(p->p.id).toArray();}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
