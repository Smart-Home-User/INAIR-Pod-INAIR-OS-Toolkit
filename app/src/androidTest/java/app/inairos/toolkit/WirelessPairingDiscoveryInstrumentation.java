package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Actual app-process mDNS resolution on the separate emulator only. No credentials recorded. */
public final class WirelessPairingDiscoveryInstrumentation extends Instrumentation {
    private String service;
    @Override public void onCreate(Bundle args){super.onCreate(args);service=args.getString("service","");start();}
    @Override public void onStart(){Bundle result=new Bundle();WirelessPairingDiscovery[] discovery={null};try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        if(!"1".equals(qemu)||!Build.MODEL.contains("sdk")||!service.startsWith("inair-pair-"))throw new SecurityException("Isolated emulator required");
        CountDownLatch done=new CountDownLatch(1);AtomicInteger port=new AtomicInteger();AtomicReference<String> failure=new AtomicReference<>("");
        runOnMainSync(()->{discovery[0]=new WirelessPairingDiscovery(getTargetContext());
            discovery[0].start(service,WirelessDebuggingNetwork.ip(getTargetContext()),new PodDebuggingController.PairEvents(){
                public void port(int value){port.set(value);done.countDown();}
                public void lost(){}public void replaced(){failure.set("replaced");done.countDown();}
                public void failure(){failure.set("discovery failed");done.countDown();}
            });});
        if(!done.await(18,TimeUnit.SECONDS)||port.get()<=0)throw new AssertionError(failure.get().isEmpty()?"Native service not resolved":failure.get());
        // Synthetic emulator port only, needed to test a real adb pair handshake through forwarding.
        result.putInt("testPairPort",port.get());result.putString("result","PASS: exact native session resolved in the real app process");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error.getClass().getSimpleName()+" "+error.getMessage());finish(0,result);}
    finally{if(discovery[0]!=null)runOnMainSync(()->discovery[0].stop());}}
}
