package app.inairos.toolkit;

import android.app.Instrumentation;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.List;

final class Receiver1043Checks {
    private final Instrumentation test;
    Receiver1043Checks(Instrumentation test){this.test=test;}
    private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
    void run() throws Exception{
        Context app=test.getTargetContext();
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        String reply="HTTP/1.1 200 OK\r\nST: ssdp:all\r\nUSN: uuid:1234::";
        check(WebOsDiscovery.response(reply+WebOsDiscovery.SERVICE),"LG service in USN");
        check(!WebOsDiscovery.response(reply+"unrelated"),"other services ignored");
        BondedReconnect outbound=new BondedReconnect();
        check(!outbound.begin(false) && outbound.begin(true) && !outbound.begin(true),"one bonded request");
        check(outbound.awaitingLink() && outbound.failedBeforeLink() && !outbound.awaitingLink(),"pre-link failure");
        outbound.connected();
        check(!outbound.usedOutbound() && !outbound.failedBeforeLink() && !outbound.begin(true),"inbound still accepted");
        BondedReconnect connected=new BondedReconnect();connected.begin(true);connected.connected();
        check(connected.usedOutbound() && !connected.awaitingLink(),"outbound admission");
        BondedReconnect inbound=new BondedReconnect();inbound.connected();check(!inbound.begin(true),"skip on inbound");
        check(inbound.needsFreshHidAccess(true), "A pre-existing phone link needs current HID access");
        check(!inbound.needsFreshHidAccess(false), "An ordinary incoming reconnect can use the saved subscription");
        check(connected.needsFreshHidAccess(false), "An outbound link also needs current HID access");
        final String address="02:00:00:00:01:43";
        String file="toolkit_bluetooth_audio";app.getSharedPreferences(file,0).edit().putBoolean(address,true).apply();
        check(!BluetoothAudioRouting.canRestore(app,address),"legacy boolean cannot restore profiles");
        BluetoothAudioRouting.update(app,address,false,(profile,restore)->profile==BluetoothProfile.A2DP?1:0);
        check(BluetoothAudioRouting.canRestore(app,address),"verified change retained");
        check(BluetoothAudioRouting.update(app,address,true,(profile,restore)->{
            check(restore && profile==BluetoothProfile.A2DP,"only restore changed profile");return -1;
        })<0 && BluetoothAudioRouting.canRestore(app,address),"failed restore retained");
        BluetoothAudioRouting.update(app,address,true,(profile,restore)->1);
        check(!BluetoothAudioRouting.canRestore(app,address),"restored changes cleared");
        BluetoothAudioRouting.update(app,address,false,(profile,restore)->0);
        check(!BluetoothAudioRouting.canRestore(app,address),"already off ignored");
        boolean previous=AppPreferences.areRemoteCastControlsEnabled(app);
        LgRemoteController controller=new LgRemoteController(app,()->{});
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            test.runOnMainSync(()->controller.visible(true));
            if(controller.frame().keys()[0]!=LgRemotePanel.PAIRED)tap(controller,LgRemotePanel.DEVICE);
            if(controller.frame().keys()[LgRemotePanel.STREAMING]!=0)tap(controller,LgRemotePanel.STREAMING);
            tap(controller,LgRemotePanel.ADD);
            check(List.of(controller.frame().rows()).equals(List.of("Android TV / Google TV","Amazon Fire TV",LgRemotePanel.UNTESTED)),"TV Remote lists remotes only");
            for(ManualMediaAddress.Kind platform:ManualMediaAddress.Kind.values()){
                test.runOnMainSync(()->controller.mediaOptions(platform));
                check(controller.frame().keys()[LgRemotePanel.DEVICE]==0,"no TV selector in receiver setup");
                check(controller.frame().hint().startsWith("Searching · "),"time left for "+platform);
                long end=SystemClock.elapsedRealtime()+24000;
                while(!Arrays.asList(controller.frame().rows()).contains("Search again") && SystemClock.elapsedRealtime()<end)Thread.sleep(80);
                check(Arrays.asList(controller.frame().rows()).contains("Search again"),"retry for "+platform);
                int old=controller.frame().keys()[LgRemotePanel.FIRST];tap(controller,LgRemotePanel.FIRST);
                check(controller.frame().keys()[0]==LgRemotePanel.MANUAL,"manual fallback");
                test.runOnMainSync(()->controller.act(old));check(controller.frame().keys()[0]==LgRemotePanel.MANUAL,"stale touch");
                test.runOnMainSync(()->{controller.visible(false);controller.visible(true);});
            }
        }finally{test.runOnMainSync(()->controller.visible(false));AppPreferences.setRemoteCastControlsEnabled(app,previous);}
    }
    private void tap(LgRemoteController c,int slot){test.runOnMainSync(()->{int token=c.frame().keys()[slot];check(token!=0,"enabled slot "+slot);c.act(token);});}
}
