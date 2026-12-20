package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
import static app.inairos.toolkit.LgRemotePanel.*;

/** Pairing and using an Apple TV, against a simulated one on the computer that an independent library runs (appletv_sim.py). */
final class AppleTv1078Checks {
    private static final String HOST="10.0.2.2";
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    AppleTv1078Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    private static JSONObject tv(String request)throws Exception{
        try(Socket s=new Socket(HOST,15002)){
            s.getOutputStream().write((request+"\n").getBytes(StandardCharsets.UTF_8));
            return new JSONObject(new BufferedReader(new InputStreamReader(s.getInputStream(),StandardCharsets.UTF_8)).readLine());
        }
    }
    private void expect(String pressed)throws Exception{
        String got="";
        for(int i=0;i<50 && !got.equals(pressed);i++){Thread.sleep(80);got=tv("").getJSONArray("log").toString();}
        check(got.equals(pressed),"expected "+pressed+" but the Apple TV received "+got);
        tv("clear");
    }
    private void save(Bitmap image,String name)throws IOException{
        File dir=new File(app.getExternalFilesDir(null),"audit/apple1078");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
    }
    private void shot(String name){
        test.runOnMainSync(()->{try{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote=remote.frame();
            save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE),name);
        }catch(IOException e){throw new AssertionError(e);}});
    }
    private void tap(int slot){
        test.runOnMainSync(()->{
            int token=remote.frame().keys()[slot];
            check(token!=0,"nothing at "+slot+" on "+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint());
            remote.act(token);
        });
    }
    private int rowAt(String name){return Arrays.asList(remote.frame().rows()).indexOf(name);}
    private void row(String name){
        int at=rowAt(name);
        check(at>=0,name+" missing from "+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint());
        int type=remote.frame().keys()[0];
        tap(type==PLATFORMS || type==PAIRED?DeviceListScroll.slot(at):FIRST+at);
    }
    private void await(BooleanSupplier ready,String what)throws Exception{
        long end=SystemClock.elapsedRealtime()+20000;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(40);
        check(ready.getAsBoolean(),what+" ("+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint()+") "+tv(""));
    }
    private void type(String text){
        for(String key:text.split(""))tap(1+Arrays.asList(TvDevicePickerFace.DIGITS).indexOf(key));
    }

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        check(AppleTv.keys(app).isEmpty(),"empty test store");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        AppleTv.searchPort=15353;
        tv("{\"forget\":false,\"asleep\":false,\"volume\":0.4,\"codes\":0,\"paired\":{},\"has_volume\":true}");tv("clear");
        Activity front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(6000,()->true)){
                check(AppleTv.read(app,WebOsDiscovery.lan(app),HOST,call).equals(new AppleTv.Info("Living Room",15001,true)),"it says its name and port");
            }
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});
            if(remote.frame().keys()[0]!=PAIRED)tap(DEVICE);
            if(remote.frame().keys()[STREAMING]!=0)tap(STREAMING);
            tap(ADD);shot("pair-streaming");
            row("Untested devices");
            check(remote.frame().title().equals("Untested devices") && remote.frame().hint().equals("Pairing or some buttons may not work")
                    && rowAt("Apple TV")==1 && rowAt("Roku")==2 && rowAt("Vizio TV")==4,"the untested list (from Streaming devices, those first)");
            shot("untested");
            tap(NAVIGATE);check(rowAt("Untested devices")>=0,"Back returns to the pairing list");
            row("Untested devices");row("Apple TV");shot("apple-search");
            check(remote.frame().hint().startsWith("Searching"),"it searches on its own");
            row("Enter IP address");shot("apple-address");type(HOST);tap(SUBMIT);
            await(()->remote.frame().title().equals("TV pairing code"),"the Apple TV shows a code");shot("apple-code");
            type("1234");tap(SUBMIT);
            await(()->remote.frame().hint().startsWith("That didn’t match"),"a wrong code asks for the new one");shot("apple-wrong");
            check(tv("").getInt("codes")==2 && tv("").getInt("paired")==0,"nothing is saved and a new code was shown");
            type("1111");tap(SUBMIT);
            await(()->remote.frame().keys()[0]==HUB && remote.frame().device().equals("Living Room"),"the right code pairs it");shot("apple-paired");
            check(tv("").getInt("paired")==1 && tv("").getString("name").equals("INAIR OS Toolkit"),"under Toolkit’s name");
            String id=AppleTv.keys(app).get(0);
            String stored=AppleTv.records(app).getString(id,"");
            check(!new String(SettingsBackup.encode(SettingsBackup.capture(app)),StandardCharsets.UTF_8).contains("Living Room"),"backups leave it out");

            tv("clear");tap(FIRST);
            await(()->remote.frame().keys()[0]==NAV,"it connects");shot("apple-navigation");
            expect("[[\"_systemInfo\"],[\"_touchStart\"]]");
            check(remote.frame().keys()[MENU]==0 && remote.frame().keys()[SETTINGS]==0,"no Menu or Settings button");
            int[] buttons={1,3,6,4,2,5,7};
            for(int i=0;i<buttons.length;i++){tap(2+i);expect("[["+buttons[i]+",1],["+buttons[i]+",2]]");}
            tap(NAVIGATE);
            await(()->remote.frame().volume().equals("40") && remote.frame().powerState()==PowerState.ON,"its volume and power show");shot("apple-controls");
            check(remote.frame().keys()[LgRemotePanel.MUTE]==0 && remote.frame().keys()[NUMBERS]==0,"no mute or channel keypad");
            int up=remote.frame().keys()[VOL_UP];
            tap(VOL_UP);await(()->remote.frame().volume().equals("45"),"volume follows");expect("[[8,1],[8,2]]");
            check(remote.frame().keys()[VOL_UP]==up,"a quick second tap still works");
            tap(DPAD_UP);expect("[[1,1],[1,2]]");
            tap(POWER);await(()->remote.frame().powerState()==PowerState.STANDBY,"Power puts it to sleep");expect("[[12,2]]");
            SystemClock.sleep(500);
            tap(POWER);await(()->remote.frame().powerState()==PowerState.ON,"and wakes it");expect("[[13,2]]");
            tv("{\"asleep\":true}");await(()->remote.frame().powerState()==PowerState.STANDBY,"a change made elsewhere shows");
            tv("{\"has_volume\":false}");

            // The Apple TV ends the connection while its remote is open.
            tv("{\"drop\":true,\"asleep\":false,\"silent\":true}"); // Nor does it answer what its power state is.
            await(()->{try{return tv("").getInt("clients")==1;}catch(Exception e){return false;}},"it reconnects");
            await(()->remote.frame().keys()[VOL_UP]==0,"without volume when the Apple TV can’t change it");
            tv("clear");tap(DPAD_DOWN);expect("[[2,1],[2,2]]");

            // Media Controls
            tv("clear");
            test.runOnMainSync(()->RemoteCastNotificationService.chooseRemote(app,id));
            SystemClock.sleep(1500);
            check(RemoteMedia.kind(id).equals("Apple TV") && RemoteMedia.remoteFor(app,id).equals(id),"a media source with its own remote");
            check(RemoteMedia.control(app,id,4),"rewind");
            String media="";
            for(int i=0;i<60 && !media.contains("media");i++){Thread.sleep(80);media=tv("").getJSONArray("log").toString();}
            check(media.contains("[\"media\",7,-10"),"10 seconds back, not "+media+" "+Arrays.toString(RemoteMedia.state(app,id)));
            tv("clear");check(RemoteMedia.control(app,id,1),"play");expect("[[14,1],[14,2]]");

            // It forgot this Pod, or another device has its address.
            tv("{\"forget\":true,\"drop\":true}");
            await(()->rowAt("Apple TV needs pairing again")>=0 && rowAt("Pair again")>=0,"a forgotten pairing says so");shot("apple-again");
            tv("{\"forget\":false}");row("Pair again");
            await(()->remote.frame().title().equals("TV pairing code"),"a new code");
            type("1111");tap(SUBMIT);
            await(()->remote.frame().keys()[0]==HUB,"pairs again");
            check(AppleTv.keys(app).equals(List.of(id)) && !AppleTv.records(app).getString(id,"").equals(stored),"in the same entry");
            byte[] wrong=new byte[32];wrong[0]=1;
            JSONObject other=new JSONObject(AppleTv.records(app).getString(id,""));
            AppleTv.records(app).edit().putString(id,other.put("pin",android.util.Base64.encodeToString(wrong,2)).toString()).commit();
            tv("clear");test.runOnMainSync(()->remote.open(id));
            await(()->rowAt("Connect again")>=0 || rowAt("Pair again")>=0,"a changed key is refused");
            check(tv("").getJSONArray("log").length()==0,"and no button was sent");

            test.runOnMainSync(()->remote.visible(false));
            tv("{\"has_volume\":true,\"silent\":false}");
            check(AppleTv.forget(app,id) && AppleTv.keys(app).isEmpty(),"Forget removes it");
        }finally{
            if(remote!=null)test.runOnMainSync(()->remote.visible(false));
            test.runOnMainSync(front::finish);
            AppleTv.records(app).edit().clear().commit();
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            SystemClock.sleep(400);
        }
    }
}
