package app.inairos.toolkit;

/** Opt-in, read-only LAN integration test. Sends no playback commands. */
public final class CastDiscoveryInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args){super.onCreate(args);start();}
    public void onStart(){
        android.os.Bundle result=new android.os.Bundle();
        try{
            if(!AppPreferences.areRemoteCastControlsEnabled(getTargetContext()))throw new AssertionError("Remote controls must already be enabled by user");
            runOnMainSync(()->NetworkCastMedia.visible(getTargetContext(),true));
            long deadline=android.os.SystemClock.elapsedRealtime()+22000;
            while(NetworkCastMedia.keys().isEmpty()&&android.os.SystemClock.elapsedRealtime()<deadline)Thread.sleep(500);
            java.util.List<String> keys=NetworkCastMedia.keys();
            if(keys.isEmpty())throw new AssertionError(NetworkCastMedia.status());
            NetworkCastMedia.Entry entry=NetworkCastMedia.entry(keys.get(0));
            result.putString("source",entry.device+" · "+entry.app+" · "+entry.title());
            if(entry.state().length<7)throw new AssertionError("Invalid media state");
            runOnMainSync(()->NetworkCastMedia.visible(getTargetContext(),false));
            if(!NetworkCastMedia.keys().isEmpty()||NetworkCastMedia.control(entry.key,1))throw new AssertionError("Stopped network runtime accepted command");
            result.putString("result","PASS: LAN discovery, existing media status, and stop guard");finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
        finally{runOnMainSync(()->NetworkCastMedia.visible(getTargetContext(),false));}
    }
}
