package app.inairos.toolkit;

import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/** Device-local record of verified changes, tracked separately for headset and media. */
final class BluetoothAudioRouting {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("toolkit_bluetooth_audio",0);}
    private static String key(String address){return "profiles_"+address.toUpperCase(Locale.ROOT);}
    static boolean canRestore(Context c,String address){
        return address!=null && prefs(c).getInt(key(address),0)!=0;
    }
    private static final java.util.concurrent.ThreadPoolExecutor WORK=new java.util.concurrent.ThreadPoolExecutor(
            0,1,10,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.LinkedBlockingQueue<>());
    static void submit(Runnable task){WORK.execute(task);}
    static void forget(Context c,String address){submit(()->clear(c,address));}
    private static void clear(Context c,String address){
        prefs(c).edit().remove(key(address)).remove(address.toUpperCase(Locale.ROOT)).apply();
    }
    interface Change {int apply(int profile,boolean restore);}
    static int update(Context c,String address,boolean restore,Change change){
        // The mute request is made only for a newly completed bond.
        if(!restore)clear(c,address);
        int mask=prefs(c).getInt(key(address),0);
        boolean failed=false;
        for(int profile:new int[]{BluetoothProfile.HEADSET,BluetoothProfile.A2DP}){
            int bit=1<<profile;
            if(restore && (mask&bit)==0)continue;
            int outcome=change.apply(profile,restore);
            if(outcome<0){failed=true;continue;}
            mask=restore?mask&~bit:outcome==1?mask|bit:mask;
            prefs(c).edit().putInt(key(address),mask).apply();
        }
        return failed?-1:0;
    }
}
