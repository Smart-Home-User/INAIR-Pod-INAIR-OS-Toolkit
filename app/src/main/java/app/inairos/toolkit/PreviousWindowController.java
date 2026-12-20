package app.inairos.toolkit;

import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/** Event-driven, opt-in window cleanup. Never force-stops a package. */
final class PreviousWindowController {
    private final Context context;
    private final Handler handler;
    private final BooleanSupplier enabled;
    private final IntSupplier single, focused;
    private final java.util.function.Supplier<DisplayModePanel> renderer;
    private final AsyncWindowModeRead scanMode;
    private final LongSupplier scanContextRevision, scanSourceRevision;
    private final NativePopupHost centered;
    private int policy;
    record FocusPair(PreviousWindowHistory.Window from, PreviousWindowHistory.Window to) {}
    record KeepSwitch(FocusPair pair, long until) {
        boolean protects(PreviousWindowHistory.Window from, PreviousWindowHistory.Window to, long now) {
            // A launcher may replace its own target task. Still preserve the source window.
            return now <= until && pair.from.equals(from) && pair.to.pkg().equals(to.pkg());
        }
    }
    private final java.util.concurrent.atomic.AtomicReference<KeepSwitch> keepSwitch =
            new java.util.concurrent.atomic.AtomicReference<>();
    private long scanGeneration;
    private boolean destroyed;
    private Set<Integer> seen;
    private Entry previous;
    private final PreviousWindowHistory history=new PreviousWindowHistory();
    private PreviousWindowPrompt dialog;
    private Entry pendingOld, pendingNew;
    /** An app an automation just opened; switching to it shows no prompt until {@link #automationLaunchUntil}. */
    private String automationLaunchPackage;
    private long automationLaunchUntil;
    private final Runnable scan = this::scan;
    private final Runnable settle = this::settled;
    private final Runnable expire = this::cancelPending;
    private record Entry(int id, int display, String pkg, boolean visible, boolean launch) {}

    PreviousWindowController(Context c, Handler h, BooleanSupplier enabled,
            IntSupplier single, IntSupplier focused, java.util.function.Supplier<DisplayModePanel> renderer,
            AsyncWindowModeRead scanMode, LongSupplier scanContextRevision, LongSupplier scanSourceRevision) {
        context=c; handler=h; this.enabled=enabled; this.single=single; this.focused=focused;
        this.renderer=renderer;
        this.scanMode=scanMode; this.scanContextRevision=scanContextRevision;
        this.scanSourceRevision=scanSourceRevision;
        centered=new NativePopupHost(c,() -> policy==1 && pendingNew!=null && enabled.getAsBoolean());
    }
    void configure(int value) {
        if(destroyed) return;
        int next=value>=0&&value<=2?value:0;
        if(next!=policy) { reset(); policy=next; }
        Log.i("INAIRPreviousWindow", "Configured policy="+policy);
        changed();
    }
    void reset() {
        keepSwitch.set(null);
        ++scanGeneration;
        handler.removeCallbacks(scan); cancelPending(); seen=null; previous=null; history.clear();
    }
    void destroy() { destroyed=true;reset();scanMode.invalidate();centered.destroy(); }
    /**
     * The automation chose this
     * switch, so "Close previous window?" doesn't ask (its popup took the centered slot Window Controls needed).
     * "Close automatically" still closes the previous window. Main thread.
     */
    void automationLaunched(String pkg, long untilUptime) {
        automationLaunchPackage=pkg; automationLaunchUntil=untilUptime;
    }
    void changed() {
        if(destroyed) return;
        if (policy==0 || !enabled.getAsBoolean()) { reset(); return; }
        scheduleScan();
    }
    private void scheduleScan() { if (!handler.hasCallbacks(scan)) handler.postDelayed(scan,350L); }
    private boolean permitted() { return PreviousWindowPolicy.enabled(policy,enabled.getAsBoolean(),single.getAsInt()); }
    private static Object field(Object o,String name) throws Exception { return o.getClass().getField(name).get(o); }
    private Object service() throws Exception {
        return Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
    }
    private Map<Integer,Entry> snapshot() throws Exception {
        return snapshot(false);
    }
    private Map<Integer,Entry> snapshot(boolean cleanup) throws Exception {
        if (cleanup && !ownerUser())
            throw new IllegalStateException("Owner user unavailable");
        Object s=service();
        var method=s.getClass().getMethod("getAllRootTaskInfos"); method.setAccessible(true);
        Object result=method.invoke(s);
        if (!(result instanceof List<?> tasks)) throw new IllegalStateException("Task snapshot unavailable");
        Map<Integer,Entry> entries=new HashMap<>();
        DisplayManager dm=context.getSystemService(DisplayManager.class);
        for (Object task:tasks) {
            int id=((Number)field(task,"taskId")).intValue();
            int display=((Number)field(task,"displayId")).intValue();
            Display d=dm.getDisplay(display);
            if (id<0 || d==null || display<=2) continue;
            String owner=(String)Display.class.getMethod("getOwnerPackageName").invoke(d);
            if (!PreviousWindowPolicy.appDisplay(d.getName(),owner)) continue;
            Object component=field(task,"topActivity");
            if (!(component instanceof ComponentName top)) {
                if (cleanup) throw new IllegalStateException("App window is changing");
                continue;
            }
            // The app drawer is a way between apps: the prompt compares the app left behind
            // with the app opened from the drawer, never the drawer itself.
            if (AppDrawerActivity.isDrawer(top.getPackageName(), top.getClassName())) continue;
            Intent base=(Intent)field(task,"baseIntent");
            boolean launch=base!=null && Intent.ACTION_MAIN.equals(base.getAction())
                    && base.hasCategory(Intent.CATEGORY_LAUNCHER);
            if (cleanup) {
                String pkg = top.getPackageName();
                if (!PreviousWindowPolicy.appPackage(pkg, context.getPackageName())) continue;
                ComponentName baseActivity = (ComponentName) field(task, "baseActivity");
                int[] children = (int[]) field(task, "childTaskIds");
                if (!Integer.valueOf(0).equals(field(task, "userId")) || !launch
                        || baseActivity == null || !pkg.equals(baseActivity.getPackageName())
                        || base.getComponent() == null || !pkg.equals(base.getComponent().getPackageName())
                        || !Integer.valueOf(1).equals(task.getClass().getMethod("getActivityType").invoke(task))
                        || children == null || java.util.Arrays.stream(children).anyMatch(child -> child != id)
                        || context.getPackageManager().getLaunchIntentForPackage(pkg) == null)
                    throw new IllegalStateException("Unconfirmed app window");
            }
            entries.put(id,new Entry(id,display,top.getPackageName(),
                    Boolean.TRUE.equals(field(task,"visible")) && d.getState()==Display.STATE_ON, launch));
        }
        return entries;
    }
    /** Immutable identities from the same inventory, including covered tasks. Worker only. */
    FocusPair focusPair(String pkg, int focusedTask, int focusedDisplay) throws Exception {
        Map<Integer,Entry> entries = snapshot();
        Entry target = null;
        for (Entry entry : entries.values()) {
            if (!pkg.equals(entry.pkg)) continue;
            if (target != null) throw new IllegalStateException("Multiple windows for selected app");
            target = entry;
        }
        if (target == null) return null;
        Entry front = entries.get(focusedTask);
        if (!eligible(front) || !front.visible || front.display != focusedDisplay)
            throw new IllegalStateException("Focused app window unavailable");
        return new FocusPair(historyWindow(front), historyWindow(target));
    }

    Set<PreviousWindowHistory.Window> cleanupStack() throws Exception {
        Set<PreviousWindowHistory.Window> stack = new LinkedHashSet<>();
        for (Entry entry : snapshot(true).values()) stack.add(historyWindow(entry));
        return stack;
    }

    interface CleanupHost {
        Set<PreviousWindowHistory.Window> stack() throws Exception;
        boolean current();
        boolean remove(int id) throws Exception;
        default void waitForRemoval() throws InterruptedException { Thread.sleep(80L); }
    }
    record CleanupResult(int closed, boolean complete) {}

    // Work only from the stack seen before switching focus. A changed stack invalidates the rest of the request.
    static CleanupResult closeOthers(Set<PreviousWindowHistory.Window> original, PreviousWindowHistory.Window target,
            CleanupHost host) {
        Set<PreviousWindowHistory.Window> expected = new LinkedHashSet<>(original);
        int closed = 0;
        if (!expected.contains(target) || expected.stream().filter(w -> w.pkg().equals(target.pkg())).count() != 1)
            return new CleanupResult(0, false);
        try {
            for (var other : original) {
                if (other.equals(target)) continue;
                if (!host.current() || !expected.equals(host.stack()) || !host.current() || !host.remove(other.id()))
                    return new CleanupResult(closed, false);
                Set<PreviousWindowHistory.Window> beforeRemoval = new HashSet<>(expected);
                expected.remove(other);
                for (int read = 0; ; read++) {
                    var observed = host.stack();
                    if (expected.equals(observed)) break;
                    if (read >= 8 || !beforeRemoval.equals(observed) || !host.current())
                        return new CleanupResult(closed, false);
                    host.waitForRemoval();
                }
                closed++;
            }
            return new CleanupResult(closed, host.current() && expected.equals(host.stack()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new CleanupResult(closed, false);
        } catch (Exception unavailable) {
            return new CleanupResult(closed, false);
        }
    }

    private static boolean ownerUser() throws Exception {
        return Integer.valueOf(0).equals(android.app.ActivityManager.class.getMethod("getCurrentUser").invoke(null));
    }

    boolean removeAutomationWindow(int id) throws Exception {
        return removeAutomationWindow(id, () -> true);
    }

    /** As above, only while {@code still} holds, checked after the reads, right before the window goes. */
    boolean removeAutomationWindow(int id, java.util.function.BooleanSupplier still) throws Exception {
        if (!ownerUser()) return false;
        Object manager = service();
        var remove = manager.getClass().getMethod("removeTask", int.class);
        remove.setAccessible(true);
        if (!still.getAsBoolean()) return false;
        return Boolean.TRUE.equals(remove.invoke(manager, id));
    }

    boolean switched(FocusPair pair, int focusedTask, int focusedDisplay) throws Exception {
        if (focusedTask != pair.to.id() || focusedDisplay != pair.to.display()) return false;
        Map<Integer,Entry> entries = snapshot();
        Entry from = entries.get(pair.from.id()), to = entries.get(pair.to.id());
        if (from == null || to == null || !to.visible || !pair.from.equals(historyWindow(from))
                || !pair.to.equals(historyWindow(to))) return false;
        return entries.values().stream().noneMatch(other -> other.id != to.id && other.pkg.equals(to.pkg));
    }

    KeepSwitch keepForSwitch(FocusPair pair, long until) {
        KeepSwitch mark = new KeepSwitch(pair, until);
        keepSwitch.set(mark);
        return mark;
    }
    void clearSwitch(KeepSwitch mark) { keepSwitch.compareAndSet(mark, null); }
    private boolean keepTransition(Entry from, Entry to) {
        KeepSwitch mark = keepSwitch.get();
        if (mark == null) return false;
        if (android.os.SystemClock.uptimeMillis() > mark.until) {
            keepSwitch.compareAndSet(mark, null);
            return false;
        }
        boolean protect = mark.protects(historyWindow(from), historyWindow(to), android.os.SystemClock.uptimeMillis());
        if (protect || !historyWindow(to).equals(mark.pair.from)) clearSwitch(mark);
        return protect;
    }

    private Entry front(Map<Integer,Entry> entries) {
        int display=centered.isOpen()?centered.actionDisplay(LiveDisplayFocus.read()):focused.getAsInt();
        if(centered.isOpen()&&display<0)return null;
        Entry result=null;
        for (Entry e:entries.values()) if(e.display==display && e.visible) {
            if(result!=null) return null; // Ambiguous: never guess which task to close.
            result=e;
        }
        if(eligible(result)) return result;
        // INAIR's launcher can retain task focus while exactly one app surface is on.
        result=null;
        for(Entry e:entries.values()) if(e.visible && eligible(e)) {
            if(result!=null) return null;
            result=e;
        }
        return result;
    }
    private boolean eligible(Entry e) {
        return e!=null && PreviousWindowPolicy.appPackage(e.pkg,context.getPackageName());
    }
    private void scan() {
        try {
            if(destroyed) return;
            if(policy==0 || !enabled.getAsBoolean()) { reset(); return; }
            // Keep one retry when changed()/configure() arrived during an older read.
            // The helper retains its physical lease across reset; do not queue more I/O.
            if(scanMode.pending()) { scheduleScan(); return; }
            long generation=scanGeneration, contextRevision=scanContextRevision.getAsLong();
            long sourceRevision=scanSourceRevision.getAsLong();
            int requestedPolicy=policy;
            if(!scanMode.request(mode -> scanAfterMode(mode,generation,requestedPolicy,
                    contextRevision,sourceRevision))) {
                if(scanMode.pending()) scheduleScan();
                else reset();
            }
        } catch(Exception failure) { Log.w("INAIRPreviousWindow","Keeping windows: mode unavailable",failure); reset(); }
    }
    private boolean currentScan(long generation,int requestedPolicy,long contextRevision,long sourceRevision) {
        if(destroyed || generation!=scanGeneration || requestedPolicy!=policy) return false;
        if(contextRevision!=scanContextRevision.getAsLong() || sourceRevision!=scanSourceRevision.getAsLong()) {
            // Discard this result without changing pending/history state. A new read
            // must establish mode under the current topology and privilege source.
            scheduleScan(); return false;
        }
        return true;
    }
    private void scanAfterMode(int mode,long generation,int requestedPolicy,long contextRevision,long sourceRevision) {
        try {
            if(!currentScan(generation,requestedPolicy,contextRevision,sourceRevision)) return;
            if(!PreviousWindowPolicy.enabled(policy,enabled.getAsBoolean(),mode)) { reset(); return; }
            // A valid completion covers every changed signal received during the read.
            handler.removeCallbacks(scan);
            Map<Integer,Entry> entries=snapshot(); Entry now=front(entries);
            if(!currentScan(generation,requestedPolicy,contextRevision,sourceRevision)) return;
            if(!enabled.getAsBoolean()) { reset(); return; }
            if(seen==null) {
                seen=new HashSet<>(entries.keySet()); previous=now;
                if(eligible(now)) history.observe(historyWindow(now));
                Log.i("INAIRPreviousWindow", "Baseline windows="+seen.size()+" focusedTask="+(now==null?-1:now.id));
                return;
            }
            if(pendingNew!=null && !valid(entries)) cancelPending();
            if(eligible(now)) {
                boolean fresh=!seen.contains(now.id);
                boolean switched=previous==null || previous.id!=now.id;
                Map<Integer,PreviousWindowHistory.Window> live=new HashMap<>();
                for(Entry e:entries.values()) if(eligible(e)) live.put(e.id,historyWindow(e));
                PreviousWindowHistory.Window remembered=history.previous(historyWindow(now),live);
                Entry old=remembered==null?null:entries.get(remembered.id());
                previous=now;
                if(switched) Log.i("INAIRPreviousWindow",
                        "Foreground task="+now.id+" fresh="+fresh+" launcher="+now.launch
                        +" eligible="+eligible(now)+" previous="+(old==null?-1:old.id));
                if(switched && old!=null && PreviousWindowPolicy.candidate(eligible(now)&&eligible(old),
                        old.id,now.id,old.pkg,now.pkg,entries.containsKey(old.id))) {
                    cancelPending();
                    if (!keepTransition(old, now)) {
                        pendingOld=old; pendingNew=now;
                        handler.postDelayed(settle,650L);
                    }
                }
                history.observe(historyWindow(now));
            }
            // Record only settled foreground windows; app startup may precede focus.
            if(now!=null) seen.add(now.id);
            if(seen.size()>512) { seen=new HashSet<>(entries.keySet()); cancelPending(); }
        } catch(Exception failure) { Log.w("INAIRPreviousWindow","Keeping windows: snapshot/state unavailable",failure); reset(); }
    }
    private boolean valid(Map<Integer,Entry> entries) {
        if(pendingOld==null || pendingNew==null) return false;
        Entry old=entries.get(pendingOld.id), next=entries.get(pendingNew.id), top=front(entries);
        return old!=null && next!=null && top!=null && top.id==next.id
                && old.display==pendingOld.display && old.pkg.equals(pendingOld.pkg)
                && next.display==pendingNew.display && next.pkg.equals(pendingNew.pkg);
    }
    private static PreviousWindowHistory.Window historyWindow(Entry e) {
        return new PreviousWindowHistory.Window(e.id,e.display,e.pkg);
    }
    private void settled() {
        try {
            if(!permitted() || !valid(snapshot())) { cancelPending(); return; }
            if(policy==2) { closePrevious(); return; }
            if(PreviousWindowPolicy.automationLaunch(pendingNew.pkg,automationLaunchPackage,
                    android.os.SystemClock.uptimeMillis(),automationLaunchUntil)) {
                Log.i("INAIRPreviousWindow","No prompt: an automation opened this app");
                automationLaunchPackage=null;
                cancelPending(); return;
            }
            Entry expectedOld=pendingOld, expectedNew=pendingNew;
            NativeKeyboardDismiss.beforePopup(context,handler,
                    () -> pendingOld==expectedOld && pendingNew==expectedNew && permitted(),
                    this::showPromptAfterKeyboard,this::cancelPending);
        } catch(Exception failure) {
            Log.w("INAIRPreviousWindow","Keyboard preparation unavailable; keeping window",failure);
            cancelPending();
        }
    }
    private void showPromptAfterKeyboard() {
        try {
            if(!permitted() || !valid(snapshot())) { cancelPending(); return; }
            Context wc=PodWindowHost.windowContextForDisplay(context,pendingNew.display,
                    WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG);
            String label=pendingOld.pkg;
            try { label=String.valueOf(context.getPackageManager().getApplicationLabel(
                    context.getPackageManager().getApplicationInfo(pendingOld.pkg,0))); } catch(Exception ignored) {}
            DisplayModePanel textRenderer=renderer.get();
            if(textRenderer==null) throw new IllegalStateException("Prompt renderer unavailable");
            PreviousWindowPrompt prompt=new PreviousWindowPrompt(wc,label,pendingOld.pkg,
                    this::cancelPending,this::closePrevious,textRenderer);
            dialog=prompt;
            Entry expected=pendingNew;
            centered.open(expected.display,new NativePopupSurface.Content() {
                public boolean containsPointer(float x,float y,int width,int height) {
                    return dialog==prompt && prompt.containsPointer(x,y,width,height);
                }
                public void outsideClick() { if(dialog==prompt)cancelPending(); }
                public void draw(android.graphics.Canvas canvas,int width,int height) {
                    if(dialog==prompt)prompt.drawPopup(canvas,width,height);
                }
                public boolean pointer(android.view.MotionEvent event) {
                    NativePopupSurface surface=centered.surface();
                    return dialog!=prompt || surface==null
                            || prompt.pointer(event,surface.getWidth(),surface.getHeight());
                }
                public void cancelContact() { prompt.cancelContact(); }
            },true,this::cancelPending,opened -> {
                if(dialog!=prompt||pendingNew!=expected||!permitted()) {
                    if(dialog==prompt)cancelPending();
                    else if(opened)centered.close(NativePopupDiagnostics.CloseRequest.OPEN_REQUEST_CANCELED);
                    return;
                }
                try {
                    if(!valid(snapshot())) { cancelPending();return; }
                    if(opened) {
                        prompt.setRedraw(() -> {
                            NativePopupSurface surface=centered.surface();
                            if(dialog==prompt&&surface!=null)surface.requestFrame();
                        });
                        centered.surface().requestFrame();
                    } else {
                        Log.w("INAIRPreviousWindow", "Centered prompt unavailable; keeping previous window");
                        cancelPending(); return;
                    }
                    handler.postDelayed(expire,15000L); // No answer always keeps the window.
                } catch(Exception unavailable) { cancelPending(); }
            });
        } catch(Exception failure) { Log.w("INAIRPreviousWindow","Prompt unavailable; keeping window",failure); cancelPending(); }
    }
    private void closePrevious() {
        try {
            if (centered.isOpen() && !centered.validateAction()) return;
            if(!permitted() || !valid(snapshot())) return;
            KeepSwitch mark = keepSwitch.get();
            if (mark != null && android.os.SystemClock.uptimeMillis() <= mark.until
                    && mark.pair.to.equals(historyWindow(pendingOld)) && mark.pair.from.equals(historyWindow(pendingNew)))
                return;
            int id=pendingOld.id;
            Object s=service(); var remove=s.getClass().getMethod("removeTask",int.class); remove.setAccessible(true);
            Object result=remove.invoke(s,id);
            Log.i("INAIRPreviousWindow","Previous task close requested id="+id+" accepted="+result);
        } catch(Exception failure) { Log.w("INAIRPreviousWindow","Close unavailable; no force-stop fallback",failure); }
        finally { cancelPending(); }
    }
    private void cancelPending() {
        handler.removeCallbacks(settle); handler.removeCallbacks(expire);
        pendingOld=null; pendingNew=null;
        PreviousWindowPrompt old=dialog; dialog=null;
        centered.close(NativePopupDiagnostics.CloseRequest.PREVIOUS_PROMPT_ENDED);
        if(old!=null) { PodWindowHost.remove(old);old.release(); }
    }
}
