package app.inairos.toolkit;

/** Explicit device integration test. PIN is accepted only from a DUMP-privileged sender. */
public final class TvPairingInstrumentation extends android.app.Instrumentation {
    private String host;
    public void onCreate(android.os.Bundle args){super.onCreate(args);host=args.getString("host");start();}
    public void onStart(){
        android.os.Bundle result=new android.os.Bundle();String alias=null;boolean saved=false;
        final java.util.concurrent.ArrayBlockingQueue<String> codes=new java.util.concurrent.ArrayBlockingQueue<>(1);
        android.content.BroadcastReceiver receiver=new android.content.BroadcastReceiver(){public void onReceive(android.content.Context c,android.content.Intent i){String code=i.getStringExtra("code");if(code!=null)codes.offer(code);}};
        try{
            TvRemoteDevices.init(getTargetContext());
            getTargetContext().registerReceiver(receiver,new android.content.IntentFilter("app.inairos.toolkit.TEST_TV_CODE"),"android.permission.DUMP",null,android.content.Context.RECEIVER_EXPORTED);
            alias=TvRemoteWire.newIdentity();byte[] pin;
            try(TvRemoteWire pairing=TvRemoteWire.forPairing(host,6467,alias)){
                pairing.beginPairing();android.os.Bundle update=new android.os.Bundle();update.putString("status","Awaiting TV pairing code");sendStatus(1,update);
                String code=codes.poll(110,java.util.concurrent.TimeUnit.SECONDS);if(code==null)throw new AssertionError("Pairing code timeout");
                pin=pairing.finishPairing(code);
            }
            TvRemoteDevices.Device device=new TvRemoteDevices.Device(java.util.UUID.randomUUID().toString(),"Pocket TV Pro",host,6466,alias,android.util.Base64.encodeToString(pin,android.util.Base64.NO_WRAP),"");
            TvRemoteDevices.save(device);saved=true;
            android.os.Bundle paired=new android.os.Bundle();paired.putString("status","Pairing saved; verifying remote channel");sendStatus(1,paired);
            try(TvRemoteWire remote=TvRemoteWire.forRemote(host,6466,alias,pin)){remote.startRemote();}
            TvRemoteDevices.select(device.key());TvRemoteDevices.visible(getTargetContext(),false);
            if(TvRemoteDevices.control(device.key(),1))throw new AssertionError("Inactive remote accepted key");
            result.putString("result","PASS: code pairing, pinned mutual TLS reconnect, remote handshake, saved identity, inactive control guard. No media keys sent.");finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
        finally{try{getTargetContext().unregisterReceiver(receiver);}catch(Exception ignored){}if(!saved&&alias!=null)TvRemoteWire.deleteIdentity(alias);}
    }
}
