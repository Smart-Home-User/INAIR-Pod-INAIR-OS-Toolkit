package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Ordinary-app state/actions, presented inside the already-owned physical Widget Deck. */
final class PodAccessDeckController {
    interface Host {
        boolean available();
        void frame(Object owner,long session,long revision,int[] targets,byte[] png);
        void directory(Object owner,long session,long revision);
        void exit();
        default void back(){}
        default void hidden(){}
    }
    interface Port {
        Object connection();PodAccessState read(boolean root);void credentials();
        void select(boolean root);void service(int operation);
        void bootStatus(Consumer<String> reply);void boot(boolean enable,Consumer<String> reply);void close();
        /** Remove root access (RootTurnOff); the answer is the helper's "boot=..;grant=.." result. */
        default void removeRoot(Consumer<String> reply){reply.accept("boot=unavailable;grant=unavailable");}
        /** Root was granted again after Remove root access and Pod widget startup was on before (device-only flag). */
        default boolean startupHint(){return false;}
        /** Start on boot is on (Pod widget startup needs it, so the hint offers it only then). */
        default boolean startOnBoot(){return false;}
        default void clearStartupHint(){}
    }
    /** How long the first tap on Remove root access waits for the second. */
    static final long REMOVE_ARM_MS=4000;
    private static final AtomicLong revisions=new AtomicLong();
    private final Host host;private final Port port;private final PodAccessView view;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean open,root,disposed,bootBusy,rendering,startupHelp;private int page,backPage,epoch;
    private Object connection,bootConnection;private long revision,pageSession;private String bootStatus="checking",signature="";
    private PodAccessState shown;private int[] shownTargets;
    private long removeArmedUntil;private boolean removing;
    private final Runnable poll=new Runnable(){public void run(){if(open&&!disposed){refresh();main.postDelayed(this,1000);}}};
    PodAccessDeckController(Context context,PrivilegeBridge bridge,Host host){
        this.host=host;port=new AndroidPort(context,bridge,this::refresh);
        view=new PodAccessView(new android.view.ContextThemeWrapper(context,R.style.Theme_INAIROSToolkit));
    }
    PodAccessDeckController(Context context,Port port,Host host){this.host=host;this.port=port;view=new PodAccessView(context);}
    static long nextRevision(){return revisions.updateAndGet(previous->Math.max(previous+1,SystemClock.elapsedRealtimeNanos()));}
    boolean isOpen(){return open;}
    /** Hardware Back uses the same observed revision and modal path as the displayed chevron. */
    void back(){action(connection,pageSession,revision,PodAccessState.BACK);}
    void open(int target,long session){
        if(port.connection()!=connection)pageSession=0;
        if(disposed||!host.available()||session<=0||session<pageSession||(target!=PodAccessState.ROOT&&target!=PodAccessState.SHIZUKU))return;
        if(open&&session==pageSession&&port.connection()==connection)return;
        root=target==PodAccessState.ROOT;page=0;backPage=0;epoch++;signature="";bootConnection=null;removeArmedUntil=0;
        port.credentials();open=true;pageSession=session;connection=port.connection();refresh();main.removeCallbacks(poll);main.postDelayed(poll,1000);
    }
    private PodAccessState snapshot(){
        PodAccessState state=port.read(root);state.root=root;state.page=page;state.inline=true;
        state.bootBusy|=bootBusy||state.busy;
        state.removing=removing;
        state.removeArmed=root&&page==PodAccessState.MORE&&!removing&&SystemClock.elapsedRealtime()<removeArmedUntil;
        state.startupHint=root&&state.rootReady&&state.selected&&page==PodAccessState.HOME&&port.startupHint()&&port.startOnBoot()
                &&!RootBootPresentation.installed(bootStatus)&&RootBootPresentation.canEnable(true,false,bootStatus);
        if(state.startupHint&&state.detail.isEmpty())state.detail=PodAccessState.STARTUP_HINT;
        state.bootStatus=RootBootPresentation.heading("Boot recovery",bootStatus,state.rootReady);
        state.bootDetail=RootBootPresentation.visibleDetail(bootStatus,false,state.rootReady);
        state.canEnableBoot=RootBootPresentation.canEnable(state.rootReady,state.bootBusy,bootStatus);
        state.canDisableBoot=(state.canDisableBoot||state.rootReady&&RootBootPresentation.installed(bootStatus))&&!state.bootBusy;
        if(page==PodAccessState.HELP&&backPage==PodAccessState.BOOT)state.help=RootBootPresentation.HELP;
        else if(startupHelp)state.help="If Shizuku startup is not confirmed, connect an external display, open Toolkit and use "+ShizukuApp.open()+" in its controls. Check service status in "+ShizukuApp.theApp()+".\n\nINAIR can block background startup. A sent request is not confirmation that Shizuku started.\n\nThese Pod pages do not change wireless debugging or bypass Android permissions.";
        else if(root)state.help="Toolkit cannot root your Pod. Choose Use Root, then allow access in your root manager. Magisk shows its prompt only on an external display (INAIR doesn't show it on the Pod screen), so connect one the first time and after Remove root access. Your current mode is kept until Root is ready.\n\nBoot recovery requires Direct Root and Start on boot. Opening these controls does not start Toolkit service.";
        else if(state.cannotStart)state.help=PodAccessState.cannotStartHelp();
        else state.help="Start, Stop and Restart use the auth key saved in the main Toolkit app. No key is shown here.\n\nStopping Shizuku can close Widget Deck when Shizuku provides its access.\n\nIf startup is not confirmed, connect a display and open "+ShizukuApp.name()+" to check. Wireless debugging may need setup after sleep or reboot.";
        return state;
    }
    void refresh(){
        if(!open||disposed||rendering)return;
        if(!host.available()||port.connection()!=connection){if(port.connection()!=connection)pageSession=0;hide(false);return;}
        rendering=true;
        try{
            PodAccessState state=snapshot();String next=PodAccessView.signature(state);
            if(!next.equals(signature)){
                view.setState(state);
                if(!publish()){hide(true);return;}
                signature=next;shown=state;
            }
        }finally{rendering=false;}
        if(open&&(page==PodAccessState.BOOT||page==PodAccessState.HOME&&root&&port.startupHint()))queryBoot();
    }
    private boolean publish(){
        try{
        if(!host.available()||port.connection()!=connection)return false;
        int exact=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);view.measure(exact,exact);view.layout(0,0,416,416);
        int[] targets=view.targetBounds();if(!PodAccessFrame.valid(targets))return false;
        Bitmap bitmap=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);byte[] png;
        try(ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            view.draw(new Canvas(bitmap));bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes);png=bytes.toByteArray();
        }catch(java.io.IOException impossible){throw new IllegalStateException(impossible);}finally{bitmap.recycle();}
        if(png.length>PodAccessFrame.MAX_BYTES)return false;
        revision=nextRevision();shownTargets=targets;host.frame(connection,pageSession,revision,targets,png);
        return true;
        }catch(RuntimeException unavailable){return false;}
    }
    private void queryBoot(){
        PodAccessState state=snapshot();if(!state.rootReady||bootBusy||connection==bootConnection)return;
        bootConnection=connection;int ticket=epoch;Object owner=connection;
        port.bootStatus(answer->{if(!disposed&&open&&ticket==epoch&&owner==port.connection()){bootStatus=answer;signature="";refresh();}});
    }
    void action(Object owner,long session,long token,int action){
        if(disposed||!open||!host.available()||owner!=connection||owner!=port.connection()||session!=pageSession||token!=revision||shown==null)return;
        PodAccessState now=snapshot();
        if(action==PodAccessFrame.SCROLL_UP||action==PodAccessFrame.SCROLL_DOWN){
            if(page==PodAccessState.HELP){view.scrollHelp(action==PodAccessFrame.SCROLL_UP?-1:1);if(!publish())hide(true);}return;
        }
        boolean displayed=false;for(int i=3;shownTargets!=null&&i<shownTargets.length;i+=5)if(shownTargets[i]==action)displayed=true;
        if(!displayed||!now.actionEnabled(action))return;
        if(!sameContact(shown,now)){signature="";refresh();return;}
        // The confirmation is for that one button: any other tap (navigation included) drops it.
        if(action!=PodAccessState.REMOVE_ROOT)removeArmedUntil=0;
        switch(action){
            case PodAccessState.SHIZUKU,PodAccessState.ROOT -> {root=action==PodAccessState.ROOT;page=0;epoch++;bootConnection=null;bootStatus="checking";}
            case PodAccessState.BACK -> {if(page==0){hide(false);host.back();return;}page=page==PodAccessState.HELP?backPage:page==PodAccessState.BOOT?PodAccessState.MORE:0;}
            case PodAccessState.CLOSE -> {hide(false);host.exit();return;}
            case PodAccessState.RETURN_WIDGETS -> {hide(true);return;}
            case PodAccessState.MORE_OPTIONS -> page=PodAccessState.MORE;
            case PodAccessState.INFO -> {startupHelp=false;backPage=page;page=PodAccessState.HELP;}
            case PodAccessState.BOOT_CONTROLS -> {page=PodAccessState.BOOT;bootConnection=null;port.clearStartupHint();}
            case PodAccessState.REMOVE_ROOT -> {
                if(!now.removeArmed){removeArmedUntil=SystemClock.elapsedRealtime()+REMOVE_ARM_MS;}
                else{
                    // Second tap: the helper hosting these widgets is the Root helper, so the page closes with it.
                    removeArmedUntil=0;removing=true;int ticket=epoch;
                    port.removeRoot(answer->{removing=false;if(!disposed&&open&&ticket==epoch){signature="";refresh();}});
                }
            }
            case PodAccessState.RECONNECT -> port.select(root);
            case PodAccessState.SERVICE -> {port.credentials();port.service(now.running?PodShizukuPolicy.STOP:PodShizukuPolicy.START);}
            case PodAccessState.RESTART -> {port.credentials();port.service(PodShizukuPolicy.RESTART);}
            case PodAccessState.OPEN_MANAGER -> {startupHelp=true;backPage=page;page=PodAccessState.HELP;}
            case PodAccessState.BOOT_ENABLE,PodAccessState.BOOT_OFF -> {
                bootBusy=true;int ticket=epoch;Object active=connection;
                port.boot(action==PodAccessState.BOOT_ENABLE,answer->{
                    bootBusy=false;
                    if(action==PodAccessState.BOOT_ENABLE&&RootBootPresentation.installed(answer))port.clearStartupHint();
                    if(!disposed&&open&&ticket==epoch&&active==port.connection()){bootStatus=answer;bootConnection=connection;signature="";refresh();}
                });
            }
            default -> {return;}
        }
        signature="";refresh();
    }
    static boolean sameContact(PodAccessState a,PodAccessState b){
        return a.root==b.root&&a.page==b.page&&a.running==b.running&&a.ready==b.ready&&a.selected==b.selected
                &&a.busy==b.busy&&a.bootBusy==b.bootBusy&&a.rootChecking==b.rootChecking&&a.rootReady==b.rootReady
                &&a.controllerRequested==b.controllerRequested&&a.canEnableBoot==b.canEnableBoot&&a.canDisableBoot==b.canDisableBoot
                &&a.removeArmed==b.removeArmed&&a.removing==b.removing&&a.startupHint==b.startupHint&&a.needsDisplay==b.needsDisplay;
    }
    void visibility(boolean available){if(!available&&open)hide(false);}
    private void hide(boolean directory){
        open=false;epoch++;main.removeCallbacks(poll);shown=null;shownTargets=null;signature="";removeArmedUntil=0;
        host.hidden();
        // Even a stopped controller may still have its last picture on the surface.
        // The helper independently checks current deck/page/session before clearing.
        if(port.connection()==connection)host.directory(connection,pageSession,nextRevision());
    }
    void close(){if(disposed)return;hide(false);disposed=true;port.close();}

    private static final class AndroidPort implements Port {
        private final Context context;private final PrivilegeBridge bridge;private final PodShizukuAction lifecycle;
        private boolean keySaved,cannotStart;private String notice="";
        AndroidPort(Context c,PrivilegeBridge b,Runnable changed){context=c.getApplicationContext();bridge=b;lifecycle=new PodShizukuAction(context,bridge,changed);}
        public Object connection(){return bridge.getConnectionIdentity();}
        public void credentials(){keySaved=ShizukuAutomationAuth.ready(context);cannotStart=ShizukuStartSupport.of(context).cannotStart();}
        public PodAccessState read(boolean root){
            PodAccessState s=new PodAccessState();s.root=root;
            AppPreferences.PrivilegeMode selected=AppPreferences.getPrivilegeMode(context),viewed=root?AppPreferences.PrivilegeMode.ROOT:AppPreferences.PrivilegeMode.SHIZUKU;
            s.selected=selected==viewed;s.running=PodShizukuAction.running();s.authorized=PodShizukuAction.authorized();
            s.ready=s.selected&&bridge.isModeReady(viewed)&&(root||s.running&&s.authorized);
            s.rootReady=selected==AppPreferences.PrivilegeMode.ROOT&&bridge.isModeReady(AppPreferences.PrivilegeMode.ROOT);
            s.widgetsReady=bridge.isModeReady(selected);s.rootChecking=bridge.isRootCheckInProgress();
            s.busy=lifecycle.busy();s.stopping=lifecycle.stopping();s.bootBusy=bridge.isRootBootMutationBusy();s.keySaved=keySaved;s.cannotStart=cannotStart;
            s.controllerRequested=AppPreferences.isControllerRequested(context);
            s.needsDisplay=root&&!s.ready&&PodAccessState.rootNeedsDisplay(ExternalDisplayMonitor.isExternalOrMiracastActive(context),
                    AppPreferences.wasRootPreviouslyGranted(context));
            // The Root side names both, like Shizuku's (rootControlStatus stays "Connected": the main app compares it).
            String rootStatus=bridge.rootControlStatus();
            ShizukuKind kind=root||!s.ready?null:bridge.shizukuKind();
            s.shizukuKindLine=kind==null?"":kind.podLine;
            s.status=root?(s.ready&&"Connected".equals(rootStatus)?PodAccessState.ROOT_CONNECTED:rootStatus)
                    :s.ready?(kind==null?"Shizuku":kind.name)+" and Toolkit connected":s.running?"Shizuku running · Toolkit not connected":"Shizuku not reachable";
            s.keyNote=root||cannotStart?"":PodAccessState.keyNote(context);
            s.detail=!s.busy&&!s.keyNote.isEmpty()?s.keyNote:s.ready&&!s.busy?(kind!=null&&kind.root()?"Root features on":""):!lifecycle.message.isEmpty()?lifecycle.message:!notice.isEmpty()?notice:!root&&!keySaved?s.startBlocked():root?PodAccessState.rootDetail(ExternalDisplayMonitor.isExternalOrMiracastActive(context),
                    AppPreferences.wasRootPreviouslyGranted(context),s.rootChecking,s.selected):!s.selected?"Choose Use Shizuku":"Reconnect or authorize Toolkit";
            s.canDisableBoot=RootBootPresentation.canDisable(s.rootReady,s.bootBusy,"unknown",!RootBootHelperSettings.hasChoice(context),RootBootHelperSettings.enabled(context));
            return s;
        }
        /**
         * Asking for root makes Magisk open its prompt, and INAIR refuses it on the Pod screen (code 102; seen Dec 8):
         * without a display the request could only time out as a deny. A grant Toolkit already has needs no prompt,
         * so it still reconnects from the Pod alone.
         */
        public void select(boolean root){
            notice="";
            if(!root){bridge.selectShizuku(null);return;}
            if(PodAccessState.rootNeedsDisplay(ExternalDisplayMonitor.isExternalOrMiracastActive(context),
                    AppPreferences.wasRootPreviouslyGranted(context))){
                notice=PodAccessState.NEEDS_DISPLAY;return;
            }
            bridge.selectRoot();
        }
        public void removeRoot(Consumer<String> reply){notice="";RootTurnOff.run(context,bridge,reply);}
        public boolean startupHint(){return RootBootHelperSettings.startupHint(context);}
        public boolean startOnBoot(){return AppPreferences.isStartOnBootEnabled(context);}
        public void clearStartupHint(){RootBootHelperSettings.setStartupHint(context,false);}
        public void service(int op){notice="";lifecycle.begin(op);}
        public void bootStatus(Consumer<String> reply){bridge.rootBootHelperStatus(reply::accept);}
        public void boot(boolean enable,Consumer<String> reply){bridge.configureRootBootHelper(enable,reply::accept);}
        public void close(){lifecycle.close();}
    }
}
