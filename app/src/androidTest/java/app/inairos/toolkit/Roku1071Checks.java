package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static app.inairos.toolkit.LgRemotePanel.*;

/** The Roku remote against a simulated Roku, and the pages that offer "+ …" when they are empty. */
final class Roku1071Checks {
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    Roku1071Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    /** Uses only classes that earlier builds have. */
    void pages()throws Exception{
        int[] keys=new int[LENGTH];keys[0]=PAIRED;
        keys[ADD]=MIN_TOKEN+1;keys[PICK_FIRST]=MIN_TOKEN+4;
        List<String> wrong=new ArrayList<>();
        if(slot(keys,132,70)!=ADD || slot(keys,284,70)!=ADD)wrong.add("the whole Pair link can be tapped");
        for(int page:new int[]{AndroidWidgetStore.PAGE,WidgetPages.WALLPAPER}){
            Bitmap[] image={null};
            test.runOnMainSync(()->image[0]=PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",PodWidgetDeckActivity.DeckState.empty(),page));
            Rect link=cyan(image[0],new Rect(90,268,326,300));
            save(image[0],page==WidgetPages.WALLPAPER?"empty-wallpaper":"empty-widget");
            if(Math.abs(link.centerX()-208)>3 || Math.abs(link.centerY()-285)>3 || link.width()<80)wrong.add("page "+page+" offers a centered cyan link, not "+link);
        }
        if(SettingsSearch.search("roku").stream().noneMatch(found->found.title().equals("Paired devices")))wrong.add("search finds Roku");
        check(wrong.isEmpty(),wrong.size()+" missing: "+String.join("; ",wrong));
    }
    /** The Android Widget Menu with a widget, and no Menu without one. */
    void widgetMenu(){
        Throwable[] failed={null};
        test.runOnMainSync(()->{try{AndroidWidgetMenuChecks.verify(app);}catch(Throwable t){failed[0]=t;}});
        if(failed[0]!=null)throw new AssertionError(failed[0]);
        int[] none=AndroidWidgetStore.get(app).podShape();
        check(!AndroidWidgetResize.allows(none,AndroidWidgetControls.MENU) && AndroidWidgetResize.allows(none,26),"an empty page only adds a widget");
    }
    /** Waiting for the display, and choosing a new photo while the current one is kept. */
    void waiting()throws Exception{
        AndroidWidgetStore widget=AndroidWidgetStore.get(app);WallpaperStore photo=WallpaperStore.get(app);
        check(widget.id()<0 && !photo.hasPhoto(),"empty test pages");
        File saved=new File(app.getFilesDir(),"wallpaper/photo.jpg");
        var prefs=app.getSharedPreferences(WallpaperStore.PREFS,0);
        try{
            WidgetSetupHandoff.request(app);page(AndroidWidgetStore.PAGE,"waiting-widget");
            WidgetSetupHandoff.request(app,WidgetSetupHandoff.TARGET_WALLPAPER);page(WidgetPages.WALLPAPER,"waiting-wallpaper");
            check(saved.getParentFile().isDirectory()||saved.getParentFile().mkdirs(),"photo folder");
            try(FileOutputStream out=new FileOutputStream(saved)){out.write(1);}
            prefs.edit().putInt("photo_w",4).putInt("photo_h",4).commit();
            photo.beginChange(SystemClock.elapsedRealtime()+60000);
            check(photo.changing(),"choosing a new photo");
            page(WidgetPages.WALLPAPER,"new-wallpaper");
        }finally{
            photo.endChange("test");WidgetSetupHandoff.clear(app);
            prefs.edit().remove("photo_w").remove("photo_h").commit();
            check(saved.delete(),"test photo removed");
        }
    }
    private void page(int page,String name){
        test.runOnMainSync(()->{try{save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",PodWidgetDeckActivity.DeckState.empty(),page),name);}
            catch(IOException e){throw new AssertionError(e);}});
    }
    static Rect cyan(Bitmap image,Rect area){
        Rect found=new Rect(999,999,-1,-1);
        for(int y=area.top;y<area.bottom;y++)for(int x=area.left;x<area.right;x++){
            int c=image.getPixel(x,y);
            if(Color.green(c)>150 && Color.blue(c)>170 && Color.red(c)<140)found.set(Math.min(found.left,x),Math.min(found.top,y),Math.max(found.right,x),Math.max(found.bottom,y));
        }
        return found;
    }
    private void save(Bitmap image,String name)throws IOException{
        File dir=new File(app.getExternalFilesDir(null),"audit/roku1071");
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
    private void row(String name){
        int at=Arrays.asList(remote.frame().rows()).indexOf(name);
        check(at>=0,name+" missing from "+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint());
        tap(remote.frame().keys()[0]==PLATFORMS?DeviceListScroll.slot(at):FIRST+at);
    }
    private void await(BooleanSupplier ready,String what)throws Exception{
        long end=SystemClock.elapsedRealtime()+12000;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(40);
        check(ready.getAsBoolean(),what+" ("+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint()+")");
    }

    /** Answers device-info and records keys. Like some receivers, it keeps the connection open after a key. */
    static final class Roku implements AutoCloseable {
        final ServerSocket server;
        final BlockingQueue<String> pressed=new LinkedBlockingQueue<>();
        volatile int status=200;
        volatile boolean tv=true;
        volatile String mode="PowerOn",udn="015e5108-9000-1046-8035-b0a737964dfb";
        private final List<Socket> open=Collections.synchronizedList(new ArrayList<>());
        Roku(InetAddress local)throws IOException{
            server=new ServerSocket(RokuTv.PORT,16,local);
            new Thread(()->{while(!server.isClosed())try{Socket s=server.accept();open.add(s);new Thread(()->serve(s)).start();}catch(IOException closed){return;}}).start();
        }
        private void serve(Socket s){
            try{
                BufferedReader in=new BufferedReader(new InputStreamReader(s.getInputStream(),StandardCharsets.US_ASCII));
                String request=in.readLine();
                for(String line=in.readLine();line!=null && !line.isEmpty();)line=in.readLine();
                String body="";
                if(status!=200)body="refused";
                else if(request.startsWith("GET /query/device-info "))
                    body="<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n<device-info>\n<udn>"+udn+"</udn>\n<is-tv>"+tv+"</is-tv>\n"
                            +"<friendly-device-name>Roku TV</friendly-device-name>\n<user-device-name>Living room Roku</user-device-name>\n<power-mode>"+mode+"</power-mode>\n</device-info>";
                else if(request.startsWith("POST /keypress/")){
                    String key=request.split(" ")[1].substring(10);
                    pressed.add(key);
                    if(key.startsWith("Power"))mode=key.equals("PowerOn")?"PowerOn":"Ready";
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nServer: Roku\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    return;
                }
                else if(request.startsWith("POST /launch/"))pressed.add(request.split(" ")[1]);
                s.getOutputStream().write(("HTTP/1.1 "+status+(status==200?" OK":" Forbidden")+"\r\nContent-Type: text/xml\r\nContent-Length: "
                        +body.length()+"\r\n\r\n"+body).getBytes(StandardCharsets.UTF_8));
                s.close();
            }catch(IOException ended){/* The client closed first. */}
        }
        void expect(String key)throws Exception{
            String got=pressed.poll(6,TimeUnit.SECONDS);
            check(key.equals(got),"expected "+key+" but the Roku received "+got);
        }
        public void close()throws IOException{server.close();for(Socket s:open)s.close();}
    }

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        check(RokuTv.advertised("HTTP/1.1 200 OK\r\nST: roku:ecp\r\nUSN: uuid:roku:ecp:X1\r\n")
                && RokuTv.advertised("HTTP/1.1 200 OK\r\nCache-Control: max-age=3600\r\nUSN: uuid:roku:ecp:X1\r\n")
                && !RokuTv.advertised("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\nSERVER: Samsung\r\n")
                && !RokuTv.advertised("M-SEARCH * HTTP/1.1\r\nST: roku:ecp\r\n"),"search replies");
        String deep="<a>".repeat(12000)+"</a>".repeat(12000);
        try{RokuTv.Info.parse(deep.getBytes(StandardCharsets.UTF_8));throw new AssertionError("deep XML accepted");}
        catch(org.xml.sax.SAXException refused){/* Refused before building a tree. */}
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        check(TvRemoteDevices.keys().isEmpty() && RokuTv.keys(app).isEmpty(),"empty test stores");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        Activity front=null;
        try(Roku roku=new Roku(local)){
            front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});
            if(remote.frame().keys()[0]!=PAIRED)tap(DEVICE);if(remote.frame().keys()[STREAMING]!=0)tap(STREAMING);
            tap(ADD);
            check(remote.frame().rows().length==3,"three kinds of streaming device");shot("pair-streaming");
            row(UNTESTED);row("Roku");
            check(remote.frame().title().equals("Roku"),"Roku setup");
            check(remote.frame().hint().startsWith("Searching · "),"the search starts on its own");shot("roku-search");
            row("Enter IP address");
            for(char c:"172.31.250.9".toCharArray())tap(c=='.'?10:c=='0'?11:c-'0');
            tap(SUBMIT);
            await(()->remote.frame().hint().equals("Not on this network"),"an address behind the router is refused");
            row("Enter IP address");
            for(char c:local.getHostAddress().toCharArray())tap(c=='.'?10:c=='0'?11:c-'0');
            shot("roku-address");
            tap(SUBMIT);
            await(()->Arrays.asList(remote.frame().rows()).contains("Save Living room Roku"),"the Roku is found by name");
            shot("roku-save");
            check(RokuTv.keys(app).isEmpty(),"nothing is saved before the owner agrees");
            row("Save Living room Roku");
            check(remote.frame().keys()[0]==HUB && remote.frame().device().equals("Living room Roku"),"saved and selected");
            String id=RokuTv.keys(app).get(0);
            check(!app.getSharedPreferences("roku_devices",0).getAll().toString().contains("serial"),"only name, address and ID are saved");
            check(!new String(SettingsBackup.encode(SettingsBackup.capture(app)),StandardCharsets.UTF_8).contains("015e5108"),"backups leave saved Rokus out");
            tap(FIRST);
            await(()->remote.frame().keys()[0]==NAV,"the remote opens on navigation");shot("roku-navigation");
            check(roku.pressed.isEmpty(),"connecting presses nothing");
            String[] names={"Up","Left","Select","Right","Down","Back","Home"};
            for(int i=0;i<names.length;i++){tap(2+i);roku.expect(names[i]);}
            check(remote.frame().keys()[SELECT_START]==0,"Select is a plain press");
            tap(MENU);roku.expect("Info");
            tap(NAVIGATE);
            check(remote.frame().keys()[0]==CONTROLS,"TV controls");shot("roku-tv-controls");
            tap(VOL_UP);roku.expect("VolumeUp");tap(LgRemotePanel.MUTE);roku.expect("VolumeMute");
            tap(CHANNEL_DOWN);roku.expect("ChannelDown");
            tap(INPUT);check(remote.frame().rows()[0].equals("Live TV"),"Live TV leads the inputs");shot("roku-inputs");row("HDMI 2");roku.expect("InputHDMI2");
            tap(POWER);roku.expect("PowerOff");
            await(()->remote.frame().powerState()==PowerState.STANDBY,"power follows the TV");
            SystemClock.sleep(400);tap(POWER);roku.expect("PowerOn");
            await(()->remote.frame().powerState()==PowerState.ON,"on again");
            roku.mode="Unlisted";SystemClock.sleep(400);tap(POWER);roku.expect("Power");
            await(()->remote.frame().powerState()==PowerState.UNKNOWN,"an unfamiliar power report stays unknown");

            // It stays open behind the list, and a lost connection there only clears the mark.
            tap(DEVICE);
            check(remote.frame().live() && Arrays.asList(remote.frame().rows()).equals(List.of("Living room Roku")),"still connected");shot("roku-list");
            tap(PICK_FIRST);
            check(remote.frame().keys()[0]==NAV,"returns to the same remote");
            roku.status=403;tap(2);
            await(()->Arrays.asList(remote.frame().rows()).contains(RokuSetup.CONTROL_OFF),"says which Roku setting to change");shot("roku-control-off");
            roku.status=200;roku.pressed.clear();
            roku.udn="015e5108-9000-1046-8035-000000000000";row("Connect again");
            await(()->remote.frame().title().equals("Roku remote") && remote.frame().keys()[0]==LIST,"another Roku at this address is refused");
            check(roku.pressed.isEmpty(),"and receives no keys");
            roku.udn="015e5108-9000-1046-8035-b0a737964dfb";roku.tv=false;row("Connect again");
            await(()->remote.frame().keys()[0]==NAV,"reconnects");
            tap(NAVIGATE);
            check(remote.frame().keys()[0]==HUB,"a streaming stick has no TV controls page");shot("roku-stick");
            TvWake.rename(app,id,"Bedroom");
            check(RokuTv.label(app,id).equals("Bedroom"),"rename");
            check(RokuTv.save(app,local.getHostAddress(),RokuTv.Info.parse(("<device-info><udn>015e5108-9000-1046-8035-b0a737964dfb</udn></device-info>").getBytes(StandardCharsets.UTF_8))).equals(id)
                    && RokuTv.label(app,id).equals("Bedroom"),"saving it again keeps its name");
            test.runOnMainSync(()->remote.visible(false));
            Activity setup=test.startActivitySync(new Intent(app,TvRemoteSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SystemClock.sleep(1500);
            save(test.getUiAutomation().takeScreenshot(),"paired-devices-page");
            test.runOnMainSync(setup::finish);
            check(RokuTv.forget(app,id) && RokuTv.keys(app).isEmpty(),"forget");
        }finally{
            test.runOnMainSync(()->{if(remote!=null)remote.visible(false);});
            for(String id:RokuTv.keys(app))RokuTv.forget(app,id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            if(front!=null){Activity done=front;test.runOnMainSync(done::finish);}
        }
    }
}
