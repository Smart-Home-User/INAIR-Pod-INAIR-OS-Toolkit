package app.inairos.toolkit;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic observer only; no log reader, settings process, surface or real backend. */
final class RendererCacheRecoveryFixture {
    static void run() throws Exception {
        diagnosticReceipts();
        xrMonoRequests();
        for (int category : new int[]{1,2})
            for (int[] mode : new int[][]{{1920,1080,0},{1920,1080,1},{3840,1080,1},{3840,2160,0}})
                retainedOutputFacts(category,mode);
        nativeTransition();
        repeatedMonoRequests();
    }
    private static void xrMonoRequests() throws Exception {
        for(int category:new int[]{1,2})for(boolean zero:new boolean[]{false,true})for(boolean single:new boolean[]{false,true}) {
            AtomicInteger closed=new AtomicInteger(),queryClosed=new AtomicInteger();
            StartupChooserMonitor observer=new StartupChooserMonitor(new Handler(Looper.getMainLooper()),()->{});
            set(observer,"process",process(closed));
            try {
                int[] mono={1920,1080,0};long at=System.currentTimeMillis()-1500;
                event(observer,config(at,mono,category));fresh(observer,category,0);
                check(resolve(observer,42,mono)==PhysicalFeedbackPlacement.Layout.TWO_D,"XR fixture starts with verified mono");
                @SuppressWarnings("unchecked") ArrayList<Process> owned=(ArrayList<Process>)get(observer,"settingsProcesses");
                owned.add(process(queryClosed));set(observer,"snapshotInFlight",true);
                long generation=(long)get(observer,"snapshotGeneration");
                event(observer,record(at+500,42,"Unity","switchDisplayModeForXrealOne is0Dof = "+(zero?"True":"False")
                        +",is3d = False,isSingle = "+(single?"True":"False")));
                InairFeedbackLayout evidence=(InairFeedbackLayout)get(observer,"rendererLayout");
                check(!evidence.hasConfiguration()&&evidence.receipt()==InairFeedbackLayout.Receipt.XR_MONO_PENDING,"XR request quarantines prior facts");
                check((long)get(observer,"snapshotGeneration")>generation&&owned.isEmpty()&&queryClosed.get()==1,
                        "XR request cancels owned delayed snapshot");
                fresh(observer,category,0);check(resolve(observer,42,mono)==null,"Even fresh settings cannot bypass pending XR receipt");
                event(observer,record(at+550,77,"UnityStartParamsController","switchDisplayMode(XREAL One): targetDof="
                        +(zero?0:3)+", isSingle="+single+", deviceId=7"));
                check(evidence.hasConfiguration()&&evidence.receipt()==InairFeedbackLayout.Receipt.XR_MONO_CONFIRMED,"Correlated XR receipt retains original mono");
                check(resolve(observer,42,mono)==null&&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.SNAPSHOT_UNKNOWN,
                        "Confirmation requires new live snapshot");
                fresh(observer,category,0);check(resolve(observer,42,mono)==PhysicalFeedbackPlacement.Layout.TWO_D,"Fresh proof recovers after tracking-only XR request");
                check(resolve(observer,43,mono)==null,"Different renderer never inherits XR proof");
                set(observer,"snapshot3d",1);check(resolve(observer,42,mono)==null,"Changed stereo not recovered as mono");
                observer.invalidate();
                event(observer,record(at+600,77,"UnityStartParamsController","switchDisplayMode(XREAL One): targetDof="
                        +(zero?0:3)+", isSingle="+single+", deviceId=7"));
                check(!evidence.hasConfiguration(),"Lifecycle reset cannot restore from Java request alone");
                check(!(boolean)get(observer,"snapshotInFlight"),"XR fixture launched actual settings query");
            } finally {observer.stop();}
            check(closed.get()==1,"XR fixture reader ownership leak");
        }
    }
    private static void diagnosticReceipts() throws Exception {
        StartupChooserMonitor observer=new StartupChooserMonitor(new Handler(Looper.getMainLooper()),()->{});
        AtomicInteger closed=new AtomicInteger();set(observer,"process",process(closed));
        try {
            check(resolve(observer,42,new int[]{1920,1080,0})==null,"Diagnostic cannot seed missing format");
            String empty=observer.diagnosticSummary();
            check(empty.contains("observer=true evidence=false")&&empty.contains("configCandidates=0"),"Missing history distinguished");
            long at=System.currentTimeMillis()-1500;
            event(observer,config(at,new int[]{1920,1080,0},7)+" private-fixture-marker");
            String rejected=observer.diagnosticSummary();
            check(rejected.contains("configCandidates=1 accepted=0 rejected=1")
                    &&rejected.contains("lastConfigProblem=UNSUPPORTED_CATEGORY"),"Rejected configuration distinguished");
            event(observer,config(at+1,new int[]{1920,1080,0},2));
            String accepted=observer.diagnosticSummary();
            check(accepted.contains("evidence=true")&&accepted.contains("configCandidates=2 accepted=1 rejected=1"),"Accepted format recorded");
            observer.invalidateOutput(StartupChooserMonitor.OutputChange.CHANGED);
            check(observer.diagnosticSummary().contains("evidence=true")
                    &&observer.diagnosticSummary().contains("cleared=0"),"Output invalidation not mislabeled as cache loss");
            observer.invalidate();
            String reset=observer.diagnosticSummary();
            check(reset.contains("evidence=false")&&reset.contains("cleared=1")
                    &&reset.contains("lastClear=EXPLICIT_RESET"),"Exact cache clearing cause");
            event(observer,config(at+1,new int[]{1920,1080,0},2));
            String replay=observer.diagnosticSummary();
            check(replay.contains("lastConfigReceipt=CONFIG_SEALED")
                    &&!replay.contains("private-fixture-marker")&&!replay.contains("ScreenWidth"),"Sealed replay fixed reasons without raw data");
            check(!(boolean)get(observer,"snapshotInFlight"),"Diagnostic fixture launched a settings read");
        } finally {observer.stop();}
        check(closed.get()==1,"Diagnostic fixture leaked its reader");
    }
    private static void repeatedMonoRequests() throws Exception {
        AtomicInteger closed=new AtomicInteger(),queryClosed=new AtomicInteger(),notified=new AtomicInteger();
        Handler main=new Handler(Looper.getMainLooper());
        Runnable changed=notified::incrementAndGet;
        StartupChooserMonitor observer=new StartupChooserMonitor(main,changed);
        set(observer,"process",process(closed));
        try {
            long epoch=System.currentTimeMillis();
            int[] mono={3840,2160,0};
            event(observer,config(epoch-1500,mono,2));
            InairFeedbackLayout evidence=(InairFeedbackLayout)get(observer,"rendererLayout");
            fresh(observer,2,0);
            check(resolve(observer,42,mono)==PhysicalFeedbackPlacement.Layout.TWO_D,"Mono fixture seed");
            String[][] requests={
                    {"Unity","switchDisplayMode is3d = False"},
                    {"Unity-ServicesManager","switchDisplayMode is3d : false, resolution : 3840x2160"},
                    {"UnityStartParamsController","switchDisplayMode is3d = false curResolution = 3840x2160"}};
            for(int index=0;index<requests.length;index++) {
                StartupChooserPolicy startup=(StartupChooserPolicy)get(observer,"policy");
                startup.accept(config(epoch-900+index*200L,mono,2),epoch);
                startup.accept(record(epoch-850+index*200L,42,"Unity","Provision OnEnable Language: English"),epoch);
                check(observer.hasCandidate(),"Mono revalidation startup candidate prepared");
                long generation=(long)get(observer,"snapshotGeneration");
                main.removeCallbacks(changed);
                @SuppressWarnings("unchecked") ArrayList<Process> owned=(ArrayList<Process>)get(observer,"settingsProcesses");
                owned.add(process(queryClosed));set(observer,"snapshotInFlight",true);
                event(observer,record(epoch-800+index*200L,index==2?55:42,requests[index][0],requests[index][1]));
                check(evidence.hasConfiguration()&&evidence.acceptedKind()==InairFeedbackLayout.EventKind.MONO_REVALIDATION,
                        "Exact repeated request discarded renderer facts");
                check(!observer.hasCandidate(),"Repeated request retained stale startup visibility");
                check((long)get(observer,"snapshotGeneration")>generation,"Repeated request did not fence old callback");
                check(!(boolean)get(observer,"snapshotInFlight")&&owned.isEmpty(),"Repeated request left owned query running");
                check(main.hasCallbacks(changed),"Repeated request failed to queue pending feedback refresh");
                check((long)get(observer,"snapshotAt")==-1&&(int)get(observer,"snapshotVendorCategory")==-1,
                        "Repeated request reused prior settings");
                check(resolve(observer,42,mono)==null
                        &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.SNAPSHOT_UNKNOWN,
                        "Retained mono drew before new confirmation");
                fresh(observer,2,0);
                check(resolve(observer,42,mono)==PhysicalFeedbackPlacement.Layout.TWO_D,"Fresh mono failed to recover");
            }
            check(queryClosed.get()==3,"Repeated request queries not destroyed exactly once");
            check(resolve(observer,43,mono)==null,"Mono revalidation authorized a different renderer");
            check(resolve(observer,42,new int[]{1920,1080,0})==null,"Mono revalidation ignored geometry change");
            set(observer,"snapshotVendorCategory",1);
            check(resolve(observer,42,mono)==null,"Mono revalidation ignored category mismatch");
            fresh(observer,2,1);
            check(resolve(observer,42,mono)==null,"Mono revalidation ignored 3D preference");
            fresh(observer,2,0);set(observer,"snapshotPhase",-1);
            check(resolve(observer,42,mono)==null,"Mono revalidation ignored unknown phase");
            observer.invalidateOutput(StartupChooserMonitor.OutputChange.CHANGED);
            check(evidence.hasConfiguration(),"Output event discarded retained mono facts");
            fresh(observer,2,0);
            check(resolve(observer,42,mono)==PhysicalFeedbackPlacement.Layout.TWO_D,"Fresh output mono recovery");
            event(observer,record(epoch,55,"UnityStartParamsController",
                    "switchDisplayMode is3d = false curResolution = 1920x1080"));
            check(!evidence.hasConfiguration(),"Real resolution change retained mono facts");
            event(observer,record(epoch+1,42,"Unity","switchDisplayMode is3d = False"));
            check(!evidence.hasConfiguration(),"Request resurrected revoked configuration");
            observer.invalidate();event(observer,config(epoch-1500,mono,2));
            check(!evidence.hasConfiguration(),"Reset replay resurrected mono");
            check(!(boolean)get(observer,"snapshotInFlight"),"Mono fixture launched real settings query");
        } finally {observer.stop();observer.stop();}
        check(closed.get()==1,"Mono fixture reader not destroyed exactly once");
    }
    private static void retainedOutputFacts(int category,int[] mode) throws Exception {
        AtomicInteger closed=new AtomicInteger(),queryClosed=new AtomicInteger();
        StartupChooserMonitor observer=new StartupChooserMonitor(new Handler(Looper.getMainLooper()),()->{});
        set(observer,"process",process(closed));
        try {
            observer.invalidateOutput(StartupChooserMonitor.OutputChange.REMOVED);
            check(resolve(observer,42,mode)==null,"Output notification manufactured a missing format");
            check(observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION,
                    "Missing evidence was not refused");
            long epoch=System.currentTimeMillis();
            event(observer,config(epoch-1500,mode,category));
            InairFeedbackLayout evidence=(InairFeedbackLayout)get(observer,"rendererLayout");
            fresh(observer,category,mode[2]);
            PhysicalFeedbackPlacement.Layout expected=mode[2]==0?PhysicalFeedbackPlacement.Layout.TWO_D
                    :mode[0]==1920?PhysicalFeedbackPlacement.Layout.HALF_SBS:PhysicalFeedbackPlacement.Layout.FULL_SBS;
            check(resolve(observer,42,mode)==expected,"Synthetic initial format did not resolve");
            for (StartupChooserMonitor.OutputChange reason:StartupChooserMonitor.OutputChange.values()) {
                long generation=(long)get(observer,"snapshotGeneration");
                @SuppressWarnings("unchecked") ArrayList<Process> owned=(ArrayList<Process>)get(observer,"settingsProcesses");
                owned.add(process(queryClosed));
                set(observer,"snapshotInFlight",true);
                observer.invalidateOutput(reason);
                check(get(observer,"rendererLayout")==evidence&&evidence.hasConfiguration(),
                        "Output lifecycle discarded live-renderer facts");
                check((long)get(observer,"snapshotGeneration")>generation,"Output did not fence delayed snapshot");
                check(!(boolean)get(observer,"snapshotInFlight")&&owned.isEmpty(),"Output left an owned query active");
                check((long)get(observer,"snapshotAt")==-1&&(int)get(observer,"snapshotVendorCategory")==-1,
                        "Output reused a stale snapshot/category");
                check(resolve(observer,42,mode)==null
                        &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.SNAPSHOT_UNKNOWN,
                        "Retained facts authorized drawing before fresh confirmation");
                fresh(observer,category,mode[2]);
                check(resolve(observer,42,mode)==expected,"Fresh proof failed to recover retained facts");
                check(resolve(observer,43,mode)==null,"Different renderer PID reused retained facts");
                set(observer,"snapshotVendorCategory",3-category);
                check(resolve(observer,42,mode)==null,"Changed category reused retained facts");
                fresh(observer,category,mode[2]);
                check(resolve(observer,42,new int[]{mode[0]+128,mode[1],mode[2]})==null,
                        "Changed geometry reused retained facts");
                set(observer,"snapshot3d",1-mode[2]);
                check(resolve(observer,42,mode)==null,"Disagreeing current mode reused retained facts");
                fresh(observer,category,mode[2]);
            }
            check(queryClosed.get()==2,"Output change did not clean each owned query exactly once");
            observer.invalidate();
            check(!evidence.hasConfiguration(),"Reader/service reset retained format facts");
            event(observer,config(epoch-1500,mode,category));
            check(!evidence.hasConfiguration(),"Full reset replay resurrected old format");
            check(!(boolean)get(observer,"snapshotInFlight"),"Fixture launched a settings query");
        } finally { observer.stop(); observer.stop(); }
        check(closed.get()==1,"Fixture observer ownership leaked/double-destroyed");
    }
    private static void nativeTransition() throws Exception {
        StartupChooserMonitor observer=new StartupChooserMonitor(new Handler(Looper.getMainLooper()),()->{});
        set(observer,"process",process(new AtomicInteger()));
        try {
            long epoch=System.currentTimeMillis();
            event(observer,config(epoch-1500,new int[]{1920,1080,1},2));
            StartupChooserPolicy startup=(StartupChooserPolicy)get(observer,"policy");
            startup.accept(config(epoch-500,new int[]{1920,1080,0},2),epoch);
            startup.accept(record(epoch-400,42,"Unity","Provision OnEnable Language: English"),epoch);
            check(observer.hasCandidate(),"Synthetic startup candidate not prepared");
            event(observer,record(epoch-100,55,"UnityStartParamsController",
                    "switchDisplayMode is3d = true curResolution = 3840x1080"));
            InairFeedbackLayout evidence=(InairFeedbackLayout)get(observer,"rendererLayout");
            check(!observer.hasCandidate()&&!evidence.hasConfiguration(),
                    "Native transition retained startup visibility or old format");
            observer.invalidateOutput(StartupChooserMonitor.OutputChange.CHANGED);
            event(observer,config(epoch-1500,new int[]{1920,1080,1},2));
            check(!evidence.hasConfiguration(),"Output recovery bypassed a sealed mode transition");
            event(observer,config(epoch,new int[]{3840,1080,1},2));
            fresh(observer,2,1);
            check(resolve(observer,42,new int[]{3840,1080,1})==PhysicalFeedbackPlacement.Layout.FULL_SBS,
                    "Newer explicit renderer config failed to recover after transition");
            check(!(boolean)get(observer,"snapshotInFlight"),"Transition fixture launched settings");
        } finally {observer.stop();}
    }
    private static PhysicalFeedbackPlacement.Layout resolve(StartupChooserMonitor observer,int pid,int[] mode) throws Exception {
        long now=SystemClock.elapsedRealtime();
        // Keep the real reader/settings entry points suppressed in this isolated synthetic fixture.
        set(observer,"lastSnapshotAttemptAt",now);
        return observer.automaticLayout(pid,now-2000,mode[0],mode[1],2);
    }
    private static void fresh(StartupChooserMonitor observer,int category,int stereo) throws Exception {
        set(observer,"snapshotPhase",stereo==1?2:0);set(observer,"snapshot3d",stereo);
        set(observer,"snapshotVendorCategory",category);set(observer,"snapshotAt",SystemClock.elapsedRealtime());
    }
    private static String config(long at,int[] mode,int category) {
        return record(at,42,"Unity","Config params : ScreenWidth="+mode[0]+",ScreenHeight="+mode[1]
                +",display_type="+category+",Is3dMode="+(mode[2]==1?"True":"False")+",");
    }
    private static String record(long at,int pid,String tag,String body) {
        return (at/1000)+"."+String.format(java.util.Locale.ROOT,"%03d",at%1000)+" "+pid+" 43 I "+tag+" : "+body;
    }
    private static void event(StartupChooserMonitor observer,String value) throws Exception {
        Method accept=StartupChooserMonitor.class.getDeclaredMethod("acceptEvent",String.class);
        accept.setAccessible(true);accept.invoke(observer,value);
    }
    private static Object get(Object target,String name) throws Exception {
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(target);
    }
    private static void set(Object target,String name,Object value) throws Exception {
        Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static Process process(AtomicInteger closed) {
        return new Process() {
            public java.io.OutputStream getOutputStream(){return new java.io.ByteArrayOutputStream();}
            public java.io.InputStream getInputStream(){return new java.io.ByteArrayInputStream(new byte[0]);}
            public java.io.InputStream getErrorStream(){return new java.io.ByteArrayInputStream(new byte[0]);}
            public int waitFor(){return 0;}public int exitValue(){return 0;}
            public void destroy(){closed.incrementAndGet();}
        };
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
