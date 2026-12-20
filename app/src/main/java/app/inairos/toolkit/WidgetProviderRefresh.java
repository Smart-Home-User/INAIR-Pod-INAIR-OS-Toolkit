package app.inairos.toolkit;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** One selected app's provider-registry nudge; never cycles packages on catalogue open. */
final class WidgetProviderRefresh {
    private WidgetProviderRefresh() { }

    static boolean validPackage(String name) {
        return name != null && name.length() >= 3 && name.length() <= 180
                && name.indexOf('.') > 0 && name.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
                && !"app.inairos.toolkit".equals(name);
    }

    static boolean declaredWidget(PackageManager manager, String pkg) {
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(pkg);
        List<ResolveInfo> receivers = manager.queryBroadcastReceivers(intent, PackageManager.GET_META_DATA);
        if (receivers == null) return false;
        for (ResolveInfo receiver : receivers) {
            if (receiver.activityInfo == null || !pkg.equals(receiver.activityInfo.packageName)
                    || receiver.activityInfo.metaData == null) continue;
            if (receiver.activityInfo.metaData.getInt(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER, 0) > 0)
                return true;
        }
        return false;
    }

    static boolean registered(Context context, String pkg) {
        List<AppWidgetProviderInfo> providers = AppWidgetManager.getInstance(context).getInstalledProviders();
        if (providers == null) return false;
        for (AppWidgetProviderInfo info : providers)
            if (info.provider != null && pkg.equals(info.provider.getPackageName())) return true;
        return false;
    }

    static String refresh(Context context, String pkg, int userId) {
        if (context == null || userId != 0 || !validPackage(pkg)) return "invalid";
        PackageManager manager = context.getPackageManager();
        try {
            ApplicationInfo app = manager.getApplicationInfo(pkg, 0);
            if (!app.enabled || app.uid < 10000 || (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0)
                return "protected";
            if (manager.getApplicationEnabledSetting(pkg) != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                return "changed_state";
            if (!declaredWidget(manager, pkg)) return "not_widget";
            if (registered(context, pkg)) return "already_registered";
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return "unavailable";
        }

        String outcome = "unknown";
        boolean interrupted = false;
        try {
            if (runPm("enable", pkg, userId)
                    && manager.getApplicationEnabledSetting(pkg) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                outcome = "refreshed";
        } catch (IOException | RuntimeException failure) {
            outcome = "unknown";
        } catch (InterruptedException failure) {
            interrupted = true;
            outcome = "unknown";
        } finally {
            boolean reinterrupt = Thread.interrupted() | interrupted;
            try {
                int current = manager.getApplicationEnabledSetting(pkg);
                // An enable command may time out after PackageManager has accepted it.
                for(int i=0;i<4 && current==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        && !"refreshed".equals(outcome);i++) {
                    Thread.sleep(250);
                    current=manager.getApplicationEnabledSetting(pkg);
                }
                if (current == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    if (!runPm("default-state", pkg, userId)
                            || manager.getApplicationEnabledSetting(pkg) != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                        outcome = "restore_needed";
                } else if (current == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                    if (!"refreshed".equals(outcome)) outcome = "unknown";
                } else {
                    // A different actor changed this app while we ran; do not overwrite that choice.
                    outcome = "changed_state";
                }
            } catch (IOException | RuntimeException failure) {
                outcome = "restore_needed";
            } catch (InterruptedException failure) {
                reinterrupt = true;
                outcome = "restore_needed";
            } finally {
                if(reinterrupt)Thread.currentThread().interrupt();
            }
        }
        return outcome;
    }

    /** Only called after a persisted pending marker and a separate user confirmation. */
    static String restore(Context context, String pkg, int userId) {
        if (context == null || userId != 0 || !validPackage(pkg)) return "invalid";
        PackageManager manager=context.getPackageManager();
        try {
            ApplicationInfo app=manager.getApplicationInfo(pkg,0);
            if(app.uid<10000||(app.flags&ApplicationInfo.FLAG_SYSTEM)!=0)return "protected";
            int state=manager.getApplicationEnabledSetting(pkg);
            if(state==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)return "already_default";
            if(state!=PackageManager.COMPONENT_ENABLED_STATE_ENABLED)return "changed_state";
            if(!runPm("default-state",pkg,userId))return "restore_needed";
            return manager.getApplicationEnabledSetting(pkg)==PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                    ? "restored":"restore_needed";
        }catch(PackageManager.NameNotFoundException removed){return "not_installed";}
        catch(IOException|RuntimeException unavailable){return "unavailable";}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();return "restore_needed";}
    }

    private static boolean runPm(String action, String pkg, int userId)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder("/system/bin/cmd", "package", action, "--user",
                Integer.toString(userId), pkg).redirectErrorStream(true)
                .redirectOutput(new java.io.File("/dev/null")).start();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) return false;
            return process.exitValue() == 0;
        } finally {
            process.destroyForcibly();
            try { process.getInputStream().close(); } catch (IOException ignored) { }
            try { process.getErrorStream().close(); } catch (IOException ignored) { }
            try { process.getOutputStream().close(); } catch (IOException ignored) { }
        }
    }
}
