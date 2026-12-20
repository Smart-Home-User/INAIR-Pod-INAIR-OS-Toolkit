package app.inairos.toolkit;

/** Non-secret presentation snapshot. Never contains a key or accepts external commands. */
final class PodAccessState {
    static final int HOME=0, MORE=1, BOOT=2, HELP=3;
    static final int SHIZUKU=400, ROOT=401, SERVICE=402, RECONNECT=403,
            MORE_OPTIONS=404, BACK=405, OPEN_MANAGER=406, RESTART=407,
            BOOT_CONTROLS=408, BOOT_ENABLE=409, BOOT_OFF=410, INFO=411,
            CLOSE=412, PREVIOUS=413, NEXT=414, RETURN_WIDGETS=415,
            /** After PodAccessFrame.SCROLL_UP/SCROLL_DOWN (416, 417). */
            REMOVE_ROOT=418;
    boolean root, ready, rootReady, rootChecking, running, authorized, keySaved,
            busy, stopping, recovery, controllerRequested, bootBusy, canEnableBoot, canDisableBoot, returning;
    boolean preview,selected=true,widgetsReady,inline;
    /** Remove root access: armed by a first tap (the Pod has no dialog), running after the second. */
    boolean removeArmed,removing;
    /** Root with no display and no grant Toolkit already has: a request could only time out, so Retry is off. */
    boolean needsDisplay;
    /** Root was granted again after Remove root access, and Pod widget startup is still off. */
    boolean startupHint;
    static final String ROOT_CONNECTED="Root and Toolkit connected";
    /** Magisk opens its prompt only on an external display: INAIR refuses it on the Pod screen. */
    static final String NEEDS_DISPLAY="Connect a display first:\nMagisk asks for root there",
            ANSWER_ON_DISPLAY="Answer Magisk's prompt on your external display",
            REMOVE_NOTE="Toolkit stops using root and turns off its Pod widget startup. Allowing root again needs a display.",
            STARTUP_HINT="Pod widget startup was turned off with root";
    /** A root request from the Pod screen alone can only time out (INAIR refuses Magisk's prompt there). */
    static boolean rootNeedsDisplay(boolean display,boolean grantedBefore){return !display&&!grantedBefore;}
    /** What the Root side says while Toolkit isn't connected to Root. */
    static String rootDetail(boolean display,boolean grantedBefore,boolean checking,boolean selected){
        if(rootNeedsDisplay(display,grantedBefore))return NEEDS_DISPLAY;
        if(display)return checking?ANSWER_ON_DISPLAY:"Use Root, then answer Magisk's prompt on your display";
        return selected?"Allow access in your root manager":"Choose Use Root to request access";
    }
    /** The installed Shizuku has no Start or Stop Toolkit can use (ShizukuStartSupport.cannotStart). */
    boolean cannotStart;
    static String cannotStartHelp(){
        return "Toolkit can't start or stop this Shizuku build. Connect a display, open "+ShizukuApp.name()+" and tap Start there. Toolkit connects while Shizuku runs.\n\nShizuku-Next and thedjchi's build can be started from Toolkit: see the build list in Manage Shizuku.\n\nReconnect Toolkit restores its connection without starting Toolkit's service.";
    }
    /** What the page says while Start can't be sent. */
    String startBlocked(){return startBlocked(cannotStart);}
    static String startBlocked(boolean cannotStart){return cannotStart?"Start Shizuku in "+ShizukuApp.theApp():"Add the auth key in Toolkit";}
    /** Shizuku rejected the saved key, or asks for one; empty otherwise. */
    static String keyNote(android.content.Context context){
        return !AppPreferences.isShizukuKeyRejected(context)?"":AppPreferences.getShizukuKeylessInstall(context)>0L
                ?"Auth key needed · add it in Toolkit":"Auth key rejected · replace it in Toolkit";
    }
    String keyNote="";
    /** The one-line state of Start and Stop under More controls. */
    String startLine(){return cannotStart?"This Shizuku build can't be started from Toolkit":keySaved?"Start and Stop are set up in the app":"Add the auth key in the Toolkit app";}
    int page,position=1,count=1;
    String status="Checking access…", detail="", bootStatus="Not checked", bootDetail="", help="";
    String serviceLabel(){return returning?"Opening widget…":busy?(stopping?"Stopping…":"Starting…"):running?"Stop Shizuku":"Start Shizuku";}
    boolean serviceEnabled(){return !busy&&keySaved;}
    boolean reconnectVisible(){return !root&&running&&!ready;}
    boolean canReturn(){return (ready||widgetsReady)&&controllerRequested&&!busy;}
    String accessLabel(){return ready?"Connected":rootChecking?"Checking…":"Not connected";}
    /** How the connected Shizuku interface runs (ShizukuKind.podLine); empty on the Root side or while not connected. */
    String shizukuKindLine="";
    /** The small grey line under the tabs. */
    String toolkitLine(){return !root&&ready&&!shizukuKindLine.isEmpty()?shizukuKindLine:"Toolkit · "+accessLabel();}
    boolean actionEnabled(int action){
        if(action==CLOSE||action==BACK||action==INFO)return true;
        // While Remove root access runs, nothing may put the boot script back or ask for Root again.
        if(removing&&(action==BOOT_ENABLE||action==BOOT_OFF||action==BOOT_CONTROLS||action==RECONNECT||action==ROOT))return false;
        if(action==PREVIOUS)return !recovery&&canReturn()&&position>1;
        if(action==NEXT)return !recovery&&canReturn()&&position<count;
        if(action==RETURN_WIDGETS)return canReturn();
        if(action==SHIZUKU||action==ROOT)return !busy&&!bootBusy&&!rootChecking;
        if(action==MORE_OPTIONS||action==OPEN_MANAGER||action==BOOT_CONTROLS)return !busy;
        if(action==SERVICE)return !root&&serviceEnabled()&&!running;
        if(action==RESTART)return !root&&!busy&&running&&keySaved;
        if(action==RECONNECT)return !busy&&!rootChecking&&!(root&&needsDisplay)&&(root?!ready:running&&!ready);
        if(action==BOOT_ENABLE)return !bootBusy&&rootReady&&canEnableBoot;
        if(action==BOOT_OFF)return !bootBusy&&canDisableBoot;
        if(action==REMOVE_ROOT)return root&&rootReady&&!busy&&!bootBusy&&!removing;
        return false;
    }
}
