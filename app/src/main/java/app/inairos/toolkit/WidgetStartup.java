package app.inairos.toolkit;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import java.util.UUID;

/** Explicit local experiment. No helper, backend connection, polling, wake lock or automatic grant. */
final class WidgetStartup {
    static final String STORE="widget_startup_experiment";
    static final int FLAGS=Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            |Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY|Intent.FLAG_ACTIVITY_NO_ANIMATION;
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    static int method(Context c){int value=prefs(c).getInt("method",WidgetStartupPolicy.LEGACY);
        return WidgetStartupPolicy.valid(value)?value:WidgetStartupPolicy.LEGACY;}
    static long revision(Context c){return prefs(c).getLong("revision",0);}
    static synchronized boolean saveIfRevision(Context c,int value,long expected){
        return revision(c)==expected&&save(c,value);
    }
    static synchronized boolean save(Context c,int value){
        if(!WidgetStartupPolicy.valid(value))return false;
        // Selection never starts widgets in the current boot or changes service startup.
        boolean saved=prefs(c).edit().putInt("method",value).putLong("revision",revision(c)+1).putInt("attempted",boot(c))
                .remove("ticket").remove("issued").remove("ticket_boot").commit();
        if(saved){if(Build.VERSION.SDK_INT>=34)RootlessWidgetActivity.closeIfVisible();
            BootRecoveryCoordinator.finishWidgetRestore(c,"startup method changed");}
        return saved;
    }
    static boolean permission(Context c){try{return Settings.canDrawOverlays(c);}catch(RuntimeException e){return false;}}
    static int boot(Context c){try{return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}catch(RuntimeException e){return -1;}}
    static boolean output(Context c){
        try{
            DisplayManager manager=c.getSystemService(DisplayManager.class);if(manager==null)return true;
            for(Display d:manager.getDisplays())if(WidgetStartupPolicy.blocksOutput(d.isValid(),d.getDisplayId()==0,
                    android.os.Build.VERSION.SDK_INT>=31&&d.getDeviceProductInfo()!=null,(d.getFlags()&Display.FLAG_PRESENTATION)!=0,d.getName()))return true;
            return false;
        }catch(RuntimeException unknown){return true;}
    }
    static String gate(Context c){
        if(Build.VERSION.SDK_INT<34)return "Requires Android 14 or newer.";
        try{
            PowerManager power=c.getSystemService(PowerManager.class);
            UserManager users=c.getSystemService(UserManager.class);
            KeyguardManager keys=c.getSystemService(KeyguardManager.class);
            return WidgetStartupPolicy.gate(Build.VERSION.SDK_INT,method(c),AppPreferences.isWidgetDeckEnabled(c),
                    permission(c),output(c),power!=null&&power.isInteractive(),
                    users!=null&&users.isUserUnlocked()&&keys!=null&&!keys.isDeviceLocked(),boot(c));
        }catch(RuntimeException unknown){return "Startup state unavailable.";}
    }
    static synchronized void onBoot(Context c){
        if(method(c)!=WidgetStartupPolicy.STANDARD)return;
        String blocked=gate(c);if(blocked!=null){Log.i("INAIRWidgetStartup","Standard boot skipped: "+blocked);return;}
        SharedPreferences p=prefs(c);int boot=boot(c);if(p.getInt("attempted",-1)==boot)return;
        String ticket=UUID.randomUUID().toString();long issued=SystemClock.elapsedRealtime();
        if(!p.edit().putInt("attempted",boot).putString("ticket",ticket).putLong("issued",issued)
                .putInt("ticket_boot",boot).commit())return;
        Intent intent=new Intent(c,RootlessWidgetActivity.class).addFlags(FLAGS)
                .putExtra("ticket",ticket).putExtra("issued",issued);
        try{
            c.startActivity(intent,ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle());
            Log.i("INAIRWidgetStartup","Standard boot launch requested; visibility not yet confirmed");
        }catch(RuntimeException denied){clear(c);Log.w("INAIRWidgetStartup","Standard boot launch rejected; no retry");}
    }
    static synchronized boolean consume(Context c,String ticket,long issued){
        SharedPreferences p=prefs(c);
        if(ticket==null||!ticket.equals(p.getString("ticket",""))||issued!=p.getLong("issued",-1)
                ||boot(c)<0||boot(c)!=p.getInt("ticket_boot",-1)||!WidgetStartupPolicy.fresh(issued,SystemClock.elapsedRealtime()))return false;
        return clear(c);
    }
    private static boolean clear(Context c){return prefs(c).edit().remove("ticket").remove("issued").remove("ticket_boot").commit();}
    private WidgetStartup(){}
}
