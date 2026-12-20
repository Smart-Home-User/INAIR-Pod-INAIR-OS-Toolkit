package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/** Durable reminder written before the privileged package-state request is dispatched. */
final class WidgetRefreshRecovery {
    private static final String FILE = "widget_refresh_recovery";
    private static final String PACKAGE = "pending_package";
    private static final String LABEL = "pending_label";

    static final class Pending {
        final String packageName, label;
        Pending(String packageName, String label) { this.packageName=packageName;this.label=label; }
    }
    private WidgetRefreshRecovery() { }

    static Pending pending(Context context) {
        SharedPreferences prefs=context.getSharedPreferences(FILE,Context.MODE_PRIVATE);
        String pkg=prefs.getString(PACKAGE,"");
        if(!WidgetProviderRefresh.validPackage(pkg))return null;
        String label=prefs.getString(LABEL,pkg);
        return new Pending(pkg,label==null||label.isEmpty()?pkg:label);
    }
    static boolean record(Context context,String pkg,String label) {
        if(!WidgetProviderRefresh.validPackage(pkg)||pending(context)!=null)return false;
        return context.getSharedPreferences(FILE,Context.MODE_PRIVATE).edit()
                .putString(PACKAGE,pkg).putString(LABEL,label).commit();
    }
    static boolean safeTerminal(String result) {
        return "refreshed".equals(result) || "already_registered".equals(result)
                || "invalid".equals(result) || "protected".equals(result)
                || "changed_state".equals(result) || "not_widget".equals(result)
                || "unavailable".equals(result) || "busy".equals(result)
                || "unauthorized".equals(result);
    }
    static void clear(Context context,String pkg) {
        Pending pending=pending(context);
        if(pending!=null&&pending.packageName.equals(pkg))
            context.getSharedPreferences(FILE,Context.MODE_PRIVATE).edit().clear().commit();
    }
}
