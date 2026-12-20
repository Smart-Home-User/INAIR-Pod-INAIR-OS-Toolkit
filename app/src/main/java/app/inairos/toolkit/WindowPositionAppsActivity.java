package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ordinary-app settings for new-window position. Saving never starts a backend or moves an open window. */
public final class WindowPositionAppsActivity extends ToolkitActivity {
    record App(String packageName, String label, Drawable icon, boolean excluded) {}
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String,Integer> draft = new LinkedHashMap<>();
    private WindowPositionAppsView content;
    private final Map<String,Integer> savedRules=new LinkedHashMap<>();
    private boolean saving;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        draft.putAll(WindowPositionSettings.load(this));
        savedRules.putAll(draft);
        if (state != null && state.containsKey("draft")) {
            try { draft.clear(); draft.putAll(WindowPositionRules.decode(new java.util.HashSet<>(state.getStringArrayList("draft")))); }
            catch (RuntimeException malformed) { draft.clear(); draft.putAll(WindowPositionSettings.load(this)); }
        }
        getWindow().setStatusBarColor(PodUi.BG); getWindow().setNavigationBarColor(PodUi.BG);
        SearchImeSupport.resizeActivity(getWindow());
        content = new WindowPositionAppsView(this, new WindowPositionAppsView.Actions() {
            public void back() { onBackPressed(); }
            public void save() { saveRules(); }
            public void change(String pkg, int rule) {
                if (saving || WindowPositionRules.excluded(pkg) || !WindowPositionRules.packageName(pkg)) return;
                if (rule==WindowPositionRules.DEFAULT) draft.remove(pkg);
                else if (WindowPositionRules.validRule(rule)) draft.put(pkg,rule);
                content.setRules(draft);
                syncDirty();
            }
            public void clearRules() {
                if (saving || draft.isEmpty()) return;
                ToolkitDialog.builder(WindowPositionAppsActivity.this)
                        .setTitle("Clear window position rules?")
                        .setMessage("Remove all window position rules? Apps go back to INAIR's default. "
                                + "Windows that are already open stay where they are. Save to apply.")
                        .setPositiveButton("Clear rules", (dialog, which) -> {
                            if (saving) return;
                            draft.clear();
                            content.setRules(draft);
                            syncDirty();
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        content.setRules(draft);
        content.restoreUiState(state);
        if (state == null) content.presetQuery(getIntent().getStringExtra(AppDrawerActivity.EXTRA_APP_SEARCH));
        syncDirty();
        setContentView(content);
        PodUi.immersive(getWindow().getDecorView());
        worker.execute(() -> {
            List<App> apps = new ArrayList<>();
            boolean failed = false;
            try {
                PackageManager pm = getPackageManager();
                Map<String,App> unique = new LinkedHashMap<>();
                for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)) {
                    if (info.activityInfo==null) continue;
                    String pkg=info.activityInfo.packageName;
                    if (!WindowPositionRules.packageName(pkg)) continue;
                    // Icons load later, row by row, so the list appears without waiting for them.
                    unique.putIfAbsent(pkg,new App(pkg,String.valueOf(info.loadLabel(pm)),
                            null,WindowPositionRules.excluded(pkg)));
                }
                apps.addAll(unique.values());
                apps.sort((a,b)->a.label().compareToIgnoreCase(b.label()));
            } catch (RuntimeException unavailable) { failed=true; }
            final boolean error=failed;
            runOnUiThread(() -> { if (!isFinishing()&&!isDestroyed()) content.setApps(apps,error); });
        });
    }
    private void saveRules() {
        if (saving) return;
        saving=true; content.setSaving(true);
        Map<String,Integer> saved = new LinkedHashMap<>(draft);
        worker.execute(() -> {
            boolean ok;
            try { ok=WindowPositionSettings.save(this,saved); } catch (RuntimeException invalid) { ok=false; }
            final boolean success=ok;
            runOnUiThread(() -> {
                if (success) { savedRules.clear();savedRules.putAll(saved);WindowPositionSettings.push(this); }
                if (isFinishing()||isDestroyed()) return;
                saving=false; content.setSaving(false); syncDirty();
                Toast.makeText(this,success?"Window position rules saved. They apply to app windows you open next.":"Could not save window position rules.",Toast.LENGTH_LONG).show();
                // Keep the rule list open so another app can be edited without
                // navigating back through Settings after every save.
            });
        });
    }
    @Override protected boolean hasUnsavedChanges(){return !draft.equals(savedRules);}
    // The Unsaved changes prompt offers Save.
    @Override protected boolean canSaveFromPrompt(){return !saving;}
    @Override protected boolean saveFromPrompt(){saveRules();return true;}
    private void syncDirty(){if(content!=null)content.setDirty(hasUnsavedChanges());}
    @Override protected boolean navigationBusy(){return saving;}

    @Override protected void onPause() {
        if (content != null) content.closeMenus();
        super.onPause();
    }
    @Override public void onBackPressed() {
        if (content != null && content.closeMenus()) return;
        super.onBackPressed();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putStringArrayList("draft",new ArrayList<>(WindowPositionRules.encode(draft)));
        if(content!=null)content.saveUiState(out);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() { worker.shutdown(); if (content != null) content.closeIcons(); super.onDestroy(); }
}
