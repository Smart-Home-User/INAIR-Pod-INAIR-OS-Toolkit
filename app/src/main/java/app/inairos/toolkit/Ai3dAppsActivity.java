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

/** Ordinary-app settings. Saving never starts a backend or changes an open window. */
public final class Ai3dAppsActivity extends ToolkitActivity {
    record App(String packageName, String label, Drawable icon, boolean excluded) {}
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String,Integer> draft = new LinkedHashMap<>();
    private Ai3dAppsView content;
    private int draftWindowScope;
    private final Map<String,Integer> savedRules=new LinkedHashMap<>();
    private int savedWindowScope;
    private boolean saving;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        draft.putAll(Ai3dSettings.load(this));
        draftWindowScope = Ai3dSettings.loadWindowScope(this);
        savedRules.putAll(draft);savedWindowScope=draftWindowScope;
        if (state != null && state.containsKey("draft")) {
            try { draft.clear(); draft.putAll(Ai3dRules.decode(new java.util.HashSet<>(state.getStringArrayList("draft")))); }
            catch (RuntimeException malformed) { draft.clear(); draft.putAll(Ai3dSettings.load(this)); }
        }
        if (state != null && Ai3dWindowScope.valid(state.getInt("draft_window_scope", -1)))
            draftWindowScope = state.getInt("draft_window_scope");
        getWindow().setStatusBarColor(PodUi.BG); getWindow().setNavigationBarColor(PodUi.BG);
        SearchImeSupport.resizeActivity(getWindow());
        content = new Ai3dAppsView(this, new Ai3dAppsView.Actions() {
            public void back() { onBackPressed(); }
            public void save() { saveRules(); }
            public void changeScope(int scope) {
                if (saving || !Ai3dWindowScope.valid(scope)) return;
                draftWindowScope = scope;
                content.setScope(scope);
                syncDirty();
            }
            public void change(String pkg, int rule) {
                if (saving || Ai3dRules.excluded(pkg) || !Ai3dRules.packageName(pkg)) return;
                if (rule==Ai3dRules.UNCHANGED) draft.remove(pkg);
                else if (rule==Ai3dRules.ENABLE || rule==Ai3dRules.DISABLE) draft.put(pkg,rule);
                content.setRules(draft);
                syncDirty();
            }
            public void clearRules() {
                if (saving || draft.isEmpty()) return;
                ToolkitDialog.builder(Ai3dAppsActivity.this)
                        .setTitle("Clear AI 3D app rules?")
                        .setMessage("Remove all per-app automatic AI 3D rules? Apps will be Unchanged. "
                                + "The window-mode setting stays the same, and currently open apps "
                                + "will not be switched off. Save to apply.")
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
        content.setScope(draftWindowScope);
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
                    if (!Ai3dRules.packageName(pkg)) continue;
                    // Icons load later, row by row, so the list appears without waiting for them.
                    unique.putIfAbsent(pkg,new App(pkg,String.valueOf(info.loadLabel(pm)),
                            null,Ai3dRules.excluded(pkg)));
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
        int savedScope = draftWindowScope;
        worker.execute(() -> {
            boolean ok;
            try { ok=Ai3dSettings.save(this,saved); } catch (RuntimeException invalid) { ok=false; }
            final boolean success=ok;
            runOnUiThread(() -> {
                if (success) { savedRules.clear();savedRules.putAll(saved);savedWindowScope=savedScope;Ai3dSettings.push(this); }
                if (isFinishing()||isDestroyed()) return;
                saving=false; content.setSaving(false); syncDirty();
                Toast.makeText(this,success?"AI 3D rules saved. Open or return to an app to apply them.":"Could not save AI 3D rules.",Toast.LENGTH_LONG).show();
                // Keep the rule list open so another app can be edited without
                // navigating back through Settings after every save.
            });
        });
    }
    @Override protected boolean hasUnsavedChanges(){return draftWindowScope!=savedWindowScope||!draft.equals(savedRules);}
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
        out.putStringArrayList("draft",new ArrayList<>(Ai3dRules.encode(draft)));
        out.putInt("draft_window_scope",draftWindowScope);
        if(content!=null)content.saveUiState(out);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() { worker.shutdown(); if (content != null) content.closeIcons(); super.onDestroy(); }
}
