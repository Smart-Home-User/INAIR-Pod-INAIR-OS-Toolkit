package app.inairos.toolkit;

import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
import java.util.*;

/** External-display setup. The Pod page stays read-only until launch safety is validated. */
public final class AndroidWidgetSettingsActivity extends ToolkitActivity {
    static final String RELOAD_NOTE="Reload refreshes the widget without restarting its app or losing its setup. If it keeps loading, finish setup in the widget's own app.";
    private AndroidWidgetStore store;
    private LinearLayout content;
    private int pending = -1;
    private String selectionNotice = "";
    private boolean resizing;
    private android.app.Dialog helpDialog;
    private AndroidWidgetPicker widgetPicker;
    private AlertDialog refreshConfirmation;
    private boolean refreshingMissing;
    // App-state recovery can supersede a scan without pausing this screen.
    private int pendingCatalogue = -1;
    private volatile int refreshGeneration;
    private WidgetEditorLayout editorLayout;
    private ExternalDisplayMonitor displayMonitor;
    private TextView compatibility;
    private Button layoutSizeButton, resetLayoutButton;
    private boolean active, checking;
    private long automaticRequest;
    private int checkGeneration;
    // An app Toolkit opened so its widget can load. INAIR blocks widget broadcasts to
    // apps that aren't running, so the add (or, for a widget stuck loading, the re-add that keeps
    // its layout) runs only once the app's process is running.
    private static final long APP_WAIT_LIMIT_MS = 10 * 60_000L, APP_NOT_RUNNING_LIMIT_MS = 45_000L,
            APP_SETTLE_MS = 1_200L, APP_UNKNOWN_GRACE_MS = 4_000L, APP_POLL_MS = 600L;
    private String waitPackage, waitProvider, waitLabel;
    private boolean waitRepair, builtStuck;
    /** The stuck widget a repair is for; a re-add only replaces that same widget (-1: plain add). */
    private int waitOriginalId = -1, pendingReplacesId = -1;
    private long waitStarted, waitRunningSince, waitNotRunningSince;
    private int waitGeneration, waitToken, addCheckGeneration;
    private AlertDialog openFirstDialog;
    private final Runnable waitPoll = this::pollAppWait;
    private final Runnable loadingWatch = this::watchLoading;
    private final android.os.Handler checks = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable checkProvider = this::checkCompatibility;
    private void checkCompatibility() {
        AppWidgetProviderInfo provider = store.info();
        if (!active || checking || provider == null) return;
        checking = true;
        int generation = ++checkGeneration, widgetId = store.id();
        if (compatibility != null) compatibility.setText("Checking recent INAIR restrictions…");
        PrivilegeBridge.get(this).checkWidgetProvider(provider.provider.getPackageName(),
                System.currentTimeMillis()-120000, result -> {
                    if (!active || generation != checkGeneration || widgetId != store.id()) return;
                    checking = false; store.recordCheck(result);
                    if (compatibility != null) {
                        compatibility.setText(store.compatibility());
                        compatibility.setTextColor("blocked".equals(result) ? PodUi.WARNING : PodUi.SECONDARY);
                    }
                });
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        automaticRequest=getIntent().getLongExtra(WidgetSetupPolicy.EXTRA,0);
        android.view.Display destination=getWindowManager().getDefaultDisplay(); // Activity-owned display; API-29 compatible.
        if(automaticRequest!=0&&(WidgetSetupHandoff.token(this)!=automaticRequest||!WidgetSetupHandoff.attempted(this)||WidgetSetupHandoff.confirmWait(this)<=0
                ||destination==null||!WidgetSetupPolicy.destination(destination.getDisplayId(),destination.getName()))){finish();return;}
        store = AndroidWidgetStore.get(this);
        displayMonitor = new ExternalDisplayMonitor(this, connected -> {
            if (!connected) { message("Connect a display to continue widget setup"); finish(); }
        });
        if (!displayMonitor.start()) { message("Connect a display for widget setup"); finish(); return; }
        if (state != null) {
            pending = state.getInt("pending", -1); resizing = state.getBoolean("resizing");
            pendingReplacesId = state.getInt("pendingReplacesId", -1);
            waitOriginalId = state.getInt("waitOriginalId", -1);
            waitPackage = state.getString("waitPackage"); waitProvider = state.getString("waitProvider");
            waitLabel = state.getString("waitLabel"); waitRepair = state.getBoolean("waitRepair");
            waitStarted = state.getLong("waitStarted");
            if (waitPackage == null || waitProvider == null || waitLabel == null) clearAppWait();
        }
        if(automaticRequest==0)WidgetSetupHandoff.clear(this);
        build();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("pending", pending);
        state.putBoolean("resizing", resizing);
        state.putInt("pendingReplacesId", pendingReplacesId);
        if (waitPackage != null) {
            state.putString("waitPackage", waitPackage); state.putString("waitProvider", waitProvider);
            state.putString("waitLabel", waitLabel); state.putBoolean("waitRepair", waitRepair);
            state.putLong("waitStarted", waitStarted); state.putInt("waitOriginalId", waitOriginalId);
        }
        super.onSaveInstanceState(state);
    }
    @Override protected void onResume() {
        super.onResume(); if (isFinishing()) return;
        if(automaticRequest!=0){
            if(WidgetSetupHandoff.token(this)!=automaticRequest||WidgetSetupHandoff.confirmWait(this)<=0
                    ||!ExternalDisplayMonitor.isExternalOrMiracastActive(this)){finish();return;}
            WidgetSetupHandoff.clear(this);
            getIntent().removeExtra(WidgetSetupPolicy.EXTRA); // Window-mode recreation must remain a normal editor visit.
            android.util.Log.i("INAIRWidgetSetup","Android Widget setup opened automatically on validated XR app window");
            automaticRequest=0;
        }
        store.visible("setup", true);
        store.recordCheck("unverified");
        active = true;
        build();
        checks.postDelayed(checkProvider, 4000);
        if (waitPackage != null) {
            // Time away from this page doesn't count against the app.
            waitRunningSince = 0; waitNotRunningSince = 0;
            checks.removeCallbacks(waitPoll); checks.post(waitPoll);
        }
        PodUi.immersive(getWindow().getDecorView());
    }
    @Override protected void onPause() {
        if (refreshingMissing) selectionNotice = "Widget setup was interrupted. Check the app-state reminder before trying another widget.";
        if(widgetPicker!=null)widgetPicker.dismiss();
        if(refreshConfirmation!=null)refreshConfirmation.dismiss();
        if(helpDialog!=null)helpDialog.dismiss();
        if(openFirstDialog!=null)openFirstDialog.dismiss();
        active = false; checking = false; pendingCatalogue = -1; refreshingMissing = false;
        checkGeneration++; refreshGeneration++; waitGeneration++; addCheckGeneration++;
        checks.removeCallbacks(checkProvider);
        checks.removeCallbacks(waitPoll); checks.removeCallbacks(loadingWatch);
        if (store != null) { store.releaseSetupView(); store.visible("setup", false); }
        super.onPause();
    }
    @Override protected void onDestroy() {
        if(widgetPicker!=null)widgetPicker.dismiss();
        if(refreshConfirmation!=null)refreshConfirmation.dismiss();
        if(openFirstDialog!=null)openFirstDialog.dismiss();
        if (displayMonitor != null) displayMonitor.stop();
        if (isFinishing()) discardPending();
        super.onDestroy();
    }
    // A screen can outlive its widget. Keep only its ID in callbacks and recheck at use.
    private AppWidgetProviderInfo currentProvider(int widgetId) {
        AppWidgetProviderInfo current = widgetId == store.id() ? store.info() : null;
        if (current == null) {
            if (helpDialog != null) helpDialog.dismiss();
            build();
            message("Widget changed or unavailable. Check the current selection.");
        }
        return current;
    }
    private void build() {
        layoutSizeButton = null; resetLayoutButton = null;
        int[] savedScroll=editorLayout==null?new int[]{0,0}:editorLayout.scrollPositions();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this); back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView headerTitle=PodUi.readingText(this, "Android Widget", 20, PodUi.TEXT);
        header.addView(headerTitle,new LinearLayout.LayoutParams(0,-2,1));
        android.view.View help=new WidgetHelpIcon(this);
        help.setOnClickListener(v->showHelp());
        root.addView(PodUi.pageHeader(this,header,back,headerTitle,
                "Choose, interact with, and resize Android widgets"),
                new LinearLayout.LayoutParams(-1,-2));
        PodUi.addFixedSectionGap(root);
        ScrollView scroll = new ToolkitScrollView(this); scroll.setFillViewport(true);
        scroll.setPadding(PodUi.dp(this,24),PodUi.dp(this,16),
                PodUi.dp(this,24),PodUi.dp(this,16));
        scroll.setClipToPadding(false);((ToolkitScrollView)scroll).setAdaptiveRailPadding(PodUi.dp(this,24));
        scroll.setVerticalScrollBarEnabled(true); scroll.setScrollbarFadingEnabled(false);
        content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        line(resizing?"Widget sizing":"Widget interaction", PodUi.TEXT);
        if(!resizing)line("Use the widget preview to interact. Select Resize for fit, scale, layout size and trimming controls.",PodUi.SECONDARY);
        WidgetRefreshRecovery.Pending pendingRefresh=WidgetRefreshRecovery.pending(this);
        if(pendingRefresh!=null&&!refreshingMissing){
            line("A widget refresh for " + pendingRefresh.label + " needs an app-state check before another refresh.",PodUi.WARNING);
            button("Check and restore app state",()->confirmWidgetRestore(pendingRefresh));
        }
        // Use one provider record throughout this build, including setup and loading help.
        int widgetId = store.id();
        AppWidgetProviderInfo provider = store.info();
        String widgetLabel = store.label(provider);
        builtStuck = store.loadingStuck(provider);
        LinearLayout modes = new LinearLayout(this);
        Button interact = modeToggle("Interact", !resizing);
        Button resize = modeToggle("Resize", resizing);
        interact.setOnClickListener(v -> { resizing = false; build(); });
        resize.setOnClickListener(v -> { resizing = widgetId == store.id(); build(); });
        resize.setEnabled(provider != null);
        LinearLayout.LayoutParams interactParams=new LinearLayout.LayoutParams(0,PodUi.dp(this,48),1);
        interactParams.setMarginEnd(PodUi.dp(this,8));modes.addView(interact,interactParams);
        modes.addView(resize, new LinearLayout.LayoutParams(0, PodUi.dp(this,48),1));
        // Title, notices and tabs; the circle; actions and hint. WidgetEditorLayout stacks these
        // in narrow windows and puts the circle in its own column on wide ones.
        LinearLayout head=new LinearLayout(this); head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.addView(PodUi.text(this,widgetLabel,16,PodUi.TEXT));
        if(!selectionNotice.isEmpty()){
            TextView notice=PodUi.readingText(this,selectionNotice,13,PodUi.WARNING);
            LinearLayout.LayoutParams noticeParams=new LinearLayout.LayoutParams(-1,-2);
            noticeParams.topMargin=PodUi.dp(this,8);head.addView(notice,noticeParams);
        }
        if(provider != null && !AndroidWidgetStore.fits(provider)){
            TextView warning=PodUi.readingText(this,"This widget requests more than 1024 dp. Toolkit caps its layout; content may be cropped or not load.",13,PodUi.WARNING);
            LinearLayout.LayoutParams warningParams=new LinearLayout.LayoutParams(-1,-2);
            warningParams.topMargin=PodUi.dp(this,8);head.addView(warning,warningParams);
        }
        addLoadingHelp(head, widgetId, provider, widgetLabel);
        LinearLayout.LayoutParams modeParams=new LinearLayout.LayoutParams(-1,PodUi.dp(this,48));modeParams.topMargin=PodUi.dp(this,12);
        head.addView(modes,modeParams);
        FrameLayout previewFrame=null;
        try {
            AndroidWidgetPodPreview preview = new AndroidWidgetPodPreview(this, store, resizing, this::widgetResized, widgetId, provider);
            // The square preview's upper-right corner lies outside its circular screen.
            previewFrame=new FrameLayout(this);
            previewFrame.setTag("android-widget-preview-frame");
            previewFrame.addView(preview,new FrameLayout.LayoutParams(-1,-2));
            previewFrame.addView(help,new FrameLayout.LayoutParams(PodUi.dp(this,44),PodUi.dp(this,44),Gravity.TOP|Gravity.END));
        } catch (RuntimeException failure) {
            previewFrame=null;
            line("This widget could not load its interactive preview. You can replace or remove it below.", PodUi.WARNING);
        }
        line(widgetId < 0 ? "No widget selected. Choose one below."
                : provider == null ? "Provider unavailable. Its app may be removed, disabled or inaccessible."
                : !store.status().isEmpty() ? store.status()
                : "Content comes from the widget app. A loading message may mean setup or provider updates are still needed.", PodUi.SECONDARY);
        if (provider != null && resizing) {
            button("Fit entire widget", () -> {
                AppWidgetProviderInfo current = currentProvider(widgetId);
                if (current == null) return;
                store.fitEntire(current);
                build();
            });
            button("Visual scale · " + store.scalePercent() + "%", () -> scaleDialog(widgetId));
            layoutSizeButton = button("Layout size · " + store.width() + " × " + store.height(), () -> sizeDialog(widgetId));
            button("Trim empty margins" + (store.hasTrim() ? " · Adjusted" : ""), () -> trimDialog(widgetId));
            if (store.hasTrim()) line("Trimmed content is centered on the Pod. Use Layout size rather than corner handles while trimming is active. Reset margins if controls or changing content disappear.", PodUi.WARNING);
            resetLayoutButton = button("Reset widget layout", () -> ToolkitDialog.builder(this)
                    .setTitle("Reset widget layout?")
                    .setMessage("This resets layout size, visual scale and trimmed margins to their defaults. Your selected widget and its setup are kept.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Reset", (d, w) -> {
                        AppWidgetProviderInfo current = currentProvider(widgetId);
                        if (current == null) return;
                        if (store.resetLayout(current)) build();
                        else message("Could not reset widget layout");
                    }).show());
            // Greyed when size, scale and margins already match what Reset would restore.
            resetLayoutButton.setEnabled(!store.layoutIsDefault(provider));
            line("Fit preserves proportions and centers the full layout inside the Pod. Use Layout size for more content space, or Visual scale to make it smaller. Small text may be difficult to read.", PodUi.SECONDARY);
        }
        LinearLayout actions=new LinearLayout(this);
        action(actions,widgetId<0?"Choose":"Replace",widgetId<0?0:1,this::picker,true,false);
        action(actions,"Configure",2,()->{
            AppWidgetProviderInfo current = currentProvider(widgetId);
            if (current == null) return;
            if (current.configure == null) { build(); return; }
            try { selectionNotice=""; store.host.startAppWidgetConfigureActivityForResult(this,widgetId,0,43,null); }
            catch(Exception failure){message("Could not reopen setup. Try the widget's own menu in Interact mode.");}
        },provider != null && provider.configure != null,false);
        action(actions,"Remove",3,()->ToolkitDialog.builder(this)
            .setMessage("Remove this widget? The app stays installed.").setNegativeButton("Cancel",null)
            .setPositiveButton("Remove",(d,w)->{
                if (widgetId != store.id()) { build(); return; }
                try { clearAppWait(); store.remove(); build(); }
                catch(RuntimeException e) { message("Could not remove widget"); }
            }).show(),widgetId>=0,true);
        LinearLayout tail=new LinearLayout(this); tail.setOrientation(LinearLayout.VERTICAL);
        tail.addView(actions,new LinearLayout.LayoutParams(-1,PodUi.dp(this,68)));
        TextView previewHint=PodUi.readingText(this,"Tap the widget preview in Interact mode to use its buttons or open setup. On the Pod it remains read-only.",13,PodUi.SECONDARY);
        LinearLayout.LayoutParams hintParams=new LinearLayout.LayoutParams(-1,-2);hintParams.topMargin=PodUi.dp(this,16);tail.addView(previewHint,hintParams);
        if (provider != null && resizing) {
            int axes = provider.resizeMode;
            line(axes == 0 ? "This widget has a fixed size. Its provider does not allow resizing."
                    : axes == AppWidgetProviderInfo.RESIZE_HORIZONTAL ? "Drag a left or right midpoint to change width. Height is fixed by the provider."
                    : axes == AppWidgetProviderInfo.RESIZE_VERTICAL ? "Drag a top or bottom midpoint to change height. Width is fixed by the provider."
                    : "Drag a midpoint to change one dimension, or a corner to change both. Size sliders are also below.", PodUi.SECONDARY);
        }
        scroll.removeView(content);
        root.removeView(scroll);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        editorLayout=new WidgetEditorLayout(this,head,previewFrame,tail,content,resizing);
        editorLayout.restoreScroll(savedScroll);
        root.addView(editorLayout,new LinearLayout.LayoutParams(-1,0,1));
        checks.removeCallbacks(loadingWatch);
        if(active&&provider!=null&&!store.hasContent())checks.postDelayed(loadingWatch,1000);
    }
    /**
     * While Toolkit waits for an opened app, a way to stop; when the selected widget
     * is stuck on its loading layout, "Open <app> to load".
     */
    private void addLoadingHelp(LinearLayout head, int widgetId, AppWidgetProviderInfo provider, String widgetLabel){
        if(waitPackage!=null){
            Button stop=PodUi.pageButton(this,"Stop waiting",false);
            stop.setContentDescription("Stop waiting for "+waitLabel);
            stop.setOnClickListener(v->{clearAppWait();selectionNotice="";build();});
            LinearLayout.LayoutParams stopParams=new LinearLayout.LayoutParams(-1,PodUi.dp(this,48));
            stopParams.topMargin=PodUi.dp(this,8);head.addView(stop,stopParams);
            return;
        }
        if(pending>=0 || provider == null || !builtStuck)return;
        String app=store.providerAppLabel(provider);
        boolean openable=launchIntent(provider.provider.getPackageName())!=null;
        TextView stuck=PodUi.readingText(this,openable
                ?widgetLabel+" is still loading. INAIR can block widget updates while "+app+" isn't running."
                :widgetLabel+" is still loading, and "+app+" has no screen Toolkit can open. Try Configure, or Replace it.",
                13,PodUi.WARNING);
        stuck.setTag("android-widget-loading-stuck");
        LinearLayout.LayoutParams stuckParams=new LinearLayout.LayoutParams(-1,-2);
        stuckParams.topMargin=PodUi.dp(this,8);head.addView(stuck,stuckParams);
        if(!openable)return;
        Button open=PodUi.button(this,"Open "+AndroidWidgetStatus.shortName(app)+" to load",true);
        open.setTag("android-widget-open-to-load");
        open.setContentDescription("Open "+app+" to load the widget");
        open.setOnClickListener(v->{AppWidgetProviderInfo info=currentProvider(widgetId);if(info!=null)startAppWait(info,true);});
        LinearLayout.LayoutParams openParams=new LinearLayout.LayoutParams(-1,PodUi.dp(this,48));
        openParams.topMargin=PodUi.dp(this,8);head.addView(open,openParams);
        TextView how=PodUi.readingText(this,"Toolkit opens "+app+", then re-adds this widget once it's running. Its size and trim are kept.",13,PodUi.SECONDARY);
        LinearLayout.LayoutParams howParams=new LinearLayout.LayoutParams(-1,-2);
        howParams.topMargin=PodUi.dp(this,6);head.addView(how,howParams);
    }
    /** Rebuilds when the widget becomes stuck, or loads after being stuck; stops once it loads. */
    private void watchLoading(){
        if(!active||isFinishing())return;
        AppWidgetProviderInfo provider = store.info();
        if(provider == null || store.loadingStuck(provider)!=builtStuck){build();return;}
        if(!store.hasContent())checks.postDelayed(loadingWatch,1000);
    }
    private Intent launchIntent(String pkg){
        if(pkg==null||pkg.equals(getPackageName()))return null;
        try{return getPackageManager().getLaunchIntentForPackage(pkg);}catch(RuntimeException unavailable){return null;}
    }
    private String appLabel(String pkg){
        try{return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)).toString();}
        catch(Exception unavailable){return pkg;}
    }
    /**
     * Adding a widget: when its app isn't running, INAIR would block the broadcasts that load it,
     * so ask first. Unknown (no Root or Shizuku) adds as before; the loading check catches it.
     */
    private void requestAdd(AppWidgetProviderInfo info){
        int generation=++addCheckGeneration; // Supersedes any earlier selection still being checked.
        String pkg=info.provider.getPackageName();
        if(launchIntent(pkg)==null){beginAdd(info);return;}
        PrivilegeBridge.get(this).widgetAppProcessState(pkg,state->{
            if(!active||isFinishing()||generation!=addCheckGeneration)return;
            if(state==WidgetAppProcess.NOT_RUNNING)showOpenFirst(info);
            else beginAdd(info);
        });
    }
    private void showOpenFirst(AppWidgetProviderInfo info){
        if(openFirstDialog!=null)return;
        String app=appLabel(info.provider.getPackageName());
        openFirstDialog=ToolkitDialog.builder(this)
                .setTitle("Open "+app+" first?")
                .setMessage(app+" isn't running. INAIR can block widget updates for apps that aren't running, so this widget may stay on its loading screen.\n\nToolkit can open "+app+" and add the widget once it's running.")
                .setNegativeButton("Cancel",null)
                .setNeutralButton("Add anyway",(d,w)->beginAdd(info))
                .setPositiveButton("Open "+AndroidWidgetStatus.shortName(app)+" and add",(d,w)->startAppWait(info,false))
                .show();
        openFirstDialog.setOnDismissListener(d->openFirstDialog=null);
    }
    /** Opens the widget's app on INAIR's launcher display, then waits for its process. */
    private void startAppWait(AppWidgetProviderInfo info,boolean repair){
        if(!active||info==null)return;
        String pkg=info.provider.getPackageName();
        Intent launch=launchIntent(pkg);
        String app=appLabel(pkg);
        if(launch==null){message(app+" has no screen Toolkit can open");return;}
        clearAppWait();
        waitPackage=pkg;waitProvider=info.provider.flattenToString();waitLabel=app;waitRepair=repair;
        waitOriginalId=repair?store.id():-1;
        waitStarted=android.os.SystemClock.elapsedRealtime();
        int token=waitToken;
        selectionNotice="Opening "+app+"… If it covers this page, come back here. Toolkit "
                +(repair?"re-adds":"adds")+" the widget once "+app+" is running.";
        build();
        LaunchTarget target=LaunchTarget.app(pkg);
        if(target==null){clearAppWait();selectionNotice="";build();return;}
        PrivilegeBridge.get(this).launchTarget(target,false,result->{
            if(token!=waitToken||waitPackage==null)return;
            switch(result){
                // Only results that prove nothing was started fall back to an ordinary launch;
                // "unknown" and "helper_lost" may have opened it, so just watch for its process.
                case "unavailable","display_unavailable","rejected","busy","unauthorized"->{
                    if(!active)return;
                    try{startActivity(launch);}
                    catch(RuntimeException failed){clearAppWait();selectionNotice=app+" could not open. Nothing was changed.";build();}
                }
                case "app_unavailable"->{clearAppWait();selectionNotice=app+" can't be opened from Toolkit. Nothing was changed.";if(active)build();}
                default->{}
            }
        });
        checks.removeCallbacks(waitPoll);checks.postDelayed(waitPoll,APP_POLL_MS);
    }
    private void pollAppWait(){
        if(!active||isFinishing()||waitPackage==null)return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(now-waitStarted>APP_WAIT_LIMIT_MS){
            String app=waitLabel;clearAppWait();
            selectionNotice=app+" didn't start in time. Nothing was changed; try again.";build();return;
        }
        int generation=waitGeneration,token=waitToken;
        PrivilegeBridge.get(this).widgetAppProcessState(waitPackage,state->{
            if(!active||isFinishing()||generation!=waitGeneration||token!=waitToken||waitPackage==null)return;
            long at=android.os.SystemClock.elapsedRealtime();
            if(state==WidgetAppProcess.RUNNING){
                waitNotRunningSince=0;
                if(waitRunningSince<=0)waitRunningSince=at;
                if(at-waitRunningSince>=APP_SETTLE_MS){completeAppWait();return;}
            }else if(state==WidgetAppProcess.NOT_RUNNING){
                waitRunningSince=0;
                if(waitNotRunningSince<=0)waitNotRunningSince=at;
                if(at-waitNotRunningSince>=APP_NOT_RUNNING_LIMIT_MS){
                    String app=waitLabel;boolean repair=waitRepair;clearAppWait();
                    selectionNotice=app+" isn't running, so the widget wasn't "+(repair?"re-added":"added")+". Open "+app+", then try again.";
                    build();return;
                }
            }else if(at-waitStarted>=APP_UNKNOWN_GRACE_MS){
                // Without Root or Shizuku Toolkit can't see other apps' processes: go ahead after a short wait.
                completeAppWait();return;
            }
            checks.removeCallbacks(waitPoll);checks.postDelayed(waitPoll,APP_POLL_MS);
        });
    }
    private void completeAppWait(){
        String pkg=waitPackage,provider=waitProvider,app=waitLabel;boolean repair=waitRepair;
        int original=waitOriginalId;
        clearAppWait();
        AppWidgetProviderInfo info=null;
        try{info=WidgetProviderSelection.find(store.manager.getInstalledProviders(),pkg,provider);}
        catch(RuntimeException ignored){}
        if(info==null){selectionNotice="This widget is no longer available from "+app+". Nothing was changed.";build();return;}
        if(repair){
            AppWidgetProviderInfo current=store.info();
            if(store.hasContent()){selectionNotice="";build();return;} // Opening the app was enough.
            if(current==null||store.id()!=original||!current.provider.equals(info.provider)){
                selectionNotice="The selected widget changed while waiting. Nothing was re-added.";build();return;
            }
            if(store.refreshContent()){selectionNotice="";build();return;}
        }
        selectionNotice="";
        beginAdd(info,repair?original:-1);
    }
    /** Ends any wait; stale launch results and polls see the new token and stop. */
    private void clearAppWait(){
        waitPackage=null;waitProvider=null;waitLabel=null;waitRepair=false;waitOriginalId=-1;
        waitStarted=0;waitRunningSince=0;waitNotRunningSince=0;
        waitToken++;waitGeneration++;addCheckGeneration++;
        checks.removeCallbacks(waitPoll);
    }
    private void showHelp(){
        if(helpDialog!=null&&helpDialog.isShowing())return;
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=PodUi.dp(this,20);panel.setPadding(pad,pad,pad,pad);
        panel.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL,PodUi.PAGE_CARD_BORDER,22,this));
        LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=PodUi.readingText(this,"Widget help",19,PodUi.TEXT);heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=PodUi.text(this,"×",24,PodUi.SECONDARY);close.setGravity(Gravity.CENTER);
        close.setContentDescription("Close widget help");close.setTooltipText("Close");close.setFocusable(true);close.setClickable(true);close.setDefaultFocusHighlightEnabled(false);
        close.setOnHoverListener((v,e)->{close.setTextColor(e.getAction()==android.view.MotionEvent.ACTION_HOVER_EXIT?PodUi.SECONDARY:PodUi.TEXT);return false;});
        close.setOnClickListener(v->{if(helpDialog!=null)helpDialog.dismiss();});
        close.setBackground(PodUi.softHover(this,10,4,4));  // Hover
        heading.addView(close,new LinearLayout.LayoutParams(PodUi.dp(this,44),PodUi.dp(this,44)));panel.addView(heading);
        int widgetId = store.id();
        AppWidgetProviderInfo provider = store.info();
        TextView summary=PodUi.readingText(this,provider==null?"Widget provider unavailable. Choose or replace a widget.":"Widget selected · "+store.label(provider),14,provider==null?PodUi.WARNING:PodUi.TEXT);
        LinearLayout.LayoutParams summaryParams=new LinearLayout.LayoutParams(-1,-2);summaryParams.topMargin=PodUi.dp(this,12);panel.addView(summary,summaryParams);
        TextView status=PodUi.readingText(this,store.compatibility(),13,PodUi.SECONDARY);
        compatibility=status;
        LinearLayout actions=new LinearLayout(this);
        Button reload=PodUi.button(this,"Reload",false);reload.setTooltipText("Reload the widget and check recent restrictions");
        reload.setEnabled(provider!=null);
        reload.setOnClickListener(v->{
            if (currentProvider(widgetId) == null) return;
            build();
            checkCompatibility();
        });
        actions.addView(reload,new LinearLayout.LayoutParams(0,PodUi.dp(this,48),1));
        Button open=PodUi.button(this,"Open app",false);open.setEnabled(provider!=null);
        open.setOnClickListener(v->{
            AppWidgetProviderInfo current = currentProvider(widgetId);
            if (current == null) return;
            try {
                Intent launch=getPackageManager().getLaunchIntentForPackage(current.provider.getPackageName());
                if(launch==null){message("This provider has no app screen. Use Configure or its preview menu.");return;}
                startActivity(launch);
            } catch(RuntimeException e){message("Widget app could not open");}
        });
        LinearLayout.LayoutParams openParams=new LinearLayout.LayoutParams(0,PodUi.dp(this,48),1);openParams.setMarginStart(PodUi.dp(this,10));actions.addView(open,openParams);
        LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(-1,-2);actionParams.topMargin=PodUi.dp(this,20);panel.addView(actions,actionParams);
        LinearLayout details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.addView(status);details.setVisibility(android.view.View.GONE);
        String history=store.history(provider);
        if(!history.isEmpty())details.addView(PodUi.readingText(this,history+". This history does not mean the widget is currently blocked.",13,PodUi.SECONDARY));
        Button detailsButton=PodUi.button(this,"Details",false);
        PodUi.DisclosureChevron detailsChevron=new PodUi.DisclosureChevron(this);
        detailsButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);detailsButton.setPadding(PodUi.dp(this,14),0,PodUi.dp(this,14),0);
        detailsButton.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,detailsChevron,null);
        detailsButton.setContentDescription("Details, collapsed");
        detailsButton.setOnClickListener(v->{boolean show=details.getVisibility()!=android.view.View.VISIBLE;details.setVisibility(show?android.view.View.VISIBLE:android.view.View.GONE);
            detailsChevron.setExpanded(show);detailsButton.setContentDescription("Details, "+(show?"expanded":"collapsed"));});
        LinearLayout.LayoutParams detailsParams=new LinearLayout.LayoutParams(-1,PodUi.dp(this,44));detailsParams.topMargin=PodUi.dp(this,12);panel.addView(detailsButton,detailsParams);
        TextView explanation=PodUi.readingText(this,RELOAD_NOTE,13,PodUi.SECONDARY);
        LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(-1,-2);textParams.topMargin=PodUi.dp(this,16);details.addView(explanation,textParams);panel.addView(details);
        android.view.View decor=getWindow().getDecorView();
        final int maxHeight=Math.max(PodUi.dp(this,120),decor.getHeight()-PodUi.dp(this,48));
        ToolkitScrollView scroll=new ToolkitScrollView(this);scroll.setAdaptiveRailGutter(true);
        scroll.addView(panel);
        FrameLayout bounded=new FrameLayout(this){@Override protected void onMeasure(int w,int h){super.onMeasure(w,android.view.View.MeasureSpec.makeMeasureSpec(maxHeight,android.view.View.MeasureSpec.AT_MOST));}};
        bounded.addView(scroll,new FrameLayout.LayoutParams(-1,-2));
        helpDialog=new android.app.Dialog(this);helpDialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);helpDialog.setContentView(bounded);
        helpDialog.setOnDismissListener(d->{if(compatibility==status)compatibility=null;helpDialog=null;});
        helpDialog.show();
        if(helpDialog.getWindow()!=null){helpDialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));helpDialog.getWindow().setLayout(Math.min(PodUi.dp(this,500),Math.max(PodUi.dp(this,240),decor.getWidth()-PodUi.dp(this,32))),-2);}
    }
    /** Interact/Resize use the shared selected look rather than a primary/secondary button pair. */
    private Button modeToggle(String label,boolean selected){
        Button b=PodUi.button(this,label,false);
        b.setBackground(PodUi.segmentBackground(this,18));b.setTextColor(PodUi.segmentText());
        b.setStateListAnimator(null);b.setSelected(selected);
        return b;
    }
    private void action(LinearLayout row,String label,int icon,Runnable run,boolean enabled,boolean destructive){
        Button b=PodUi.button(this,label,false,!destructive);
        // Disabled stays at full alpha: PodUi's inactive fill plus a muted gray, never view opacity.
        final int inactive=PodUi.DISABLED_TEXT,live=destructive?0xFFC78787:PodUi.TEXT;
        android.graphics.drawable.Drawable drawable=new WidgetActionIcon(icon,
                !enabled?inactive:destructive?0xFFC78787:PodUi.SECONDARY);
        drawable.setBounds(0,0,PodUi.dp(this,20),PodUi.dp(this,20));
        b.setCompoundDrawables(null,drawable,null,null);b.setCompoundDrawablePadding(PodUi.dp(this,4));
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,12*PodUi.scale(this));
        b.setPadding(0,PodUi.dp(this,7),0,PodUi.dp(this,7));
        b.setEnabled(enabled);b.setAlpha(1f);
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{inactive,live}));
        b.setTooltipText(label.equals("Configure")&&!enabled?"This widget has no separate configuration screen":label+" widget");
        b.setContentDescription(label+" widget");b.setOnClickListener(v->run.run());
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);if(row.getChildCount()>0)p.setMarginStart(PodUi.dp(this,8));row.addView(b,p);
    }
    private void line(String text, int color) {
        TextView view = PodUi.readingText(this, text, 13, color);
        view.setPadding(0, PodUi.dp(this, 8), 0, PodUi.dp(this, 8));
        content.addView(view, new LinearLayout.LayoutParams(-1, -2));
    }
    private Button button(String label, Runnable action) {
        Button button = PodUi.pageButton(this, label, false); button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, PodUi.dp(this, 48));
        lp.topMargin = PodUi.dp(this, 8); content.addView(button, lp);
        return button;
    }
    private void picker() {
        if(widgetPicker!=null||refreshingMissing||pendingCatalogue==refreshGeneration)return;
        clearAppWait();
        if(openFirstDialog!=null)openFirstDialog.dismiss();
        int generation=++refreshGeneration;
        pendingCatalogue=generation;
        selectionNotice="Loading Android widget catalogue…";
        build();
        new Thread(()->{
            List<WidgetPickerMetadata> prepared;
            List<WidgetProviderCatalog.Declaration> declared;
            boolean complete=true;
            try{
                List<AppWidgetProviderInfo> registered=store.manager.getInstalledProviders();
                if(generation!=refreshGeneration)return;
                if(registered==null)registered=Collections.emptyList();
                WidgetPickerMetadata.Headers headers=new WidgetPickerMetadata.Headers();
                declared=WidgetProviderCatalog.find(this,registered,headers,()->generation!=refreshGeneration);
                if(generation!=refreshGeneration)return;
                prepared=WidgetPickerMetadata.load(this,registered,headers,()->generation!=refreshGeneration);
            }catch(RuntimeException unavailable){
                prepared=Collections.emptyList();declared=Collections.emptyList();complete=false;
            }
            if(generation!=refreshGeneration)return;
            List<WidgetPickerMetadata> ready=prepared;
            List<WidgetProviderCatalog.Declaration> missing=declared;
            boolean scanned=complete;
            checks.post(()->{
                if(generation!=refreshGeneration)return;
                pendingCatalogue=-1;
                if(!active||isFinishing())return;
                selectionNotice=scanned?"":"Android's full widget list could not be read. Try Choose again.";
                build();
                showWidgetPicker(ready,missing);
            });
        },"WidgetCatalogue").start();
    }
    private void showWidgetPicker(List<WidgetPickerMetadata> registered,
            List<WidgetProviderCatalog.Declaration> declared) {
        if(widgetPicker!=null||!active)return;
        List<AndroidWidgetPicker.Item> items=new ArrayList<>();
        for(WidgetPickerMetadata entry:registered) {
            AppWidgetProviderInfo info=entry.info;
            boolean fits=AndroidWidgetStore.fits(info);
            String detail=info.configure==null?"":"Setup required";
            if(fits&&(info.minWidth>AndroidWidgetStore.MAX_WIDTH||info.minHeight>AndroidWidgetStore.MAX_HEIGHT))
                detail+=(detail.isEmpty()?"":" · ")+"Scaled to fit; may be difficult to read";
            String reason=fits?"":"Provider minimum exceeds 1024 dp. Toolkit will cap its layout; content may be cropped or fail to load.";
            // This manager deliberately uses the store's 160dpi context: dimensions are logical dp.
            String size="Minimum "+AndroidWidgetStore.minimumWidth(info)+" × "+AndroidWidgetStore.minimumHeight(info)+" dp";
            boolean targets=android.os.Build.VERSION.SDK_INT>=31&&info.targetCellWidth>0&&info.targetCellHeight>0;
            if(targets)size=info.targetCellWidth+" × "+info.targetCellHeight+" cells · "+size;
            int[] span=WidgetPreviewSize.spans(targets?info.targetCellWidth:0,targets?info.targetCellHeight:0,info.minWidth,info.minHeight);
            items.add(new AndroidWidgetPicker.Item(entry.app,info.provider.getPackageName(),entry.label,
                    size,detail,store.history(info),reason,true,entry.appIcon,entry.widgetIcon,
                    ()->WidgetPreviewRenderer.registered(this,info),()->requestAdd(info)).spans(span[0],span[1]));
        }
        for(WidgetProviderCatalog.Declaration entry:declared) {
            boolean refreshable=entry.refreshable;
            items.add(new AndroidWidgetPicker.Item(entry.app,entry.packageName,entry.label,
                    "Declared by app · Not registered","",
                    "",entry.unavailableReason,refreshable
                    ?AndroidWidgetPicker.Availability.NEEDS_REGISTRATION:AndroidWidgetPicker.Availability.UNAVAILABLE,
                    entry.appIcon,entry.widgetIcon,
                    ()->WidgetPreviewRenderer.declared(this,entry.packageName,entry.providerMetadata),
                    refreshable?()->addDeclaredWidget(entry):()->{})
                    .appNote(refreshable?"Adding one may briefly restart "+entry.app+" · Requires Root or Shizuku":""));
        }
        items.sort(Comparator.comparing(item->item.label,String.CASE_INSENSITIVE_ORDER));
        widgetPicker=new AndroidWidgetPicker(this,items,()->widgetPicker=null);
        widgetPicker.showWithin(getWindow().getDecorView());
    }
    private void addDeclaredWidget(WidgetProviderCatalog.Declaration entry) {
        if (!active || refreshingMissing || !entry.refreshable) return;
        if (WidgetRefreshRecovery.pending(this) != null) {
            selectionNotice="Check the previous app's state before adding another unregistered widget.";
            build();return;
        }
        verifySelection(entry.packageName,entry.componentName,entry,-1);
    }

    // Re-read the exact component after a tap or an open-app prompt. A newer choice,
    // a pause, or a recovery action supersedes this read before it can change anything.
    private void verifySelection(String pkg, String component, WidgetProviderCatalog.Declaration declared, int replacesId) {
        int ticket=++addCheckGeneration;
        int scan=refreshGeneration;
        new Thread(()->{
            List<AppWidgetProviderInfo> registered;
            try { registered=store.manager.getInstalledProviders(); }
            catch (RuntimeException unavailable) { registered=null; }
            boolean readable=registered!=null;
            AppWidgetProviderInfo selected=WidgetProviderSelection.find(registered,pkg,component);
            boolean sibling=readable && selected==null && WidgetProviderSelection.hasPackage(registered,pkg);
            boolean eligible=declared!=null && readable && selected==null && !sibling
                    && WidgetProviderCatalog.stillDeclared(this,declared);
            checks.post(()->{
                if (!active || isFinishing() || ticket!=addCheckGeneration || scan!=refreshGeneration || refreshingMissing) return;
                if (selected!=null) {
                    if (declared==null) bindSelected(selected,replacesId);
                    else requestAdd(selected);
                    return;
                }
                if (!readable) selectionNotice="Android's widget list could not be read. Try Choose again; your current widget is unchanged.";
                else if (declared!=null && sibling)
                    selectionNotice=declared.label+" is not registered. This app already has other widgets, so Toolkit cannot safely restart it.";
                else if (!eligible)
                    selectionNotice="This widget is no longer available. Reopen the list to check again. Your current widget is unchanged.";
                else if (WidgetRefreshRecovery.pending(this)!=null)
                    selectionNotice="Check the previous app's state before adding another unregistered widget.";
                else { refreshWidgetApp(declared); return; }
                build();
            });
        },"WidgetSelection").start();
    }
    private void refreshWidgetApp(WidgetProviderCatalog.Declaration entry) {
        if (!active || refreshingMissing) return;
        if(!WidgetRefreshRecovery.record(this,entry.packageName,entry.app)){
            selectionNotice="Could not record a safe restore point. No refresh was started.";
            build();return;
        }
        refreshingMissing = true;
        int generation = ++refreshGeneration;
        selectionNotice = "Preparing " + entry.label + " from " + entry.app + "…";
        build();
        PrivilegeBridge.get(this).refreshMissingWidgetPackage(entry.packageName, result -> {
            if (WidgetRefreshRecovery.safeTerminal(result))
                WidgetRefreshRecovery.clear(this,entry.packageName);
            if (!active || generation != refreshGeneration || isFinishing()) return;
            refreshingMissing = false;
            if ("refreshed".equals(result) || "already_registered".equals(result)) {
                waitForRegisteredWidget(entry, generation, 12);
                return;
            }
            selectionNotice = "restore_needed".equals(result)
                    ? "Could not confirm " + entry.app + " was restored to its original enabled state. Check its Android App info before trying again."
                    : "unknown".equals(result)
                    ? "Widget preparation result unknown. Check the app-state reminder before trying again."
                    : "unavailable".equals(result)
                    ? "Connect Root or Shizuku and reopen Toolkit to add this widget."
                    : "busy".equals(result)
                    ? "Another widget is being prepared. Wait for it to finish."
                    : "No change made: " + entry.app + " could not register this widget. Your current widget is unchanged.";
            build();
        });
    }
    private void confirmWidgetRestore(WidgetRefreshRecovery.Pending pending) {
        if(!active||refreshingMissing||refreshConfirmation!=null)return;
        refreshConfirmation=WidgetRefreshConfirmation.showRestore(this,pending.label,
                ()->restoreWidgetApp(pending));
        refreshConfirmation.setOnDismissListener(dialog->refreshConfirmation=null);
    }
    private void restoreWidgetApp(WidgetRefreshRecovery.Pending pending) {
        if(!active||refreshingMissing)return;
        refreshingMissing=true;
        int generation=++refreshGeneration;
        selectionNotice="Checking " + pending.label + " app state…";
        build();
        PrivilegeBridge.get(this).restoreMissingWidgetPackage(pending.packageName,result->{
            boolean restored="restored".equals(result)||"already_default".equals(result)
                    ||"changed_state".equals(result)||"not_installed".equals(result);
            if(restored)WidgetRefreshRecovery.clear(this,pending.packageName);
            if(!active||generation!=refreshGeneration||isFinishing())return;
            refreshingMissing=false;
            if(restored) {
                selectionNotice="changed_state".equals(result)
                        ? pending.label + " was changed outside Toolkit. Its current choice was left untouched."
                        : "not_installed".equals(result)
                        ? pending.label + " is no longer installed. The reminder was removed."
                        : pending.label + " is back at its original default enabled state.";
            } else {
                selectionNotice="Could not confirm " + pending.label + " app state. Keep this reminder and try again when Root or Shizuku is connected.";
            }
            build();
        });
    }
    private void waitForRegisteredWidget(WidgetProviderCatalog.Declaration entry, int generation, int attempts) {
        if (!active || generation != refreshGeneration || isFinishing()) return;
        AppWidgetProviderInfo registered = null;
        try {
            List<AppWidgetProviderInfo> providers=store.manager.getInstalledProviders();
            registered=WidgetProviderSelection.find(providers,entry.packageName,entry.componentName);
        } catch (RuntimeException ignored) { }
        if (registered != null) {
            requestAdd(registered);
        } else if (attempts > 0) {
            checks.postDelayed(() -> waitForRegisteredWidget(entry, generation, attempts - 1), 400);
        } else {
            selectionNotice = "Android did not register " + entry.label + " yet. Your current widget is unchanged; try Choose later.";
            build();
        }
    }
    private void beginAdd(AppWidgetProviderInfo info) { beginAdd(info, -1); }
    /**
     * replacesId >= 0: build 671's re-add of that stuck widget, keeping its size, scale and trim;
     * it is swapped in only if that widget is still selected and still empty.
     */
    private void beginAdd(AppWidgetProviderInfo info, int replacesId) {
        if (!active || info==null || info.provider==null) return;
        verifySelection(info.provider.getPackageName(),info.provider.flattenToString(),null,replacesId);
    }
    private void bindSelected(AppWidgetProviderInfo current, int replacesId) {
        selectionNotice="";
        discardPending();
        try {
            pending = store.host.allocateAppWidgetId(); pendingReplacesId = replacesId;
            if (store.manager.bindAppWidgetIdIfAllowed(pending, current.provider)) configure();
            else startActivityForResult(new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, current.provider), 41);
        } catch (RuntimeException e) { discardPending(); message("Android could not add this widget"); }
    }
    private void configure() {
        AppWidgetProviderInfo info = store.manager.getAppWidgetInfo(pending);
        if (info == null) { discardPending(); return; }
        if (info.configure != null) {
            try { store.host.startAppWidgetConfigureActivityForResult(this, pending, 0, 42, null); }
            catch (Exception e) { discardPending(); message("Widget setup could not open. Existing widget kept."); }
        } else finishAdd();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 43) { selectionNotice=result==RESULT_OK?"":"Setup closed. Your selected widget is still here; use Configure to try again."; build(); return; }
        if (request != 41 && request != 42) return;
        if (pending < 0) return;
        if (result != RESULT_OK) {
            discardPending();
            selectionNotice=request==41
                    ? "Widget permission was not granted. No widget was added; choose it again to retry."
                    : "Widget setup was not completed. No widget was added; choose it again to retry.";
            build();
            return;
        }
        if (request == 41) configure(); else finishAdd();
    }
    private void finishAdd() {
        int replaces = pendingReplacesId;
        boolean keepLayout = replaces >= 0;
        if (keepLayout && (store.id() != replaces || store.refreshContent())) {
            // The widget being repaired loaded meanwhile (or another was chosen): keep it.
            boolean loaded = store.id() == replaces;
            discardPending();
            selectionNotice = loaded ? "" : "The selected widget changed. The re-added copy was discarded.";
            if (loaded) message("The widget loaded on its own · Nothing was replaced");
            build(); return;
        }
        if (store.replace(pending, keepLayout)) {
            pending = -1; pendingReplacesId = -1; selectionNotice=""; checking = false; checkGeneration++; build();
            if (keepLayout) message("Widget re-added · Size and trim kept");
            checks.removeCallbacks(checkProvider); checks.postDelayed(checkProvider, 4000);
        }
        else { discardPending(); message("This widget does not fit or could not be saved"); }
    }
    private void discardPending() {
        if (pending >= 0) { store.host.deleteAppWidgetId(pending); pending = -1; }
        pendingReplacesId = -1;
    }
    /** Keep the attached host after a handle drag so the provider updates the view already on screen. */
    private void widgetResized() {
        if (layoutSizeButton != null)
            layoutSizeButton.setText("Layout size · " + store.width() + " × " + store.height());
        if (resetLayoutButton != null) resetLayoutButton.setEnabled(!store.layoutIsDefault());
    }
    private void sizeDialog(int widgetId) {
        AppWidgetProviderInfo info = currentProvider(widgetId); if (info == null) return;
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(PodUi.dp(this,16),0,PodUi.dp(this,16),0);  // Room for the sliders' hover
        SeekBar width = new SeekBar(this), height = new SeekBar(this);
        width.setMax(AndroidWidgetStore.maximumWidth(info)); width.setMin(AndroidWidgetStore.layoutMinimumWidth(info)); width.setProgress(store.width());
        height.setMax(AndroidWidgetStore.maximumHeight(info)); height.setMin(AndroidWidgetStore.layoutMinimumHeight(info)); height.setProgress(store.height());
        width.setEnabled((info.resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0);
        height.setEnabled((info.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0);
        TextView label = new TextView(this); panel.addView(label); panel.addView(width); panel.addView(height);
        PodUi.hoverSelf(width); PodUi.hoverSelf(height);  // Hover
        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int progress, boolean user) { label.setText("Width " + width.getProgress() + " · Height " + height.getProgress() + " dp"); }
            public void onStartTrackingTouch(SeekBar b) { } public void onStopTrackingTouch(SeekBar b) { }
        };
        width.setOnSeekBarChangeListener(listener); height.setOnSeekBarChangeListener(listener); listener.onProgressChanged(width, 0, false);
        ToolkitDialog.builder(this).setTitle("Widget layout size · automatically fitted")
                .setView(panel).setNegativeButton("Cancel", null).setPositiveButton("Apply", (d, w) -> {
                    AppWidgetProviderInfo current = currentProvider(widgetId);
                    if (current == null) return;
                    store.resize(current, width.getProgress(), height.getProgress()); build();
                }).show();
    }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private void scaleDialog(int widgetId) {
        if (currentProvider(widgetId) == null) return;
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(PodUi.dp(this,16),0,PodUi.dp(this,16),0);  // Room for the slider's hover
        TextView label = PodUi.text(this,"",16,PodUi.TEXT);
        SeekBar scale = new SeekBar(this); scale.setMin(25); scale.setMax(100); scale.setProgress(store.scalePercent());
        label.setText(scale.getProgress()+"% of fitted size"); panel.addView(label); panel.addView(scale);
        PodUi.hoverSelf(scale);  // Hover
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int value,boolean user) { label.setText(value+"% of fitted size"); }
            public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {}
        });
        ToolkitDialog.builder(this).setTitle("Visual scale · proportions preserved").setView(panel)
                .setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w) -> {
                    if (currentProvider(widgetId) == null) return;
                    store.setScalePercent(scale.getProgress()); build();
                }).show();
    }
    private void trimDialog(int widgetId) {
        if (currentProvider(widgetId) == null) return;
        LinearLayout panel=new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(PodUi.dp(this,16),0,PodUi.dp(this,16),0);
        panel.addView(PodUi.readingText(this,"Trim only empty space. This hides margins, including any buttons inside them; it does not change your widget's saved design.",13,PodUi.SECONDARY));
        int[] values={store.trim(0),store.trim(1),store.trim(2),store.trim(3)};
        String[] names={"Left","Top","Right","Bottom"};
        for(int i=0;i<4;i++) {
            final int side=i;
            TextView label=PodUi.text(this,names[i]+" · "+values[i]+"%",15,PodUi.TEXT);
            SeekBar slider=new SeekBar(this); slider.setMax(40); slider.setProgress(values[i]);
            panel.addView(label); panel.addView(slider);
            PodUi.hoverSelf(slider);  // Hover
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s,int v,boolean user) { values[side]=v; label.setText(names[side]+" · "+v+"%"); }
                public void onStartTrackingTouch(SeekBar s) {} public void onStopTrackingTouch(SeekBar s) {}
            });
        }
        android.app.AlertDialog dialog=ToolkitDialog.builder(this).setTitle("Trim empty margins").setView(panel)
                .setNegativeButton("Cancel",null)
                .setNeutralButton("Reset margins",(d,w)->{
                    if (currentProvider(widgetId) == null) return;
                    store.setTrim(new int[]{0,0,0,0}); build();
                })
                .setPositiveButton("Apply",(d,w)->{
                    if (currentProvider(widgetId) == null) return;
                    store.setTrim(values); build();
                }).show();
        // Reset margins applies the saved trim to zero, so it greys out when nothing is trimmed.
        Button resetMargins=dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
        if(resetMargins!=null)resetMargins.setEnabled(store.hasTrim());
    }
}
