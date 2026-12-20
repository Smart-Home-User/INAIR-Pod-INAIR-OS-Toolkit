package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/** App-UID-only page/visibility receipt; no credentials, widget content or system settings.
 * Small event-only writes commit: APK replacement can kill a process before apply() finishes. */
final class WidgetPageResumeStore {
    static final String FILE="widget_page_resume";
    private final SharedPreferences values;
    WidgetPageResumeStore(Context context){values=context.getSharedPreferences(FILE,Context.MODE_PRIVATE);}
    static void prepare(Context context){
        long update;
        try{update=context.getPackageManager().getPackageInfo(context.getPackageName(),0).lastUpdateTime;}
        catch(android.content.pm.PackageManager.NameNotFoundException|RuntimeException unavailable){return;}
        PodWidgetWakeState screen=new PodWidgetWakeState(context);
        new WidgetPageResumeStore(context).prepare(update,BootRecoveryCoordinator.boot(context),SystemClock.elapsedRealtime(),
                AppPreferences.isControllerRequested(context),screen.awake());
    }
    synchronized void prepare(long update,int boot,long now,boolean requested,boolean awake){
        long previous=values.getLong("seen_update",-1);
        if(previous==update)return; // Duplicate process entry must never renew the window/budget.
        int page=WidgetPages.deckPage(values.getInt("page",-1));
        boolean resume=WidgetPageResumePolicy.prepare(previous,update,values.getBoolean("visible",false),
                values.getInt("visible_boot",-1),boot,page,requested,awake);
        SharedPreferences.Editor edit=values.edit().putLong("seen_update",update).putBoolean("visible",false);
        if(page>=0)edit.putInt("page",page);
        clearPending(edit);
        if(resume)edit.putBoolean("pending",true).putInt("pending_boot",boot).putLong("started",now).putInt("attempts",0)
                .putInt("pending_page",page);
        edit.commit();
    }
    synchronized void visibility(boolean visible,boolean preview,int boot){
        boolean standalone=visible&&!preview;
        SharedPreferences.Editor edit=values.edit().putBoolean("visible",standalone).putInt("visible_boot",boot);
        // Genuine visibility/close consumes recovery; a new helper has no fake visibility event.
        clearPending(edit);edit.commit();
    }
    synchronized void page(int page){
        page=WidgetPages.deckPage(page);
        if(page>=0&&values.getBoolean("visible",false)
                &&values.getInt("page",-1)!=page)values.edit().putInt("page",page).commit();
    }
    boolean pending(){return values.getBoolean("pending",false);}
    int pendingPage(){return WidgetPages.deckPage(values.getInt("pending_page",-1));}
    WidgetPageResumePolicy.Action action(int boot,long now,boolean requested,boolean widgets,
            boolean external,boolean awake,boolean unlocked,boolean ready){
        return WidgetPageResumePolicy.action(pending(),values.getInt("pending_boot",-1),boot,
                values.getLong("started",-1),now,requested,widgets,external,awake,unlocked,ready);
    }
    synchronized boolean claim(){
        int attempts=values.getInt("attempts",0);
        return pending()&&attempts<WidgetPageResumePolicy.MAX_ATTEMPTS
                &&values.edit().putInt("attempts",attempts+1).commit();
    }
    synchronized void dismiss(){SharedPreferences.Editor edit=values.edit().putBoolean("visible",false);clearPending(edit);edit.commit();}
    synchronized void complete(){SharedPreferences.Editor edit=values.edit();clearPending(edit);edit.commit();}
    private static void clearPending(SharedPreferences.Editor edit){
        edit.remove("pending").remove("pending_boot").remove("pending_page").remove("started").remove("attempts");
    }
}
