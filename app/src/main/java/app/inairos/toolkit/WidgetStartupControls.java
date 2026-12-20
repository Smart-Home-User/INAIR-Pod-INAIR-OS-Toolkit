package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Reuses existing settings/choice components; only explicit taps can change access or method. */
@android.annotation.SuppressLint({"ViewConstructor","SetTextI18n"}) // Programmatic-only, existing English settings copy.
final class WidgetStartupControls extends LinearLayout {
    private final Activity owner;
    private final Button method,permission;
    private final TextView status;
    static final String DECK_TITLE="Pod widget startup";
    private static final String CONDITION="Opens only when no external display is connected. Service startup is configured separately.";
    /** What each method needs. Toolkit and Shizuku both have a Start on boot switch, so each line says whose it means. */
    static final String STANDARD_NEEDS="Requires:\n• Start on boot and Widget Deck turned on in Toolkit\n"
            + "• Display over other apps allowed for Toolkit\n"
            + "• Shizuku or Root. With Shizuku, turn on Start on boot in the Shizuku app too.";
    static final String ROOT_NEEDS="Requires: Root selected in Toolkit, with Start on boot turned on";
    static final String DECK_HELP="Choose whether your widgets open when the Pod starts. They only open when no external display is connected.\n\n"
            + "**Off:** widgets stay closed. Toolkit can still start by itself.\n\n"
            + "**Standard:** opens your Preferred Widget once Toolkit is ready. Closing the startup screen cancels it.\n"
            + STANDARD_NEEDS + "\n\n"
            + "**Root startup script:** starts Toolkit and opens the widgets.\n"
            + ROOT_NEEDS + "\n\n"
            + "**Current service setup:** keeps things as they are until you choose one.";
    /** Full method explanation plus the standing conditions, shown only in the help dialog. */
    private String helpText=CONDITION;
    private boolean busy;
    private Runnable refreshOwner;
    private ShizukuBootWatch bootWatch;

    static String methodLabel(Context context) {
        return switch (WidgetStartup.method(context)) {
            case WidgetStartupPolicy.OFF -> "Off";
            case WidgetStartupPolicy.STANDARD -> "Standard";
            case WidgetStartupPolicy.ROOT_SCRIPT -> "Root startup script";
            default -> "Current service setup";
        };
    }

    static String hint(Context context) {
        int method = WidgetStartup.method(context);
        if (method == WidgetStartupPolicy.LEGACY) return "";
        if (method == WidgetStartupPolicy.OFF) {
            return AppPreferences.isWidgetDeckEnabled(context)
                    ? "Choose a startup method to open widgets when the Pod starts." : "";
        }
        if (method == WidgetStartupPolicy.STANDARD) {
            if (android.os.Build.VERSION.SDK_INT < 34) return "Standard startup requires Android 14 or newer.";
            return standardStatus(context, WidgetStartup.permission(context));
        }
        if (!AppPreferences.isStartOnBootEnabled(context)) {
            return "Turn on Toolkit's Start on boot to open widgets at startup.";
        }
        if (method == WidgetStartupPolicy.ROOT_SCRIPT) {
            if (AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.ROOT
                    || !AppPreferences.wasRootPreviouslyGranted(context)) {
                return "Choose Root in Toolkit to use the root startup script.";
            }
            if (!RootBootHelperSettings.enabled(context)) return "Enable the root startup helper to open widgets at startup.";
        }
        return "";
    }

    // Standard only. Keep Toolkit's switches separate from the manager's own receiver.
    static String standardStatus(Context context, boolean overlay) {
        String required = standardHint(AppPreferences.isStartOnBootEnabled(context),
                AppPreferences.isWidgetDeckEnabled(context), overlay);
        if (!required.isEmpty() || !AppPreferences.hasChosenPrivilegeMode(context)
                || AppPreferences.getPrivilegeMode(context) != AppPreferences.PrivilegeMode.SHIZUKU
                || PrivilegeBridge.suiInterface()) return required;
        return managerHint(ShizukuBootStart.state(context));
    }

    static String managerHint(ShizukuBootStart.State startup) {
        return startup.wirelessBoot() && startup.setting() == ShizukuSetupSteps.BOOT_OFF
                ? "Turn on Start on boot in " + ShizukuApp.name() + "." : "";
    }

    /** The startup line depends on Shizuku's own Start on boot (ShizukuBootWatch). */
    static boolean followsManager(Context context) {
        return WidgetStartup.method(context) == WidgetStartupPolicy.STANDARD
                && AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.SHIZUKU;
    }

    static String standardHint(boolean boot, boolean deck, boolean overlay) {
        String missing = !boot && !deck ? "Turn on Toolkit's Start on boot and Widget Deck."
                : !boot ? "Turn on Toolkit's Start on boot." : !deck ? "Turn on Widget Deck." : "";
        if (overlay) return missing;
        if (missing.isEmpty()) return "Allow Display over other apps to open widgets at startup.";
        return missing + " Allow Display over other apps.";
    }

    static boolean needsAttention(Context context) {
        int method = WidgetStartup.method(context);
        return method == WidgetStartupPolicy.STANDARD || method == WidgetStartupPolicy.ROOT_SCRIPT;
    }

    static void show(Activity owner, Runnable onDismiss) {
        WidgetStartupControls controls = new WidgetStartupControls(owner);
        controls.refreshOwner = onDismiss;
        TextView manage = PodUi.textLink(owner, "Manage root startup script", "Manage root startup script");
        manage.setTag("manage-root-startup-script");
        manage.setOnClickListener(view -> RootBootHelperControls.show(owner));
        controls.addView(manage, controls.lp(8));
        android.widget.ScrollView scroll = new android.widget.ScrollView(owner);
        scroll.addView(controls);
        android.app.AlertDialog dialog = ToolkitDialog.builder(owner).setView(scroll)
                .setPositiveButton("Done", null).create();
        dialog.setOnDismissListener(ignored -> {
            if (!owner.isFinishing() && !owner.isDestroyed()) onDismiss.run();
        });
        dialog.show();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && method != null) refresh();
    }
    WidgetStartupControls(Activity activity){
        this(activity,false);
    }
    WidgetStartupControls(Activity activity,boolean deckOptions){
        super(activity);owner=activity;setOrientation(VERTICAL);
        String heading=deckOptions?DECK_TITLE:"Open Pod widgets at startup";
        TextView title=PodUi.readingText(activity,heading,16,PodUi.TEXT);
        title.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);title.setAccessibilityHeading(true);
        View help=new WidgetHelpIcon(activity);help.setTag("widget-startup-help");
        help.setContentDescription("Startup help");help.setTooltipText("Startup help");
        help.setOnClickListener(v->ToolkitDialog.builder(owner).setTitle(heading)
                .setMessage(HelpText.of(owner,deckOptions?DECK_HELP:helpText)).setPositiveButton("Done",null).show());
        LinearLayout body=this;
        method=PodUi.pageButton(activity,"",false);
        if(deckOptions) {
            setTag("widget-startup-card");
            body=WidgetOptionCard.attach(this,title,help);
            PodUi.Selector.styleCompactDialogTrigger(method);
        } else {
            setPadding(d(16),d(16),d(16),d(8));
            LinearLayout titleRow=new LinearLayout(activity);titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            titleRow.addView(title,new LayoutParams(0,-2,1f));
            LayoutParams helpParams=new LayoutParams(d(48),d(48));helpParams.setMarginStart(d(4));titleRow.addView(help,helpParams);
            addView(titleRow,lp(0));
            actionSize(method);
            method.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);method.setPadding(d(14),d(10),d(14),d(10));
            method.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,new PodUi.DisclosureChevron(activity),null);
        }
        method.setTag("widget-startup-method");
        LayoutParams methodParams=lp(deckOptions?0:4);
        if(deckOptions) {
            // The transparent part of the 48-unit target shares the strip/body and explanation gaps.
            int hitInset=d(PodUi.Selector.COMPACT_DIALOG_HIT_INSET_DP);
            methodParams.topMargin=-hitInset;
            methodParams.bottomMargin=-hitInset;
        }
        body.addView(method,methodParams);
        method.setOnClickListener(v->choose());
        status=PodUi.readingText(activity,"",13,PodUi.SECONDARY);status.setTag("widget-startup-status");body.addView(status,lp(8));
        permission=PodUi.pageButton(activity,"Allow display over other apps",false);actionSize(permission);permission.setTag("widget-startup-permission");
        permission.setOnClickListener(v -> {
            if (!busy) requestOverlay(owner, v, checking -> {
                busy = checking;
                refresh();
                if (!checking && refreshOwner != null && !isAttachedToWindow()) refreshOwner.run();
            });
        });
        body.addView(permission,lp(8));
        refresh();
    }
    private int d(float value){return PodUi.dp(owner,value);}
    private void actionSize(Button button){button.setMinHeight(d(48));button.setMinimumHeight(d(48));button.setPadding(d(12),d(10),d(12),d(10));}
    private LayoutParams lp(int gap){LayoutParams p=new LayoutParams(-1,-2);p.topMargin=d(gap);return p;}
    void refresh(){
        int selected=WidgetStartup.method(owner);
        method.setText(selected==WidgetStartupPolicy.LEGACY?"Current service setup":labels()[selected]);
        method.setEnabled(!busy);
        helpText=(selected==WidgetStartupPolicy.STANDARD
                ?"When the Pod starts, a startup screen shows progress while Shizuku or root and Toolkit's controls get ready. Your widgets then open once, starting on your Preferred Widget. Closing the startup screen cancels opening."
                :selected==WidgetStartupPolicy.ROOT_SCRIPT
                ?"Uses the root startup script to start Toolkit’s service and open configured widgets."
                :selected==WidgetStartupPolicy.OFF?"Widget opening at startup is off. This does not stop Toolkit’s service or remove an existing root startup script."
                :"Existing startup behavior is unchanged until you choose a method.")+"\n\n"+CONDITION;
        if(selected==WidgetStartupPolicy.STANDARD)helpText+="\n\n"+STANDARD_NEEDS;
        else if(selected==WidgetStartupPolicy.ROOT_SCRIPT)helpText+="\n\n"+ROOT_NEEDS;
        boolean overlay=WidgetStartup.permission(owner);
        boolean standard = selected == WidgetStartupPolicy.STANDARD;
        String reminder = standard ? standardStatus(owner, true) : "";
        status.setText(standard
                ?(!reminder.isEmpty() ? reminder : overlay ? "Display over other apps: allowed"
                        : "Standard startup needs Display over other apps permission.")
                :selected==WidgetStartupPolicy.ROOT_SCRIPT
                ?(RootBootHelperSettings.enabled(owner)?"Root startup helper: enabled":"Root startup helper is off. Select this method again to enable it.")
                :"Only widget opening is changed here—not service startup.");
        status.setTextColor(!reminder.isEmpty() ? PodUi.WARNING
                : standard && overlay ? PodUi.SUCCESS : PodUi.SECONDARY);
        status.setVisibility(selected==WidgetStartupPolicy.STANDARD||selected==WidgetStartupPolicy.ROOT_SCRIPT?View.VISIBLE:View.GONE);
        if(bootWatch==null)bootWatch=new ShizukuBootWatch(this,this::refresh);
        bootWatch.refreshed(followsManager(owner));
        permission.setVisibility(selected==WidgetStartupPolicy.STANDARD&&!overlay?View.VISIBLE:View.GONE);
        permission.setEnabled(!busy);permission.setText(busy?"Checking permission…":"Allow display over other apps");
    }
    private String[] labels(){return new String[]{"Off","Standard — no root needed","Root startup script — root required"};}
    private void choose(){
        int selected=WidgetStartup.method(owner);
        ShortcutActionMenu.show(owner,"Startup method",false,labels(),selected,index->{
            if(index==WidgetStartupPolicy.STANDARD&&android.os.Build.VERSION.SDK_INT<34){toast("Standard startup requires Android 14 or newer.");return;}
            if(index!=WidgetStartupPolicy.ROOT_SCRIPT){save(index);return;}
            PrivilegeBridge bridge=PrivilegeBridge.get(owner);
            if(!bridge.isConnected()||bridge.getBackend()!=PrivilegeBridge.Backend.ROOT){
                toast("Select and connect Direct Root first.");return;}
            if(!AppPreferences.isStartOnBootEnabled(owner)){toast("Enable Start on boot for Toolkit’s service first.");return;}
            if(bridge.isRootBootMutationBusy()){toast("A startup helper operation is already running.");return;}
            Object connection=bridge.getConnectionIdentity();long revision=WidgetStartup.revision(owner);
            busy=true;refresh();
            bridge.configureRootBootHelper(true,answer->{busy=false;
                boolean current=connection!=null&&connection==bridge.getConnectionIdentity()&&bridge.isConnected()
                        &&bridge.getBackend()==PrivilegeBridge.Backend.ROOT&&RootBootHelperSettings.enabled(owner)
                        &&WidgetStartup.revision(owner)==revision;
                boolean saved="installed".equals(answer)&&current&&WidgetStartup.saveIfRevision(owner,WidgetStartupPolicy.ROOT_SCRIPT,revision);
                // Complete the user's confirmed choice even if they left the screen; never touch a dead view.
                if(owner.isFinishing()||owner.isDestroyed())return;
                if(!saved)toast("Root startup script could not be confirmed. Current startup method was kept.");
                refresh();
                if (saved && !isAttachedToWindow() && refreshOwner != null) refreshOwner.run();
            });
        });
    }
    private void save(int index){if(!WidgetStartup.save(owner,index))toast("Startup choice could not be saved.");refresh();}
    static boolean needsOverlay(Context context) {
        return android.os.Build.VERSION.SDK_INT >= 34
                && WidgetStartup.method(context) == WidgetStartupPolicy.STANDARD
                && !WidgetStartup.permission(context);
    }

    static void requestOverlay(Activity owner, View action, java.util.function.Consumer<Boolean> checking) {
        if (!action.isEnabled() || !action.isShown() || !action.hasWindowFocus()
                || owner.isFinishing() || owner.isDestroyed() || !needsOverlay(owner)) return;
        PrivilegeBridge bridge = PrivilegeBridge.get(owner);
        if (!bridge.isModeReady(AppPreferences.getPrivilegeMode(owner))) {
            settings(owner);
            return;
        }
        checking.accept(true);
        bridge.grantToolkitOverlay(ignored -> {
            if (owner.isFinishing() || owner.isDestroyed()) return;
            checking.accept(false);
            if (action.isShown() && action.hasWindowFocus() && needsOverlay(owner)) settings(owner);
        });
    }

    private static void settings(Activity owner) {
        try {
            owner.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + owner.getPackageName())));
        } catch (RuntimeException missing) {
            Toast.makeText(owner, "Open Android Settings → Special app access → Display over other apps.",
                    Toast.LENGTH_LONG).show();
        }
    }
    private void toast(String text){Toast.makeText(owner,text,Toast.LENGTH_LONG).show();}
}
