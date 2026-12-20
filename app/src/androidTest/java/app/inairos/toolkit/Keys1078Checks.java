package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static app.inairos.toolkit.LgRemotePanel.*;

/** The 123 button and its channel keypad, touched where they are drawn. Simulated TVs only. */
final class Keys1078Checks {
    private static final int X=308, UP=239, NUMBER=286, DOWN=333;
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    Keys1078Checks(Instrumentation test,LgRemoteController remote){this.test=test;this.remote=remote;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private void await(BooleanSupplier ready,String what)throws Exception{
        long end=SystemClock.elapsedRealtime()+10000;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(30);
        check(ready.getAsBoolean(),what+" ("+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint()+")");
    }
    void shot(String name){
        Throwable[] failed={null};
        test.runOnMainSync(()->{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();state.tvRemote=remote.frame();
            Bitmap image=PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE);
            File dir=new File(app.getExternalFilesDir(null),"audit/keys1078");
            try{
                check(dir.isDirectory()||dir.mkdirs(),"preview folder");
                try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
            }catch(Throwable error){failed[0]=error;}
        });
        if(failed[0]!=null)throw new AssertionError(failed[0]);
    }
    /** Both halves of a tap use the keys last sent to the Pod, as they do there. */
    private void touch(int[] keys,float x,float y){
        test.runOnMainSync(()->{
            Press press=new Press();
            press.event(0,x,y,keys,remote::act);press.event(1,x,y,keys,remote::act);
        });
    }
    void open(){
        touch(remote.frame().keys(),X,NUMBER);
        check(remote.frame().keys()[0]==NAME_ENTRY,"123 opens the channel keypad, not "+remote.frame().title());
    }
    void type(String number){
        int[] keys=remote.frame().keys(); // Quick typing arrives before the next picture does.
        for(char c:number.toCharArray()){
            int key=c=='-'||c=='.'?9:c=='0'?10:c-'1';
            if(keys[key+1]==0)keys=remote.frame().keys(); // The dash lights up after the first number.
            touch(keys,208+(key%3-1)*77,149+41*(key/3+.5f));
        }
        check(remote.frame().device().equals(number),"typed "+number+" but the page shows "+remote.frame().device());
    }
    void watch(){touch(remote.frame().keys(),208,344);}
    private void back(){touch(remote.frame().keys(),96,54);}
    private void choose(String name){
        test.runOnMainSync(()->{
            int[] keys=remote.frame().keys();
            if(keys[0]!=PAIRED){remote.act(keys[DEVICE]);keys=remote.frame().keys();}
            // TVs and Streaming devices list plain names.
            if(keys[TVS]!=0){remote.act(keys[TVS]);keys=remote.frame().keys();}
            int at=Arrays.asList(remote.frame().rows()).indexOf(name);
            if(at<0 && keys[STREAMING]!=0){remote.act(keys[STREAMING]);keys=remote.frame().keys();at=Arrays.asList(remote.frame().rows()).indexOf(name);}
            check(at>=0,name+" is paired");
            remote.act(keys[PICK_FIRST+at]);
        });
    }

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        check(RokuTv.keys(app).isEmpty() && SamsungTv.keys(app).isEmpty(),"empty test stores");
        for(String[] query:new String[][]{{"channel number","Remotes"},{"apple tv","Paired devices"},{"untested devices","Paired devices"}})
            check(SettingsSearch.search(query[0]).stream().anyMatch(found->found.title().equals(query[1])),query[0]+" finds "+query[1]);
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        Activity front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try(Roku1071Checks.Roku roku=new Roku1071Checks.Roku(local);SamsungFixture samsung=new SamsungFixture(local)){
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            RokuTv.save(app,local.getHostAddress(),RokuTv.Info.parse(("<device-info><udn>"+roku.udn+"</udn>"
                    +"<user-device-name>Den Roku</user-device-name></device-info>").getBytes(StandardCharsets.UTF_8)));
            String address=local.getHostAddress()+":"+samsung.tvPort();
            try(SamsungTv wire=new SamsungTv()){
                String token=wire.request(app,address);
                TvWake.rename(app,SamsungTv.save(app,address,wire.pin(),token,()->true),"Bedroom TV");
            }
            samsung.keys.clear();
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});

            choose("Bedroom TV");await(()->remote.frame().keys()[CHANNEL_UP]!=0,"Samsung connects");shot("samsung-remote");
            touch(remote.frame().keys(),X,UP);expect(samsung,"KEY_CHUP");
            touch(remote.frame().keys(),X,DOWN);expect(samsung,"KEY_CHDOWN");
            open();type("5-1");shot("samsung-keypad");back();
            check(remote.frame().keys()[0]==CONTROLS && samsung.keys.poll(700,TimeUnit.MILLISECONDS)==null,"Back changes nothing");
            open();type("120");watch();
            check(remote.frame().keys()[0]==CONTROLS,"Watch returns to the remote");
            for(String key:List.of("KEY_1","KEY_2","KEY_0","KEY_ENTER"))expect(samsung,key);
            open();type("5-1");watch();
            for(String key:List.of("KEY_5","KEY_PLUS100","KEY_1","KEY_ENTER"))expect(samsung,key);

            choose("Den Roku");await(()->remote.frame().keys()[0]==NAV,"Roku connects");
            touch(remote.frame().keys(),96,54);await(()->remote.frame().keys()[NUMBERS]!=0,"a Roku TV has channel numbers");shot("roku-remote");
            roku.pressed.clear();
            open();type("5.1");shot("roku-keypad");watch();
            roku.expect("/launch/tvinput.dtv?ch=5.1");
            await(()->remote.frame().keys()[0]==CONTROLS,"and returns to the remote");
            touch(remote.frame().keys(),X,UP);roku.expect("ChannelUp");
        }finally{
            test.runOnMainSync(()->{if(remote!=null)remote.visible(false);front.finish();});
            for(String id:RokuTv.keys(app))RokuTv.forget(app,id);
            for(String id:SamsungTv.keys(app))SamsungTv.forget(app,id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
        }
    }
    private static void expect(SamsungFixture samsung,String key)throws Exception{
        String got=samsung.keys.poll(6,TimeUnit.SECONDS);
        check(key.equals(got),"expected "+key+" but the Samsung TV received "+got);
    }
}
