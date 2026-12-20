package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static app.inairos.toolkit.LgRemotePanel.*;

/** TV Remote and Media Controls keep the same device, name and buttons when one opens the other. Simulated TVs only. */
final class Pages1076Checks {
    private static final int MEDIA_PAGE=1;
    private final Instrumentation test;
    private final Context app;
    private PodWidgetDeckActivity pod;
    private Object deck;
    private LgRemoteController remote;
    Pages1076Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    private void main(Runnable step){
        Throwable[] failed={null};
        test.runOnMainSync(()->{try{step.run();}catch(Throwable error){failed[0]=error;}});
        if(failed[0]!=null)throw new AssertionError(failed[0].getMessage(),failed[0]);
    }
    private static Object field(Object from,Class<?> type,String name){
        try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(from);}
        catch(ReflectiveOperationException missing){throw new AssertionError(missing);}
    }
    private static void set(String name,Object value){
        try{Field field=RemoteCastNotificationService.class.getDeclaredField(name);field.setAccessible(true);field.set(null,value);}
        catch(ReflectiveOperationException missing){throw new AssertionError(missing);}
    }
    private int page(){return (Integer)field(deck,deck.getClass(),"page");}
    private String[] media(){return ((PodWidgetDeckActivity.MediaState)field(deck,deck.getClass(),"media")).timeline;}
    private String shownName(){return MediaWidgetLayout.sourceLabel(media(),"");}
    private void turnTo(int page){
        main(()->{try{Method turn=deck.getClass().getDeclaredMethod("setPageInternal",int.class);turn.setAccessible(true);turn.invoke(deck,page);}
            catch(ReflectiveOperationException missing){throw new AssertionError(missing);}});
    }
    /** A tap on the Pod's page, in its own 416 px coordinates. */
    private void media(int action){
        long flags=MediaWidgetLayout.actions(media());
        touch(MediaWidgetLayout.x(action,flags),MediaWidgetLayout.y(action,flags));
    }
    private void touch(float x,float y){
        main(()->{
            View view=(View)deck;
            float size=Math.min(view.getWidth(),view.getHeight());
            float px=(view.getWidth()-size)/2f+x*size/416f,py=(view.getHeight()-size)/2f+y*size/416f;
            long now=SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                MotionEvent event=MotionEvent.obtain(now,now+40,action,px,py,0);
                try{view.onTouchEvent(event);}finally{event.recycle();}
            }
        });
        SystemClock.sleep(120);
    }
    private void await(BooleanSupplier ready,String what)throws Exception{
        long end=SystemClock.elapsedRealtime()+14000;
        while(!ready.getAsBoolean() && SystemClock.elapsedRealtime()<end)Thread.sleep(40);
        check(ready.getAsBoolean(),what+" (page "+page()+", remote "+remote.frame().device()+" "+remote.frame().title()+" "+Arrays.toString(remote.frame().rows())
                +" "+remote.frame().hint()+", media "+Arrays.toString(media())+")");
    }
    private void save(Bitmap image,String name){
        File dir=new File(app.getExternalFilesDir(null),"audit/pages1076");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
        catch(IOException e){throw new AssertionError(e);}
    }
    private void shot(String name){
        main(()->{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();state.tvRemote=remote.frame();
            save(PodWidgetDeckActivity.renderPageBitmap(app,media(),"",state,page()),name);
        });
    }
    private void remoteOpens(String id,String name,int face)throws Exception{
        await(()->page()==WidgetPages.TV_REMOTE && remote.frame().keys()[0]==face && remote.frame().keys()[MEDIA]!=0,name+" remote connects");
        check(remote.frame().device().equals(name),"TV Remote shows "+name+", not "+remote.frame().device());
        check(id.equals(field(remote,LgRemoteController.class,"selected")),name+" is the device its buttons control");
    }
    private void mediaOpens(String id,String name)throws Exception{
        await(()->page()==MEDIA_PAGE,"Media Controls opens");
        check(shownName().equals(name),"its first picture already shows "+name+", not "+shownName());
        await(()->media().length>8 && !MediaCommandIdentity.token(media()).isEmpty(),"the buttons are ready");
        check(RemoteCastNotificationService.selectedSourceKey().equals(id) && shownName().equals(name),"Media Controls uses "+name);
        check(MediaWidgetLayout.remote(media()),"with the way back to its remote");
    }
    private void choose(String name){
        main(()->{
            RemoteCastNotificationService.pickerAction(80);
            for(int page=0;page<8;page++){
                String[][] rows=RemoteCastNotificationService.pickerRows(app);
                for(int i=0;i<rows.length;i++)if(rows[i][0].equals(name)){RemoteCastNotificationService.pickerAction(84+i);return;}
                RemoteCastNotificationService.pickerAction(83);
            }
            throw new AssertionError(name+" is a media source");
        });
    }

    /** The remote page offers Media. Earlier builds have this far. */
    private static void expectMedia(Frame frame){check(frame.keys()[MEDIA]!=0,"TV Remote opens Media Controls for the same TV");}

    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        boolean remotes=AppPreferences.areRemoteCastControlsEnabled(app),widgets=AppPreferences.isWidgetDeckEnabled(app);
        TvRemoteDevices.init(app);
        check(TvRemoteDevices.keys().isEmpty() && RokuTv.keys(app).isEmpty() && FireTv.keys(app).isEmpty() && SamsungTv.keys(app).isEmpty(),"empty test stores");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        String before=AppPreferences.getMediaSourceChoice(app);
        try(Roku1071Checks.Roku roku=new Roku1071Checks.Roku(local)){
            AppPreferences.setRemoteCastControlsEnabled(app,true);AppPreferences.setWidgetDeckEnabled(app,true);
            String rokuId=RokuTv.save(app,local.getHostAddress(),RokuTv.Info.parse(("<device-info><udn>015e5108-9000-1046-8035-b0a737964dfb</udn>"
                    +"<user-device-name>Den Roku</user-device-name></device-info>").getBytes(StandardCharsets.UTF_8)));
            pod=(PodWidgetDeckActivity)test.startActivitySync(new Intent(app,PodWidgetDeckActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            deck=field(pod,PodWidgetDeckActivity.class,"deck");remote=(LgRemoteController)field(pod,PodWidgetDeckActivity.class,"tvRemote");
            turnTo(WidgetPages.TV_REMOTE);SystemClock.sleep(600);
            main(()->{
                // As a tap on it in Paired devices does.
                int[] keys=remote.frame().keys();remote.act(keys[DEVICE]);
                keys=remote.frame().keys();if(keys[STREAMING]!=0){remote.act(keys[STREAMING]);keys=remote.frame().keys();}
                remote.act(keys[PICK_FIRST]);
            });
            await(()->remote.frame().keys()[0]==NAV,"the Roku remote opens");
            expectMedia(remote.frame());
            main(()->save(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",null,MEDIA_PAGE),"media-before"));
            try(FireTv1073Checks.Fire fire=new FireTv1073Checks.Fire(local);SamsungFixture samsung=new SamsungFixture(local)){
                between(roku,rokuId,fire,samsung,local);
            }
            helper();
            for(String query:List.of("rewind","play pause roku"))
                check(SettingsSearch.search(query).stream().anyMatch(found->found.title().equals("Media Controls")),query+" finds Media Controls");
        }finally{
            if(pod!=null)test.runOnMainSync(pod::finish);
            for(String id:RokuTv.keys(app))RokuTv.forget(app,id);
            for(String id:FireTv.keys(app))FireTv.forget(app,id);
            for(String id:SamsungTv.keys(app))SamsungTv.forget(app,id);
            AppPreferences.setMediaSourceChoice(app,before);
            AppPreferences.setWidgetDeckEnabled(app,widgets);AppPreferences.setRemoteCastControlsEnabled(app,remotes);
            SystemClock.sleep(400); // Let Android write the changes before the test process ends.
        }
    }

    private void between(Roku1071Checks.Roku roku,String rokuId,FireTv1073Checks.Fire fire,SamsungFixture samsung,InetAddress local)throws Exception{
        String fireId,samsungId;
        try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(20000,()->true)){
            FireTv.Pairing pairing=FireTv.requestCode(app,WebOsDiscovery.lan(app),local.getHostAddress(),"",call);
            fireId=FireTv.save(app,pairing,FireTv.verify(app,pairing,"4827",call),()->true);
        }
        FireTv.rename(app,fireId,"Bedroom Fire");
        String address=local.getHostAddress()+":"+samsung.tvPort();
        try(SamsungTv wire=new SamsungTv()){
            String token=wire.request(app,address);
            samsungId=SamsungTv.save(app,address,wire.pin(),token,()->true);
        }
        TvWake.rename(app,samsungId,"Living room");
        samsung.keys.clear();fire.actions.clear();

        // Roku remote, then its media buttons.
        remoteOpens(rokuId,"Den Roku",NAV);shot("roku-dpad");
        main(()->{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();state.tvRemote=remote.frame();
            Bitmap held=PodWidgetDeckActivity.renderPageBitmap(app,media(),"",state,WidgetPages.TV_REMOTE).copy(Bitmap.Config.ARGB_8888,true);
            RemoteFace.drawHeldArrow(new android.graphics.Canvas(held),2);save(held,"roku-dpad-held");
        });
        int oldKey=remote.frame().keys()[2];
        touch(208,190);roku.expect("Up");
        touch(208,144);mediaOpens(rokuId,"Den Roku");shot("roku-media");
        main(()->remote.act(oldKey));
        touch(MediaWidgetLayout.CENTER_X,MediaWidgetLayout.CENTER_Y);roku.expect("Play");
        media(4);roku.expect("Rev");
        media(5);roku.expect("Fwd");
        touch(MediaWidgetLayout.TRACK_LEFT,MediaWidgetLayout.TRACK_Y);touch(MediaWidgetLayout.TRACK_RIGHT,MediaWidgetLayout.TRACK_Y);
        check(roku.pressed.poll(400,TimeUnit.MILLISECONDS)==null,"no hidden buttons, and the D-pad's old keys are gone");
        shot("roku-media-sent");

        // Another source in Media Controls, then that device's remote.
        choose("Living room");
        await(()->shownName().equals("Living room"),"the dropdown follows the chosen source");shot("samsung-media");
        check(RemoteCastNotificationService.selectedSourceKey().equals(samsungId),"the Samsung TV is chosen");
        await(()->MediaWidgetLayout.separatePlayPause(MediaWidgetLayout.actions(media())),"Samsung has its own Play and Pause");
        touch(MediaWidgetLayout.CENTER_X-30,MediaWidgetLayout.CENTER_Y);key(samsung,"KEY_PLAY");
        touch(MediaWidgetLayout.CENTER_X+30,MediaWidgetLayout.CENTER_Y);key(samsung,"KEY_PAUSE");
        media(4);key(samsung,"KEY_REWIND");
        media(5);key(samsung,"KEY_FF");
        check(roku.pressed.isEmpty(),"the Roku receives nothing more");
        touch(208,328);remoteOpens(samsungId,"Living room",CONTROLS);shot("samsung-remote");
        touch(108,243);key(samsung,"KEY_VOLUP");
        check(samsung.keys.isEmpty(),"one tap is one press");

        // Another device in TV Remote, then its media buttons.
        main(()->remote.act(remote.frame().keys()[DEVICE]));
        main(()->{int[] keys=remote.frame().keys();if(keys[STREAMING]!=0)remote.act(keys[STREAMING]);});
        int at=Arrays.asList(remote.frame().rows()).indexOf("Bedroom Fire");
        check(at>=0,"the Fire TV is listed, not "+Arrays.toString(remote.frame().rows()));
        main(()->remote.act(remote.frame().keys()[PICK_FIRST+at]));
        remoteOpens(fireId,"Bedroom Fire",NAV);
        touch(208,144);mediaOpens(fireId,"Bedroom Fire");shot("fire-media");
        check(!MediaWidgetLayout.separatePlayPause(MediaWidgetLayout.actions(media())),"the Samsung buttons are gone");
        touch(MediaWidgetLayout.CENTER_X-30,MediaWidgetLayout.CENTER_Y);fire.expect("play");
        media(5);fire.expect("scan");fire.expect("scan");
        check(samsung.keys.isEmpty() && roku.pressed.isEmpty(),"only the Fire TV");

        // Back and forth keeps the Fire TV. Leaving through another page doesn't change either.
        touch(208,328);remoteOpens(fireId,"Bedroom Fire",NAV);
        touch(208,263);fire.expect("select");
        touch(208,144);mediaOpens(fireId,"Bedroom Fire");
        turnTo(2);turnTo(MEDIA_PAGE);
        await(()->media().length>8 && RemoteCastNotificationService.commandMatches(app,MediaCommandIdentity.token(media())),"ready again");
        check(shownName().equals("Bedroom Fire"),"Media Controls still shows it after other pages");
        touch(MediaWidgetLayout.CENTER_X,MediaWidgetLayout.CENTER_Y);fire.expect("play");
        turnTo(WidgetPages.TV_REMOTE);turnTo(MEDIA_PAGE);
        check(RemoteCastNotificationService.selectedSourceKey().equals(fireId),"and after TV Remote");

        // A video that Auto (playing) found on the Fire TV stays chosen on the way to its remote and back.
        turnTo(WidgetPages.TV_REMOTE);SystemClock.sleep(600);
        set("selectedKey","net:fixture");set("autoMode",true);set("shownSource","net:fixture");set("shownRemote",fireId);
        SystemClock.sleep(2500); // Media is still read while TV Remote is shown.
        main(()->RemoteCastNotificationService.chooseRemote(app,fireId));
        check(RemoteCastNotificationService.selectedSourceKey().equals("net:fixture") && RemoteCastNotificationService.autoEnabled(),"Auto keeps its video, not "+RemoteCastNotificationService.selectedSourceKey()+" auto "+RemoteCastNotificationService.autoEnabled());
        set("autoMode",false);main(()->RemoteCastNotificationService.chooseRemote(app,rokuId));
        check(RemoteCastNotificationService.selectedSourceKey().equals(rokuId),"another device replaces it");
        main(()->RemoteCastNotificationService.chooseRemote(app,fireId));turnTo(MEDIA_PAGE);
        await(()->shownName().equals("Bedroom Fire"),"the Fire TV again");

        // A forgotten device leaves no remote behind.
        FireTv.forget(app,fireId);
        await(()->!MediaWidgetLayout.remote(media()) && media()[2].startsWith("Forgotten"),"a forgotten device has no remote to open");shot("forgotten");
        touch(208,328);check(page()==MEDIA_PAGE,"and its icon does nothing");
        touch(MediaWidgetLayout.CENTER_X,MediaWidgetLayout.CENTER_Y);
        check(fire.actions.poll(500,TimeUnit.MILLISECONDS)==null,"nor do its buttons");
    }
    private static void key(SamsungFixture samsung,String key)throws Exception{
        String got=samsung.keys.poll(8,TimeUnit.SECONDS);
        check(key.equals(got),"expected "+key+" but the Samsung TV received "+got+" "+samsung.lastError);
    }

    /** The same pages while the helper shows them over INAIR's own screen. */
    private void helper(){
        main(()->{
            List<String> sent=new ArrayList<>();
            PodWidgetDeckWindowView.Host host=(PodWidgetDeckWindowView.Host)java.lang.reflect.Proxy.newProxyInstance(
                    getClass().getClassLoader(),new Class<?>[]{PodWidgetDeckWindowView.Host.class},(o,m,args)->{
                if(m.getName().equals("onWidgetAction"))sent.add("widget "+args[0]);
                if(m.getName().equals("onMediaAction"))sent.add("media "+args[0]+" "+args[1]);
                if(m.getReturnType()==boolean.class)return false;
                if(m.getReturnType()==int.class)return 0;
                if(m.getReturnType()==long.class)return 0L;
                return null;
            });
            PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(app,host);view.layout(0,0,416,416);
            try{
                view.setEnabledPages(new int[]{0,13});view.showPage(13);view.openRemotePage(WidgetPages.TV_REMOTE);
                int[] keys=new int[LENGTH];keys[0]=NAV;
                for(int slot=1;slot<LENGTH;slot++)keys[slot]=MIN_TOKEN+slot;
                view.setTvRemoteKeys(keys);sent.clear();
                touch(view,208,144);check(sent.equals(List.of("widget "+(MIN_TOKEN+MEDIA))),"Media on the remote, not "+sent);
                long flags=MediaWidgetLayout.REMOTE|MediaWidgetLayout.ONCE|MediaWidgetLayout.SPLIT|4|2|8|64;
                view.setMediaTimeline(state("Living room",flags,"token-a"));view.openRemotePage(1);sent.clear();
                touch(view,208,144);check(sent.isEmpty(),"the remote's buttons are gone, not "+sent);
                touch(view,178,246);touch(view,238,246);touch(view,74,246);touch(view,54,275);touch(view,110,213);
                check(sent.equals(List.of("media token-a 7","media token-a 8","media token-a 4")),"this device's buttons, not "+sent);
                sent.clear();touch(view,208,328);check(sent.equals(List.of("widget "+MediaSourcePicker.OPEN_REMOTE)),"its remote, not "+sent);
                view.setMediaTimeline(state("Den Roku",MediaWidgetLayout.REMOTE|MediaWidgetLayout.ONCE|512|8|64,"token-b"));sent.clear();
                touch(view,178,246);check(sent.equals(List.of("media token-b 1")),"the next device's Play/Pause, not "+sent);
                sent.clear();view.handleRawPointer(0,208,246);view.handleRawHold(208,246,620);view.handleRawPointer(1,208,246);
                view.handleRawGesture(208,246,208,246,590);
                check(sent.equals(List.of("media token-b 1")),"a hold presses Play/Pause once, not "+sent);
                view.openRemotePage(WidgetPages.TV_REMOTE);sent.clear();
                touch(view,208,144);touch(view,178,246);check(sent.isEmpty(),"nothing until the new remote arrives, not "+sent);
            }finally{view.release();}
        });
    }
    /** Other sources beside the remote icon, and held buttons. */
    void pictures(){
        long cast=MediaWidgetLayout.REMOTE|512|4|2|1|16|32|8|64|256;
        String[][] states={
            {"cast:Living room TV","Example video title","Example channel","3",Long.toString(cast),"724000","1818000","one","t","manual"},
            {"cast:Living room TV","A longer episode title for a clean two-line layout","Example channel","2",Long.toString(cast),"724000","1818000","one","t","auto"},
            {"cast:Living room TV","Example video title","Example channel","3",Long.toString(cast&~256),"0","0","one","t","manual"},
            {"cast:Living room TV","Example video title","Example channel","3",Long.toString(cast&~MediaWidgetLayout.REMOTE),"724000","1818000","one","t","manual"},
            {"cast:LG webOS","LG TV","Remote buttons · App support varies","0",Long.toString(MediaWidgetLayout.REMOTE|MediaWidgetLayout.ONCE|MediaWidgetLayout.SPLIT|4|2|8|64),"0","0","","t","manual"},
            {"cast:TV remote","Living room TV","Connected · Remote buttons","0",Long.toString(MediaWidgetLayout.REMOTE|512|16|32|8|64),"0","0","","t","manual"},
            {"cast:disconnected","Source disconnected","Tap above to choose another","0","0","0","0","","","manual"}};
        main(()->{
            for(int i=0;i<states.length;i++){
                Bitmap page=PodWidgetDeckActivity.renderPageBitmap(app,states[i],"",PodWidgetDeckActivity.DeckState.empty(),MEDIA_PAGE);
                save(page,"media-state-"+i);
                long flags=MediaWidgetLayout.actions(states[i]);
                Bitmap held=page.copy(Bitmap.Config.ARGB_8888,true);
                android.graphics.Canvas over=new android.graphics.Canvas(held);
                for(int action:MediaWidgetLayout.separatePlayPause(flags)?new int[]{MediaWidgetLayout.PLAY,4}:new int[]{1,2,5})
                    if(MediaWidgetLayout.enabled(action,flags))MediaWidgetArtwork.pressed(over,flags,action);
                save(held,"media-held-"+i);
            }
        });
    }
    private static String[] state(String name,long flags,String token){
        return new String[]{"cast:TV remote",name,"Remote buttons","0",Long.toString(flags),"0","0","",token,"manual"};
    }
    private static void touch(PodWidgetDeckWindowView view,float x,float y){
        long now=SystemClock.uptimeMillis();
        for(int action:new int[]{0,1}){
            MotionEvent event=MotionEvent.obtain(now,now+40,action,x,y,0);
            try{view.onTouchEvent(event);}finally{event.recycle();}
        }
    }
}
