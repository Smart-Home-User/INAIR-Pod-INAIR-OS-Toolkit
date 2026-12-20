package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Synthetic Binders only. Invoked after the parent emulator/fake-Manager guard. */
final class ShizukuHelperConnectorFixture {
    private final Instrumentation test;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean wanted=true;
    private volatile IBinder server=new Binder();
    private volatile int peekVersion=BuildConfig.VERSION_CODE, helperVersion=BuildConfig.VERSION_CODE;
    private volatile int uid=2000,sourceUid=2000,peeks,providers,binds,detaches,configured,ready,failures,idle;
    private volatile ServiceConnection callback,oldCallback;
    private volatile boolean sendPeek=true,sendBind=true,providerAvailable=true,throwConfigure;
    private volatile boolean managerReady=true;
    private volatile ShizukuHelperConnector.Failure failure;
    private volatile CountDownLatch entered,release;
    private final IBinder helperBinder=new Binder();
    private final ShizukuHelperConnector connector;

    private ShizukuHelperConnectorFixture(Instrumentation test) {
        this.test=test;
        connector=new ShizukuHelperConnector(main,worker,new ShizukuHelperConnector.Transport() {
            public IBinder server(){return server;}
            public int sourceUid(IBinder source){offMain();return sourceUid;}
            public boolean authorized(IBinder source){offMain();return source==server;}
            public int peek(ServiceConnection c)throws Exception{
                offMain();peeks++;callback=c;oldCallback=c;
                CountDownLatch gate=release;
                if(gate!=null){entered.countDown();gate.await(15L,TimeUnit.SECONDS);}
                if(sendPeek)c.onServiceConnected(null,helperBinder);
                return peekVersion;
            }
            public ShizukuManagerProviderProbe.Result provider(){
                offMain();providers++;return providerAvailable?(managerReady?ShizukuManagerProviderProbe.Result.READY:ShizukuManagerProviderProbe.Result.WAITING)
                        :ShizukuManagerProviderProbe.Result.UNAVAILABLE;
            }
            public void bind(ServiceConnection c){
                offMain();binds++;callback=c;
                if(sendBind)c.onServiceConnected(null,helperBinder);
            }
            public void detach(ServiceConnection c){offMain();detaches++;}
            public IPrivilegedService helper(IBinder binder){
                offMain();return (IPrivilegedService)Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{IPrivilegedService.class},(proxy,method,args)->switch(method.getName()){
                            case "asBinder" -> binder;
                            case "getHelperVersion" -> helperVersion;
                            case "getRemoteUid" -> uid;
                            default -> throw new AssertionError("Unexpected fixture RPC");
                        });
            }
            public void configure(IPrivilegedService helper,IBinder source,BooleanSupplier current){
                offMain();check(current.getAsBoolean(),"Expired configuration");
                if(throwConfigure)throw new IllegalStateException("Synthetic handshake rejection");
                configured++;
            }
        },()->wanted,new ShizukuHelperConnector.Listener(){
            public void progress(ShizukuHelperConnector.Phase phase){onMain();}
            public void ready(IPrivilegedService helper,IBinder source,int remoteUid){onMain();ready++;}
            public void failed(ShizukuHelperConnector.Failure reason){onMain();failure=reason;failures++;}
            public void disconnected(IBinder helper){onMain();failures++;}
            public void idle(){onMain();idle++;}
        },BuildConfig.VERSION_CODE);
    }
    static void run(Instrumentation test)throws Exception{
        try(Owned f=new Owned(test)){
            f.value.start();f.value.await(()->f.value.ready==1,"Existing helper attachment");
            check(f.value.providers==0&&f.value.binds==0&&f.value.configured==1,
                    "Existing helper must skip cold provider and process startup");
            f.value.oldCallback.onServiceConnected(null,f.value.helperBinder);
            test.waitForIdleSync();check(f.value.ready==1,"Duplicate callback published twice");
            f.value.callback.onServiceDisconnected(null);
            f.value.await(()->f.value.failures==1,"Current helper death callback");
        }
        try(Owned f=new Owned(test)){
            f.value.uid=0;f.value.sourceUid=0;
            f.value.start();f.value.await(()->f.value.ready==1,"Root-identity Shizuku/Sui fixture");
            test.runOnMainSync(()->{
                check(!f.value.connector.obsoleteSource(true),"Duplicate from authorized server");
                check(f.value.connector.obsoleteSource(false),"Authorization lost");
                f.value.server=new Binder();
                check(f.value.connector.obsoleteSource(true),"New server supersedes live root helper");
            });
            check(f.value.configured==1&&f.value.binds==0,"Root identity changed attachment semantics");
        }
        try(Owned f=new Owned(test)){
            f.value.peekVersion=BuildConfig.VERSION_CODE-1;
            f.value.start();f.value.await(()->f.value.ready==1,"Versioned normal startup");
            check(f.value.providers==1&&f.value.binds==1&&f.value.detaches==1,
                    "Old peek registration must detach non-destructively before startup");
            f.value.oldCallback.onServiceDisconnected(null);
            f.value.oldCallback.onServiceConnected(null,f.value.helperBinder);
            test.waitForIdleSync();check(f.value.ready==1&&f.value.failures==0,"Old callback escaped ownership");
        }
        for(int field=0;field<4;field++)try(Owned f=new Owned(test)){
            if(field==0)f.value.helperVersion=BuildConfig.VERSION_CODE-1;
            if(field==1)f.value.uid=1000;
            if(field==2)f.value.throwConfigure=true;
            if(field==3)f.value.uid=0;
            f.value.start();f.value.await(()->f.value.failures==1,"Rejected helper attachment");
            check(f.value.ready==0&&f.value.failure==ShizukuHelperConnector.Failure.HANDSHAKE,
                    "Wrong version/identity or failed handshake was published");
            check(f.value.configured==0,"Unverified helper received configuration");
        }
        try(Owned f=new Owned(test)){
            f.value.peekVersion=-1;f.value.sendPeek=false;f.value.sendBind=false;
            f.value.start();f.value.await(()->f.value.binds==1,"Slow starter request");
            // Actual elapsed time exceeds the former destructive 4.5-second timeout.
            SystemClock.sleep(5_000L);
            check(f.value.failures==0&&f.value.detaches==1,"Slow starter was interrupted");
            f.value.callback.onServiceConnected(null,f.value.helperBinder);
            f.value.await(()->f.value.ready==1,"Slow starter callback");
        }
        try(Owned f=new Owned(test)){
            f.value.peekVersion=-1;f.value.sendPeek=false;f.value.providerAvailable=false;
            f.value.start();f.value.await(()->f.value.failures==1,"Provider failure");
            check(f.value.failure==ShizukuHelperConnector.Failure.PROVIDER&&f.value.binds==0,
                    "Blocked provider started a process");
        }
        try(Owned f=new Owned(test)){
            f.value.peekVersion=-1;f.value.sendPeek=false;f.value.managerReady=false;
            f.value.start();f.value.await(()->f.value.providers>=3,"Manager readiness polled without bind");
            check(f.value.binds==0&&f.value.ready==0&&f.value.failures==0,"Live provider without server must not launch helper");
            f.value.managerReady=true;f.value.await(()->f.value.ready==1,"Late Manager readiness permits one bind");
            check(f.value.binds==1,"Readiness wait never duplicates helper startup");
        }
        try(Owned f=new Owned(test)){
            f.value.peekVersion=-1;f.value.sendPeek=false;f.value.managerReady=false;
            f.value.start();f.value.await(()->f.value.providers>=1,"Cancellable readiness wait");
            test.runOnMainSync(()->{f.value.wanted=false;f.value.connector.cancel();});
            f.value.managerReady=true;SystemClock.sleep(700);test.waitForIdleSync();
            check(f.value.binds==0&&f.value.ready==0,"Cancelled Manager wait cannot start a helper");
        }
        for(boolean expire:new boolean[]{false,true})try(Owned f=new Owned(test)){
            f.value.entered=new CountDownLatch(1);f.value.release=new CountDownLatch(1);
            f.value.start();check(f.value.entered.await(3,TimeUnit.SECONDS),"Blocked worker fixture");
            test.runOnMainSync(()->{
                if(expire){
                    try{Field timer=ShizukuHelperConnector.class.getDeclaredField("timeout");
                        timer.setAccessible(true);((Runnable)timer.get(f.value.connector)).run();}
                    catch(Exception e){throw new AssertionError(e);}
                } else {f.value.wanted=false;f.value.connector.cancel();}
                for(int i=0;i<20;i++)check(!f.value.connector.start(),"Overlapping blocked worker");
            });
            java.util.concurrent.atomic.AtomicInteger resumed = new java.util.concurrent.atomic.AtomicInteger();
            test.runOnMainSync(() -> {
                for (int i=0; i<20; i++) check(f.value.connector.deferUntilIdle(resumed::incrementAndGet),
                        "One retry waits for the old registration");
                if (!expire) f.value.connector.cancelPending();
                if (expire) check(f.value.connector.stalled(), "Timeout must report a stalled worker");
            });
            check(f.value.peeks==1,"Blocked Binder call accumulated work");
            f.value.release.countDown();f.value.await(()->f.value.detaches==1&&f.value.idle>0,"Late result cleanup");
            test.waitForIdleSync();
            check(resumed.get()==(expire?1:0) && !f.value.connector.stalled(),"Single recovery after cleanup, none on Stop");
            check(f.value.ready==0&&f.value.configured==0&&f.value.binds==0,"Expired/cancelled result mutated helper");
            if(expire){check(f.value.failure==ShizukuHelperConnector.Failure.DEADLINE,"Truthful deadline result");
                f.value.release=null;f.value.start();f.value.await(()->f.value.ready==1,"Recovery after worker returns");}
        }
        try(Owned f=new Owned(test)){
            f.value.sendPeek=false;f.value.start();f.value.await(()->f.value.callback!=null,"Source-change fixture");
            f.value.server=new Binder();
            f.value.oldCallback.onServiceConnected(null,f.value.helperBinder);
            test.waitForIdleSync();check(f.value.ready==0&&f.value.configured==0,"Replaced server authorized callback");
        }
        test.runOnMainSync(()->{
            check(IPrivilegedService.Stub.TRANSACTION_destroy==40,"Legacy AIDL transaction changed");
            PrivilegedUserService helper=new PrivilegedUserService();
            check(helper.getHelperVersion()==BuildConfig.VERSION_CODE,"Actual helper version response");
            Parcel data=Parcel.obtain(),reply=Parcel.obtain();
            try{
                data.writeInterfaceToken(IPrivilegedService.DESCRIPTOR);data.setDataPosition(0);
                boolean denied=false;
                try{helper.onTransact(ShizukuHelperPolicy.DESTROY_TRANSACTION,data,reply,0);}
                catch(SecurityException expected){denied=true;}
                catch(Exception unexpected){throw new AssertionError(unexpected);}
                check(denied,"App UID accepted privileged reserved destroy");
                denied=false;
                try{helper.destroy();}catch(SecurityException expected){denied=true;}
                check(denied,"Unowned legacy destroy bypassed lifecycle authentication");
            }finally{data.recycle();reply.recycle();}
        });
    }
    private void start(){test.runOnMainSync(()->check(connector.start(),"Attempt could not start"));}
    private boolean settled(){
        final boolean[] result={false};
        test.runOnMainSync(()->{
            try{
                Field busy=ShizukuHelperConnector.class.getDeclaredField("busy");
                Field cleanup=ShizukuHelperConnector.class.getDeclaredField("cleanup");
                Field attempt=ShizukuHelperConnector.class.getDeclaredField("attempt");
                busy.setAccessible(true);cleanup.setAccessible(true);attempt.setAccessible(true);
                result[0]=!busy.getBoolean(connector)&&cleanup.get(connector)==null
                        &&attempt.get(connector)==null;
            }catch(ReflectiveOperationException e){throw new AssertionError(e);}
        });
        return result[0];
    }
    private void await(BooleanSupplier condition,String label)throws Exception{
        long until=SystemClock.elapsedRealtime()+8_000L;
        while(!condition.getAsBoolean()&&SystemClock.elapsedRealtime()<until)SystemClock.sleep(20L);
        check(condition.getAsBoolean(),label);
    }
    private static void offMain(){check(Looper.myLooper()!=Looper.getMainLooper(),"Blocking work on UI thread");}
    private static void onMain(){check(Looper.myLooper()==Looper.getMainLooper(),"Ownership escaped UI thread");}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    private static final class Owned implements AutoCloseable{
        final ShizukuHelperConnectorFixture value;
        Owned(Instrumentation test){value=new ShizukuHelperConnectorFixture(test);}
        public void close()throws Exception{
            value.wanted=false;
            if(value.release!=null)value.release.countDown();
            value.test.runOnMainSync(value.connector::cancel);
            // Empty cancellation deliberately emits no idle/recovery notification.
            // Verify actual ownership and worker cleanup, not notification count.
            value.await(value::settled,"Fixture cleanup");
            value.worker.shutdown();
            check(value.worker.awaitTermination(5,TimeUnit.SECONDS),"Fixture worker did not finish");
        }
    }
}
