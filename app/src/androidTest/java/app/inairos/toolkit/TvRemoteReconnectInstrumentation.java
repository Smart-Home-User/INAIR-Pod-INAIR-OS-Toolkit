package app.inairos.toolkit;

/** Read-only connection/lifecycle test for an explicitly saved pairing. */
public final class TvRemoteReconnectInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args){super.onCreate(args);start();}
    public void onStart(){
        android.os.Bundle result=new android.os.Bundle();
        try{
            TvRemoteDevices.init(getTargetContext());if(TvRemoteDevices.devices().isEmpty())throw new AssertionError("Pair a TV first");
            TvRemoteDevices.Device d=TvRemoteDevices.devices().get(0);
            java.lang.reflect.Field selection=RemoteCastNotificationService.class.getDeclaredField("selectedKey");
            selection.setAccessible(true);selection.set(null,d.key());
            boolean rejected=false;
            try(TvRemoteWire wrong=TvRemoteWire.forRemote(d.host,d.port,d.alias,new byte[32])){wrong.startRemote();}
            catch(javax.net.ssl.SSLException expected){rejected=true;}
            if(!rejected)throw new AssertionError("Changed TV identity accepted");
            runOnMainSync(()->{TvRemoteDevices.select(d.key());TvRemoteDevices.visible(getTargetContext(),true);});
            long deadline=android.os.SystemClock.elapsedRealtime()+15000;
            while("0".equals(TvRemoteDevices.state(d.key())[4])&&android.os.SystemClock.elapsedRealtime()<deadline)Thread.sleep(250);
            if("0".equals(TvRemoteDevices.state(d.key())[4]))throw new AssertionError("Saved remote did not reconnect");
            Thread.sleep(6000);
            if("0".equals(TvRemoteDevices.state(d.key())[4]))throw new AssertionError("Remote heartbeat failed: "+TvRemoteDevices.state(d.key())[2]);
            if(TvRemoteDevices.control("tv:wrong-device",1))throw new AssertionError("Wrong selected device accepted control");
            result.putInt("discovered",TvRemoteDevices.found().size());
            // Associate the manually tested TV with its discovered service for address changes.
            for(TvRemoteDevices.Found found:TvRemoteDevices.found())if(found.host.equals(d.host)&&d.service.isEmpty())
                TvRemoteDevices.save(new TvRemoteDevices.Device(d.id,d.name,d.host,d.port,d.alias,d.pin,found.service));
            runOnMainSync(()->TvRemoteDevices.visible(getTargetContext(),false));
            if(!"0".equals(TvRemoteDevices.state(d.key())[4])||TvRemoteDevices.control(d.key(),1))throw new AssertionError("Closed widget can still control TV");
            result.putString("result","PASS: pin rejection, saved reconnect, heartbeat, selected-device and stop guards. No media keys sent.");finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
        finally{runOnMainSync(()->TvRemoteDevices.visible(getTargetContext(),false));}
    }
}
