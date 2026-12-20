package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

final class WindowCapacityChecks {
    private static final class Scene implements WindowCapacity.Host {
        final WindowCapacity guard = new WindowCapacity();
        final List<WindowCapacity.Slot> slots = new ArrayList<>();
        int mode, reads, closes, launches, choices, focuses, selection = 2;
        long time;
        boolean valid = true, unreadable, stall;
        Runnable duringChoice = () -> {};
        Scene(int size) {
            for (int i=0;i<size;i++) slots.add(new WindowCapacity.Slot(200+i,300+i,"example.app"+i));
        }
        public int mode() { return mode; }
        public List<WindowCapacity.Slot> windows() { reads++; return unreadable ? null : new ArrayList<>(slots); }
        public int choose(String incoming,List<WindowCapacity.Slot> choices,BooleanSupplier current) {
            this.choices++; duringChoice.run(); return selection;
        }
        public boolean close(WindowCapacity.Slot picked) { closes++; if (!stall) slots.remove(picked); return true; }
        public boolean focus(WindowCapacity.Slot slot) { focuses++; return true; }
        public long now() { return time; }
        public void waitForChange() { time+=250; }
        String run(int policy,String pkg) {
            return guard.run(policy,pkg,this,()->valid,()->{ launches++; return "accepted"; });
        }
    }
    private static void require(boolean condition,String label) { if(!condition) throw new AssertionError(label); }
    static void run() {
        require(AutomationResults.WINDOW_CAPACITY > AutomationResults.REPIN_FAILED
                && AutomationResults.CLOSE_SENT > AutomationResults.WINDOW_CAPACITY
                && AutomationResults.REASONS > AutomationResults.CLOSE_SENT
                && !AutomationResults.reason(AutomationResults.WINDOW_CAPACITY).isEmpty()
                && !AutomationResults.reason(AutomationResults.CLOSE_SENT).isEmpty(),
                "Capacity results have distinct descriptions and preserve earlier reason codes");
        Scene s=new Scene(6);
        require("accepted".equals(s.run(0,"example.newapp")) && s.reads==0,"Default does not enumerate windows");
        s=new Scene(5);
        require("accepted".equals(s.run(1,"example.newapp")) && s.choices==0,"One free slot");
        require("busy".equals(s.run(1,"example.second")) && s.launches==1,"A pending launch owns its slot");
        s=new Scene(6);
        require(WindowCapacity.SKIPPED.equals(s.run(2,"example.newapp")) && s.closes+s.launches+s.choices==0,"Keep all");
        require("accepted".equals(s.run(2,"example.app3")) && s.focuses==1 && s.launches==0,"Existing task uses no new slot");
        require("accepted".equals(s.run(1,"example.newapp")) && s.closes==1 && s.launches==1,"Confirmed replacement");
        s=new Scene(6); s.selection=-1;
        require(WindowCapacity.SKIPPED.equals(s.run(1,"example.newapp")) && s.launches+s.closes==0,"Cancelled picker");
        Scene stale=new Scene(6);
        stale.duringChoice=()->stale.slots.set(2,new WindowCapacity.Slot(202,999,"example.changed"));
        require(WindowCapacity.UNKNOWN.equals(stale.run(1,"example.newapp")) && stale.closes+stale.launches==0,"Stale selection");
        Scene freed=new Scene(6); freed.duringChoice=()->freed.slots.remove(5);
        require("accepted".equals(freed.run(1,"example.newapp")) && freed.closes==0,"Another slot became free");
        s=new Scene(6); s.stall=true;
        require(WindowCapacity.CLOSE_SENT.equals(s.run(1,"example.newapp")) && s.closes==1 && s.launches==0,"Close acknowledgement alone is insufficient");
        Scene stopped=new Scene(6); stopped.duringChoice=()->stopped.valid=false;
        require(WindowCapacity.UNKNOWN.equals(stopped.run(1,"example.newapp")) && stopped.closes+stopped.launches==0,"Stopped request");
        s=new Scene(6); s.unreadable=true;
        require(WindowCapacity.UNKNOWN.equals(s.run(1,"example.newapp")) && s.launches==0,"Unreadable inventory");
        s.mode=ExternalShortcutPolicy.SINGLE;
        require("accepted".equals(s.run(1,"example.newapp")) && s.choices==0,"Single window bypass");
        s.mode=ExternalShortcutPolicy.UNKNOWN;
        require(WindowCapacity.UNKNOWN.equals(s.run(1,"example.again")),"Unknown mode");
    }
}
