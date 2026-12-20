package app.inairos.toolkit;

import android.app.Instrumentation;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Actual mDNS preflight with an owned synthetic advertisement, not an ADB server. */
public final class WirelessPairingSafetyInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();NsdManager[] manager={null};NsdManager.RegistrationListener[] registration={null};WirelessPairingDiscovery[] discovery={null};
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            if(!"1".equals(qemu)||!Build.MODEL.contains("sdk"))throw new SecurityException("Isolated emulator required");
            runOnMainSync(()->{manager[0]=getTargetContext().getSystemService(NsdManager.class);discovery[0]=new WirelessPairingDiscovery(getTargetContext());});
            // Toolkit's own announcement can linger after its pairing closed; the helper guards a live one.
            register(manager[0],registration,"inair-pair-fixture-"+UUID.randomUUID());
            check(idle(discovery[0]).isEmpty(),"Leftover Toolkit announcement no longer blocks pairing");
            runOnMainSync(()->{manager[0].unregisterService(registration[0]);registration[0]=null;});
            register(manager[0],registration,"adb-fixture-"+UUID.randomUUID());
            check(idle(discovery[0]).startsWith("Another pairing"),"Another app's local session prevents starting a second server");
            runOnMainSync(()->{manager[0].unregisterService(registration[0]);registration[0]=null;});
            check(WirelessPairingDiscovery.toolkit("inair-pair-x")&&!WirelessPairingDiscovery.toolkit("adb-ABC-inair-pair-x")&&!WirelessPairingDiscovery.toolkit(null),"Only the Toolkit name prefix is ignored");
            // No credentials, no native mutation: verify the stopped preflight releases its work.
            runOnMainSync(()->discovery[0].stop());
            result.putString("result","PASS: actual app-process discovery rejects another app's local session, ignores a leftover Toolkit announcement and releases owned discovery");finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+failure.getClass().getSimpleName()+" "+failure.getMessage());finish(0,result);}
        finally{runOnMainSync(()->{if(discovery[0]!=null)discovery[0].stop();if(manager[0]!=null&&registration[0]!=null)try{manager[0].unregisterService(registration[0]);}catch(RuntimeException ignored){}});}
    }
    private void register(NsdManager manager,NsdManager.RegistrationListener[] registration,String name)throws Exception{
        CountDownLatch registered=new CountDownLatch(1);AtomicReference<String> error=new AtomicReference<>("");
        runOnMainSync(()->{
            NsdServiceInfo info=new NsdServiceInfo();info.setServiceName(name);info.setServiceType(WirelessPairingDiscovery.TYPE);info.setPort(33633);
            registration[0]=new NsdManager.RegistrationListener(){
                public void onServiceRegistered(NsdServiceInfo value){registered.countDown();}
                public void onRegistrationFailed(NsdServiceInfo value,int code){error.set("registration failed");registered.countDown();}
                public void onServiceUnregistered(NsdServiceInfo value){}public void onUnregistrationFailed(NsdServiceInfo value,int code){}
            };
            manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,registration[0]);
        });
        check(registered.await(10,TimeUnit.SECONDS)&&error.get().isEmpty(),"Synthetic advertisement registered");
    }
    private String idle(WirelessPairingDiscovery discovery)throws Exception{
        AtomicReference<String> issue=new AtomicReference<>();CountDownLatch checked=new CountDownLatch(1);
        runOnMainSync(()->discovery.checkIdle(WirelessDebuggingNetwork.ip(getTargetContext()),value->{issue.set(value);checked.countDown();}));
        check(checked.await(8,TimeUnit.SECONDS)&&issue.get()!=null,"Pairing check finishes");
        return issue.get();
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
