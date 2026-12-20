package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.Button;

/** Shared entry point: visible in Settings and Root controls, without requesting root. */
final class RootBootHelperControls {
    private RootBootHelperControls() {}

    static boolean savedOff(Context context) {
        return RootBootHelperSettings.hasChoice(context) && !RootBootHelperSettings.enabled(context);
    }

    static String summary(Context context, boolean rootReady) {
        if (savedOff(context)) {
            return "Off · your choice is saved";
        }
        if (AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT) {
            return "Requires Direct Root · not available through Shizuku alone";
        }
        if (!AppPreferences.isStartOnBootEnabled(context)) return "Paused · Start on boot is off";
        if (!rootReady) return "Waiting for Direct Root access";
        return RootBootHelperSettings.enabled(context) ? "Enabled · Root required · opens Pod widgets without an external display"
                : "Automatic setup after root connection";
    }

    static void show(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        PrivilegeBridge privilege = PrivilegeBridge.get(activity);
        BootRecoveryView panel=new BootRecoveryView(activity);
        panel.scroll.setMaximumHeight(Math.max(1,activity.getResources().getDisplayMetrics().heightPixels-PodUi.dp(activity,160)));
        AlertDialog dialog=new AlertDialog.Builder(activity).create();dialog.setView(panel,0,0,0,0);
        panel.close.setOnClickListener(v->dialog.dismiss());panel.help.setOnClickListener(v->showHelp(activity));
        String[] status = {"checking"};
        boolean[] busy = {false};
        Object[] checkedConnection = {null};
        int[] requestGeneration = {0};
        Runnable[] refresh = new Runnable[1];
        java.util.function.BiConsumer<Integer, String> complete = (request, answer) -> {
            if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
            if (request != requestGeneration[0]) return;
            status[0] = answer;
            busy[0] = false;
            refresh[0].run();
        };
        refresh[0] = () -> {
            if (!dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
            boolean root = privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT);
            Object connection = root ? privilege.getConnectionIdentity() : null;
            if (!busy[0] && connection != checkedConnection[0]) {
                checkedConnection[0] = connection;
                status[0] = root ? "checking" : "root_required";
                if (root) {
                    int request = ++requestGeneration[0];
                    privilege.rootBootHelperStatus(answer -> complete.accept(request, answer));
                }
            }
            boolean installed = "installed".equals(status[0]) || "disabled".equals(status[0]);
            String detail = switch (status[0]) {
                case "installed" -> RootBootHelperSettings.enabled(activity)
                        ? "Startup helper installed." : "Installed, but turned off.";
                case "disabled" -> "Startup file is disabled. Enable to repair it.";
                case "missing", "removed" -> "Startup helper is not installed.";
                case "disabled_local" -> "Turned off. Any installed helper is inactive; reconnect Direct Root to remove its file.";
                case "checking" -> "Checking startup helper…";
                case "root_required" -> "Choose Root on the main page and allow access. Opening this setting does not request root.";
                case "unsupported" -> "A supported Magisk startup folder was not found. Nothing was installed.";
                case "conflict" -> "A different file uses the helper's name. Toolkit will not overwrite or remove it.";
                case "settings_failed" -> "The setting changed or could not be saved. Check the current Root connection and retry.";
                default -> "Could not confirm the helper. Reconnect Direct Root and retry.";
            };
            panel.status.setText(RootBootPresentation.heading(summary(activity,root),status[0],root));
            panel.status.setTextColor(root&&("conflict".equals(status[0])||"unsupported".equals(status[0]))?PodUi.WARNING:PodUi.TEXT);
            panel.detail.setText(root?detail:RootBootPresentation.visibleDetail(status[0],RootBootHelperSettings.enabled(activity),false));
            Button enable = panel.enable;
            enable.setText(busy[0] ? "Working…" : installed ? "Enable / update" : "Enable");
            enable.setEnabled(root && !busy[0] && !privilege.isRootBootMutationBusy() && !"checking".equals(status[0])
                    && !"unsupported".equals(status[0]) && !"conflict".equals(status[0]));
            Button off = panel.off;
            boolean automatic = !RootBootHelperSettings.hasChoice(activity);
            off.setText(automatic || RootBootHelperSettings.enabled(activity) ? "Turn off" : "Remove helper");
            off.setEnabled(!busy[0] && !privilege.isRootBootMutationBusy() && (automatic || RootBootHelperSettings.enabled(activity) || root && installed));
        };
        Runnable stateListener = () -> activity.runOnUiThread(refresh[0]);
        dialog.setOnShowListener(ignored -> {
            panel.enable.setOnClickListener(view -> {
                busy[0] = true;
                int request = ++requestGeneration[0];
                refresh[0].run();
                privilege.configureRootBootHelper(true, answer -> complete.accept(request, answer));
            });
            panel.off.setOnClickListener(view -> {
                busy[0] = true;
                int request = ++requestGeneration[0];
                refresh[0].run();
                privilege.configureRootBootHelper(false, answer -> complete.accept(request, answer));
            });
            privilege.addStateListener(stateListener);
            if (!privilege.isModeReady(AppPreferences.PrivilegeMode.ROOT)) status[0] = "root_required";
            refresh[0].run();
        });
        showOwned(activity,dialog,()->privilege.removeStateListener(stateListener));
        ShizukuControlsView.sizeWindow(dialog,true);
    }
    private static void showOwned(Activity activity,AlertDialog dialog,Runnable cleanup){
        android.app.Application.ActivityLifecycleCallbacks ownerLifecycle =
                new android.app.Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityDestroyed(Activity owner) {
                if (owner == activity) dialog.dismiss();
            }
            @Override public void onActivityCreated(Activity owner, android.os.Bundle state) {}
            @Override public void onActivityStarted(Activity owner) {}
            @Override public void onActivityResumed(Activity owner) {}
            @Override public void onActivityPaused(Activity owner) {}
            @Override public void onActivityStopped(Activity owner) {}
            @Override public void onActivitySaveInstanceState(Activity owner, android.os.Bundle state) {}
        };
        dialog.setOnDismissListener(ignored -> {
            cleanup.run();
            activity.getApplication().unregisterActivityLifecycleCallbacks(ownerLifecycle);
        });
        activity.getApplication().registerActivityLifecycleCallbacks(ownerLifecycle);
        try { dialog.show(); }
        catch (RuntimeException failure) {
            cleanup.run();
            activity.getApplication().unregisterActivityLifecycleCallbacks(ownerLifecycle);
            throw failure;
        }
    }
    static void showHelp(Activity activity){
        if(activity.isFinishing()||activity.isDestroyed())return;
        android.widget.LinearLayout content=new android.widget.LinearLayout(activity);content.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad=PodUi.dp(activity,20);content.setPadding(pad,pad,pad,pad);
        android.widget.TextView text=PodUi.readingText(activity,"",14,ToolkitDialog.MESSAGE);text.setText(HelpText.of(activity,RootBootPresentation.HELP));content.addView(text);
        ToolkitScrollView scroll=new ToolkitScrollView(activity);scroll.setAdaptiveRailGutter(true);scroll.setPalette(PodUi.SURFACE,PodUi.BORDER,PodUi.BLUE);
        scroll.setMaximumHeight(Math.max(1,activity.getResources().getDisplayMetrics().heightPixels-PodUi.dp(activity,160)));scroll.addView(content);
        AlertDialog help=ToolkitDialog.builder(activity).setTitle("About the root startup script").setView(scroll).setPositiveButton("Close",null).create();
        showOwned(activity,help,()->{});
        ShizukuControlsView.sizeWindow(help,false);
    }
}
