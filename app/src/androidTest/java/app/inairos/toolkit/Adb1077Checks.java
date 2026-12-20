package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;
import static app.inairos.toolkit.LgRemotePanel.*;

/** The ADB remote against a simulated device, Google Cast skipping, and the time left in searches and waits. */
final class Adb1077Checks {
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    Adb1077Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    /** Asks for a signature, like a device with debugging authorization, and records the keys it is sent. */
    static final class Device implements AutoCloseable {
        final ServerSocket server;
        final BlockingQueue<String> commands=new LinkedBlockingQueue<>();
        volatile boolean trusted=true;
        volatile int connections;
        private final List<Socket> open=Collections.synchronizedList(new ArrayList<>());
        Device(InetAddress local)throws IOException{
            server=new ServerSocket(0,8,local);
            new Thread(()->{while(!server.isClosed())try{Socket s=server.accept();open.add(s);new Thread(()->serve(s)).start();}catch(IOException closed){return;}}).start();
        }
        private void serve(Socket s){
            try{
                DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
                check(AdbMediaWire.read(in).command==AdbMediaWire.CNXN,"the client speaks first");
                out.write(AdbMediaWire.encode(AdbMediaWire.AUTH,1,0,new byte[20]));
                AdbMediaWire.Packet answer=AdbMediaWire.read(in);
                check(answer.command==AdbMediaWire.AUTH && answer.a==2 && answer.data.length==256,"a signature answers the challenge");
                if(!trusted){out.write(AdbMediaWire.encode(AdbMediaWire.AUTH,1,0,new byte[20]));in.read();s.close();return;}
                out.write(AdbMediaWire.encode(AdbMediaWire.CNXN,0x01000000,4096,"device::simulated\0".getBytes(StandardCharsets.UTF_8)));
                connections++;
                for(int id=40;;id++){
                    AdbMediaWire.Packet next=AdbMediaWire.read(in);
                    if(next.command!=AdbMediaWire.OPEN)continue; // Replies to the previous button.
                    commands.add(new String(next.data,StandardCharsets.UTF_8));
                    out.write(AdbMediaWire.encode(AdbMediaWire.OKAY,id,next.a,new byte[0]));
                    out.write(AdbMediaWire.encode(AdbMediaWire.WRTE,id,next.a,"__TOOLKIT_EXIT__0\n".getBytes(StandardCharsets.UTF_8)));
                    out.write(AdbMediaWire.encode(AdbMediaWire.CLSE,id,next.a,new byte[0]));
                }
            }catch(IOException ended){/* The client left. */}
        }
        void expect(int key)throws Exception{
            String got=commands.poll(6,TimeUnit.SECONDS);
            check(("shell:input keyevent "+key+"; echo __TOOLKIT_EXIT__$?\0").equals(got),"expected key "+key+" but the device was sent "+got);
        }
        void drop()throws IOException{for(Socket s:open)s.close();}
        public void close()throws IOException{server.close();drop();}
    }

    private void save(Bitmap image,String name)throws IOException{
        File dir=new File(app.getExternalFilesDir(null),"audit/adb1077");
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
            check(token!=0,"nothing at "+slot+" on "+remote.frame().title()+" "+Arrays.toString(remote.frame().rows()));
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
        long end=SystemClock.elapsedRealtime()+12000;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(40);
        check(ready.getAsBoolean(),what+" ("+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint()+")");
    }

    /** Earlier builds use ADB for media buttons only. */
    private void expectListed(){check(rowAt("Living room box")>=0,"TV Remote lists an ADB device");}

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);AdbMediaDevices.init(app);
        check(TvRemoteDevices.keys().isEmpty() && RokuTv.keys(app).isEmpty() && FireTv.keys(app).isEmpty() && AdbMediaDevices.keys().isEmpty(),"empty test stores");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        String alias=TvRemoteWire.newIdentity("toolkit-adb-");
        Activity front=null;
        String id="";
        try(Device device=new Device(local)){
            front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            AdbMediaDevices.Device saved=new AdbMediaDevices.Device("box1077","Living room box",local.getHostAddress(),device.server.getLocalPort(),alias);
            AdbMediaDevices.save(saved);id=saved.key();
            for(Class<?> page:List.of(MediaControlsSettingsActivity.class,AdbDevicesActivity.class,TvRemoteSetupActivity.class)){
                Activity shown=test.startActivitySync(new Intent(app,page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP));
                test.waitForIdleSync();SystemClock.sleep(900);
                save(test.getUiAutomation().takeScreenshot(),"page-"+page.getSimpleName());
                int prompt=app.getResources().getIdentifier("adb_approve_prompt","string",app.getPackageName()); // Missing in earlier builds.
                if(shown instanceof AdbDevicesActivity && prompt!=0){
                    String approve=app.getString(prompt,AdbMediaWire.fingerprint(alias));
                    test.runOnMainSync(()->{try{
                        java.lang.reflect.Field status=AdbDevicesActivity.class.getDeclaredField("status");status.setAccessible(true);
                        ((android.widget.TextView)status.get(shown)).setText(approve);
                    }catch(ReflectiveOperationException missing){throw new AssertionError(missing);}});
                    test.waitForIdleSync();SystemClock.sleep(500);
                    save(test.getUiAutomation().takeScreenshot(),"page-fingerprint");
                }
                test.runOnMainSync(shown::finish);
            }
            front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});
            if(remote.frame().keys()[0]!=PAIRED)tap(DEVICE);
            if(remote.frame().keys()[STREAMING]!=0)tap(STREAMING);
            expectListed();shot("paired-streaming");
            row("Living room box");
            await(()->remote.frame().title().equals("Trust this network?"),"the address is confirmed before anything is sent");shot("trust-network");
            check(device.connections==0 && rowAt(local.getHostAddress()+":"+saved.port+" · Wi-Fi")==0,"it shows where the keys would go");
            AdbMediaDevices.Device second=new AdbMediaDevices.Device("box1077b","Second port",saved.host,5555,"toolkit-adb-second");
            AdbMediaDevices.save(second);
            check(RemoteMedia.remoteFor(app,second.key()).equals(second.key()) && RemoteMedia.remoteFor(app,saved.key()).equals(saved.key()),"two devices at one address keep their own remotes");
            AdbMediaDevices.forget(second.key());
            row("Trust network");
            await(()->remote.frame().keys()[0]==NAV,"the remote opens on navigation");shot("adb-navigation");
            check(device.commands.isEmpty(),"connecting presses nothing");
            int[] order={KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_HOME};
            for(int i=0;i<order.length;i++){tap(2+i);device.expect(order[i]);}
            check(device.connections==1,"every button uses the same connection");
            navigation(device);
            check(remote.frame().keys()[0]==CONTROLS,"volume, mute and power");shot("adb-controls");
            tap(VOL_UP);device.expect(KeyEvent.KEYCODE_VOLUME_UP);tap(VOL_DOWN);device.expect(KeyEvent.KEYCODE_VOLUME_DOWN);
            tap(LgRemotePanel.MUTE);device.expect(KeyEvent.KEYCODE_VOLUME_MUTE);
            tap(POWER);tap(POWER);device.expect(KeyEvent.KEYCODE_POWER);
            check(device.commands.poll(700,TimeUnit.MILLISECONDS)==null,"a double tap sends Power once");
            check(remote.frame().keys()[MEDIA]!=0,"and opens Media Controls for the same device");
            // Voice commands: exact play and pause; its one mute key says it switched; no channels.
            check(VoiceTv.run(app,id,"tv_play",()->true)==null,"voice play");device.expect(KeyEvent.KEYCODE_MEDIA_PLAY);
            check(VoiceTv.run(app,id,"tv_pause",()->true)==null,"voice pause");device.expect(KeyEvent.KEYCODE_MEDIA_PAUSE);
            check(VoiceTv.MUTE_SWITCHED.equals(VoiceTv.run(app,id,"tv_mute",()->true)),"voice mute switches");
            device.expect(KeyEvent.KEYCODE_VOLUME_MUTE);
            check(VoiceTv.NO_CHANNELS.equals(VoiceTv.run(app,id,"tv_channel","7",()->true))
                    && device.commands.poll(700,TimeUnit.MILLISECONDS)==null,"voice: no channels, nothing sent");

            // A button can't reach a record that was replaced or forgotten after it was pressed.
            AdbMediaDevices.Device current=AdbMediaDevices.device(id);
            AdbMediaNetwork lan=AdbMediaNetwork.current(app);
            try(AdbMediaWire wire=new AdbMediaWire(lan.network,current.host,current.port)){
                wire.sendOnlyTo(saved);wire.authorize(alias,false);
                boolean refused=false;
                try{wire.press(KeyEvent.KEYCODE_DPAD_UP);}catch(IOException changed){refused=true;}
                check(refused && device.commands.poll(700,TimeUnit.MILLISECONDS)==null,"an old record sends nothing");
            }

            // The device can drop the connection, or forget the Pod's key, while its remote is open.
            device.trusted=false;device.drop();tap(VOL_UP);
            await(()->rowAt("Connect again")>=0,"a dropped connection offers to connect again");shot("adb-dropped");
            row("Connect again");
            await(()->rowAt("Authorize it again in ADB devices")>=0,"a refused key says what to do");shot("adb-refused");
            check(device.commands.isEmpty(),"and nothing else was sent");

            for(int key=0;key<400;key++){
                // Exact play (126) and pause (127) are for voice commands.
                boolean known=key>=85&&key<=90 || Set.of(3,4,19,20,21,22,23,24,25,26,82,126,127,164).contains(key);
                check(AdbMediaWire.allowed(key)==known,"key "+key);
            }
            for(String query:List.of("adb remote","unencrypted adb"))check(!SettingsSearch.search(query).isEmpty(),query+" finds ADB devices");
            check(!new String(SettingsBackup.encode(SettingsBackup.capture(app)),StandardCharsets.UTF_8).contains("box1077"),"backups leave saved devices out");
        }finally{
            if(remote!=null)test.runOnMainSync(()->remote.visible(false));
            if(front!=null){Activity page=front;test.runOnMainSync(page::finish);}
            if(!id.isEmpty())AdbMediaDevices.forget(id);
            TvRemoteWire.deleteIdentity(alias);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            SystemClock.sleep(400);
        }
    }
    private void navigation(Device device)throws Exception{
        tap(MENU);device.expect(KeyEvent.KEYCODE_MENU);
        for(int i=0;i<4;i++)tap(3);
        for(int i=0;i<4;i++)device.expect(KeyEvent.KEYCODE_DPAD_LEFT);
        tap(NAVIGATE);
    }

    /** Every device on the pairing lists searches on its own, and its page counts down. */
    void searches()throws Exception{
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        Activity front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});
            for(String kind:List.of("LG webOS TV","Samsung TV","Android TV / Google TV","Amazon Fire TV","Roku")){
                if(remote.frame().keys()[0]!=PAIRED)tap(DEVICE);
                int side=kind.startsWith("LG") || kind.startsWith("Samsung")?TVS:STREAMING;
                if(remote.frame().keys()[side]!=0)tap(side);
                tap(ADD);if(kind.equals("Roku"))row(UNTESTED);row(kind);
                check(remote.frame().title().equals(kind) && remote.frame().hint().startsWith("Searching · "),
                        kind+" searches when opened, not "+remote.frame().title()+" "+remote.frame().hint());
                check(remote.frame().keys()[DEVICE]==0,kind+" setup has no device menu");
                int address=remote.frame().keys()[FIRST+rowAt("Enter IP address")];
                String first=remote.frame().hint();
                await(()->!remote.frame().hint().equals(first),kind+" counts down");
                if(remote.frame().hint().startsWith("Searching"))
                    check(address!=0 && remote.frame().keys()[FIRST+rowAt("Enter IP address")]==address,"a press isn't lost while it counts");
                check(rowAt("Enter IP address")>=0,kind+" takes an address at any time");
                shot("search-"+kind.replaceAll("[^A-Za-z]",""));
                if(!kind.startsWith("Roku"))test.runOnMainSync(()->{remote.visible(false);remote.visible(true);});
            }
            // The last one is left to finish.
            long end=SystemClock.elapsedRealtime()+30000;
            while(remote.frame().hint().startsWith("Searching") && SystemClock.elapsedRealtime()<end)Thread.sleep(100);
            check(rowAt("Search again")>=0,"then it can be started again, not "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint());
            shot("search-ended");
        }finally{
            if(remote!=null)test.runOnMainSync(()->remote.visible(false));
            Activity page=front;test.runOnMainSync(page::finish);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            SystemClock.sleep(400);
        }
        waits();
    }
    private void waits(){
        long now=SystemClock.elapsedRealtime();
        test.runOnMainSync(()->{try{
            Bitmap wifi=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
            PodWifiBrowser.State state=new PodWifiBrowser.State();state.open=state.enabled=state.scanning=state.busy=true;state.scanUntil=now+6900;
            state.networks=List.of(new PodWifiBrowser.Network("a","Example connected network",1,-45,true,true,true,0),
                    new PodWifiBrowser.Network("b","Example personal network",2,-63,false,false,true,0));
            PodWifiBrowser.draw(new android.graphics.Canvas(wifi),SafeBitmapText.get(app),state);save(wifi,"wifi-scan");
            PodWidgetDeckActivity.DeckState deck=PodWidgetDeckActivity.DeckState.empty().withBluetooth(new BluetoothMouseUiState("Desk PC","Waiting for device",
                    "Waiting for the selected device to reconnect","Cancel",false,false,false,true,false,new String[0],-1,false,false,now+119500,-1,false,0,false,"",-1,
                    BluetoothMouseUiState.RADIO_ON,false,false,BluetoothMainButtonPolicy.Kind.CANCEL));
            save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",deck,WidgetPages.BLUETOOTH_MOUSE),"bluetooth-connect");
        }catch(IOException e){throw new AssertionError(e);}});
    }

    /** Previous and next appear only when the casting app reports them. */
    static void cast()throws Exception{
        JSONObject queue=new JSONObject().put("mediaSessionId",4).put("playerState","PLAYING").put("supportedMediaCommands",1|2|64|128);
        check(NetworkCastMedia.controlMessage(queue,3).getString("type").equals("QUEUE_UPDATE")
                && NetworkCastMedia.controlMessage(queue,3).getInt("jump")==1 && NetworkCastMedia.controlMessage(queue,2).getInt("jump")==-1,"next and previous");
        check(MediaWidgetLayout.tracks(NetworkCastMedia.actions(queue)),"both are shown");
        JSONObject single=new JSONObject().put("mediaSessionId",4).put("playerState","PLAYING").put("supportedMediaCommands",3);
        long flags=NetworkCastMedia.actions(single);
        check(!MediaWidgetLayout.tracks(flags) && NetworkCastMedia.controlMessage(single,3)==null,"neither without a queue");
        check(MediaWidgetLayout.actionAt(54,275,flags)==-1 && MediaWidgetLayout.actionAt(84,246,flags)==4 && MediaWidgetLayout.actionAt(332,246,flags)==5,"the rest move into the gap");
        check(MediaWidgetLayout.actionAt(54,275,NetworkCastMedia.actions(queue))==2,"previous keeps its place");
    }
    /** The time left, as the pages write it. */
    static void countdown(){
        check(Countdown.text("Searching",20000,0).equals("Searching · 20s") && Countdown.left(180000,0).equals("3:00")
                && Countdown.left(59001,0).equals("1:00") && Countdown.left(59000,0).equals("59s") && Countdown.left(500,1000).equals("0s"),"seconds and minutes");
        for(long now=0;now<3000;now+=7){
            long next=Countdown.next(3000,now);
            check(next>0 && !Countdown.left(3000,now).equals(Countdown.left(3000,now+next)) && Countdown.left(3000,now).equals(Countdown.left(3000,now+next-1)),"each tick changes the text "+now);
        }
        check(Countdown.next(3000,3000)==0 && Countdown.split("Searching · 7s")==12 && Countdown.split("192.168.1.2 · Wi-Fi")==-1,"and then stops");
    }
}
