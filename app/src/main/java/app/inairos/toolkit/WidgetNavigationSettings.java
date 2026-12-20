package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;

final class WidgetNavigationSettings {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("widget_navigation",Context.MODE_PRIVATE);}
    private static synchronized void migrateRemoteGroup(Context c){
        SharedPreferences p=prefs(c);
        String order=p.getString("order",null);
        Set<String> hidden=p.getStringSet("hidden",java.util.Collections.emptySet());
        if(p.getBoolean(WidgetPageGroups.MIGRATED,false)
                &&p.getBoolean(WidgetPageGroups.POD_SETTINGS_MIGRATED,false)
                &&!WidgetPageGroups.hasLegacyChildren(order,hidden,-1))return;
        boolean explicitPodSettings=WidgetPageGroups.explicitPodSettings(order,hidden,-1);
        Set<String> updated=WidgetPageGroups.hidden(hidden,WidgetPageGroups.explicit(order,hidden,-1));
        updated=WidgetPageGroups.hiddenPodSettings(updated,explicitPodSettings);
        SharedPreferences.Editor edit=p.edit().putBoolean(WidgetPageGroups.MIGRATED,true)
                .putBoolean(WidgetPageGroups.POD_SETTINGS_MIGRATED,true);
        if(!updated.equals(hidden))edit.putStringSet("hidden",updated);
        if(order!=null){String normalized=WidgetPageGroups.encode(WidgetPageGroups.order(order));
            if(!normalized.equals(order))edit.putString("order",normalized);}
        edit.apply();
    }
    static WidgetNavigationState snapshot(Context c){
        return snapshot(c,AppPreferences.widgetPageInputs(c));
    }
    static WidgetNavigationState snapshot(Context c,AppPreferences.WidgetPageInputs inputs){
        migrateRemoteGroup(c);
        SharedPreferences p=prefs(c);
        java.util.List<AppPreferences.WidgetPage> pages=inputs.pages();
        int[] full=new int[pages.size()];
        for(int i=0;i<full.length;i++)full[i]=pages.get(i).id;
        ArrayList<Integer> order=new ArrayList<>();
        for(int id:WidgetPageGroups.order(p.getString("order","")))order.add(id);
        for(int id:full)if(!order.contains(id))order.add(id);
        Set<String> hidden=p.getStringSet("hidden",java.util.Collections.emptySet());
        return new WidgetNavigationState(p.getBoolean("independent",false),full,inputs.enabledIds(pages),
                order.stream().mapToInt(Integer::intValue).toArray(),Arrays.stream(WidgetPages.defaultOrder()).filter(id->hidden.contains(""+id)).sorted().toArray());
    }
    static synchronized boolean apply(Context c,String expected,int action,int page,int[] desired){
        WidgetNavigationState state=snapshot(c);
        if(!state.wire().equals(expected))return false;
        if(action==WidgetNavigationState.SWITCH){prefs(c).edit().putBoolean("independent",!state.independent).apply();return true;}
        if(action==WidgetNavigationState.RESET){
            if(!state.independent)return AppPreferences.resetWidgetPageOrder(c,state.enabled);
            saveOrder(c,WidgetPages.defaultOrder());return true;
        }
        if(action==WidgetNavigationState.REORDER){
            if(!state.independent)return AppPreferences.applyWidgetShortcutOrder(c,state.enabled,desired);
            int[] merged=WidgetShortcutOrder.merge(state.shortcuts,state.buttons(),desired);
            if(merged==null)return false;saveOrder(c,merged);return true;
        }
        page=WidgetPages.deckPage(page);if(page<0)return false;
        if(action==WidgetNavigationState.SET_PREFERRED){
            if(!WidgetNavigationState.contains(state.enabled,page))return false;
            AppPreferences.WidgetPage target=AppPreferences.WidgetPage.fromId(page);
            if(target==null)return false;
            if(AppPreferences.getPreferredHomeWidget(c)==target)return true;
            AppPreferences.setPreferredHomeWidget(c,target);
            ControlOverlayService.refreshHomeButtonPolicy(c);
            return AppPreferences.getPreferredHomeWidget(c)==target;
        }
        if(action==WidgetNavigationState.HIDE_PAGE||action==WidgetNavigationState.SHOW_PAGE){
            boolean showing=action==WidgetNavigationState.SHOW_PAGE;
            if(!AppPreferences.setWidgetPageEnabled(c,AppPreferences.WidgetPage.fromId(page),showing))return false;
            if(showing)setHidden(c,page,false);return true;
        }
        if(page==WidgetPages.SHORTCUTS)return false;
        if(!state.independent)return false;
        if(action==WidgetNavigationState.HIDE_SHORTCUT||action==WidgetNavigationState.SHOW_SHORTCUT){
            if(!WidgetNavigationState.contains(state.enabled,page))return false;
            setHidden(c,page,action==WidgetNavigationState.HIDE_SHORTCUT);return true;
        }
        return false;
    }
    static boolean moveShortcut(Context c, String expected, int page, int direction) {
        return (direction == -1 || direction == 1) && swapShortcut(c, expected, page, direction);
    }

    /** Swap two displayed shortcuts, leaving every other slot, including the Shortcuts page, in place. */
    static synchronized boolean swapShortcut(Context c, String expected, int page, int offset) {
        WidgetNavigationState state = snapshot(c);
        page = WidgetPages.deckPage(page);
        if (!state.independent || !state.wire().equals(expected) || page == WidgetPages.SHORTCUTS) return false;
        int[] displayed = Arrays.stream(state.shortcuts).filter(id -> id != WidgetPages.SHORTCUTS).toArray();
        int from = WidgetShortcutOrder.indexOf(displayed, page);
        if (from < 0 || offset == 0 || offset < -from || offset >= displayed.length - from) return false;
        int other = displayed[from + offset];
        int[] next = state.shortcuts.clone();
        next[WidgetShortcutOrder.indexOf(state.shortcuts, page)] = other;
        next[WidgetShortcutOrder.indexOf(state.shortcuts, other)] = page;
        saveOrder(c, next);
        return true;
    }
    private static void setHidden(Context c,int page,boolean hide){
        Set<String> hidden=new HashSet<>(prefs(c).getStringSet("hidden",java.util.Collections.emptySet()));
        if(hide)hidden.add(""+page);else hidden.remove(""+page);prefs(c).edit().putStringSet("hidden",hidden).apply();
    }
    private static void saveOrder(Context c,int[] ids){
        prefs(c).edit().putString("order",WidgetPageGroups.encode(ids)).apply();
    }
    static boolean resetPageOrder(Context c) {
        return AppPreferences.clearWidgetPageOrder(c);
    }
    static boolean showAllPages(Context c) {
        AppPreferences.getWidgetPageOrder(c);
        return c.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE).edit()
                .remove("hidden_widget_pages").putBoolean("android_widget_page_enabled", true)
                .putBoolean("time_tools_enabled", true).putBoolean(AppPreferences.CAMERA_PAGE_ENABLED, true)
                .putBoolean(AppPreferences.WALLPAPER_PAGE_ENABLED, true).commit();
    }
    static synchronized boolean resetShortcutOrder(Context c) {
        if (!snapshot(c).independent) return false;
        StringBuilder order = new StringBuilder();
        for (int id : WidgetPages.defaultOrder()) {
            if (order.length() > 0) order.append(',');
            order.append(id);
        }
        return prefs(c).edit().putString("order", order.toString()).commit();
    }
    static synchronized boolean showAllShortcuts(Context c) {
        WidgetNavigationState state = snapshot(c);
        if (!state.independent) return false;
        Set<String> hidden = new HashSet<>(prefs(c).getStringSet("hidden", java.util.Collections.emptySet()));
        for (int id : state.enabled) hidden.remove(Integer.toString(id));
        return prefs(c).edit().putStringSet("hidden", hidden).commit();
    }
    /** Reset page order would change nothing: no saved order, or the saved order is the default. */
    static boolean pageOrderIsDefault(Context c) {
        if (!c.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE).contains("widget_page_order")) return true;
        int[] ids = AppPreferences.getWidgetPageOrder(c).stream().mapToInt(page -> page.id).toArray();
        return Arrays.equals(ids, WidgetPages.defaultOrder());
    }
    /** Show all pages would change nothing: every page is already visible. */
    static boolean allPagesShown(Context c) {
        for (AppPreferences.WidgetPage page : AppPreferences.WidgetPage.deckValues())
            if (!AppPreferences.isWidgetPageEnabled(c, page)) return false;
        return true;
    }
    static boolean shortcutOrderIsDefault(WidgetNavigationState state) {
        return Arrays.equals(state.shortcuts, WidgetPages.defaultOrder());
    }
    /** Show all shortcuts only reveals buttons for enabled pages, so only those count. */
    static boolean allShortcutsShown(WidgetNavigationState state) {
        for (int id : state.enabled) if (WidgetNavigationState.contains(state.hidden, id)) return false;
        return true;
    }
    private WidgetNavigationSettings(){}
}
