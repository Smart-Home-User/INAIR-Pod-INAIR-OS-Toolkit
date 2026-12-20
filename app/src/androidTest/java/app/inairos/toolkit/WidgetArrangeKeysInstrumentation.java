package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic preferences/offscreen views only. Never open native surfaces or hardware input. */
public final class WidgetArrangeKeysInstrumentation extends Instrumentation {
    private Context fixture;
    private WidgetShortcutUi ui;
    private PodWidgetDeckWindowView window;
    private Bitmap sheet;
    private int requests,opens;
    private boolean accept=true,ack=true;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
            main(()->{create();keys();header();rawRouting();});
            // Verify the production bounded rollback when an acknowledgement never arrives.
            main(()->{reset(false);enter(7);ack=false;ui.volumeKey(1);check(ui.list.pending(),"Pending timeout fixture");});
            SystemClock.sleep(2750);
            main(()->check(!ui.list.pending()&&ui.list.moving()==7&&Arrays.equals(ui.list.deck(),state().buttons()),"Missing ACK rolls back and keeps selection"));
            result.putString("result","PASS: top-left Menu matches Android Widget text position and hit area; unchanged title spacing; one-key adjacent moves in both modes, stable selection and viewport, pending/rejected/timeout rollback, touch/modal/reset/lifecycle protection, raw screenshot arbitration and scaled rendering");
            finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+failure);finish(0,result);}
        finally{if(fixture!=null)main(()->{if(ui!=null)ui.visible(false);if(window!=null)window.release();
            if(sheet!=null&&!sheet.isRecycled())sheet.recycle();fixture.getSharedPreferences("",0).edit().clear().commit();});}
    }
    private void create(){
        fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("arrange_keys_fixture",mode);}
        };
        ui=new WidgetShortcutUi(fixture,new WidgetShortcutUi.Host(){
            public void open(int page){opens++;}public void navigate(int direction){opens++;}
            public void reorder(int[] expected,int[] desired){throw new AssertionError("Legacy settings route");}
            public void request(String expected,int action,int page,int[] desired){
                requests++;if(accept&&ack)WidgetNavigationSettings.apply(fixture,expected,action,page,desired);
                if(ack)ui.navigation(state().wire());
            }
            public void visual(boolean immediate){}public void haptic(){}
        });
    }
    private WidgetNavigationState state(){return WidgetNavigationSettings.snapshot(fixture);}
    private void reset(boolean independent){
        ui.visible(false);fixture.getSharedPreferences("",0).edit().clear().commit();accept=ack=true;
        if(independent)check(WidgetNavigationSettings.apply(fixture,state().wire(),WidgetNavigationState.SWITCH,-1,new int[0]),"Fixture independent mode");
        ui.navigation(state().wire());ui.visible(true);
    }
    private void enter(int page){
        int row=WidgetShortcutOrder.indexOf(ui.list.deck(),page);
        if(!ui.list.showPageNumbers&&page==WidgetPages.SHORTCUTS)throw new AssertionError("No directory button in independent mode");
        float y=ui.list.rowTop(page==WidgetPages.SHORTCUTS?row:normalIndex(page))+25;
        ui.event(0,180,y);check(ui.holdNow(),"Hold opens contextual options");ui.event(1,180,y);
        tap(ui,180,224);check(ui.list.arranging()&&ui.list.moving()==page,"Explicit Reorder selects held item");
    }
    private int normalIndex(int page){for(int i=0;i<ui.list.count();i++)if(ui.list.pageAt(i)==page)return i;throw new AssertionError("Missing fixture row");}
    private void keys(){
        for(boolean independent:new boolean[]{false,true}){
            reset(independent);enter(7);int[] pages=state().enabled.clone();int before=requests;
            check(ui.volumeKey(1)&&requests==before+1&&ui.list.moving()==7&&!ui.list.pending(),"Volume + moves up exactly once and ACK preserves selection");
            check(WidgetShortcutOrder.indexOf(ui.list.deck(),7)==(independent?0:1),"Expected adjacent position");
            if(independent)check(Arrays.equals(pages,state().enabled),"Independent move never reorders widget pages");
            else check(!Arrays.equals(pages,state().enabled),"Page-order move updates actual widget pages");
            ui.volumeKey(-1);check(Arrays.equals(pages,state().enabled),"Down restores page order or leaves independent pages unchanged");
            int[] original=state().buttons();before=requests;accept=false;ui.volumeKey(1);
            check(requests==before+1&&!ui.list.pending()&&ui.list.moving()==7&&Arrays.equals(original,ui.list.deck()),"Rejected request rolls back without dropping selection");accept=true;
            ack=false;ui.volumeKey(-1);before=requests;
            ui.volumeKey(-1);ui.volumeKey(1);check(requests==before&&ui.list.pending(),"Pending presses are consumed, not queued or leaked");
            ui.navigation(state().wire());ack=true;
            ui.event(0,180,ui.list.rowTop(normalIndex(7))+25);before=requests;ui.volumeKey(1);
            check(requests==before,"Touch-held editing cannot be interrupted by a key");ui.event(MotionEvent.ACTION_CANCEL,180,150);
            ui.list.askReset();ui.volumeKey(-1);check(requests==before&&ui.list.resetConfirm(),"Reset confirmation remains modal");ui.list.cancelReset();
            ui.visible(false);check(!ui.volumeKey(1)&&!ui.list.arranging(),"Hidden UI has no key editing/timers");
            ui.visible(true);tap(ui,WidgetNavigationMenu.OPTIONS_X,WidgetNavigationMenu.OPTIONS_Y);before=requests;
            check(ui.volumeKey(1)&&ui.modal()&&requests==before,"Options consumes key without navigation or mutation");
        }
        check(opens==0,"Editing and options never open widgets");reset(false);
    }
    private void header(){
        SafeBitmapText font=SafeBitmapText.get(fixture);check(font.available(),"Reviewed bitmap font available");
        RectF hint=font.bounds("Tap to open · Hold for options",WidgetShortcutArtwork.FOOTER_HINT_SIZE,false);
        check(font.width("Tap to open · Hold for options",WidgetShortcutArtwork.FOOTER_HINT_SIZE,false)<=260
                &&367+hint.bottom<386&&367+hint.top>WidgetShortcutList.BOTTOM,"Enlarged one-line footer hint clears rows and page navigation");
        check(28+font.width("Keep screen awake on this page",PodDebuggingWidget.AWAKE_TEXT_SIZE,false)<=244,"Enlarged centered checkbox caption fits one line");
        float x=WidgetNavigationMenu.OPTIONS_X,y=WidgetNavigationMenu.OPTIONS_Y;
        RectF title=font.bounds(WidgetPages.NAVIGATION_TITLE,18,true);
        float titleCenter=(WidgetNavigationMenu.TOP_CONTROLS_BOTTOM+WidgetShortcutList.TOP)*.5f;
        float baseline=titleCenter-title.centerY(),top=baseline+title.top,bottom=baseline+title.bottom;
        check(top>70&&bottom>84&&Math.abs((top-WidgetNavigationMenu.TOP_CONTROLS_BOTTOM)-(WidgetShortcutList.TOP-bottom))<.01,"Lowered title row has equal visible top/bottom gaps");
        check(x==96&&y==54,"Menu matches the Android Widget page's top-left position");
        RectF menu=font.bounds("Menu",15,false);
        check(60+menu.bottom<top,"Menu text stays above the unchanged title");
        check(!WidgetNavigationMenu.optionsAt(88,85)&&!WidgetNavigationMenu.optionsAt(310,101)&&!WidgetNavigationMenu.optionsAt(x,WidgetShortcutList.TOP)
                &&!WidgetNavigationMenu.optionsAt(338,110)&&!WidgetNavigationMenu.optionsAt(320,75)
                &&!WidgetNavigationMenu.optionsAt(358,titleCenter)
                &&!WidgetNavigationMenu.optionsAt(Float.NaN,101),"Old dots/title/list/rail/close stay separate");
        int targetPixels=0;
        for(int cy=0;cy<416;cy++)for(int cx=0;cx<416;cx++){
            boolean hit=WidgetNavigationMenu.optionsAt(cx,cy);
            check(hit==(AndroidWidgetControls.actionAt(AndroidWidgetControls.MODE_WIDGET,cx,cy)==AndroidWidgetControls.MENU),
                    "Navigation and Android Widget Menu have the same hit area");
            if(hit){targetPixels++;check(Math.hypot(cx-320,cy-54)>=38&&cy<WidgetShortcutList.TOP,"Menu clears X and the list");}
        }
        check(targetPixels>2000&&WidgetNavigationMenu.optionsAt(x,y),"Finger-sized Menu target");
        Bitmap normal=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);normal.eraseColor(PodUi.BG);
        WidgetShortcutArtwork.draw(fixture,new Canvas(normal),ui,0);
        int ink=0;for(int cy=40;cy<64;cy++)for(int cx=66;cx<126;cx++)if(normal.getPixel(cx,cy)==PodUi.SECONDARY)ink++;
        check(ink>30,"Menu text is drawn in the Android Widget position");
        ui.event(0,x,y);check(ui.optionsPressed(),"Pressed Menu changes color without border");
        Bitmap pressed=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);pressed.eraseColor(PodUi.BG);WidgetShortcutArtwork.draw(fixture,new Canvas(pressed),ui,0);
        for(int cy=0;cy<416;cy++)for(int cx=0;cx<416;cx++)if(normal.getPixel(cx,cy)!=pressed.getPixel(cx,cy))
            check(cx>=x-30&&cx<=x+30&&cy>=y-15&&cy<=y+15,"Only Menu text changes color, not a border/background");
        ui.event(MotionEvent.ACTION_MOVE,270,y);ui.event(1,x,y);check(!ui.modal(),"Moving off options cancels opening");
        ui.event(0,x,y);ui.event(MotionEvent.ACTION_POINTER_DOWN,x,y);ui.event(1,x,y);check(!ui.modal(),"Multiple fingers cannot open options");
        save(normal,"navigation-header.png");pressed.recycle();
        enter(7);check(font.width(WidgetShortcutArtwork.arrangeHint(ui.list),11,false)<=WidgetShortcutArtwork.HEADER_RIGHT-WidgetShortcutArtwork.HEADER_LEFT-16,"Volume hint fits header");
        Bitmap arrange=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);arrange.eraseColor(PodUi.BG);WidgetShortcutArtwork.draw(fixture,new Canvas(arrange),ui,0);
        save(arrange,"navigation-volume-arrange.png");
        for(int[] size:new int[][]{{416,416},{1080,1920},{1920,1080},{2560,1080},{3840,1080},{3840,2160},{960,1080},{1920,2160}}){
            Bitmap scaled=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);Canvas c=new Canvas(scaled);float s=Math.min(size[0],size[1])/416f;
            c.translate((size[0]-416*s)/2,(size[1]-416*s)/2);c.scale(s,s);c.drawBitmap(normal,0,0,null);scaled.recycle();
        }
        normal.recycle();arrange.recycle();ui.visible(false);
    }
    private void rawRouting(){
        reset(false);byte[] png=PodWidgetDeckActivity.renderDeck(fixture,null,"",PodWidgetDeckActivity.DeckState.empty());sheet=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
        window=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){opens++;}public void onMediaAction(String token,int a){opens++;}public void onVolume(int d){throw new AssertionError("Editing cannot change media volume");}
            public void onWidgetAction(int a){}public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
            public boolean onWidgetNavigationRequest(String expected,int action,int page,int[] ordered){
                check(WidgetNavigationSettings.apply(fixture,expected,action,page,ordered),"Authoritative raw persistence");
                window.setEnabledPages(state().enabled);window.setNavigationState(state().wire());return true;
            }
        });
        window.setShakeClearEnabled(false);window.setSheet(sheet);window.setEnabledPages(state().enabled);window.setNavigationState(state().wire());window.layout(0,0,416,416);window.showPage(8);
        save(window.borrowPhysicalFrame(null),"navigation-full-preview.png");
        int exits=opens;rawTap(320,75);check(opens==exits+1&&!rawUi().modal(),"Original X target remains separate from Menu");
        rawTap(WidgetNavigationMenu.OPTIONS_X,WidgetNavigationMenu.OPTIONS_Y);window.volumeKey(1);check(window.getPage()==8,"Modal raw key protection");
        rawTap(180,224);check(rawUi().list.arranging(),"Raw options explicit Reorder");
        rawTap(180,rawUi().list.rowTop(2)+25);check(rawUi().list.moving()==7,"Select timer in raw Arrange");
        WidgetScreenshotShortcut arbiter=new WidgetScreenshotShortcut();arbiter.reset(false,false);
        check(arbiter.key(true,1,0,true)==0&&arbiter.key(true,2,50,true)==0,"Down/repeat defer key action");
        int action=arbiter.key(true,0,100,true);check(action==1,"One release action");window.volumeKey(action);
        check(window.getPage()==8&&rawUi().list.moving()==7&&WidgetShortcutOrder.indexOf(state().enabled,7)==1,"Production raw volume route reorders, not page navigation");
        save(window.borrowPhysicalFrame(null),"navigation-volume-full-preview.png");
        Bitmap arranged=window.borrowPhysicalFrame(null);
        for(int cy=40;cy<64;cy++)for(int cx=66;cx<126;cx++)
            check(arranged.getPixel(cx,cy)!=PodUi.SECONDARY,"Arrange clears Menu from the underlying sheet");
        int[] unchanged=state().enabled.clone();arbiter.key(true,1,200,true);arbiter.key(false,1,220,true);
        check(arbiter.key(true,0,250,true)==0&&arbiter.key(false,0,280,true)==0,"Accidental chord cannot screenshot or move selected row");
        arbiter.key(true,1,300,true);arbiter.key(false,1,320,true);
        // Both held together from 320 ms for the shortcut's full hold, then released.
        long release=320+WidgetScreenshotShortcut.HOLD_MS;
        check(arbiter.key(true,0,release,true)==0&&arbiter.key(false,0,release+30,true)==WidgetScreenshotShortcut.SCREENSHOT,"Qualified hold retains screenshot arbitration");
        check(Arrays.equals(unchanged,state().enabled),"Screenshot chord never moves selected row");
        rawUi().list.done();window.volumeKey(1);check(window.getPage()!=8,"Normal page navigation returns after Done");
        window.release();
    }
    private WidgetShortcutUi rawUi(){try{Field f=window.getClass().getDeclaredField("shortcutUi");f.setAccessible(true);return (WidgetShortcutUi)f.get(window);}catch(Exception e){throw new AssertionError(e);}}
    private void rawTap(float x,float y){window.handleRawPointer(0,x,y);window.handleRawPointer(1,x,y);window.handleRawGesture(x,y,x,y,80);}
    private static void tap(WidgetShortcutUi ui,float x,float y){ui.event(0,x,y);ui.event(1,x,y);}
    private void save(Bitmap b,String name){try{File dir=new File(getTargetContext().getExternalFilesDir(null),"widget-arrange-keys");check(dir.isDirectory()||dir.mkdirs(),"Fixture dir");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(b.compress(Bitmap.CompressFormat.PNG,100,out),"Synthetic preview export");}}
        catch(Exception error){throw new AssertionError(error);}}
    private void main(Runnable task){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{task.run();}catch(Throwable e){error.set(e);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
