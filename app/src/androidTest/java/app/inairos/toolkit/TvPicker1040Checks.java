package app.inairos.toolkit;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.util.*;
import static app.inairos.toolkit.LgRemotePanel.*;

final class TvPicker1040Checks{
    final Instrumentation test;
    final Context app;
    final LgRemoteController remote;
    int attempts;
    TvPicker1040Checks(Instrumentation test){
        this.test=test;app=test.getTargetContext();
        remote=new LgRemoteController(app,()->{},(wire,c,host,pin)->{attempts++;throw new IOException();});
    }
    void check(boolean yes,String text){if(!yes)throw new AssertionError(text);}
    void tap(int index){test.runOnMainSync(()->{
        int action=remote.frame().keys()[index];check(action!=0,"disabled slot "+index+" on "+remote.frame().title());
        remote.act(action);
    });}
    /** A search can replace its rows at any time, so the row is found and pressed together. */
    void row(String name){
        test.runOnMainSync(()->{
            int at=java.util.Arrays.asList(remote.frame().rows()).indexOf(name);
            check(at>=0,name+" on "+remote.frame().title()+" "+java.util.Arrays.toString(remote.frame().rows()));
            remote.act(remote.frame().keys()[FIRST+at]);
        });
    }
    void shot(String name){
        test.runOnMainSync(()->{
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();state.tvRemote=remote.frame();
            Bitmap image=PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE);
            File dir=new File(app.getExternalFilesDir(null),"audit/picker1040");
            try{check(dir.isDirectory()||dir.mkdirs(),"screenshot directory");
                try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");}
            }catch(IOException e){throw new AssertionError(e);}finally{image.recycle();}
        });
    }
    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator fixture only");
        boolean wasEnabled=AppPreferences.areRemoteCastControlsEnabled(app);
        List<String> fake=new ArrayList<>();
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);test.runOnMainSync(()->remote.visible(true));
            check(remote.frame().keys()[0]==PAIRED && remote.frame().keys()[ALL]==0,"TV Remote opens on All");
            check(WebOsDevices.keys(app).isEmpty(),"fixture needs empty synthetic store");
            shot("tv-remote-home");tap(TVS);shot("paired-empty");
            check(remote.frame().keys()[ADD]!=0 && remote.frame().rows().length==0,"Add device");
            tap(ADD);check(remote.frame().rows()[0].equals("LG webOS TV"),"supported device");
            tap(FIRST);
            row("Enter IP address");check(remote.frame().title().equals("TV IP address"),"manual editor");
            int old=remote.frame().keys()[1];
            for(char c:"192.168.4.23".toCharArray())tap(c=='.'?10:c=='0'?11:c-'0');
            check(remote.frame().rows()[0].contains("port"),"IP page previews the port step");shot("lg-manual-ip");tap(SUBMIT);check(remote.frame().device().equals("3001"),"default port");
            tap(3);tap(1);tap(11);tap(2);check(remote.frame().device().equals("3102"),"custom port");shot("lg-manual-port");
            tap(NAVIGATE);test.runOnMainSync(()->remote.act(old));check(remote.frame().device().equals("192.168.4.23"),"old digit retired");
            tap(NAVIGATE);tap(NAVIGATE);tap(NAVIGATE);check(remote.frame().keys()[0]==PAIRED,"back to picker");
            // Keep the picker open so no saved device is selected during fixture setup.
            for(int i=1;i<=13;i++)fake.add(WebOsDevices.save(app,"192.168.4."+i,"A".repeat(43)+"=","synthetic"));
            test.waitForIdleSync();
            check(remote.frame().rows().length==13 && DeviceListScroll.enabled(remote.frame().keys()),"Saved devices need a continuous list");
            shot("paired-devices");int stale=remote.frame().keys()[PICK_FIRST];
            test.runOnMainSync(()->remote.act(remote.frame().keys()[DeviceListScroll.END]));
            test.runOnMainSync(()->remote.act(stale));check(remote.frame().keys()[0]==PAIRED,"Off-screen row ignored");
            String picked=remote.frame().rows()[12];
            int hold=remote.frame().keys()[HOLD_FIRST+12%DeviceListScroll.SLOTS];
            test.runOnMainSync(()->remote.act(hold));
            check(remote.frame().title().equals("Device options"),"hold opens only management");
            tap(FIRST);
            check(remote.frame().title().equals("Rename device"),"round name editor");
            tap(1);tap(SUBMIT);
            check(remote.frame().hint().equals("Name saved"),"round rename saves");
            tap(SECOND);tap(FIRST);
            for(char digit:"021122334455".toCharArray())tap(digit=='0'?11:digit-'0');
            tap(SUBMIT);check(remote.frame().hint().equals("Wake address saved"),"round wake setup");
            tap(NAVIGATE);
            check(remote.frame().rows()[12].equals("A"),"renamed device stays selected");
            picked="A";tap(DeviceListScroll.slot(12));
            check(remote.frame().keys()[0]==STANDBY && picked.equals(remote.frame().device()),"saved TV opens offline remote");
            check(remote.frame().keys()[NAVIGATE]==0,"navigation disabled until connected");
            tap(STANDBY_CONNECT);
            check(remote.frame().title().equals("Remote access"),"Set up remote opens approval");
            tap(NAVIGATE);
            check(remote.frame().keys()[0]==HUB && picked.equals(remote.frame().device()),"selected device");
            check(attempts==0,"no traffic on selection");shot("paired-tv-home");
            int[] hub=remote.frame().keys();
            check(slot(hub,BluetoothMouseLayout.GUIDE_CX,BluetoothMouseLayout.RADIO_CY)==REFRESH,"book touch target");
            check(slot(hub,208,292)==0 && slot(hub,196,234)==FIRST,"no stale Guide hit area");
            tap(REFRESH);check(remote.frame().keys()[0]==GUIDE,"Guide must show readable text rather than disabled rows");
            int[] guide=remote.frame().keys();
            check(slot(guide,208,155)==0 && slot(guide,208,98)==0 && slot(guide,208,333)==DEVICE,"only the visible guide action is clickable");
            shot("guide");
            tap(NAVIGATE);check(remote.frame().keys()[0]==HUB,"Guide returns to selected TV");
            tap(DEVICE);check(remote.frame().selectedRow()==12 && remote.frame().keys()[DeviceListScroll.POS]==remote.frame().keys()[DeviceListScroll.END],"Selected device is scrolled into view");
            WebOsEndpoint ep=WebOsEndpoint.parse("192.168.4.52:3102");
            check(WebOsEndpoint.parse("192.168.4.52:3001").stored().equals("192.168.4.52"),"old record identity");
            check(WebOsWire.pointerPath(ep.stored(),"wss://192.168.4.52:3102/resources/pointer").equals("/resources/pointer"),"secure port");
            try{WebOsWire.pointerPath(ep.stored(),"wss://192.168.4.52:3001/resources/pointer");throw new AssertionError("foreign port");}catch(IOException expected){}
            for(String bad:List.of("127.0.0.1","8.8.8.8","test.local","192.168.4.52:0","192.168.4.52:65536","192.168.4.52/path","192.168.4.52:abc"))
                try{WebOsEndpoint.parse(bad);throw new AssertionError("invalid endpoint");}catch(IOException expected){}
        }finally{
            test.runOnMainSync(()->remote.visible(false));for(String id:fake)WebOsDevices.forget(app,id);
            AppPreferences.setRemoteCastControlsEnabled(app,wasEnabled);
        }
    }
}
