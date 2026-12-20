package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Only remembers observed foreground tasks; never guesses order from task IDs. */
final class PreviousWindowHistory {
    record Window(int id,int display,String pkg) {}
    private final LinkedHashMap<Integer,Window> recent=new LinkedHashMap<>();
    void clear() { recent.clear(); }
    void observe(Window current) {
        recent.remove(current.id()); recent.put(current.id(),current);
        while(recent.size()>128) recent.remove(recent.keySet().iterator().next());
    }
    Window previous(Window current,Map<Integer,Window> live) {
        recent.entrySet().removeIf(e->!e.getValue().equals(live.get(e.getKey())));
        ArrayList<Window> ordered=new ArrayList<>(recent.values());
        for(int i=ordered.size()-1;i>=0;i--) {
            Window candidate=ordered.get(i);
            if(candidate.id()==current.id()) continue;
            // Same-app task switches aren't a reason to close an older unrelated app.
            return candidate.pkg().equals(current.pkg())?null:candidate;
        }
        return null;
    }
}
