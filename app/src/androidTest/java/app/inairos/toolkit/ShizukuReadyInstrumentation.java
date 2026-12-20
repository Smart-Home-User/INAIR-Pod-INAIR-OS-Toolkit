package app.inairos.toolkit;
import android.app.Instrumentation;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import java.lang.reflect.Method;

/** Synthetic-only transport/readiness coverage; never publishes or starts Shizuku. */
public final class ShizukuReadyInstrumentation extends Instrumentation{
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        if(!android.os.Build.MODEL.contains("sdk")&&!android.os.Build.HARDWARE.contains("ranchu"))throw new AssertionError("Emulator only");
        check(!rikka.shizuku.Shizuku.pingBinder()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"No active backend");
        // This task-owned emulator can deliver BOOT_COMPLETED after installation.
        // Isolate the synthetic transport tests before yielding the main queue.
        AppPreferences.setControllerRequested(getTargetContext(),false);
        AppPreferences.setStartOnBootEnabled(getTargetContext(),false);
        AppPreferences.setControllerState(getTargetContext(),AppPreferences.ControllerState.STOPPED);
        runOnMainSync(()->{PrivilegeBridge.get(getTargetContext()).cancelAutomaticRecovery();
            getTargetContext().stopService(new android.content.Intent(getTargetContext(),ControlOverlayService.class));});
        waitForIdleSync();check(!ControlOverlayService.isRunning(),"Emulator boot restore stopped before fixtures");
        ShizukuHelperConnectorFixture.run(this);
        for(boolean ready:new boolean[]{false,true}){
            int[] release={0};IBinder provider=new Binder();
            ShizukuManagerProviderProbe.Result actual=ShizukuManagerProviderProbe.check(new ShizukuManagerProviderProbe.Access(){
                public IBinder acquire(){return provider;}public void release(){release[0]++;}public boolean serverReady(IBinder p){return ready;}
            });
            check(actual==(ready?ShizukuManagerProviderProbe.Result.READY:ShizukuManagerProviderProbe.Result.WAITING),"Provider liveness differs from Manager readiness");
            check(release[0]==1,"Temporary provider released while waiting and ready");
        }
        int[] release={0};
        check(ShizukuManagerProviderProbe.check(new ShizukuManagerProviderProbe.Access(){public IBinder acquire(){return new Binder();}
            public void release(){release[0]++;}public boolean serverReady(IBinder p){throw new IllegalStateException("synthetic");}
        })==ShizukuManagerProviderProbe.Result.UNKNOWN&&release[0]==1,"Unsupported probe releases provider");
        Class<?> access=Class.forName("app.inairos.toolkit.ShizukuManagerProviderProbe$SystemAccess");
        Method build=access.getDeclaredMethod("callArguments",Method.class,int.class);build.setAccessible(true);
        for(String name:new String[]{"current","legacy","attributed"}){
            Method method=java.util.Arrays.stream(Signatures.class.getDeclaredMethods()).filter(m->m.getName().equals(name)).findFirst().orElseThrow();
            Object[] values=(Object[])build.invoke(null,method,2000);
            check(values[values.length-1] instanceof Bundle,"Non-null extras required by getBinder");
            check("getBinder".equals(values[values.length-3])&&"moe.shizuku.privileged.api.shizuku".equals(values[values.length-4]),"Fixed read-only method/authority");
        }
        check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"No real backend operations");
        result.putString("result","PASS: "+checks+" readiness/probe checks plus synthetic connector lifecycle suite");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+failure);finish(0,result);}}
    static final class Signatures{
        public Bundle current(android.content.AttributionSource source,String authority,String method,String arg,Bundle extras){return null;}
        public Bundle legacy(String pkg,String authority,String method,String arg,Bundle extras){return null;}
        public Bundle attributed(String pkg,String tag,String authority,String method,String arg,Bundle extras){return null;}
    }
    private void check(boolean yes,String label){checks++;if(!yes)throw new AssertionError(label);}
}
