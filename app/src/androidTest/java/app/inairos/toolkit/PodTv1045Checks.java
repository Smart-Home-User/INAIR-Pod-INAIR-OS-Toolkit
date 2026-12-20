package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.*;
import static app.inairos.toolkit.LgRemotePanel.*;

final class PodTv1045Checks {
    private final Instrumentation test;
    private final Context app;
    private final LgRemoteController widget;

    PodTv1045Checks(Instrumentation test) {
        this.test = test;
        app = test.getTargetContext();
        widget = new LgRemoteController(app, () -> {});
    }
    private static void require(boolean ok, String reason) { if (!ok) throw new AssertionError(reason); }
    private void tap(int slot) {
        test.runOnMainSync(() -> {
            int token = widget.frame().keys()[slot];
            require(token != 0, "Disabled control on " + widget.frame().title());
            widget.act(token);
        });
    }
    private void row(String name) {
        test.runOnMainSync(() -> {
            int at=Arrays.asList(widget.frame().rows()).indexOf(name);
            require(at>=0,name+" on "+widget.frame().title());
            widget.act(widget.frame().keys()[FIRST+at]);
        });
    }
    private void address(String value) {
        for (char c : value.toCharArray()) tap(c=='.' ? 10 : c=='0' ? 11 : c-'0');
    }
    private void enter(String value) {
        for (char c : value.toCharArray()) {
            boolean letter = c >= 'A';
            if (letter != (widget.frame().keys()[0] == CODE_LETTERS)) tap(10);
            tap(letter ? c-'A'+1 : c=='0' ? 11 : c-'0');
        }
    }
    private void await(BooleanSupplier condition, String reason) throws InterruptedException {
        long end = SystemClock.elapsedRealtime()+12000;
        while (!condition.getAsBoolean() && SystemClock.elapsedRealtime()<end) Thread.sleep(40);
        require(condition.getAsBoolean(), reason+" ("+widget.frame().title()+")");
    }
    private void shot(String name) {
        shot(name,widget.frame());
    }
    private void shot(String name,LgRemotePanel.Frame frame) {
        test.runOnMainSync(() -> {
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote=frame;
            Bitmap image=PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE);
            File dir=new File(app.getExternalFilesDir(null),"audit/podTv1045");
            try {
                require(dir.isDirectory() || dir.mkdirs(),"Preview directory");
                try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))) {
                    require(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG preview");
                }
            } catch(IOException failure) { throw new AssertionError(failure); }
            finally { image.recycle(); }
        });
    }
    private void tab(int slot){if(widget.frame().keys()[slot]!=0)tap(slot);}
    void run(boolean full) throws Exception {
        require(android.os.Build.MODEL.startsWith("sdk_gphone"),"Emulator only");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        require(TvRemoteDevices.keys().isEmpty(),"Fixture requires an empty emulator TV list");
        Activity front = null;
        try {
            if(full) front = test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->widget.visible(true));
            if(widget.frame().keys()[0]!=PAIRED)tap(DEVICE);tab(STREAMING);tap(ADD);
            int row = Arrays.asList(widget.frame().rows()).indexOf("Android TV / Google TV");
            require(row>=0,"Android TV missing in Pod device picker");
            if(!full)return;
            tap(DeviceListScroll.slot(row));
            require(widget.frame().title().equals("Android TV / Google TV") && widget.frame().hint().startsWith("Searching · "),"Discovery starts on its own");
            tap(FIRST+Arrays.asList(widget.frame().rows()).indexOf("Enter IP address"));
            InetAddress local = Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                    .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                    .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
            try (Peer peer = new Peer(local)) {
                address(local.getHostAddress());tap(SUBMIT);
                require(widget.frame().device().equals("6466"),"Default control port");
                address(Integer.toString(peer.server.getLocalPort()-1));tap(SUBMIT);
                await(()->widget.frame().keys()[0]==CODE_DIGITS,"Widget did not reach keypad");
                String code = peer.code.get(5,TimeUnit.SECONDS);
                require(widget.frame().keys()[SUBMIT]==0,"Empty input cannot submit");
                int old = widget.frame().keys()[1];
                tap(1);tap(12);
                test.runOnMainSync(()->widget.act(old));
                require(widget.frame().device().equals("●—————"),"a quick tap counts once");tap(12);
                require(widget.frame().device().equals("——————"),"and can be deleted");
                enter(code.substring(0,3));shot("pod-tv-code");
                require(!widget.frame().device().contains(code.substring(0,3)),"Code must be masked");
                enter(code.substring(3));
                tap(12);
                require(widget.frame().keys()[SUBMIT]==0,"Five characters cannot submit");
                enter(code.substring(5));
                // A wrong checksum is rejected locally and the same live request accepts a correction.
                for(int i=0;i<6;i++)tap(12);
                enter((code.startsWith("0")?"1":"0")+code.substring(1));tap(SUBMIT);
                await(()->widget.frame().hint().contains("didn’t match"),"Correction prompt");
                require(TvRemoteDevices.keys().isEmpty(),"Rejected code created a saved pairing");
                enter(code);tap(SUBMIT);
                await(()->widget.frame().title().equals("Device paired"),"TV did not finish pairing");
                peer.replied.get(5,TimeUnit.SECONDS);
                require(TvRemoteDevices.keys().size()==1,"One verified TV saved");
                TvRemoteDevices.Device saved=TvRemoteDevices.devices().get(0);
                require(saved.port==peer.server.getLocalPort()-1 && saved.pin.equals(android.util.Base64.encodeToString(
                        TvRemoteWire.publicPin(peer.cert),android.util.Base64.NO_WRAP)),"Verified identity and remote port");
                tap(FIRST);
                require(widget.frame().keys()[STREAMING]==0 && Arrays.asList(widget.frame().rows()).contains(saved.name),"New pairing is under Streaming devices");
                tap(TVS);require(widget.frame().rows().length==0,"An Android TV is listed once");
                tap(ADD);tap(FIRST);
                require(widget.frame().device().isEmpty() && widget.frame().title().equals("LG webOS TV"),"LG setup does not label a saved Android TV as its target");
                tap(NAVIGATE);tap(SECOND);
                require(widget.frame().device().isEmpty() && widget.frame().title().equals("Samsung TV"),"Samsung setup does not label a saved Android TV as its target");
                tap(NAVIGATE);tap(NAVIGATE);tap(STREAMING);require(Arrays.asList(widget.frame().rows()).contains(saved.name),"Saved in widget picker");
                test.runOnMainSync(()->{
                    try{
                        java.lang.reflect.Field selection=LgRemoteController.class.getDeclaredField("selected");selection.setAccessible(true);selection.set(widget,saved.key());
                        var failure=LgRemoteController.class.getDeclaredMethod("androidRemoteFailed",TvRemoteDevices.Device.class,Exception.class);
                        failure.setAccessible(true);failure.invoke(widget,saved,new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.BLOCKED,null));
                    }catch(ReflectiveOperationException failed){throw new AssertionError(failed);}
                });
                require(Arrays.asList(widget.frame().rows()).contains("Network access paused")
                        && widget.frame().device().equals(saved.name) && saved.key().equals(widget.blockedForegroundSearch().androidId()),
                        "Saved Android TV identifies the standby block and retains its own device target");
                shot("android-tv-blocked");
                tap(DEVICE);peer.openRemote(local);
                tap(PICK_FIRST);
                try{await(()->widget.frame().keys()[0]==NAV,"Saved pairing opens the SHIELD navigation remote");}
                catch(AssertionError failed){
                    throw new AssertionError("Synthetic Android TV reconnect: "+String.join(", ",widget.frame().rows())+
                            " / "+peer.remoteFailure,failed);
                }
                android.os.SystemClock.sleep(17000);
                tap(NAVIGATE);
                require(widget.frame().keys()[0]==CONTROLS && widget.frame().keys()[NAVIGATE]!=0,
                        "remote icon keeps the Android TV connected");
                require(widget.frame().keys()[VOL_UP]!=0 && widget.frame().keys()[CHANNEL_UP]==0,"receiver-supported controls");
                require(widget.frame().volume().equals("24") && widget.frame().powerState()==PowerState.ON,"volume and power from the TV");
                tap(POWER);require(Integer.valueOf(26).equals(peer.keys.poll(3,TimeUnit.SECONDS)),"Power key");
                tap(VOL_UP);require(Integer.valueOf(24).equals(peer.keys.poll(3,TimeUnit.SECONDS)),"volume on the same connection");
                require(widget.frame().keys()[slot(widget.frame().keys(),308,243)]!=0,"Channel buttons work on an Android TV");tap(slot(widget.frame().keys(),308,243));require(Integer.valueOf(19).equals(peer.keys.poll(3,TimeUnit.SECONDS)),"the upper right button is D-pad up");
                tap(slot(widget.frame().keys(),308,329));require(Integer.valueOf(20).equals(peer.keys.poll(3,TimeUnit.SECONDS)),"the lower right button is D-pad down");
                // The peer accepts one connection, so every later key proves the list kept it open.
                tap(DEVICE);
                require(widget.frame().keys()[0]==PAIRED && widget.frame().live() && widget.frame().selectedRow()==0,"the list marks the connected device");
                shot("connected-device");
                tap(TVS);require(widget.frame().selectedRow()<0,"another tab has no connected row");
                tap(STREAMING);tap(PICK_FIRST);
                require(widget.frame().keys()[0]==NAV,"the connected row reopens its remote");
                tap(DEVICE);tap(NAVIGATE);
                require(widget.frame().keys()[0]==NAV,"Back reopens the connected remote");
                tap(7);tap(8);tap(4);tap(SETTINGS);
                require(peer.keys.poll(3,TimeUnit.SECONDS)==4 && peer.keys.poll(3,TimeUnit.SECONDS)==3
                        && peer.keys.poll(3,TimeUnit.SECONDS)==23 && peer.keys.poll(3,TimeUnit.SECONDS)==176,"Back, Home, OK and Settings reach the existing Android TV pairing");
                require(Integer.valueOf(3).equals(peer.selectEvents.poll(2,TimeUnit.SECONDS)),"Android short Select");
                checkCenterHold(peer.selectEvents,1,2);
                shot("pod-tv-paired");TvRemoteDevices.forget(saved.key());
            }
            // Close the widget after the code prompt. Later touches cannot save a pairing.
            test.runOnMainSync(()->{widget.visible(false);widget.visible(true);});if(widget.frame().keys()[0]!=PAIRED)tap(DEVICE);tab(STREAMING);tap(ADD);tap(FIRST);row("Enter IP address");
            try (Peer peer = new Peer(local)) {
                address(local.getHostAddress());tap(SUBMIT);address(Integer.toString(peer.server.getLocalPort()-1));tap(SUBMIT);
                await(()->widget.frame().keys()[0]==CODE_DIGITS,"Cancel fixture did not reach keypad");
                int stale=widget.frame().keys()[1];
                test.runOnMainSync(()->{widget.visible(false);widget.act(stale);});
                peer.replied.get(5,TimeUnit.SECONDS);
                require(TvRemoteDevices.keys().isEmpty(),"Canceled request persisted");
            }
            lgForegroundRecovery(local);
            mainAppPairing(local);
        } finally {
            test.runOnMainSync(()->widget.visible(false));
            for (String id:TvRemoteDevices.keys()) TvRemoteDevices.forget(id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
            if(front!=null)test.runOnMainSync(front::finish);
        }
    }

    void samsung(boolean full) throws Exception {
        require(android.os.Build.MODEL.startsWith("sdk_gphone"),"Emulator only");
        boolean prior=AppPreferences.areRemoteCastControlsEnabled(app);
        Activity front=null;
        try {
            if(full)front=test.startActivitySync(new Intent(app,MediaControlsSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->widget.visible(true));
            if(widget.frame().keys()[0]!=PAIRED)tap(DEVICE);tab(TVS);tap(ADD);
            List<String> platforms=Arrays.asList(widget.frame().rows());
            require(platforms.contains("Samsung TV"),"Samsung TV remote missing from Add device");
            if(!full)return;
            tap(FIRST+platforms.indexOf("Samsung TV"));
            tap(FIRST+Arrays.asList(widget.frame().rows()).indexOf("Enter IP address"));
            android.net.ConnectivityManager network=app.getSystemService(android.net.ConnectivityManager.class);
            InetAddress local=network.getLinkProperties(WebOsDiscovery.lan(app)).getLinkAddresses().stream()
                    .map(android.net.LinkAddress::getAddress).filter(a->a instanceof Inet4Address).findFirst().orElseThrow();
            require(SamsungTv.keys(app).isEmpty(),"Samsung fixture needs empty simulated pairing store");
            try(SamsungFixture server=new SamsungFixture(local)){
                address(local.getHostAddress());tap(SUBMIT);
                require(widget.frame().device().equals("8002"),"Default secure port");
                address(Integer.toString(server.tvPort()));tap(SUBMIT);
                try {
                    await(()->Arrays.asList(widget.frame().rows()).contains("Save this TV"),"Samsung approval response");
                } catch(AssertionError missing){
                    String detail=widget.frame().hint()+" (test peer "+server.sessions.size()+" connections, "+server.lastError+")";
                    try(SamsungTv diagnostic=new SamsungTv()){
                        diagnostic.request(app,local.getHostAddress()+":"+server.tvPort());
                    } catch(Exception cause){throw new AssertionError(detail,cause);}
                    throw new AssertionError(detail,missing);
                }
                require(SamsungTv.keys(app).isEmpty() && server.sessions.size()==1,"Separate local approval required");
                require(!server.sessions.get(0).contains("token="),"First request has no saved token");
                tap(FIRST);await(()->widget.frame().keys()[0]==HUB && widget.frame().keys()[FIRST]!=0,"Saved Samsung remote");
                tap(FIRST);await(()->widget.frame().keys()[0]==CONTROLS,"Connect to saved TV");
                require(server.sessions.size()==2 && server.sessions.get(1).contains("token="+server.token),"Pinned reconnect");
                String savedId=SamsungTv.keys(app).get(0);
                await(()->widget.frame().powerState()==PowerState.ON && TvWake.configured(app,savedId),"Samsung reports power and active Wi-Fi adapter");
                SamsungTv.Info wired=SamsungTv.Info.parse(new org.json.JSONObject("{\"device\":{\"networkType\":\"wired\",\"wifiMac\":\"02:11:22:33:44:55\"}}"));
                require(wired.activeMac().isEmpty(),"wireless address cannot stand in for a wired Samsung");
                require(SamsungTv.Info.parse(new org.json.JSONObject("{\"device\":{\"PowerState\":\"art\"}}")).power()==PowerState.UNKNOWN,
                        "ambiguous Samsung display state remains unknown");
                String infoHead=server.infoHeaders.poll(3,TimeUnit.SECONDS).toLowerCase(Locale.ROOT);
                require(!infoHead.contains("token") && !infoHead.contains("authorization:") && !infoHead.contains("cookie:"),"info request contains no credentials");
                TvWake.configure(app,savedId,"");
                android.os.SystemClock.sleep(61000);
                require(widget.frame().keys()[0]==CONTROLS && server.sessions.size()==2,"Samsung remains connected after a minute with no touch");
                server.broadcast("{\"event\":\"ms.channel.ping\"}");shot("samsung-remote");
                for(int i=0;i<12;i++)server.broadcast("{\"event\":\"ms.channel.ping\"}");
                tap(VOL_UP);tap(MUTE);tap(INPUT);tap(NAVIGATE);tap(4);tap(7);tap(8);tap(MENU);
                for(String key:List.of("VOLUP","MUTE","SOURCE","ENTER","RETURN","HOME","MENU")){
                    require(("KEY_"+key).equals(server.keys.poll(4,TimeUnit.SECONDS)),"Samsung key "+key);
                }
                String id=SamsungTv.keys(app).get(0);
                require("Click".equals(server.selectEvents.poll(2,TimeUnit.SECONDS)),"Samsung short Select");
                checkCenterHold(server.selectEvents,"Press","Release");
                require(!SamsungTv.records(app).getString(id,"").contains(server.token),"Token encrypted in emulator store");
                try(SamsungTv wrong=new SamsungTv()){
                    try{
                        wrong.open(app,local,server.tvPort(),"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                                "/api/v2/channels/samsung.remote.control","name=test&token="+server.token);
                        throw new AssertionError("Unexpected peer identity accepted");
                    } catch(javax.net.ssl.SSLException expected){require(server.sessions.size()==2,"No request reached changed TV");}
                }
                server.infoHeaders.clear(); // The open remote keeps reading the TV's state.
                try(LocalTvSocket wrong=new LocalTvSocket(); YouTubeTvWire.Call call=new YouTubeTvWire.Call(3000,()->true)){
                    try{
                        wrong.openPinnedHttp(WebOsDiscovery.lan(app),WebOsEndpoint.parse(local.getHostAddress()+":"+server.tvPort()),
                                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",call);
                        throw new AssertionError("Samsung info accepted a changed identity");
                    }catch(javax.net.ssl.SSLException expected){require(server.infoHeaders.isEmpty(),"wrong pin sent no HTTP headers");}
                }
                server.infoStatus=302;
                try(YouTubeTvWire.Call call=new YouTubeTvWire.Call(3000,()->true)){
                    try{SamsungTv.readInfo(app,id,call);throw new AssertionError("Samsung info accepted a redirect");}
                    catch(IOException rejected){require(server.infoHeaders.poll(2,TimeUnit.SECONDS)!=null,"redirect fixture received a single GET");}
                }
                server.infoStatus=200;
                int stale=widget.frame().keys()[4];
                tap(NAVIGATE);
                server.infoBody="{\"device\":{\"PowerState\":\"unrecognized\",\"networkType\":\"wired\",\"wifiMac\":\"02:11:22:33:44:55\"}}";
                int power=widget.frame().keys()[POWER];
                test.runOnMainSync(()->{widget.act(power);widget.act(power);});
                require("KEY_POWER".equals(server.keys.poll(3,TimeUnit.SECONDS)),"one tap sends normal Samsung power key");
                require(server.keys.poll(200,TimeUnit.MILLISECONDS)==null,"stale tap cannot toggle again");
                await(()->widget.frame().keys()[0]==CONTROLS && widget.frame().keys()[NAVIGATE]!=0,"Samsung remains usable while the TV keeps its session open");
                require(widget.frame().powerState()==PowerState.UNKNOWN,"a queued Samsung key cannot confirm the power state");
                require(server.infoHeaders.poll(5,TimeUnit.SECONDS)!=null,"one post-power status read");
                server.infoBody="{\"device\":{\"PowerState\":\"off\"}}";
                server.getConnections().forEach(org.java_websocket.WebSocket::close);
                await(()->widget.frame().keys()[0]==STANDBY && widget.frame().keys()[NAVIGATE]==0,"Samsung disconnection disables navigation");
                await(()->widget.frame().powerState()==PowerState.STANDBY,"explicit Samsung off response survives lost control channel");
                require(!TvWake.configured(app,id),"removed wake address stays removed");
                android.os.SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout()+30);
                tap(POWER);
                require("KEY_POWER".equals(server.keys.poll(5,TimeUnit.SECONDS)),"disconnected Pod reconnects to awake Samsung before choosing wake");
                await(()->widget.frame().keys()[0]==CONTROLS,"reachable Samsung keeps controls");
                SamsungTv.forget(app,id);await(()->widget.frame().keys()[0]==PAIRED,"Forgetting closes active remote");
                test.runOnMainSync(()->widget.act(stale));
                require(server.keys.poll(200,TimeUnit.MILLISECONDS)==null,"Forgotten TV cannot receive stale key");
            }
        } finally {
            test.runOnMainSync(()->widget.visible(false));
            if(full)for(String id:SamsungTv.keys(app))SamsungTv.forget(app,id);
            if(front!=null)test.runOnMainSync(front::finish);
            AppPreferences.setRemoteCastControlsEnabled(app,prior);
        }
    }

    private void lgForegroundRecovery(InetAddress local) throws Exception {
        for (byte[] invalid : new byte[][]{null,new byte[31]}) {
            try { TvRemoteWire.forRemote("invalid",6466,"unpaired",invalid); throw new AssertionError("Invalid saved pin accepted"); }
            catch (IOException expected) { require("Missing saved TV identity".equals(expected.getMessage()),"Reject malformed pin before connecting"); }
        }

        java.util.concurrent.atomic.AtomicReference<WebOsPairing> blocked = new java.util.concurrent.atomic.AtomicReference<>();
        String address = local.getHostAddress();
        WebOsPairing.NetworkAccess network = new WebOsPairing.NetworkAccess() {
            public List<String> search(Context c,BooleanSupplier active) throws Exception {
                throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.BLOCKED,null);
            }
            public void connect(WebOsWire wire,Context c,String host) throws Exception {
                throw new WebOsDiscovery.SearchFailure(WebOsDiscovery.Stage.BLOCKED,null);
            }
        };
        test.runOnMainSync(()->{
            widget.visible(true);
            WebOsPairing flow = new WebOsPairing(app,()->{},network);
            blocked.set(flow);
            try {
                java.lang.reflect.Field f=LgRemoteController.class.getDeclaredField("pairing");
                f.setAccessible(true);
                f.set(widget,flow);
                flow.manual(address,"3101");
            } catch(Exception failed){ throw new AssertionError(failed); }
        });
        await(()->blocked.get().networkBlocked(),"Blocked LG manual fixture");
        require(widget.blockedLgTarget().equals(address+":3101"),"Custom port retained for foreground retry");
        test.runOnMainSync(()->{
            try{
                java.lang.reflect.Method m=LgRemoteController.class.getDeclaredMethod("pairRows");m.setAccessible(true);m.invoke(widget);
            }catch(Exception failed){throw new AssertionError(failed);}
        });
        require(Arrays.asList(widget.frame().rows()).contains("Continue on Pod"),"Foreground Pod recovery is discoverable");
        shot("lg-paused-on-pod");
        var blockedPage=widget.frame();
        require(DeviceListScroll.enabled(blockedPage.keys()) && blockedPage.rows().length>3,
                "Expanded LG actions need a vertical scrollbar");
        test.runOnMainSync(()->{
            var route=widget.blockedForegroundSearch();
            widget.showForegroundProgress(route);
            require(Arrays.asList(widget.frame().rows()).contains("Opening setup on Pod…")
                    && widget.frame().keys()[FIRST]==0 && route.equals(widget.blockedForegroundSearch()),
                    "Immediate progress keeps the selected route and shields repeated taps");
        });
        shot("pod-continue-progress");
        test.runOnMainSync(()->{
            try{
                var render=LgRemoteController.class.getDeclaredMethod("pairRows");render.setAccessible(true);render.invoke(widget);
            }catch(ReflectiveOperationException failed){throw new AssertionError(failed);}
        });
        tap(DeviceListScroll.slot(Arrays.asList(widget.frame().rows()).indexOf("Continue on Pod")));
        require(Arrays.asList(widget.frame().rows()).contains("Couldn’t open setup on Pod") && Arrays.asList(widget.frame().rows()).contains("Open setup on display") && widget.frame().title().equals("LG webOS TV"),"Redirected Pod activity identifies LG and offers display setup");
        test.runOnMainSync(()->{
            var route=widget.blockedForegroundSearch();
            long ticket=WidgetSetupHandoff.requestTv(app,route);
            widget.showDisplayWait(route,ticket,false);
            require(widget.frame().title().equals("LG webOS TV") && widget.frame().hint().startsWith(WidgetSetupPolicy.HINT_TOP+" · "),"Bounded yellow display instruction for LG");
        });
        shot("tv-display-wait");tap(FIRST);
        require(WidgetSetupHandoff.token(app)==0,"Cancel removes waiting TV request");
        for(ManualMediaAddress.Kind kind:ManualMediaAddress.Kind.values()){
            test.runOnMainSync(()->{
                try{
                    java.lang.reflect.Method results=LgRemoteController.class.getDeclaredMethod("mediaResults",
                            ManualMediaAddress.Kind.class,List.class,String.class);
                    results.setAccessible(true);
                    results.invoke(widget,kind,List.of(),WebOsDiscovery.Stage.BLOCKED.title);
                }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
                require(Arrays.asList(widget.frame().rows()).contains("Continue on Pod"),"Show foreground option for "+kind);
                require(widget.blockedForegroundSearch().media()==kind,"Retry only the selected receiver service");
            });
            if(kind==ManualMediaAddress.Kind.SAMSUNG)shot("samsung-paused-on-pod");
        }
        require(ControlOverlayService.takeForegroundSearch(0)==null,"Stale handoff cannot start networking");
        test.runOnMainSync(()->{
            try{
                WebOsPairing fresh=new WebOsPairing(app,()->{},network);
                java.lang.reflect.Field pair=LgRemoteController.class.getDeclaredField("pairing");pair.setAccessible(true);pair.set(widget,fresh);
                blocked.set(fresh);fresh.start();
            }catch(ReflectiveOperationException fail){throw new AssertionError(fail);}
        });
        await(()->blocked.get().networkBlocked(),"Blocked LG search fixture");
        require(widget.blockedLgTarget().isEmpty(),"A fresh search cannot reuse an old address");
        // No peer listens on this emulator-local test port. The real secure connection must
        // reach that port, then report a transport error instead of the earlier policy error.
        int port;
        try(ServerSocket unused=new ServerSocket(0,1,local)){port=unused.getLocalPort();}
        boolean originalDeck = AppPreferences.isWidgetDeckEnabled(app);
        AppPreferences.setWidgetDeckEnabled(app,true);
        PodWidgetDeckActivity page = null;
        try {
            page = (PodWidgetDeckActivity)test.startActivitySync(new Intent(app,PodWidgetDeckActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            require(!page.isFinishing() && page.getWindowManager().getDefaultDisplay().getDisplayId()==android.view.Display.DEFAULT_DISPLAY,"Physical-display route");
            java.lang.reflect.Field deckField=PodWidgetDeckActivity.class.getDeclaredField("deck");
            deckField.setAccessible(true);Object deck=deckField.get(page);
            java.lang.reflect.Method select=deck.getClass().getDeclaredMethod("setPageInternal",int.class);select.setAccessible(true);
            java.lang.reflect.Field controller=PodWidgetDeckActivity.class.getDeclaredField("tvRemote");controller.setAccessible(true);
            LgRemoteController visible=(LgRemoteController)controller.get(page);
            test.runOnMainSync(()->{
                try{select.invoke(deck,WidgetPages.TV_REMOTE);}catch(Exception failure){throw new AssertionError(failure);}
                visible.retryInForeground(new LgRemoteController.ForegroundSearch(null,address+":"+port));
            });
            await(()->Arrays.asList(visible.frame().rows()).contains("TV connection failed"),"Round Pod foreground retry reached TCP");
        } finally {
            if(page!=null)test.runOnMainSync(page::finish);
            test.runOnMainSync(()->widget.visible(false));
            AppPreferences.setWidgetDeckEnabled(app,originalDeck);
        }
    }

    private void mainAppPairing(InetAddress local) throws Exception {
        TvRemoteSetupActivity searchPage=(TvRemoteSetupActivity)test.startActivitySync(new Intent(app,TvRemoteSetupActivity.class)
                .setAction(TvRemoteSetupActivity.OPEN_SAMSUNG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            java.lang.reflect.Field dialog=TvRemoteSetupActivity.class.getDeclaredField("receiverDialog");
            dialog.setAccessible(true);
            test.runOnMainSync(()->{
                try{require(((android.app.AlertDialog)dialog.get(searchPage)).isShowing(),"Samsung search opens in the foreground");}
                catch(IllegalAccessException failure){throw new AssertionError(failure);}
                require(searchPage.getIntent().getAction()==null,"The search request is used only once");
            });
        }finally{test.runOnMainSync(searchPage::finish);}

        TvRemoteSetupActivity page=(TvRemoteSetupActivity)test.startActivitySync(new Intent(app,TvRemoteSetupActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try (Peer peer=new Peer(local)) {
            java.lang.reflect.Method begin=TvRemoteSetupActivity.class.getDeclaredMethod("begin",TvRemoteDevices.Found.class);
            begin.setAccessible(true);
            java.lang.reflect.Field dialogField=TvRemoteSetupActivity.class.getDeclaredField("codeDialog");
            dialogField.setAccessible(true);
            TvRemoteDevices.Found found=new TvRemoteDevices.Found("","Fixture TV",local.getHostAddress(),peer.server.getLocalPort()-1);
            test.runOnMainSync(()->{
                try { begin.invoke(page,found); } catch(ReflectiveOperationException e){throw new AssertionError(e);}
            });
            String valid=peer.code.get(10,TimeUnit.SECONDS);
            java.util.concurrent.atomic.AtomicReference<android.app.AlertDialog> dialog=new java.util.concurrent.atomic.AtomicReference<>();
            await(()->{
                test.runOnMainSync(()->{
                    try{dialog.set((android.app.AlertDialog)dialogField.get(page));}catch(IllegalAccessException e){throw new AssertionError(e);}
                });
                return dialog.get()!=null && dialog.get().isShowing();
            },"Main app code entry");
            test.runOnMainSync(()->{
                android.widget.EditText field=findField(dialog.get().getWindow().getDecorView());
                require(!field.isSaveEnabled(),"Transient code input");
                field.setText(valid);
                dialog.get().getButton(-1).performClick();
            });
            peer.replied.get(5,TimeUnit.SECONDS);
            await(()->TvRemoteDevices.keys().size()==1,"Main app verified and saved the pairing");
            require(TvRemoteDevices.devices().get(0).name.equals("Fixture TV"),"Saved main app name");
        } finally { test.runOnMainSync(page::finish); }
    }
    private static android.widget.EditText findField(android.view.View view) {
        if(view instanceof android.widget.EditText field)return field;
        if(view instanceof android.view.ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            android.widget.EditText found=findField(group.getChildAt(i));if(found!=null)return found;
        }
        return null;
    }

    /** Synthetic TV, bound to the emulator’s own LAN interface for one local TLS session. */
    private <T> void checkCenterHold(java.util.concurrent.BlockingQueue<T> events,T start,T end)throws Exception{
        LgRemotePanel.Press press=new LgRemotePanel.Press();
        test.runOnMainSync(()->press.event(0,208,254,widget.frame().keys(),widget::act));
        require(start.equals(events.poll(3,TimeUnit.SECONDS)),"native center hold");
        test.runOnMainSync(()->press.event(3,208,254,widget.frame().keys(),widget::act));
        require(end.equals(events.poll(3,TimeUnit.SECONDS)),"cancel releases center");
        require(events.poll(250,TimeUnit.MILLISECONDS)==null,"center hold did not also click");
    }
    static void checkPairedMedia() throws Exception {
        require(android.os.Build.MODEL.startsWith("sdk_gphone"),"Emulator receiver fixture only");
        InetAddress local=Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                .flatMap(i->Collections.list(i.getInetAddresses()).stream())
                .filter(a->YouTubeTvWire.privateV4(a.getHostAddress())).findFirst().orElseThrow();
        String host=local.getHostAddress(), alias=TvRemoteWire.newIdentity();
        try(Peer peer=new Peer(local)){
            byte[] pin;
            try(TvRemoteWire pairing=TvRemoteWire.forPairing(host,peer.server.getLocalPort(),alias)){
                pairing.beginPairing();
                String code=peer.code.get(5,TimeUnit.SECONDS);
                String wrong=(code.startsWith("0")?"1":"0")+code.substring(1);
                try{pairing.finishPairing(wrong);throw new AssertionError("Wrong TV code accepted");}
                catch(TvRemoteWire.CodeMismatch expected){}
                pin=pairing.finishPairing(code);
            }
            peer.replied.get(5,TimeUnit.SECONDS);
            require(MessageDigest.isEqual(pin,TvRemoteWire.publicPin(peer.cert)),"Verified TV key");
            peer.openRemote(local);
            try(TvRemoteWire remote=TvRemoteWire.forRemote(host,peer.remote.getLocalPort(),alias,pin)){
                remote.startRemote();remote.media(1);
                require(Integer.valueOf(85).equals(peer.keys.poll(5,TimeUnit.SECONDS)),"Paired TV playback key");
            }
            try(Peer replacement=new Peer(local)){
                replacement.openRemote(local);
                try(TvRemoteWire ignored=TvRemoteWire.forRemote(host,replacement.remote.getLocalPort(),alias,pin)){
                    throw new AssertionError("Changed TV public key accepted");
                }catch(SSLHandshakeException expected){}
                require(replacement.keys.isEmpty(),"Changed receiver received media");
            }
        }finally{TvRemoteWire.deleteIdentity(alias);}
    }

    private static final class Peer implements AutoCloseable {
        final X509Certificate cert;
        final SSLServerSocket server;
        SSLServerSocket remote;
        volatile String remoteFailure="";
        SSLContext tls;
        final java.util.concurrent.BlockingQueue<Integer> selectEvents=new java.util.concurrent.LinkedBlockingQueue<>();
        final java.util.concurrent.BlockingQueue<Integer> keys=new java.util.concurrent.LinkedBlockingQueue<>();
        final CompletableFuture<String> code = new CompletableFuture<>();
        final CompletableFuture<Void> replied = new CompletableFuture<>();
        Peer(InetAddress local) throws Exception {
            KeyPairGenerator keys=KeyPairGenerator.getInstance("RSA");
            keys.initialize(2048);KeyPair pair=keys.generateKeyPair();cert=WebOs1034Checks.certificate(pair);
            KeyStore store=KeyStore.getInstance("PKCS12");char[] password=new char[0];store.load(null,password);
            store.setKeyEntry("fixture",pair.getPrivate(),password,new java.security.cert.Certificate[]{cert});
            KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(store,password);
            X509TrustManager clients=new X509TrustManager(){
                public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
                public void checkServerTrusted(X509Certificate[] chain,String auth)throws java.security.cert.CertificateException{throw new java.security.cert.CertificateException();}
                public void checkClientTrusted(X509Certificate[] chain,String auth)throws java.security.cert.CertificateException{
                    if(chain.length!=1 || !chain[0].getSubjectX500Principal().getName().equals("CN=INAIR Pod Toolkit"))
                        throw new java.security.cert.CertificateException();
                }
            };
            tls=SSLContext.getInstance("TLSv1.2");tls.init(km.getKeyManagers(),new TrustManager[]{clients},null);
            server=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket(0,1,local);
            server.setEnabledProtocols(new String[]{"TLSv1.2"});server.setNeedClientAuth(true);server.setSoTimeout(12000);
            Thread thread=new Thread(()->serve(local));thread.setDaemon(true);thread.start();
        }
        void openRemote(InetAddress local)throws Exception{
            remote=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket(server.getLocalPort()-1,1,local);
            remote.setNeedClientAuth(true);
            Thread thread=new Thread(()->{
                try(SSLSocket connection=(SSLSocket)remote.accept()){
                    connection.setSoTimeout(90000);
                    OutputStream output=connection.getOutputStream();
                    for(byte[] packet:new byte[][]{TvRemoteWire.message(1,TvRemoteWire.message(1,99)),
                            TvRemoteWire.message(40,TvRemoteWire.message(1,1)),TvRemoteWire.message(50,TvRemoteWire.message(6,100,7,24))}){
                        TvRemoteWire.varint(output,packet.length);output.write(packet);output.flush();
                    }
                    InputStream in=connection.getInputStream();
                    for(int i=0;i<24;i++){
                        long length=TvRemoteWire.integer(in);if(length<0||length>65536)return;
                        byte[] data=new byte[(int)length];new DataInputStream(in).readFully(data);
                        TvRemoteWire.Message frame=TvRemoteWire.decode(data);
                        if(frame.has(10)){
                            int key=(int)frame.child(10).number(1), direction=(int)frame.child(10).number(2);
                            if(key==23)selectEvents.add(direction);
                            if(direction==3)keys.add(key);
                        }
                    }
                }catch(Exception closed){remoteFailure=closed.getClass().getSimpleName();}
            });thread.setDaemon(true);thread.start();
        }
        private void serve(InetAddress local) {
            try(SSLSocket socket=(SSLSocket)server.accept()){
                require(socket.getInetAddress().equals(local),"Peer outside test interface");
                socket.setSoTimeout(18000);socket.startHandshake();
                RSAPublicKey client=(RSAPublicKey)socket.getSession().getPeerCertificates()[0].getPublicKey();
                RSAPublicKey tv=(RSAPublicKey)cert.getPublicKey();
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                for(RSAPublicKey key:List.of(client,tv)){
                    hash.update(TvRemoteWire.unsigned(key.getModulus()));hash.update(TvRemoteWire.unsigned(key.getPublicExponent()));
                }
                hash.update((byte)0xA7);hash.update((byte)0xB2);byte[] expected=hash.digest();
                code.complete(String.format(Locale.ROOT,"%02XA7B2",expected[0]&255));
                for(int[] step:new int[][]{{10,11},{20,20},{30,31},{40,41}}){
                    InputStream input=socket.getInputStream();
                    long length=TvRemoteWire.integer(input);require(length>=0 && length<=65536,"Bounded test request");
                    byte[] body=new byte[(int)length];new DataInputStream(input).readFully(body);
                    TvRemoteWire.Message request=TvRemoteWire.decode(body);require(request.has(step[0]),"Pairing step");
                    if(step[0]==40)require(MessageDigest.isEqual(request.child(40).bytes.get(1),expected),"Incorrect pairing proof");
                    byte[] response=TvRemoteWire.message(1,2,2,200,step[1],step[1]==41?TvRemoteWire.message(1,expected):new byte[0]);
                    OutputStream out=socket.getOutputStream();TvRemoteWire.varint(out,response.length);out.write(response);out.flush();
                }
                replied.complete(null);
            } catch(EOFException canceled) {replied.complete(null);}
            catch(Throwable failure){code.completeExceptionally(failure);replied.completeExceptionally(failure);}
        }
        public void close() throws IOException { server.close();if(remote!=null)remote.close(); }
    }
}
