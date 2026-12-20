package app.inairos.toolkit;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/** Main-thread-owned, bounded page lease. No synthetic input, automatic wake, or persistent system setting. */
final class PodDebuggingAwakeLease implements AutoCloseable {
    static final long TIMEOUT=60000L,RENEW=30000L;
    private static final String TAG="INAIRDebugAwake";
    interface Lock {boolean held();void acquire(long timeout);void release();}
    interface Power {boolean interactive();Lock create(int flags);}
    interface Clock {long now();}
    private final Handler main;
    private final Clock clock;
    private final Power power;
    final int flags;
    private Lock lock;
    private boolean eligible,closed,active;
    private long renewAt;
    private String lastFailure="";
    private final Runnable renew=()->update(eligible);

    @SuppressWarnings("deprecation")
    PodDebuggingAwakeLease(Context context,Handler main){
        this(main,SystemClock::uptimeMillis,new Power(){
            final PowerManager manager=context.getSystemService(PowerManager.class);
            public boolean interactive(){return manager!=null&&manager.isInteractive();}
            public Lock create(int flags){
                if(manager==null)throw new IllegalStateException("Power service unavailable");
                PowerManager.WakeLock value=manager.newWakeLock(flags,"INAIRToolkit:DebuggingPage");
                value.setReferenceCounted(false);
                return new Lock(){
                    public boolean held(){return value.isHeld();}
                    public void acquire(long timeout){value.acquire(timeout);}
                    public void release(){value.release();}
                };
            }
        },platformFlags());
    }
    PodDebuggingAwakeLease(Handler main,Clock clock,Power power,int flags){
        this.main=main;this.clock=clock;this.power=power;this.flags=flags;
    }
    static int platformFlags(){
        int value=-1;
        // This public field is absent on ordinary Android; never guess the flag there.
        try{value=PowerManager.class.getField("DP_WHITELIST_WAKELOCK").getInt(null);}catch(ReflectiveOperationException|RuntimeException unavailable){}
        return PodDebuggingAwakeFlags.select(Build.MANUFACTURER,Build.MODEL,value);
    }
    void update(boolean value){
        main.removeCallbacks(renew);eligible=value&&!closed;
        try{
            if(!eligible||!power.interactive()){release();return;}
            if(lock==null)lock=power.create(flags);
            long now=clock.now();
            if(!lock.held()||now>=renewAt){lock.acquire(TIMEOUT);renewAt=now+RENEW;}
            if(!lock.held())throw new IllegalStateException("Keep-awake lock not acquired");
            if(!active){active=true;Log.i(TAG,"Debugging page keep-awake active; vendorExemption="+((flags&PodDebuggingAwakeFlags.DP_WHITELIST)!=0));}
            lastFailure="";main.postDelayed(renew,Math.max(1L,renewAt-now));
        }catch(RuntimeException failure){
            String category=failure.getClass().getSimpleName();
            if(!lastFailure.equals(category)){lastFailure=category;Log.w(TAG,"Debugging page keep-awake unavailable: "+category);}
            release();
        }
    }
    private void release(){
        main.removeCallbacks(renew);
        if(lock!=null)try{if(lock.held())lock.release();}catch(RuntimeException ignored){}
        lock=null;renewAt=0;
        if(active){active=false;Log.i(TAG,"Debugging page keep-awake released");}
    }
    boolean active(){return active;}
    @Override public void close(){closed=true;eligible=false;release();}
}
