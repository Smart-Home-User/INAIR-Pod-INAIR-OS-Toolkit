package app.inairos.toolkit;

/** Explicit + only. No general connect/autostart, guessed display IDs or input changes. */
final class WidgetSetupPolicy {
    static final long TIMEOUT_MS=180_000L, CONFIRM_MS=5000L;
    static final int CHECK=0, OPEN=1, OPEN_POD_TV=2;
    static final long POD_TV_TIMEOUT_MS=8000;
    static final String POD_TV_COMPONENT="app.inairos.toolkit/.PodTvSetupActivity";
    static final String POD_TV_ACTION="app.inairos.toolkit.OPEN_POD_NETWORK_SEARCH";
    static final String POD_TV_EXTRA="app.inairos.toolkit.POD_TV_REQUEST";
    static final String WAIT="wait", READY="ready", REQUESTED="requested", VISIBLE="already_visible", FAILED="failed", CANCELLED="cancelled";
    static final String COMPONENT="app.inairos.toolkit/.WidgetSetupEntryActivity";
    static final String EXTRA="app.inairos.toolkit.WIDGET_SETUP_REQUEST";
    static final String HINT_TOP="Connect a display", HINT_BOTTOM="Setup opens when INAIR is ready";
    static boolean fresh(long deadline,long now,int savedBoot,int boot){
        return now>=0&&deadline>now&&deadline-now<=TIMEOUT_MS&&boot>=0&&boot==savedBoot;
    }
    static boolean xrReady(int id,String name,boolean on,boolean off){
        return id>2&&(InairDisplaySurface.isApp(name)&&on||InairDisplaySurface.isLauncher(name)&&(on||off));
    }
    static boolean destination(int id,String name){return id>2&&InairDisplaySurface.isApp(name);}
    static String[] command(long request){
        if(request<=0)throw new IllegalArgumentException("Invalid widget request");
        // Normal INAIR app-window routing. Never target the physical HDMI/Pod/launcher
        // display, use recovery flags, -W, clear-task, force-stop or system settings.
        return new String[]{"/system/bin/am","start","--user","0","-n",COMPONENT,
                "-f","0x14000000","--el",EXTRA,Long.toString(request)};
    }
    static String[] podTvCommand(long ticket){
        if(ticket<=0)throw new IllegalArgumentException("Invalid Pod TV request");
        // Without INAIR's Pod-activity flags, INAIR moves the page to the display of an open Toolkit window,
        // where it refuses itself. The flags keep it on the Pod screen (display 0).
        return new String[]{"/system/bin/am","start","--user","0","--display","0","-f",NativeRecoveryLaunch.FLAGS,
                "-n",POD_TV_COMPONENT,"-a",POD_TV_ACTION,"--el",POD_TV_EXTRA,Long.toString(ticket)};
    }
    private WidgetSetupPolicy(){}
}
