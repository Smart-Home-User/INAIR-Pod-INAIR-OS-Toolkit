package app.inairos.toolkit;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Arrays;

/** Small non-secret authoritative snapshot. No provider content or credentials cross this channel. */
final class WidgetNavigationState {
    static final int SWITCH=1, REORDER=2, HIDE_SHORTCUT=3, HIDE_PAGE=4,
            SHOW_SHORTCUT=5, SHOW_PAGE=6, RESET=7, SET_PREFERRED=8;
    final boolean independent;
    final int[] full, enabled, shortcuts, hidden;
    WidgetNavigationState(boolean independent,int[] full,int[] enabled,int[] shortcuts,int[] hidden){
        this.independent=independent;this.full=full.clone();this.enabled=enabled.clone();
        this.shortcuts=shortcuts.clone();this.hidden=hidden.clone();
    }
    int[] buttons(){return independent?Arrays.stream(shortcuts).filter(id->id!=WidgetPages.SHORTCUTS
            &&contains(enabled,id)&&!contains(hidden,id)).toArray():enabled.clone();}
    static boolean contains(int[] a,int id){return WidgetShortcutOrder.indexOf(a,id)>=0;}
    boolean sameAs(WidgetNavigationState other) {
        return other != null && independent == other.independent
                && Arrays.equals(full, other.full) && Arrays.equals(enabled, other.enabled)
                && Arrays.equals(shortcuts, other.shortcuts) && Arrays.equals(hidden, other.hidden);
    }
    String wire(){
        try{return new JSONObject().put("v",1).put("i",independent).put("f",new JSONArray(full))
                .put("e",new JSONArray(enabled)).put("s",new JSONArray(shortcuts)).put("h",new JSONArray(hidden)).toString();}
        catch(Exception failure){throw new IllegalStateException(failure);}
    }
    static WidgetNavigationState parse(String wire){
        if(wire==null||wire.length()>4096)return null;
        try{
            JSONObject j=new JSONObject(wire);if(j.getInt("v")!=1)return null;
            int[] f=ids(j.getJSONArray("f")),e=ids(j.getJSONArray("e")),s=ids(j.getJSONArray("s")),h=ids(j.getJSONArray("h"));
            // Both endpoints use this deck contract; stale pre-group snapshots must refresh.
            if(f.length!=WidgetPages.DECK_COUNT||s.length!=WidgetPages.DECK_COUNT||e.length==0)return null;
            for(int id:e)if(!contains(f,id))return null;
            return new WidgetNavigationState(j.getBoolean("i"),f,e,s,h);
        }catch(Exception invalid){return null;}
    }
    private static int[] ids(JSONArray a)throws Exception{
        if(a.length()>WidgetPages.DECK_COUNT)throw new IllegalArgumentException();
        int[] out=new int[a.length()];
        for(int i=0;i<out.length;i++){int id=a.getInt(i);if(!WidgetPages.isDeckPage(id))throw new IllegalArgumentException();
            for(int k=0;k<i;k++)if(out[k]==id)throw new IllegalArgumentException();out[i]=id;}
        return out;
    }
}
