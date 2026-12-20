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
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.*;
import org.json.JSONObject;
import static app.inairos.toolkit.LgRemotePanel.*;

/** The Vizio TV remote against a simulated SmartCast TV on the emulator's own network address (second port only). */
final class Vizio1085Checks {
    private static final String CODE="5931", TOKEN="Zfixture-auth-0123456789";
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    Vizio1085Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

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
    private void digits(String value){for(char c:value.toCharArray())tap(c=='.'?10:c=='0'?11:c-'0');}
    private void await(BooleanSupplier ready,String what)throws Exception{
        long end=SystemClock.elapsedRealtime()+14000;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(40);
        check(ready.getAsBoolean(),what+" ("+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())+" "+remote.frame().hint()+")");
    }
    private void shot(String name){
        test.runOnMainSync(()->{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();state.tvRemote=remote.frame();
            save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE),name);
        });
    }
    private void save(Bitmap image,String name){
        File dir=new File(app.getExternalFilesDir(null),"audit/vizio1085");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
        catch(IOException e){throw new AssertionError(e);}
    }

    /** A SmartCast TV: device info without a key; pairing; power and keys only with the token it gave. */
    static final class Tv implements AutoCloseable {
        final SSLServerSocket server;
        final BlockingQueue<String> keys=new LinkedBlockingQueue<>();
        volatile boolean tokenAccepted=true;
        volatile int power=1,starts;
        volatile long pending;
        volatile String failure="",client="";
        Tv(InetAddress local)throws Exception{
            server=(SSLServerSocket)FireTv1073Checks.Fire.identity().getServerSocketFactory().createServerSocket(VizioTv.PORTS[1],16,local);
            new Thread(()->{while(!server.isClosed())try(Socket s=server.accept()){serve(s);}catch(Exception ended){/* The client closed first, or refused this key. */}}).start();
        }
        private static String head(InputStream in)throws IOException{
            StringBuilder text=new StringBuilder();
            while(text.length()<8192 && text.indexOf("\r\n\r\n")<0){int b=in.read();if(b<0)throw new EOFException();text.append((char)b);}
            return text.toString();
        }
        private static void answer(OutputStream out,String body)throws IOException{
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+bytes.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);out.flush();
        }
        private static String status(String result){return "{\"STATUS\":{\"RESULT\":\""+result+"\",\"DETAIL\":\""+result+"\"}";}
        private void serve(Socket s)throws Exception{
            String request=head(s.getInputStream());
            int length=0;
            for(String line:request.split("\r\n"))if(line.toLowerCase(Locale.ROOT).startsWith("content-length:"))length=Integer.parseInt(line.substring(15).trim());
            byte[] raw=new byte[length];new DataInputStream(s.getInputStream()).readFully(raw);
            JSONObject body=length==0?new JSONObject():new JSONObject(new String(raw,StandardCharsets.UTF_8));
            String path=request.split(" ")[1],method=request.split(" ")[0];
            boolean authorized=tokenAccepted && request.contains("\r\nAUTH: "+TOKEN+"\r\n");
            OutputStream out=s.getOutputStream();
            switch(path){
                case "/state/device/deviceinfo" -> answer(out,status("SUCCESS")+",\"ITEMS\":[{\"CNAME\":\"deviceinfo\",\"VALUE\":{\"MODEL_NAME\":\"V435-J01\"}}]}");
                case "/pairing/start" -> {
                    check(method.equals("PUT") && body.getString("DEVICE_ID").startsWith("toolkit-") && body.getString("DEVICE_NAME").equals("INAIR OS Toolkit"),"pairing start");
                    client=body.getString("DEVICE_ID");starts++;pending=1000+starts;
                    answer(out,status("SUCCESS")+",\"ITEM\":{\"CHALLENGE_TYPE\":1,\"PAIRING_REQ_TOKEN\":"+pending+"}}");
                }
                case "/pairing/pair" -> {
                    boolean right=CODE.equals(body.getString("RESPONSE_VALUE")) && body.getLong("PAIRING_REQ_TOKEN")==pending
                            && body.getInt("CHALLENGE_TYPE")==1 && client.equals(body.getString("DEVICE_ID"));
                    answer(out,right?status("SUCCESS")+",\"ITEM\":{\"AUTH_TOKEN\":\""+TOKEN+"\"}}":status("INVALID_PARAMETER")+"}");
                }
                case "/pairing/cancel" -> answer(out,status("SUCCESS")+"}");
                case "/state/device/power_mode" -> answer(out,authorized?status("SUCCESS")+",\"ITEMS\":[{\"CNAME\":\"power_mode\",\"VALUE\":"+power+"}]}"
                        :status("INVALID_AUTH_TOKEN")+"}");
                case "/key_command/" -> {
                    if(!authorized){answer(out,status("INVALID_AUTH_TOKEN")+"}");return;}
                    JSONObject key=body.getJSONArray("KEYLIST").getJSONObject(0);
                    check("KEYPRESS".equals(key.getString("ACTION")),"a key press");
                    int codeset=key.getInt("CODESET"),code=key.getInt("CODE");
                    if(codeset==11)power=code==0?0:1;
                    keys.add(codeset+","+code);
                    answer(out,status("SUCCESS")+"}");
                }
                default -> {failure="unexpected "+method+" "+path;answer(out,status("URI_NOT_FOUND")+"}");}
            }
        }
        void expect(String key)throws Exception{
            String got=keys.poll(8,TimeUnit.SECONDS);
            check(key.equals(got),"expected "+key+" but the TV received "+got);
        }
        public void close()throws IOException{server.close();}
    }

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        check(VizioTv.advertised("HTTP/1.1 200 OK\r\nST: urn:dial-multiscreen-org:device:dial:1\r\n")
                && !VizioTv.advertised("M-SEARCH * HTTP/1.1\r\nST: urn:dial-multiscreen-org:device:dial:1\r\n")
                && !VizioTv.advertised("HTTP/1.1 200 OK\r\nST: roku:ecp\r\n"),"search replies");
        check(TvSetup.Brand.VIZIO.untested() && !TvSetup.Brand.VIZIO.streaming(),"Vizio is an untested TV");
        check(!SettingsSearch.search("vizio").isEmpty(),"settings search finds Vizio");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        check(VizioTv.keys(app).isEmpty(),"empty test store");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        Activity front=null;
        try(Tv tv=new Tv(local)){
            front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});
            if(remote.frame().keys()[0]!=PAIRED)tap(DEVICE);
            if(remote.frame().keys()[TVS]!=0)tap(TVS);
            tap(ADD);shot("pair-tv");row(UNTESTED);
            check(Arrays.asList(remote.frame().rows()).indexOf("Vizio TV")<Arrays.asList(remote.frame().rows()).indexOf("Apple TV"),"Vizio is listed with the TVs");
            shot("untested");row("Vizio TV");
            check(remote.frame().hint().startsWith("Searching · "),"the search starts on its own");
            row("Enter IP address");digits(local.getHostAddress());tap(SUBMIT);
            await(()->remote.frame().title().equals("TV pairing code"),"the TV shows a code (found on its second port)");
            check(tv.starts==1,"one code requested");
            digits("1111");tap(SUBMIT);
            await(()->remote.frame().hint().contains("didn’t match"),"a wrong code asks for a new one");
            check(tv.starts==2 && VizioTv.keys(app).isEmpty(),"a new code, and nothing saved");
            digits(CODE.substring(0,2));shot("vizio-code");digits(CODE.substring(2));tap(SUBMIT);
            await(()->remote.frame().keys()[0]==HUB && !VizioTv.keys(app).isEmpty(),"paired and selected");
            String id=VizioTv.keys(app).get(0),stored=String.valueOf(VizioTv.records(app).getAll());
            check(VizioTv.label(app,id).equals("Vizio V435-J01"),"named after its model");
            check(!stored.contains(TOKEN) && !new String(SettingsBackup.encode(SettingsBackup.capture(app)),StandardCharsets.UTF_8).contains(local.getHostAddress()),
                    "the token is encrypted and backups leave the pairing out");
            java.lang.reflect.Method paired=LgRemoteController.class.getDeclaredMethod("paired",boolean.class);paired.setAccessible(true);
            List<?> tvs=(List<?>)paired.invoke(remote,false),streaming=(List<?>)paired.invoke(remote,true);
            check(tvs.contains(id) && !streaming.contains(id),"listed under TVs");
            tap(FIRST);
            await(()->remote.frame().keys()[0]==NAV,"the remote opens");shot("vizio-remote");
            check(tv.keys.isEmpty(),"connecting presses nothing");
            String[] codes={"3,8","3,1","3,2","3,7","3,0","4,0","4,15"};
            for(int i=0;i<codes.length;i++){tap(2+i);tv.expect(codes[i]);}
            tap(MENU);tv.expect("4,8");
            tap(slot(remote.frame().keys(),76,323));
            check(remote.frame().keys()[0]==CONTROLS,"the bottom left icon opens the TV's controls");shot("vizio-controls");
            check(remote.frame().keys()[CHANNEL_UP]!=0 && remote.frame().keys()[DPAD_UP]==0 && remote.frame().keys()[NUMBERS]==0,"channels, without number keys");
            tap(VOL_UP);tv.expect("5,1");tap(VOL_DOWN);tv.expect("5,0");tap(MUTE);tv.expect("5,4");
            tap(CHANNEL_UP);tv.expect("8,1");tap(CHANNEL_DOWN);tv.expect("8,0");
            tap(INPUT);tv.expect("7,1");
            tap(POWER);tv.expect("11,0");
            await(()->remote.frame().powerState()==PowerState.STANDBY,"reports standby after Power");
            SystemClock.sleep(500);tap(POWER);tv.expect("11,1");
            tap(NAVIGATE);check(remote.frame().keys()[0]==NAV,"Navigate returns to the D-pad");
            // Media Controls' buttons for the same TV.
            VizioTv.Remote media=new VizioTv.Remote(app,id,()->true);
            media.media(MediaWidgetLayout.PAUSE);tv.expect("2,2");media.media(4);tv.expect("2,1");
            media.media(5);tv.expect("2,0");media.media(MediaWidgetLayout.PLAY);tv.expect("2,3");
            media.close();
            check((Long.parseLong(RemoteMedia.state(app,id)[4])&MediaWidgetLayout.SPLIT)!=0,"Media Controls shows separate Play and Pause");
            // Voice commands for this TV: exact mute and play/pause, channel up and down, the next input; no numbers.
            for(String[] voice:new String[][]{{"tv_mute","5,3"},{"tv_unmute","5,2"},{"tv_pause","2,2"},{"tv_play","2,3"},
                    {"tv_channel_up","8,1"},{"tv_channel_down","8,0"},{"tv_input","7,1"}}){
                String why=VoiceTv.run(app,id,voice[0],()->true);
                check(why==null,"voice "+voice[0]+": "+why);tv.expect(voice[1]);
            }
            check(VoiceTv.NO_NUMBERS.equals(VoiceTv.run(app,id,"tv_channel","7",()->true))
                    && tv.keys.poll(700,java.util.concurrent.TimeUnit.MILLISECONDS)==null,"voice: no number keys, and nothing sent");
            try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(8000,()->true)){
                check(VizioTv.read(app,null,local.getHostAddress(),VizioTv.pin(app,id),call).port()==VizioTv.PORTS[1],"the saved key still matches");
            }
            try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(8000,()->true)){
                VizioTv.read(app,null,local.getHostAddress(),"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",call);
                throw new AssertionError("pairing again with a different key went ahead");
            }catch(VizioTv.PairAgain changed){ /* Pairing again needs the key the TV was paired with. */ }
            TvWake.rename(app,id,"Den");check(VizioTv.label(app,id).equals("Den"),"rename");
            tv.tokenAccepted=false;tv.keys.clear();
            tap(2);
            await(()->remote.frame().keys()[0]==LIST && Arrays.asList(remote.frame().rows()).contains("Vizio TV needs pairing again"),
                    "a token the TV no longer accepts asks to pair again");shot("vizio-pair-again");
            check(tv.keys.isEmpty(),"and the TV receives no keys");
            test.runOnMainSync(()->remote.visible(false));
            VizioTv.Pairing other=new VizioTv.Pairing(null,local.getHostAddress(),VizioTv.PORTS[1],"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                    "Vizio TV","toolkit-other",1,7L,"");
            try{VizioTv.save(app,other,"synthetic-token",()->false);throw new AssertionError("a canceled pairing was saved");}
            catch(IOException canceled){check(VizioTv.keys(app).size()==1,"canceled setup saves nothing");}
            String second=VizioTv.save(app,other,"synthetic-token",()->true);
            check(!second.equals(id) && VizioTv.label(app,id).equals("Den"),"another TV at that address gets its own entry");
            VizioTv.forget(app,second);
            check(VizioTv.forget(app,id) && VizioTv.keys(app).isEmpty(),"forget");
            check(tv.failure.isEmpty(),tv.failure);
        }finally{
            test.runOnMainSync(()->{if(remote!=null)remote.visible(false);});
            for(String id:VizioTv.keys(app))VizioTv.forget(app,id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            if(front!=null){Activity done=front;test.runOnMainSync(done::finish);}
        }
    }

    /** The main app's setup card has a Vizio button, and its popup has a title, an X and a normal-size button. */
    void card()throws Exception{
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app,true);TvRemoteDevices.init(app);
        Activity page=test.startActivitySync(new Intent(app,TvRemoteSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            android.widget.Button[] button={null};
            test.runOnMainSync(()->{
                button[0]=find(page.getWindow().getDecorView(),android.widget.Button.class,"Set up Vizio TV");
                check(button[0]!=null,"Set up Vizio TV on the setup page");
                button[0].requestRectangleOnScreen(new android.graphics.Rect(0,0,100,PodUi.dp(page,90)),true);
            });
            SystemClock.sleep(700);save(test.getUiAutomation().takeScreenshot(),"untested-card");
            test.runOnMainSync(()->button[0].performClick());
            SystemClock.sleep(1200);
            save(test.getUiAutomation().takeScreenshot(),"popup-vizio");
            test.runOnMainSync(()->{
                List<android.view.View> views=android.view.inspector.WindowInspector.getGlobalWindowViews();
                check(views.size()>1,"a popup is open");
                android.view.View root=views.get(views.size()-1);
                ArrayList<android.view.View> close=new ArrayList<>();
                root.findViewsWithText(close,"Close",android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                check(close.size()==1 && close.get(0).getWidth()>=PodUi.dp(page,44),"the Vizio popup has an X");
                close.get(0).performClick();
            });
            SystemClock.sleep(300);
        }finally{
            test.runOnMainSync(page::finish);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
        }
    }
    private static <T extends android.widget.TextView> T find(android.view.View view,Class<T> kind,String text){
        if(kind.isInstance(view) && (text.isEmpty() || text.contentEquals(((T)view).getText())))return kind.cast(view);
        if(view instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            T found=find(group.getChildAt(i),kind,text);if(found!=null)return found;
        }
        return null;
    }
}
