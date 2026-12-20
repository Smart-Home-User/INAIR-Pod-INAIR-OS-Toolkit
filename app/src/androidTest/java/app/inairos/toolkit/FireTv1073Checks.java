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
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.*;
import org.json.JSONObject;
import static app.inairos.toolkit.LgRemotePanel.*;

/** The Fire TV remote against a simulated Fire TV on the emulator's own network address. */
final class FireTv1073Checks {
    private static final String CODE="4827", TOKEN="fixture-token-0123456789";
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    FireTv1073Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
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
        File dir=new File(app.getExternalFilesDir(null),"audit/fire1073");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
        catch(IOException e){throw new AssertionError(e);}
    }

    static final class Fire implements AutoCloseable {
        final InetAddress local;
        final ServerSocket apps;
        volatile SSLServerSocket secure;
        volatile SSLContext identity=identity();
        final BlockingQueue<String> actions=new LinkedBlockingQueue<>();
        volatile int status=200;
        volatile String failure="";
        Fire(InetAddress local)throws Exception{
            this.local=local;apps=new ServerSocket(FireTv.APPS_PORT,16,local);
            new Thread(()->{while(!apps.isClosed())try(Socket s=apps.accept()){serveApps(s);}catch(IOException closed){/* Next request. */}}).start();
        }
        static SSLContext identity()throws Exception{
            KeyPairGenerator keys=KeyPairGenerator.getInstance("RSA");keys.initialize(2048);KeyPair pair=keys.generateKeyPair();
            KeyStore store=KeyStore.getInstance("PKCS12");store.load(null,new char[0]);
            store.setKeyEntry("fixture",pair.getPrivate(),new char[0],new java.security.cert.Certificate[]{WebOs1034Checks.certificate(pair)});
            KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(store,new char[0]);
            SSLContext tls=SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),null,null);return tls;
        }
        private static String head(InputStream in)throws IOException{
            StringBuilder text=new StringBuilder();
            while(text.length()<8192 && text.indexOf("\r\n\r\n")<0){int b=in.read();if(b<0)throw new EOFException();text.append((char)b);}
            return text.toString();
        }
        private static void answer(OutputStream out,int status,String type,String body)throws IOException{
            out.write(("HTTP/1.1 "+status+" OK\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length()+"\r\nConnection: close\r\n\r\n"+body).getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        private void serveApps(Socket s)throws IOException{
            String request=head(s.getInputStream());
            check(request.contains(" /apps/FireTVRemote "),"only Fire TV's remote service");
            if(request.startsWith("GET "))answer(s.getOutputStream(),200,"text/xml","<service><name>FireTVRemote</name></service>");
            else{
                answer(s.getOutputStream(),201,"text/plain","");
                // The remote service takes a moment to start.
                if(secure==null)new Thread(()->{try{Thread.sleep(700);start();}catch(Exception e){failure=e.toString();}}).start();
            }
        }
        synchronized void start()throws Exception{
            if(secure!=null)return;
            SSLServerSocket server=(SSLServerSocket)identity.getServerSocketFactory().createServerSocket(FireTv.REMOTE_PORT,16,local);secure=server;
            new Thread(()->{while(!server.isClosed())try(Socket s=server.accept()){serveRemote(s);}catch(Exception ended){/* The client closed first, or refused this key. */}}).start();
        }
        void newKey()throws Exception{SSLServerSocket old=secure;secure=null;old.close();identity=identity();start();}
        private void serveRemote(Socket s)throws Exception{
            String request=head(s.getInputStream());
            int length=0;
            for(String line:request.split("\r\n"))if(line.toLowerCase(Locale.ROOT).startsWith("content-length:"))length=Integer.parseInt(line.substring(15).trim());
            byte[] body=new byte[length];new DataInputStream(s.getInputStream()).readFully(body);
            String path=request.split(" ")[1];
            if(!request.contains("X-Api-Key: ")){answer(s.getOutputStream(),403,"text/plain","");return;}
            if(path.equals("/v1/FireTV/pin/display"))answer(s.getOutputStream(),200,"application/json","{\"description\":\"OK\"}");
            else if(path.equals("/v1/FireTV/pin/verify")){
                boolean right=CODE.equals(new JSONObject(new String(body,StandardCharsets.UTF_8)).getString("pin"));
                answer(s.getOutputStream(),200,"application/json","{\"description\":\""+(right?TOKEN:"")+"\"}");
            }else if(status!=200 || !request.contains("X-Client-Token: "+TOKEN+"\r\n"))answer(s.getOutputStream(),status==200?403:status,"text/plain","");
            else{actions.add(path.substring(path.indexOf('=')+1));answer(s.getOutputStream(),200,"application/json","{\"description\":\"OK\"}");}
        }
        void expect(String action)throws Exception{
            String got=actions.poll(8,TimeUnit.SECONDS);
            check(action.equals(got),"expected "+action+" but the Fire TV received "+got);
        }
        public void close()throws IOException{apps.close();if(secure!=null)secure.close();}
    }

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        check(FireTv.advertised("HTTP/1.1 200 OK\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n")
                && !FireTv.advertised("M-SEARCH * HTTP/1.1\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n")
                && !FireTv.advertised("HTTP/1.1 200 OK\r\nST: roku:ecp\r\n"),"search replies");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        check(TvRemoteDevices.keys().isEmpty() && FireTv.keys(app).isEmpty(),"empty test stores");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        Activity front=null;
        try(Fire fire=new Fire(local)){
            front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->{remote=new LgRemoteController(app,()->{});remote.visible(true);});
            if(remote.frame().keys()[0]!=PAIRED)tap(DEVICE);if(remote.frame().keys()[STREAMING]!=0)tap(STREAMING);
            tap(ADD);shot("pair-streaming");row("Amazon Fire TV");
            check(remote.frame().hint().startsWith("Searching · "),"the search starts on its own");shot("fire-search");
            row("Enter IP address");digits(local.getHostAddress());tap(SUBMIT);
            await(()->remote.frame().title().equals("TV pairing code"),"the TV shows a code");
            digits("1111");tap(SUBMIT);
            await(()->remote.frame().hint().contains("didn’t match"),"a wrong code can be corrected");
            check(FireTv.keys(app).isEmpty(),"a wrong code saves nothing");
            digits(CODE.substring(0,2));shot("fire-code");digits(CODE.substring(2));tap(SUBMIT);
            await(()->remote.frame().keys()[0]==HUB && !FireTv.keys(app).isEmpty(),"paired and selected");
            String id=FireTv.keys(app).get(0),stored=String.valueOf(FireTv.records(app).getAll());
            check(!stored.contains(TOKEN) && !new String(SettingsBackup.encode(SettingsBackup.capture(app)),StandardCharsets.UTF_8).contains(local.getHostAddress()),
                    "the token is encrypted and backups leave the pairing out");
            tap(FIRST);
            await(()->remote.frame().keys()[0]==NAV,"the remote opens");shot("fire-remote");
            check(fire.actions.isEmpty(),"connecting presses nothing");
            String[] names={"dpad_up","dpad_left","select","dpad_right","dpad_down","back","home"};
            for(int i=0;i<names.length;i++){tap(2+i);fire.expect(names[i]);}
            tap(MENU);fire.expect("menu");
            tap(slot(remote.frame().keys(),76,323));
            check(remote.frame().keys()[0]==CONTROLS,"the bottom left icon returns to TV Remote");shot("fire-controls");
            tap(VOL_UP);fire.expect("volume_up");tap(VOL_DOWN);fire.expect("volume_down");tap(MUTE);fire.expect("volume_mute");
            tap(slot(remote.frame().keys(),308,243));fire.expect("dpad_up");tap(slot(remote.frame().keys(),308,329));fire.expect("dpad_down");
            check(slot(remote.frame().keys(),308,158)==POWER,"power is at the top right");
            tap(POWER);fire.expect("sleep");SystemClock.sleep(400);tap(POWER);fire.expect("home");
            fire.status=404;tap(VOL_UP);
            await(()->remote.frame().hint().equals("Fire TV declined volume"),"a Fire TV without volume control says so");shot("fire-declined");
            fire.status=200;tap(VOL_DOWN);fire.expect("volume_down");
            await(()->remote.frame().hint().isEmpty(),"and the note goes once a press works");
            // Voice commands: its one mute key and one play/pause key say they switched; no channels or inputs.
            check(VoiceTv.MUTE_SWITCHED.equals(VoiceTv.run(app,id,"tv_mute",()->true)),"voice mute switches");fire.expect("volume_mute");
            check(VoiceTv.PLAY_SWITCHED.equals(VoiceTv.run(app,id,"tv_pause",()->true)),"voice pause switches");fire.expect("play");
            check(VoiceTv.NO_CHANNELS.equals(VoiceTv.run(app,id,"tv_channel_up",()->true))
                    && VoiceTv.NO_INPUTS.equals(VoiceTv.run(app,id,"tv_input",()->true))
                    && fire.actions.poll(700,java.util.concurrent.TimeUnit.MILLISECONDS)==null,"voice: no channels or inputs, nothing sent");
            tap(NAVIGATE);check(remote.frame().keys()[0]==NAV,"Navigate returns to the D-pad");
            TvWake.rename(app,id,"Bedroom");check(FireTv.label(app,id).equals("Bedroom"),"rename");
            tap(DEVICE);check(remote.frame().live() && Arrays.asList(remote.frame().rows()).equals(List.of("Bedroom")),"stays connected behind the list");
            tap(PICK_FIRST);

            fire.newKey();fire.actions.clear();tap(2);
            await(()->remote.frame().keys()[0]==LIST,"another key at this address is refused");shot("fire-pair-again");
            check(fire.actions.isEmpty(),"and receives no keys");
            test.runOnMainSync(()->remote.visible(false));

            Activity setup=test.startActivitySync(new Intent(app,TvRemoteSetupActivity.class).setAction(TvRemoteSetupActivity.OPEN_TV)
                    .putExtra("brand",TvSetup.Brand.FIRE_TV.name()).putExtra("endpoint",id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            java.lang.reflect.Field shown=TvRemoteSetupActivity.class.getDeclaredField("tvDialog");shown.setAccessible(true);
            android.app.AlertDialog dialog=(android.app.AlertDialog)shown.get(setup);
            check(dialog!=null,"the main app continues the same setup");
            android.widget.EditText[] field={null};
            await(()->{test.runOnMainSync(()->field[0]=find(dialog.getWindow().getDecorView(),android.widget.EditText.class,""));return field[0]!=null;},"code entry in the main app");
            SystemClock.sleep(700);save(test.getUiAutomation().takeScreenshot(),"main-app-code");
            test.runOnMainSync(()->{field[0].setText(CODE);find(dialog.getWindow().getDecorView(),android.widget.Button.class,"Pair").performClick();});
            await(()->!dialog.isShowing(),"the main app pairs");
            check(FireTv.keys(app).equals(List.of(id)) && FireTv.label(app,id).equals("Bedroom"),"pairing again keeps the entry and its name");
            test.runOnMainSync(setup::finish);
            FireTv.Pairing other=new FireTv.Pairing(null,local.getHostAddress(),"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=","");
            try{FireTv.save(app,other,"synthetic-token",()->false);throw new AssertionError("a canceled pairing was saved");}
            catch(java.io.IOException canceled){check(FireTv.keys(app).size()==1,"canceled setup saves nothing");}
            String second=FireTv.save(app,other,"synthetic-token",()->true);
            check(!second.equals(id) && FireTv.label(app,id).equals("Bedroom"),"another Fire TV at that address gets its own entry");
            FireTv.forget(app,second);
            check(FireTv.forget(app,id) && FireTv.keys(app).isEmpty(),"forget");
            check(fire.failure.isEmpty(),fire.failure);
        }finally{
            test.runOnMainSync(()->{if(remote!=null)remote.visible(false);});
            for(String id:FireTv.keys(app))FireTv.forget(app,id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            if(front!=null){Activity done=front;test.runOnMainSync(done::finish);}
        }
    }
    /** Each pairing and receiver popup has a title, an X and buttons that are easy to tap. */
    void popups()throws Exception{
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app,true);TvRemoteDevices.init(app);
        Activity page=test.startActivitySync(new Intent(app,TvRemoteSetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            for(String button:List.of("Pair LG TV","Set up Samsung TV","Set up Fire TV","Set up Apple TV","Set up Roku","Media receivers","Google Cast","Add by IP address")){
                if("Set up Apple TV".equals(button)){
                    test.runOnMainSync(()->find(page.getWindow().getDecorView(),android.widget.Button.class,"Set up Roku")
                            .requestRectangleOnScreen(new android.graphics.Rect(0,0,100,PodUi.dp(page,90)),true));
                    SystemClock.sleep(700);save(test.getUiAutomation().takeScreenshot(),"untested-card");
                }
                test.runOnMainSync(()->{
                    if("Media receivers".equals(button))MediaReceiverDialog.show(page,null);
                    else if("Google Cast".equals(button))MediaReceiverDialog.show(page,ManualMediaAddress.Kind.CAST);
                    else find(page.getWindow().getDecorView(),android.widget.Button.class,button).performClick();
                });
                SystemClock.sleep(1200);
                android.view.View[] root={null};
                if(button.startsWith("Set up")||button.startsWith("Pair LG")){
                    test.runOnMainSync(()->{
                        root[0]=top();
                        android.widget.TextView link=find(root[0],android.widget.TextView.class,"Enter IP address");
                        if(link!=null && !button.startsWith("Pair LG"))link.performClick();
                    });
                    SystemClock.sleep(700);
                }
                save(test.getUiAutomation().takeScreenshot(),"popup-"+button.toLowerCase(Locale.ROOT).replace(' ','-'));
                test.runOnMainSync(()->{
                    root[0]=top();
                    ArrayList<android.view.View> close=new ArrayList<>();
                    root[0].findViewsWithText(close,"Close",android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                    check(close.size()==1 && close.get(0).getWidth()>=PodUi.dp(page,44),button+" has an X");
                    android.widget.Button main=find(root[0],android.widget.Button.class,"");
                    check(main==null || main.getHeight()>=PodUi.dp(page,44) && main.getWidth()<=PodUi.dp(page,200),button+" has a normal-size button");
                    close.get(0).performClick();
                });
                SystemClock.sleep(300);
            }
        }finally{
            test.runOnMainSync(page::finish);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
        }
    }
    /** The window in front, for a popup that keeps its dialog private. */
    private static android.view.View top(){
        List<android.view.View> views=android.view.inspector.WindowInspector.getGlobalWindowViews();
        check(views.size()>1,"a popup is open");
        return views.get(views.size()-1);
    }
    private static <T extends android.widget.TextView> T find(android.view.View view,Class<T> kind,String text){
        if(kind.isInstance(view) && view.isShown() && (text.isEmpty() || text.contentEquals(((T)view).getText())))return kind.cast(view);
        if(view instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            T found=find(group.getChildAt(i),kind,text);if(found!=null)return found;
        }
        return null;
    }
}
