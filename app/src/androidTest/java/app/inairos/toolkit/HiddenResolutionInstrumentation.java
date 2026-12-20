package app.inairos.toolkit;

/** Pure profile mapping tests: never changes the connected display. */
public final class HiddenResolutionInstrumentation extends android.app.Instrumentation {
    private String fixture;
    private String[] referenceChains;
    public void onCreate(android.os.Bundle args) {
        super.onCreate(args);
        fixture = args == null ? "" : args.getString("fixture", "");
        if ("castReference1032".equals(fixture)) {
            referenceChains = new String[]{args.getString("chain0"),args.getString("chain1"),args.getString("chain2")};
        }
        start();
    }
    public void onStart() {
        if ("setupWake1055".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{new WebOs1034Checks(this).setupAndWake();result.putString("result","PASS three setup handoffs, ordinary reconnect, cancellation, expiry, wake payload, network bounds and saved receiver settings");finish(-1,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("powerPreview1055".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                new WebOs1034Checks(this).powerPreview();
                result.putString("result","PASS power, settings and menu faces and hit targets");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("remoteFooter1053".equals(fixture)) {
            android.os.Bundle result = new android.os.Bundle();
            try {
                result.putString("result", "PASS " + new Remote1039Checks(this).footer());
                finish(-1, result);
            } catch (Throwable failure) {
                result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
                finish(0, result);
            }
            return;
        }
        if ("lgRetry1052".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                new WebOs1034Checks(this).retryAddress();
                result.putString("result","PASS LG explicit address retry, custom port, stale action and fresh search");
                finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("helperLan1051".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{ShellLan1051Checks.run(this);result.putString("result","PASS shell UID exact LAN and changed-route rejection without network traffic");finish(-1,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("podRetry1050".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                try{WidgetSetupPolicy.class.getDeclaredMethod("podTvCommand",long.class);}
                catch(NoSuchMethodException old){throw new AssertionError("No protected Pod handoff");}
                new SamsungDiscovery1049Checks(this).podRetry();
                result.putString("result","PASS protected default-display route, stale claim, helper retry and failure stages");
                finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("samsungFallback1049".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try {
                try{Class.forName("app.inairos.toolkit.SamsungTvSetup$Helper");}
                catch(ClassNotFoundException missing){throw new AssertionError("Samsung helper fallback missing");}
                new SamsungDiscovery1049Checks(this).run();
                result.putString("result","PASS opt-in Samsung fallback, cancellation, policy and route ownership");
                finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if (fixture.startsWith("roku1071")) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                Roku1071Checks tests=new Roku1071Checks(this);
                tests.pages();
                if("roku1071Menu".equals(fixture))tests.widgetMenu();else if("roku1071".equals(fixture)){tests.waiting();tests.run();}
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if (fixture.startsWith("voice1079")) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                Voice1079Checks tests=new Voice1079Checks(this);
                tests.pictures();
                if("voice1079".equals(fixture)){Voice1079Checks.typing();Voice1079Checks.touch();Voice1079Checks.settings(getTargetContext());tests.listening();}
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("keys1078".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                new WebOs1034Checks(this).channelNumber();
                new Keys1078Checks(this,null).run();
                result.putString("result","PASS channel numbers on simulated LG, Samsung and Roku TVs");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("voice1095".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                String lg=new WebOs1034Checks(this).voice1095();
                new Voice1095Checks(this).run();
                result.putString("result","PASS voice TV commands on simulated LG, Samsung and Roku TVs ("+lg+")");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("apple1078".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                new AppleTv1078Checks(this).run();
                result.putString("result","PASS Apple TV pairing, remote and media buttons against an independent library");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("adb1077".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                new Adb1077Checks(this).run();
                new Adb1077Checks(this).searches();
                Adb1077Checks.cast();Adb1077Checks.countdown();
                result.putString("result","PASS ADB remote, Google Cast skipping and the time left");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if (fixture.startsWith("pages1076")) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                Pages1076Checks tests=new Pages1076Checks(this);
                if("pages1076".equals(fixture))tests.run();
                tests.pictures();
                result.putString("result","PASS TV Remote and Media Controls keep the same device and buttons");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("media1075".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                new MediaSetup1075Checks(this).run();
                result.putString("result","PASS adding Google Cast and Samsung YouTube in Media Controls");finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("vizio1085".equals(fixture) || "vizioCard1085".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                Vizio1085Checks tests=new Vizio1085Checks(this);
                if("vizio1085".equals(fixture))tests.run();else tests.card();
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }        if ("fire1073".equals(fixture) || "popups1073".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                FireTv1073Checks tests=new FireTv1073Checks(this);
                if("fire1073".equals(fixture))tests.run();else tests.popups();
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if (fixture.startsWith("list1070")) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                TvList1070Checks tests=new TvList1070Checks(this);
                if("list1070Targets".equals(fixture))TvList1070Checks.targets();
                else if("list1070Tabs".equals(fixture))tests.tabs();
                else{TvList1070Checks.targets();tests.lists();}
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("samsungTv1046".equals(fixture) || "samsungEntry1046".equals(fixture)) {
            android.os.Bundle result = new android.os.Bundle();
            try {
                new PodTv1045Checks(this).samsung("samsungTv1046".equals(fixture));
                result.putString("result", "PASS Samsung secure remote and Add device");
                finish(-1,result);
            } catch(Throwable e) {
                result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);
            }
            return;
        }
        if ("podTv1045".equals(fixture) || "podTvEntry1045".equals(fixture)) {
            android.os.Bundle result = new android.os.Bundle();
            try {
                new PodTv1045Checks(this).run("podTv1045".equals(fixture));
                result.putString("result", "PASS Android TV widget pairing");
                finish(-1,result);
            } catch(Throwable e) {
                result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);
            }
            return;
        }
        if("lgSearch1043".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            boolean found=WebOsDiscovery.response("HTTP/1.1 200 OK\r\nST: ssdp:all\r\nUSN: uuid:1234::"+WebOsDiscovery.SERVICE);
            result.putString("result",found?"PASS LG service":"FAIL: LG service in USN");
            finish(found?-1:0,result);return;
        }
        if("connections1043".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{new Receiver1043Checks(this).run();result.putString("result","PASS reconnect, profile restore and receiver search");finish(-1,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if("surface1042".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{new WallpaperSurface1042Checks(this).run();result.putString("result","PASS actual RGBA edges and window restoration");finish(-1,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if(fixture.startsWith("manual1041")){
            android.os.Bundle result=new android.os.Bundle();
            try{
                Class.forName("app.inairos.toolkit.ManualMediaAddress");
                ManualMedia1041Checks tests=new ManualMedia1041Checks(this);
                if("manual1041Cast".equals(fixture))tests.cast();else tests.samsung();
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
            return;
        }
        if("picker1040".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{new TvPicker1040Checks(this).run();result.putString("result","PASS saved TVs, keypad, endpoint, stale selections, back and scrolling");finish(-1,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if("hold1039".equals(fixture)||"wallpaper1039".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{
                if("hold1039".equals(fixture))new Remote1039Checks(this).hold();
                else new Remote1039Checks(this).wallpaper();
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
            return;
        }
        if("discoverySocket1039".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{
                java.net.InetAddress source=java.net.InetAddress.getByName("192.168.4.21");
                if(!WebOsDiscovery.localPeer(java.net.InetAddress.getByName("192.168.4.22"),source,24)
                        || WebOsDiscovery.localPeer(source,source,24)
                        || WebOsDiscovery.localPeer(java.net.InetAddress.getByName("192.168.5.10"),source,24))
                    throw new AssertionError("restrict discovery to another on-link peer");
                android.app.Activity visible=startActivitySync(new android.content.Intent(getTargetContext(),MediaControlsSettingsActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                try{
                    waitForIdleSync();
                    long deadline=android.os.SystemClock.elapsedRealtime()+5000;
                    while(true){
                        try{WebOsDiscovery.search(getTargetContext(),()->false);break;}
                        catch(WebOsDiscovery.SearchFailure blocked){
                            if(blocked.stage!=WebOsDiscovery.Stage.BLOCKED || android.os.SystemClock.elapsedRealtime()>=deadline)throw blocked;
                            Thread.sleep(100);
                        }
                    }
                }finally{runOnMainSync(visible::finish);}
                result.putString("result","PASS prepared real LAN discovery socket before any packet");finish(-1,result);
            }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
            return;
        }
        if("art1038".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{
                int[] keys=new int[LgRemotePanel.LENGTH];keys[0]=LgRemotePanel.NAV;
                java.util.Arrays.fill(keys,1,keys.length,LgRemotePanel.MIN_TOKEN+1);
                LgRemotePanel.Frame frame=new LgRemotePanel.Frame(keys,"Navigation","TV","",new String[0],"","",false,false,1,1);
                android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(416,416,android.graphics.Bitmap.Config.ARGB_8888);
                try{
                    LgRemotePanel.draw(getTargetContext(),new android.graphics.Canvas(bitmap),new android.graphics.Paint(1),SafeBitmapText.get(getTargetContext()),frame);
                    int white=0;
                    for(int x=195;x<=221;x++)for(int y=183;y<205;y++){
                        int pixel=bitmap.getPixel(x,y);
                        if(android.graphics.Color.red(pixel)>180 && android.graphics.Color.green(pixel)>185)white++;
                    }
                    if(white<16 || bitmap.getPixel(195,185)==bitmap.getPixel(195,326))throw new AssertionError("missing outlined D-pad and shaded face");
                }finally{bitmap.recycle();}
                result.putString("result","PASS original remote outlines and shaded face");finish(-1,result);
            }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
            return;
        }
        if("layout1037".equals(fixture)||"close1037".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{
                if("layout1037".equals(fixture)){
                    int[] keys=new int[LgRemotePanel.LENGTH];keys[0]=LgRemotePanel.CONTROLS;
                    if(LgRemotePanel.slot(keys,108,243)!=LgRemotePanel.VOL_UP)throw new AssertionError("old remote layout");
                }else new WidgetClose1037Checks(this).run();
                result.putString("result","PASS "+fixture);finish(-1,result);
            }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
            return;
        }
        if("lg1072".equals(fixture) || "lg1073".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{
                WebOs1034Checks tv=new WebOs1034Checks(this);
                result.putString("result","lg1073".equals(fixture)?tv.liveRemote():tv.inputsAndWake());finish(-1,result);
            }
            catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}
            return;
        }
        if("remote1036".equals(fixture)){
            android.os.Bundle result=new android.os.Bundle();
            try{
                if(RemoteControlsLayout.actionAt(13,208,276)!=1905)throw new AssertionError("TV Remote launcher entry missing");
                result.putString("result",new WebOs1034Checks(this).run(true));finish(-1,result);
            }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
            return;
        }
        if ("lgIcons1035".equals(fixture)) {
            android.os.Bundle result = new android.os.Bundle();
            try {
                result.putString("result", WebOs1034Checks.playbackIcons());
                finish(-1, result);
            } catch (Throwable failure) {
                result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failure));
                finish(0, result);
            }
            return;
        }
        if ("webos1034".equals(fixture)) {
            android.os.Bundle result=new android.os.Bundle();
            try{
                Class.forName("app.inairos.toolkit.WebOsDevices",false,getTargetContext().getClassLoader());
                result.putString("result",new WebOs1034Checks(this).run());finish(-1,result);
            }catch(ClassNotFoundException missing){result.putString("result","FAIL: LG webOS widget pairing is absent");finish(0,result);}
            catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
            return;
        }
        if ("castAuth1032".equals(fixture) || "castReference1032".equals(fixture)) {
            android.os.Bundle result = new android.os.Bundle();
            try {
                Class.forName("app.inairos.toolkit.CastReceiverAuth", false, getTargetContext().getClassLoader());
                CastAuth1032Checks checks = new CastAuth1032Checks(this);
                result.putString("result",referenceChains == null ? checks.run() : checks.referenceChains(referenceChains));
                finish(-1,result);
            } catch (ClassNotFoundException missing) {
                result.putString("result","FAIL: Cast device authentication is absent"); finish(0,result);
            } catch (Throwable failure) {
                result.putString("result","FAIL: " + android.util.Log.getStackTraceString(failure)); finish(0,result);
            }
            return;
        }
        if ("watch997".equals(fixture)) {
            new WindowMode997Checks(this).run();
            return;
        }
        if ("close996".equals(fixture)) {
            new CloseShield996Checks(this).run();
            return;
        }
        if ("screenConsent1031".equals(fixture)) {
            new Security995Instrumentation(this).screenConsentOnly();
            return;
        }
        if ("security995".equals(fixture) || "saved994".equals(fixture)) {
            new Security995Instrumentation(this).run("saved994".equals(fixture));
            return;
        }
        android.os.Bundle result = new android.os.Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                    .invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&android.os.Build.VERSION.SDK_INT==35
                    && !rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning());
            String[] profiles = {"1920x1080x60", "3840x1080x60", "3840x2160x30"};
            for (int i = 0; i < profiles.length; i++) {
                check(profiles[i].equals(DisplayModePanel.secretResolution(i)));
                check(DisplayModePanel.secretIndex(profiles[i]) == i);
                check(Math.floorMod(i + 1, 3) != i);
                check(Math.floorMod(i - 1, 3) != i);
            }
            check(!DisplayModePanel.secretResolution(1).equals(DisplayModePanel.secretResolution(2)));
            check(java.util.Arrays.equals(DisplayModePanel.secretChoices(false), new int[] {0, 2}));
            check(java.util.Arrays.equals(DisplayModePanel.secretChoices(true), new int[] {0, 1}));
            for (boolean xr : new boolean[] {false, true}) {
                int[] choices = DisplayModePanel.secretChoices(xr);
                for (int slot = 0; slot < choices.length; slot++) {
                    check(DisplayModePanel.secretChoiceAt(xr, (slot + 0.5f) / choices.length) == choices[slot]);
                    check(DisplayModePanel.nextSecretChoice(xr, choices[slot], 1)
                            == choices[(slot + 1) % choices.length]);
                    check(DisplayModePanel.nextSecretChoice(xr, choices[slot], -1)
                            == choices[Math.floorMod(slot - 1, choices.length)]);
                }
                check(DisplayModePanel.secretChoiceAt(xr, -0.1f) == 0);
                check(DisplayModePanel.secretChoiceAt(xr, 1.1f) == (xr ? 1 : 2));
            }
            check(DisplayModePanel.secretChoiceAt(false, 0.5f) == 2);
            final Throwable[] uiFailure={null};
            runOnMainSync(() -> {try {new HiddenModePanelFixture(getTargetContext()).run();}
                catch(Throwable failure){uiFailure[0]=failure;}});
            if(uiFailure[0]!=null)throw new AssertionError(uiFailure[0]);
            result.putString("result", "PASS: Hidden XR/HDMI profiles, fixed HDMI slots with unavailable modes disabled, canvas/hover/click/D-pad at five sizes, unknown/disconnect/capability-change/stale-draft guards");
            finish(-1, result);
        } catch (Throwable error) { result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error)); finish(0, result); }
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
}
