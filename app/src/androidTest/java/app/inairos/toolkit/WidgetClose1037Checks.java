package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;

final class WidgetClose1037Checks {
    private final Instrumentation test;
    private PodWidgetDeckWindowView view;
    private int exits;
    private final java.util.List<Integer> media=new java.util.ArrayList<>();
    private final Bitmap sample=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
    WidgetClose1037Checks(Instrumentation test){this.test=test;}
    private static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
    private void main(Runnable work){
        AtomicReference<Throwable> error=new AtomicReference<>();
        test.runOnMainSync(()->{try{work.run();}catch(Throwable e){error.set(e);}});
        if(error.get()!=null)throw new AssertionError(error.get());
    }
    private void tap(int x,int y){
        view.handleRawPointer(MotionEvent.ACTION_DOWN,x,y);view.handleRawPointer(MotionEvent.ACTION_UP,x,y);
        view.handleRawGesture(x,y,x,y,90);
    }
    void run()throws Exception{
        Context app=test.getTargetContext();
        float[] touch=PodWidgetSetupLayout.bounds(PodWidgetSetupLayout.CLOSE_TOUCH),always=PodWidgetSetupLayout.bounds(PodWidgetSetupLayout.CLOSE_ALWAYS);
        check(touch[0]==160 && touch[2]==always[0] && always[2]==PodWidgetSetupLayout.CHOICE_RIGHT,"the Close (X) icon choice lines up with the rows above");
        check(PodWidgetSetupLayout.actionAt(170,312)==PodWidgetSetupLayout.CLOSE_TOUCH
                && PodWidgetSetupLayout.actionAt(345,312)==PodWidgetSetupLayout.CLOSE_ALWAYS,"and both of its buttons can be tapped");
        java.io.File dir=new java.io.File(app.getExternalFilesDir(null),"audit/close1037");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        main(()->{
            Bitmap page=PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",PodWidgetDeckActivity.DeckState.empty(),WidgetPages.WIDGET_SETUP);
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,"widget-setup.png"))){page.compress(Bitmap.CompressFormat.PNG,100,out);}
            catch(java.io.IOException e){throw new AssertionError(e);}
        });
        main(()->{
            PodWidgetDeckWindowView.Host host=(PodWidgetDeckWindowView.Host)Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class<?>[]{PodWidgetDeckWindowView.Host.class},(o,m,args)->{
                    if(m.getName().equals("onExit"))exits++;
                    if(m.getName().equals("onMediaAction"))media.add((Integer)args[1]);
                    if(m.getReturnType()==boolean.class)return false;
                    if(m.getReturnType()==int.class)return 0;
                    if(m.getReturnType()==long.class)return 0L;
                    return null;
                });
            view=new PodWidgetDeckWindowView(app,host);view.layout(0,0,416,416);
            view.setEnabledPages(new int[]{0,13});view.showPage(0);
            sample.eraseColor(0xffbb2299);
        });
        SystemClock.sleep(PageIndicator.SHOW_MS+150);
        main(()->{
            check(view.applyIndicatorMask(sample).getPixel(320,54)!=sample.getPixel(320,54),"idle X still visible");
            tap(320,54);check(exits==0,"first hidden tap must only reveal X");
            check(view.applyIndicatorMask(sample).getPixel(320,54)==sample.getPixel(320,54),"X revealed");
            tap(320,54);check(exits==1,"visible X closes once across raw replay");
            view.handleRawPointer(0,320,54);view.handleRawPointer(2,202,180);view.handleRawPointer(1,320,54);
            check(exits==1,"drag back to X cannot close");
            view.handleRawPointer(0,320,54);view.handleRawPointer(5,320,54);view.handleRawPointer(1,320,54);
            check(exits==1,"multitouch cannot close");
            view.handleRawPointer(0,320,54);view.setCloseMode(1);view.handleRawPointer(1,320,54);
            check(exits==1,"changing mode cancels the armed close");
            tap(320,54);check(exits==2,"Always closes on the first tap");
            view.setCloseMode(0);view.showPage(13);
        });
        SystemClock.sleep(PageIndicator.SHOW_MS+120);
        main(()->{
            tap(208,276);check(view.getPage()==WidgetPages.TV_REMOTE && exits==2,"first tap opens remote while X hidden");
            view.showPage(WidgetPages.REMOTE_CONTROLS);tap(288,169);
            check(view.getPage()==1,"enter Media Controls from Remote Controls");
            String[] lg={"cast:LG webOS","Example","Fixture","3",Long.toString(MediaWidgetLayout.SPLIT|MediaWidgetLayout.ONCE|6),"0","0","fixture","test-command","manual"};
            view.setMediaTimeline(lg);
            for(int x:new int[]{180,235}){
                view.handleRawPointer(0,x,246);
                view.handleRawHold(x,246,700);view.handleRawHold(x,246,1000);
                view.handleRawPointer(1,x,246);view.handleRawGesture(x,246,x,246,1050);
            }
            check(media.equals(java.util.List.of(MediaWidgetLayout.PLAY,MediaWidgetLayout.PAUSE)),"holding LG Play or Pause emits one action each: "+media);
            sample.recycle();
        });
        check(SettingsSearch.search("Close button").stream().anyMatch(e->e.title().equals(WidgetCloseButton.TITLE))
                && AllSettingsCatalog.rows().stream().anyMatch(r->r.name().equals(WidgetCloseButton.TITLE) && r.foundIn(SettingsSearch.search("Close button"))),"both searches");
    }
}
