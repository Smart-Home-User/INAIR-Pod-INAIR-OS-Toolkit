package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local media volume only. Bounded last-write-wins worker, visible-only events, no polling. */
final class PodVolumeController implements AutoCloseable {
    record State(int level,int maximum,boolean muted){
        State{maximum=Math.max(0,maximum);level=Math.max(0,Math.min(maximum,level));}
        boolean available(){return maximum>0;}
        int percent(){return PodVolumeArc.percent(level,maximum);}
    }
    private final Context context;
    private final AudioManager audio;
    private final Runnable changed,tick,limitTick;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile State state;
    private volatile boolean closed;
    private boolean listening,running;
    private final java.util.ArrayDeque<Integer> commands=new java.util.ArrayDeque<>();
    private int lastAudible;
    private long lastFeedbackAt=-60L;
    private final Runnable refresh=this::refreshNow;
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE",AudioManager.STREAM_MUSIC)!=AudioManager.STREAM_MUSIC)return;
            main.removeCallbacks(refresh);main.postDelayed(refresh,24L);
        }
    };
    PodVolumeController(Context context,Runnable changed,Runnable tick){
        this(context,changed,tick,tick);
    }
    PodVolumeController(Context context,Runnable changed,Runnable tick,Runnable limitTick){
        this.context=context.getApplicationContext();this.audio=context.getSystemService(AudioManager.class);
        this.changed=changed;this.tick=tick;this.limitTick=limitTick;state=read(audio);if(!state.muted()&&state.level()>0)lastAudible=state.level();
    }
    static State read(Context context){return read(context.getSystemService(AudioManager.class));}
    private static State read(AudioManager audio){
        try{
            if(audio==null)return new State(0,0,false);
            int max=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),level=audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            return new State(level,max,audio.isStreamMute(AudioManager.STREAM_MUSIC)||level==0);
        }catch(RuntimeException unavailable){return new State(0,0,false);}
    }
    State snapshot(){return state;}
    private void refreshNow(){publish(read(audio),false);}
    void setVisible(boolean visible){
        if(closed)return;
        if(visible&&!listening){
            IntentFilter filter=new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
            filter.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
            try{
                if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
                else context.registerReceiver(receiver,filter);
                listening=true;
            }catch(RuntimeException unavailable){ /* Reads on entry and our writes still work. */ }
            main.post(refresh);
        }else if(!visible){
            if(listening)try{context.unregisterReceiver(receiver);}catch(RuntimeException ignored){}
            listening=false;main.removeCallbacks(refresh);
        }
    }
    void setPercent(int percent){if(percent>=0&&percent<=100)submit(percent);}
    void toggleMute(){submit(101);}
    void step(int direction){if(direction==-1||direction==1)submit(direction>0?102:103);}
    private synchronized void submit(int command){
        if(closed||audio==null)return;
        // Coalesce only adjacent absolute drags. Discrete taps keep their order.
        Integer last=commands.peekLast();
        if(command<=100&&last!=null&&last<=100)commands.removeLast();
        if(command==101&&last!=null&&last==101)commands.removeLast();
        else if(commands.size()<64)commands.addLast(command);
        if(!running){running=true;worker.execute(this::drain);}
    }
    private void drain(){
        while(true){
            int command;
            synchronized(this){if(closed||commands.isEmpty()){running=false;return;}command=commands.removeFirst();}
            State before=read(audio);
            if(!before.available())continue;
            if(!before.muted()&&before.level()>0)lastAudible=before.level();
            try{
                if(command==101){
                    if(before.muted()){
                        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_UNMUTE,0);
                        if(read(audio).level()==0)audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                                Math.max(1,Math.min(before.maximum(),lastAudible)),0);
                    }else audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_MUTE,0);
                }else{
                    int level=command==102?Math.min(before.maximum(),before.level()+1):command==103?Math.max(0,before.level()-1):PodVolumeArc.level(command,before.maximum());
                    if(level>0&&before.muted())audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_UNMUTE,0);
                    if(level!=before.level()||before.muted())audio.setStreamVolume(AudioManager.STREAM_MUSIC,level,0);
                }
            }catch(RuntimeException rejected){ /* Reflect actual OS state, never optimistic success. */ }
            State after=read(audio);
            if(!after.muted()&&after.level()>0)lastAudible=after.level();
            boolean changed=!after.equals(before);
            boolean boundary=changed&&after.level()!=before.level()&&(after.level()==0||after.level()==after.maximum());
            main.post(()->publish(after,changed,boundary));
        }
    }
    private void publish(State next,boolean haptic){
        publish(next,haptic,haptic&&next.level()!=state.level()&&(next.level()==0||next.level()==next.maximum()));
    }
    private void publish(State next,boolean haptic,boolean boundary){
        if(closed)return;
        boolean different=!next.equals(state);state=next;
        if(different)changed.run();
        if(haptic){
            long now=SystemClock.uptimeMillis();
            // Fast drags remain distinct pulses rather than continuous vibration.
            if(now-lastFeedbackAt>=60L){lastFeedbackAt=now;if(boundary)limitTick.run();else tick.run();}
        }
    }
    @Override public void close(){
        setVisible(false);
        synchronized(this){closed=true;commands.clear();}
        worker.shutdownNow();main.removeCallbacksAndMessages(null);
    }
}
