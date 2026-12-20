package app.inairos.toolkit;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.util.Log;

/** Explicit, expiring + request. Ordinary display connections cannot open setup. */
final class WidgetSetupHandoff {
    static final long TIMEOUT_MS = WidgetSetupPolicy.TIMEOUT_MS;
    static final int NOTICE = 4172;
    /** What the request opens on the external display: Android Widget setup or the wallpaper photo picker. */
    static final String TARGET_WIDGET = "widget", TARGET_WALLPAPER = "wallpaper", TARGET_TV="tv";
    // A local address or saved TV selection lives only in the app process for this explicit request.
    private static LgRemoteController.ForegroundSearch tv;
    static synchronized long requestTv(Context c,LgRemoteController.ForegroundSearch route){
        if(!AppPreferences.areRemoteCastControlsEnabled(c))return 0;
        if(TARGET_TV.equals(target(c)) && (token(c)==0 || !route.equals(tv)))clear(c);
        tv=route;
        request(c,TARGET_TV);
        return token(c);
    }
    static synchronized LgRemoteController.ForegroundSearch tvRequest(Context c,long ticket){
        return ticket!=0 && ticket==token(c) && TARGET_TV.equals(target(c))?tv:null;
    }
    static synchronized boolean confirmTv(Context c,long ticket){
        if(tvRequest(c,ticket)==null)return false;
        return store(c).edit().putBoolean("attempted",true).putLong("confirm_until",
                Math.min(deadline(c),SystemClock.elapsedRealtime()+WidgetSetupPolicy.CONFIRM_MS)).commit();
    }
    static synchronized LgRemoteController.ForegroundSearch consumeTv(Context c,long ticket,boolean destination){
        LgRemoteController.ForegroundSearch route=tvRequest(c,ticket);
        if(route==null || !destination || !attempted(c) || confirmWait(c)<=0
                || !AppPreferences.isControllerRequested(c) || !AppPreferences.isWidgetDeckEnabled(c))return null;
        clear(c);return route;
    }
    static synchronized void cancelTv(Context c,long ticket){if(tvRequest(c,ticket)!=null)clear(c);}
    /**
     * Ends this TV request when it is still the stored one, also once its three minutes are up (then tvRequest is
     * already null). False when it was used (setup opened) or another request replaced it.
     */
    static synchronized boolean endTv(Context c,long ticket){
        if(ticket==0 || store(c).getLong("token",0)!=ticket || !TARGET_TV.equals(store(c).getString("target","")))return false;
        clear(c);
        return true;
    }
    static boolean television(Context c){return TARGET_TV.equals(target(c));}
    static String target(Context context) {
        String value=store(context).getString("target",TARGET_WIDGET);
        return TARGET_TV.equals(value)||TARGET_WALLPAPER.equals(value)?value:TARGET_WIDGET;
    }
    static boolean wallpaper(Context context) { return TARGET_WALLPAPER.equals(target(context)); }
    /** The editor the request opens (also what the helper accepts as already open). */
    static Class<?> editor(Context context) {
        return television(context)?TvRemoteSetupActivity.class:wallpaper(context)?WallpaperSettingsActivity.class:AndroidWidgetSettingsActivity.class;
    }
    static boolean isFresh(long expires, long now) {
        return expires > now && expires - now <= TIMEOUT_MS;
    }
    static android.content.SharedPreferences store(Context context){return context.getSharedPreferences("widget_setup_handoff",0);}
    static void request(Context context) { request(context, TARGET_WIDGET); }

    static synchronized void request(Context context, String target) {
        String wanted=TARGET_TV.equals(target)&&tv!=null?TARGET_TV:TARGET_WALLPAPER.equals(target)?TARGET_WALLPAPER:TARGET_WIDGET;
        if(!TARGET_TV.equals(wanted))tv=null;
        // Coalesce waiting/in-flight taps for the same target; a different target replaces a waiting request.
        if(token(context)!=0&&(!attempted(context)||confirmWait(context)>0)&&wanted.equals(target(context)))return;
        long now=SystemClock.elapsedRealtime();
        store(context).edit().clear().putLong("expires",System.currentTimeMillis()+TIMEOUT_MS)
                .putLong("deadline",now+TIMEOUT_MS).putLong("token",Math.max(1L,SystemClock.elapsedRealtimeNanos()))
                .putInt("boot",BootRecoveryCoordinator.boot(context)).putString("target",wanted)
                .putBoolean("awaiting_display",!ExternalDisplayMonitor.isExternalOrMiracastActive(context)).commit();
        Log.i("INAIRWidgetSetup","Explicit + request armed for three minutes target="+wanted);
    }
    // Owned by the app process for the current physical attachment. Consuming setup must not re-arm it.
    private static boolean setupAttachment;
    static synchronized void displayEdge(Context c,boolean connected){
        if(!connected){setupAttachment=false;return;}
        if(!setupAttachment && store(c).getBoolean("awaiting_display",false) && pending(c))setupAttachment=true;
    }
    static synchronized boolean helperObservedAttachment(Context c){
        // A late helper reply cannot latch an attachment. Only the app's own display observation does that.
        return setupAttachment || store(c).getBoolean("awaiting_display",false) && pending(c);
    }
    static synchronized boolean ownsAttachment(Context c){
        if(!setupAttachment && !store(c).getBoolean("awaiting_display",false))return false;
        if(!ExternalDisplayMonitor.isExternalOrMiracastActive(c))return false;
        displayEdge(c,true);
        return setupAttachment;
    }
    static synchronized boolean pending(Context context) {
        if(television(context) && !AppPreferences.areRemoteCastControlsEnabled(context)){tv=null;return false;}
        if(television(context) && tv==null)return false;
        android.content.SharedPreferences values=store(context);
        boolean fresh=values.contains("deadline")?WidgetSetupPolicy.fresh(values.getLong("deadline",0),SystemClock.elapsedRealtime(),
                values.getInt("boot",-1),BootRecoveryCoordinator.boot(context))
                :isFresh(values.getLong("expires",0),System.currentTimeMillis());
        if(!fresh && television(context))tv=null;
        return fresh;
    }
    static long token(Context c){return pending(c)?store(c).getLong("token",0):0;}
    static long deadline(Context c){return store(c).getLong("deadline",0);}
    /** When a request that still needs a display ends, or 0. */
    static long waitingUntil(Context c,String target){
        return target.equals(target(c)) && token(c)!=0 && !ExternalDisplayMonitor.isExternalOrMiracastActive(c)?deadline(c):0;
    }
    /** That request's line with its time left, or "". */
    static String waiting(Context c,String target){
        // One reading of the request: the countdown drawn and the request recorded for it can't disagree.
        long token=token(c);
        long until=token!=0&&target.equals(target(c))&&!ExternalDisplayMonitor.isExternalOrMiracastActive(c)?deadline(c):0;
        // Its only callers render that page: what the page now shows goes to the helper with the frame (drawnTokens).
        if(until==0){DRAWN.put(target,0L);return "";}
        DRAWN.put(target,token);
        // Drawn on that page, with Cancel under it: noted for shownWaitingRecently.
        markWaitingShown(target);
        return Countdown.text(WidgetSetupPolicy.HINT_TOP,until,SystemClock.elapsedRealtime());
    }
    /** The request each page last drew waiting with its Cancel (0: drawn without one). */
    private static final java.util.Map<String,Long> DRAWN=new java.util.concurrent.ConcurrentHashMap<>();
    /** {Android Widget, Wallpaper}: what the pages last drew, sent just before a Widget Deck frame. */
    static long[] drawnTokens(){
        return new long[]{DRAWN.getOrDefault(TARGET_WIDGET,0L),DRAWN.getOrDefault(TARGET_WALLPAPER,0L)};
    }
    /** The request waiting for a display for that target now (0: none). */
    static long waitingToken(Context c,String target){return waitingUntil(c,target)!=0?token(c):0L;}
    private static final java.util.Map<String,Long> WAITING_SHOWN=new java.util.concurrent.ConcurrentHashMap<>();
    static void markWaitingShown(String target){WAITING_SHOWN.put(target,SystemClock.elapsedRealtime());}
    /**
     * The page drew its wait (and Cancel) within the last {@code ms}: a Cancel tap arriving after the wait ended or
     * moved to another page is from that picture, not a tap on the plain page (it must not start a new request).
     */
    static boolean shownWaitingRecently(String target,long ms){
        Long at=WAITING_SHOWN.get(target);
        return at!=null&&SystemClock.elapsedRealtime()-at<=ms;
    }
    /** How long after its last drawing a Cancel tap still counts as one (the countdown redraws every second). */
    static final long CANCEL_GRACE_MS=3000L;
    static long openDeadline(Context c){return Math.min(deadline(c),store(c).getLong("confirm_until",0));}
    static boolean attempted(Context c){return store(c).getBoolean("attempted",false);}
    static synchronized boolean claim(Context c,long request){
        if(request==0||token(c)!=request||attempted(c))return false;
        ownsAttachment(c);
        return store(c).edit().putBoolean("attempted",true).putLong("confirm_until",SystemClock.elapsedRealtime()+WidgetSetupPolicy.CONFIRM_MS).commit();
    }
    static long confirmWait(Context c){return Math.max(0L,store(c).getLong("confirm_until",0)-SystemClock.elapsedRealtime());}
    static void endConfirm(Context c){store(c).edit().remove("confirm_until").commit();}
    static synchronized void clear(Context context) {
        tv=null;
        store(context).edit().clear().commit();
        context.getSystemService(NotificationManager.class).cancel(NOTICE);
    }
    static void notifyConnected(Context context) {
        if (!pending(context)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("widget_setup", "Widget setup", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(context, NOTICE,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            manager.notify(NOTICE, new Notification.Builder(context, "widget_setup")
                    .setSmallIcon(android.R.drawable.ic_menu_manage)
                    .setContentTitle(television(context) ? "Continue TV setup" : wallpaper(context) ? "Choose a wallpaper photo" : "Continue widget setup")
                    .setContentText(television(context) ? "Open Toolkit to continue on this display." : wallpaper(context) ? "Open Toolkit to choose the Pod's wallpaper photo."
                            : "Open Toolkit to configure your Android widget.")
                    .setContentIntent(open).setAutoCancel(true).setTimeoutAfter(store(context).contains("deadline")
                            ?Math.max(1L,deadline(context)-SystemClock.elapsedRealtime()):TIMEOUT_MS).build());
        } catch (SecurityException ignored) { /* Main-page prompt is the permission-free fallback. */ }
    }
    private static long offeredTv;
    static void offer(Activity activity) {
        if (!pending(activity) || confirmWait(activity)>0 || !ExternalDisplayMonitor.isExternalOrMiracastActive(activity)) return;
        long ticket=token(activity);
        LgRemoteController.ForegroundSearch route=tvRequest(activity,ticket);
        if(route!=null){
            android.view.Display display=activity.getWindowManager().getDefaultDisplay();
            if(offeredTv==ticket || !WidgetSetupPolicy.destination(display.getDisplayId(),display.getName()))return;
            if(!attempted(activity)){
                if(!claim(activity,ticket))return;
                endConfirm(activity);
            }
            offeredTv=ticket;
            AlertDialog prompt=ToolkitDialog.builder(activity).setTitle("Continue "+route.title()+"?")
                    .setMessage("A display is connected. Continue here?")
                    .setNegativeButton("Not now",(dialog,which)->cancelTv(activity,ticket))
                    .setPositiveButton("Continue",(dialog,which)->{
                        if(ExternalDisplayMonitor.isExternalOrMiracastActive(activity) && confirmTv(activity,ticket)){
                            activity.startActivity(new Intent(activity,TvRemoteSetupActivity.class).putExtra(WidgetSetupPolicy.EXTRA,ticket));
                        }
                    }).create();
            prompt.setOnCancelListener(dialog->cancelTv(activity,ticket));
            prompt.setOnDismissListener(dialog->{if(offeredTv==ticket)offeredTv=0;});
            prompt.show();
            return;
        }
        ownsAttachment(activity);
        boolean wallpaper = wallpaper(activity);
        Class<?> editor = editor(activity);
        clear(activity);
        AlertDialog dialog = ToolkitDialog.builder(activity)
                .setTitle(wallpaper ? "Choose a wallpaper photo?" : "Continue widget setup?")
                .setMessage(wallpaper ? "A display is connected. Choose the Pod's wallpaper photo here?"
                        : "A display is connected. Open Android Widget setup here?")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Continue", (d, which) -> activity.startActivity(new Intent(activity, editor)
                        .putExtra(WallpaperSettingsActivity.EXTRA_PICK, wallpaper)))
                .create();
        dialog.show();
        dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialog.getWindow().setDimAmount(0f);
    }
}
