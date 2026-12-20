package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;

/** Google Cast and Samsung YouTube receivers are added from Media Controls, on the Pod and in the main app. */
final class MediaSetup1075Checks {
    private final Instrumentation test;
    private final Context app;
    MediaSetup1075Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    private void save(Bitmap image,String name){
        File dir=new File(app.getExternalFilesDir(null),"audit/media1075");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
        catch(IOException e){throw new AssertionError(e);}
    }
    private static TextView find(View view,String text){
        if(view instanceof TextView label && view.isShown() && text.equals(label.getText().toString().replace(LastWords.NO_BREAK,' ').lines().findFirst().orElse("")))return label;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            TextView found=find(group.getChildAt(i),text);if(found!=null)return found;
        }
        return null;
    }
    private static String texts(View view){
        if(view instanceof TextView label)return "["+label.getText()+"]";
        StringBuilder all=new StringBuilder();
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)all.append(texts(group.getChildAt(i)));
        return all.toString();
    }
    private static void press(View root,String text){
        View target=find(root,text);check(target!=null,text+" is shown"+(target==null?", not "+texts(root):""));
        while(!target.performClick()){
            check(target.getParent() instanceof View,text+" can be tapped");
            target=(View)target.getParent();
        }
    }
    /** Reports a failure here instead of ending the app. */
    private void main(Runnable step){
        Throwable[] failed={null};
        test.runOnMainSync(()->{try{step.run();}catch(Throwable error){failed[0]=error;}});
        if(failed[0]!=null)throw new AssertionError(failed[0].getMessage(),failed[0]);
    }
    private void set(String name,Object value)throws Exception{
        Field field=RemoteCastNotificationService.class.getDeclaredField(name);field.setAccessible(true);field.set(null,value);
    }
    private void picker(String name){
        main(()->save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",null,1),name));
    }

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app,true);
        forget();
        try{settings();pod();}
        finally{
            RemoteCastNotificationService.pickerOpen=false;
            forget();SystemClock.sleep(400); // Let Android write the change before the test process ends.
            AppPreferences.setRemoteCastControlsEnabled(app,before);
        }
    }
    private void forget(){for(ManualMediaAddress.Kind kind:ManualMediaAddress.Kind.values())ManualMediaAddress.save(app,kind,null);}
    private void settings()throws Exception{
        Activity page=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            SystemClock.sleep(700);save(test.getUiAutomation().takeScreenshot(),"settings");
            main(()->press(page.getWindow().getDecorView(),"Media receivers"));
            SystemClock.sleep(700);
            main(()->{
                List<View> windows=android.view.inspector.WindowInspector.getGlobalWindowViews();
                View popup=windows.get(windows.size()-1);
                for(ManualMediaAddress.Kind kind:ManualMediaAddress.Kind.values())check(find(popup,kind.title)!=null,kind.title+" is offered");
                press(popup,ManualMediaAddress.Kind.CAST.title);
            });
            SystemClock.sleep(500);
            main(()->{
                List<View> windows=android.view.inspector.WindowInspector.getGlobalWindowViews();
                press(windows.get(windows.size()-1),"Enter IP address");
            });
            SystemClock.sleep(500);save(test.getUiAutomation().takeScreenshot(),"receiver-address");
        }finally{main(page::finish);}
    }
    private void pod()throws Exception{
        set("appContext",app);set("remoteEnabled",true);set("mediaVisible",true);
        main(()->RemoteCastNotificationService.pickerAction(80));
        String[][] sources=RemoteCastNotificationService.pickerRows(app);
        int add=sources.length-1;
        check("Add a source".equals(sources[add][0]),"the source list ends with Add a source");
        picker("choose-source");
        main(()->RemoteCastNotificationService.pickerAction(84+add));
        WebOsWidgetPicker.Frame kinds=RemoteCastNotificationService.lgFrame();
        check(kinds!=null && Arrays.stream(kinds.rows()).map(row->row[0]).toList().equals(List.of("LG TV","Google Cast","Samsung YouTube")),"three kinds of sources");
        picker("add-source");
        ManualMediaAddress.Kind chosen=RemoteCastNotificationService.pickerAction(kinds.tokens()[1]);
        check(chosen==ManualMediaAddress.Kind.CAST && !RemoteCastNotificationService.pickerOpen,"Google Cast opens its setup");
        check(RemoteCastNotificationService.pickerAction(kinds.tokens()[1])==null,"an old tap opens nothing");

        LgRemoteController[] remote={null};boolean[] returned={false};
        main(()->{
            remote[0]=new LgRemoteController(app,()->{});
            remote[0].mediaControls=()->returned[0]=true;
            remote[0].visible(true);remote[0].mediaOptions(chosen);
        });
        try{
            LgRemotePanel.Frame frame=remote[0].frame();
            check(frame.title().equals("Google Cast") && frame.keys()[LgRemotePanel.DEVICE]==0,"setup without a TV selector");
            deck(frame,"cast-setup");
            main(()->remote[0].act(frame.keys()[LgRemotePanel.FIRST]));
            for(int digit:new int[]{1,9,2,10,1,6,8,10,4,10,2})main(()->remote[0].act(remote[0].frame().keys()[digit]));
            deck(remote[0].frame(),"cast-address");
            main(()->remote[0].act(remote[0].frame().keys()[LgRemotePanel.SUBMIT]));
            check(remote[0].frame().title().equals("Cast port"),"then its port");
            main(()->remote[0].act(remote[0].frame().keys()[LgRemotePanel.SUBMIT]));
            check(ManualMediaAddress.read(app,chosen)!=null,"the address is saved, not "+remote[0].frame().title()+" "+remote[0].frame().hint());
            check(remote[0].frame().rows()[0].equals("Back to Media Controls"),"then the way back");
            deck(remote[0].frame(),"cast-saved");
            main(()->remote[0].act(remote[0].frame().keys()[LgRemotePanel.FIRST]));
            check(returned[0],"returns to Media Controls");
        }finally{main(()->remote[0].visible(false));}
        main(()->{
            PodWidgetDeckWindowView.Host host=(PodWidgetDeckWindowView.Host)java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{PodWidgetDeckWindowView.Host.class},(o,m,args)->{
                if(m.getReturnType()==boolean.class)return false;
                if(m.getReturnType()==int.class)return 0;
                if(m.getReturnType()==long.class)return 0L;
                return null;
            });
            PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(app,host);view.layout(0,0,416,416);
            view.setEnabledPages(new int[]{0,13});view.showPage(0);
            view.openRemotePage(WidgetPages.TV_REMOTE);check(view.getPage()==0,"setup can't replace another widget");
            view.showPage(13);
            view.openRemotePage(1);check(view.getPage()==1,"Media Controls");
            view.openRemotePage(WidgetPages.TV_REMOTE);check(view.getPage()==WidgetPages.TV_REMOTE,"its setup");
            view.openRemotePage(1);check(view.getPage()==1,"and back");
        });
    }
    private void deck(LgRemotePanel.Frame frame,String name){
        main(()->{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();state.tvRemote=frame;
            save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE),name);
        });
    }
}
