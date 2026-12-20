package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** Runs only under the API 35 emulator gate in ShortcutActionMenuInstrumentation. */
final class ShortcutSlotChecks {
    private final Instrumentation host;
    private final Context context;
    private int checks;
    private AlertDialog dialog;
    private View panel;
    private ShortcutDraft draft;
    private int done;
    private int picked;
    private final String[] apps={"app.test.alpha","app.test.beta","app.test.gamma","app.test.delta"};
    private final String[] empty={"","","",""};
    private final boolean[] all={true,true,true,true};
    private final boolean[] none=new boolean[4];

    ShortcutSlotChecks(Instrumentation host) {
        this.host=host;
        context=host.getTargetContext();
    }
    private void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    int run() throws Throwable {
        check(!ControlOverlayService.isRunning() && !PrivilegeBridge.get(context).isConnected(),"controller inactive");
        check(SettingsBackup.canRestore(context),"restore precondition");
        check("Send remote command".equals(AppPreferences.ShortcutAction.SEND_IR.label),"missing remote command");
        var before=SettingsBackup.capture(context);
        try {
            remoteChecks();
            assignments();
            gestures();
        } finally { SettingsBackup.restore(context,before); }
        Activity activity=host.startActivitySync(new Intent(context,ButtonRemappingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            verifyPositions(activity);
            for(String phrase:new String[]{"Turn on head tracking","Enable head tracking","Head tracking on",
                    "Switch to three degrees of freedom","Switch to 3 degrees of freedom","Enable 3DoF","Switch to 3 D O F"})
                verifyTracking(phrase,VoiceWindow.TRACK);
            for(String phrase:new String[]{"Turn off head tracking","Disable head tracking","Head tracking off",
                    "Switch to zero degrees of freedom","Switch to 0 degrees of freedom","Disable 3DoF"})
                verifyTracking(phrase,VoiceWindow.FIXED);
            verifyTracking("Turn on 3D",VoiceWindow.THREE);
            verifyTracking("Turn off 3D",VoiceWindow.TWO);
            for(String phrase:new String[]{"Do not turn on head tracking","Enable head tracking for Maps",
                    "Never disable head tracking","Switch to six degrees of freedom"})
                check(VoiceWindow.parse(phrase,null)==null,"no tracking shortcut for "+phrase);
            verifyReveal(activity);
            verifyHome(activity);
            for (boolean draw : new boolean[]{true,false}) {
                ui(()->open(activity,draw));
                snapshot(draw ? "draw" : "button");
                if (draw) ui(()->{
                    showCaption();
                    var copy=(android.widget.TextView)view("copy-window");
                    int[] from=new int[2], to=new int[2], first=new int[2];
                    caption().getLocationOnScreen(from);
                    copy.getLocationOnScreen(to);
                    view("menu-choice-0").getLocationOnScreen(first);
                    boolean beside=from[1]==to[1] && from[0]+caption().getWidth()+PodUi.dp(context,12)<=to[0];
                    boolean stacked=from[1]+caption().getHeight()<=to[1];
                    check((beside || stacked) && to[1]+copy.getHeight()<=first[1],
                            "separate tap areas above the first action, gap="+(to[0]-from[0]-caption().getWidth())
                                    +" vertical="+(to[1]-from[1])+" next="+(first[1]-to[1]-copy.getHeight()));
                    int needed=copy.getPaddingLeft()+copy.getPaddingRight()+caption().getPaddingLeft()
                            +caption().getPaddingRight()+PodUi.dp(context,12)
                            +(int)Math.ceil(copy.getPaint().measureText(copy.getText().toString()))
                            +(int)Math.ceil(copy.getPaint().measureText("Show selection\u2002   ·   App drawer"));
                    check(beside==(needed<=((View)copy.getParent()).getWidth()),"Draw links fit measured width");
                    check(copy.getHeight()>=PodUi.dp(context,48) && caption().getHeight()>=PodUi.dp(context,48),
                            "both targets keep full height");
                    check(copy.getText().toString().replace(LastWords.NO_BREAK, ' ').equals("Copy to Multi-window · 2D"),"named 2D copy");
                    capture("copy");
                });
                ui(()->{
                    statuses("Saved", "Not set", "Saved", "Saved");
                    check(draft.indices[2] < 0,"missing 2D action clears stale inherited index");
                    pick(12,1);
                    check(draft.pending().isEmpty(),"unchanged action");
                    pick(28,1);
                    statuses("Not saved","Not set","Not saved","Not saved");
                    check(draft.pending().equals("1 combination changed"),"linked choice counted once");
                    pick(12,1);
                    check(draft.pending().isEmpty(),"reverting clears change");
                    click("3d");
                    check(view("single").isSelected() && view("3d").isSelected(),"separate controls");
                    check(view("inherit").isSelected(),"linked on upgrade");
                    click("inherit");
                    check(!draft.linked[3] && draft.touched[3],"unlink");
                    pick(11,3);
                    statuses("Not saved","Not set","Saved","Not saved");
                    check(draft.pending().equals("1 combination changed"),"one edit, two highlighted tabs");
                });
                snapshot(draw ? "draw3" : "button3");
                ui(()->{
                    click("multi");
                    statuses("Not saved","Not set","Not set","Not set");
                    check(view("multi").isSelected() && view("3d").isSelected(),"3D retained");
                    if(draw) {
                        pick(AppPreferences.ShortcutAction.RECENTER_VIEW.code,2);
                        check(view("copy-window").getVisibility()==View.GONE,"no incompatible copy");
                    }
                    pick(30,2);
                    if(draw) check(((android.widget.TextView)view("copy-window")).getText().toString().replace(LastWords.NO_BREAK, ' ')
                            .equals("Copy to Single-window · 3D"),"named 3D copy");
                    check(view("single").requestFocusFromTouch() && view("single").isFocused(),
                            "focus inactive window tab");
                    check(!view("single").isSelected() && view("multi").isSelected() && view("3d").isSelected()
                            && picked==2 && draft.code(2)==30,
                            "D-pad focus keeps Multi 3D selected");
                });
                snapshot(draw ? "draw-multi3" : "button-multi3");
                ui(()->{
                    click("2d");
                    pick(31,0);
                    statuses("Saved","Not saved","Not saved","Not saved");
                });
                snapshot(draw ? "draw-multi2" : "button-multi2");
                ui(()->{
                    click("single");
                    pick(12,1);
                    check(draft.code(0)==31 && draft.code(1)==12 && draft.code(2)==30 && draft.code(3)==11,"isolation");
                    click("3d");
                    check(draft.pending().equals("3 combinations changed"),"only changed assignments count");
                    click("inherit");
                    check(draft.pending().equals("2 combinations changed"),"restoring original link");
                    check(draft.code(3)==12 && draft.linked[3],"relink");
                    if(draw) {
                        click("copy-window");
                        check(draft.code(2)==12 && !draft.linked[2],"explicit copy within format");
                        check(draft.code(0)==31,"copy does not affect 2D");
                        click("menu-done");
                        check(done==1 && draft.current==3 && !dialog.isShowing(),"Done");
                    } else {
                        dialog.cancel();
                        check(done==1,"Cancel");
                    }
                });
            }
        } finally {host.runOnMainSync(()->{if(dialog!=null)dialog.dismiss();activity.finish();});}
        check(!ControlOverlayService.isRunning() && !PrivilegeBridge.get(context).isConnected(),"no backend");
        return checks;
    }

    private void assignments() throws Exception {
        for (int before : ShortcutSlots.ALL) for (int after : ShortcutSlots.ALL) {
            check(ShortcutSlots.current(before,1,after,1) == (before==after),"exact live match");
            check(!ShortcutSlots.current(before,1,after,3),"mode changed and returned");
        }
        check(ShortcutSlots.fresh(200,1400) && !ShortcutSlots.fresh(200,1401)
                && !ShortcutSlots.fresh(202,201),"stale queue");
        int[] launch={5,5,5,5};
        check(ShortcutSlots.resolve(0,null)==-1 && ShortcutSlots.resolve(-1,true)==-1,"unknown mode");
        for(int slot:ShortcutSlots.ALL) {
            check(ShortcutSlots.resolve(slot&1,slot>=2)==slot,"mode index");
            for(int source=0;source<=7;source++) {
                var offered=ShortcutActionChoices.slotChoices(slot,source==7?ShortcutActionChoices.DRAW:source);
                check(offered.contains(AppPreferences.ShortcutAction.TOGGLE_AI3D)==(slot>=2),"AI 3D");
                check(offered.contains(AppPreferences.ShortcutAction.DISPLAY_2D)==(slot>=2),"switch to 2D");
                check(offered.contains(AppPreferences.ShortcutAction.DISPLAY_3D)==(slot<2),"switch to 3D");
                check(offered.contains(AppPreferences.ShortcutAction.DISPLAY_TOGGLE),"toggle");
                check(offered.contains(AppPreferences.ShortcutAction.RECENTER_VIEW)==((slot&1)==0),"multi only");
                check(offered.contains(AppPreferences.ShortcutAction.VOICE_COMMANDS),"voice commands");
                check(offered.contains(AppPreferences.ShortcutAction.GESTURE_CONTROLS),"gesture list");
                int start=0;
                if (source<=2) check(offered.get(start++)==AppPreferences.ShortcutAction.NATIVE_DEFAULT,
                        "native default leads the action list");
                if (source==0) check(offered.get(start++)==AppPreferences.ShortcutAction.NONE,"native block second");
                if(slot>=2) {
                    check(offered.get(start)==AppPreferences.ShortcutAction.TOGGLE_AI3D
                            && offered.get(start+1)==AppPreferences.ShortcutAction.DISPLAY_2D,"3D actions first after defaults");
                    start+=2;
                }
                if((slot&1)==0) {
                    for(int k=0;k<7;k++) check(ExternalShortcutPolicy.multiOnly(offered.get(start++).code),
                            "Multi-window actions first");
                }
                check(new java.util.HashSet<>(offered).size()==offered.size(),"unique choices");
                for(int k=start;k<offered.size();k++) check(!ExternalShortcutPolicy.multiOnly(offered.get(k).code),
                        "shared section");
                for(var action:offered) check(ShortcutSlots.allowed(slot,action.code),"restriction "+slot+"/"+action);
            }
        }
        for (int source : new int[]{3, ShortcutActionChoices.DRAW}) {
            ShortcutDraft targets=new ShortcutDraft(source,1,d->{});
            for (var action : new AppPreferences.ShortcutAction[]{AppPreferences.ShortcutAction.LAUNCH_APP,
                    AppPreferences.ShortcutAction.SYSTEM_ASSISTANT,AppPreferences.ShortcutAction.RUN_AUTOMATION,
                    AppPreferences.ShortcutAction.SEND_IR}) {
                targets.indices[1]=targets.choices.get(1).indexOf(action);
                String[] keys=action==AppPreferences.ShortcutAction.SYSTEM_ASSISTANT && !targets.draw
                        ? targets.assistants : targets.targets;
                keys[1]="one";
                targets.rememberAssignments();
                keys[1]="two";
                targets.updateChanges();
                check(targets.touched[1],"target changed for "+action);
                keys[1]="one";
                targets.updateChanges();
                check(!targets.touched[1],"target restored for "+action);
            }
        }
        var prefs=context.getSharedPreferences("inair_os_toolkit",0);
        prefs.edit().putString("home_external_action_single","TOGGLE_AI3D")
                .remove("home_external_action_single_3d").commit();
        check(AppPreferences.getExternalActionCode(context,1,0)!=11
                && AppPreferences.getExternalActionCode(context,3,0)==11,"legacy AI");
        AppPreferences.saveShortcutSlots(context,0,launch,apps,empty,new boolean[]{false,true,false,false},none);
        check(AppPreferences.getExternalActionCode(context,3,0)==11,"legacy override preserved");
        for(int source=0;source<7;source++) {
            AppPreferences.saveShortcutSlots(context,source,launch,apps,empty,all,none);
            for(int slot:ShortcutSlots.ALL) {
                check(AppPreferences.getExternalActionCode(context,slot,source)==5,"action "+source+"/"+slot);
                check(apps[slot].equals(AppPreferences.getExternalAppPackage(context,slot,source)),"app "+source+"/"+slot);
            }
        }
        var copy=SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(context)));
        SettingsBackup.resetPortable(context);
        for(int i=0;i<7;i++) check(!apps[3].equals(AppPreferences.getExternalAppPackage(context,3,i)),"reset");
        SettingsBackup.restore(context,copy);
        for(int source=0;source<7;source++) {
            for (int slot:ShortcutSlots.ALL)
                check(apps[slot].equals(AppPreferences.getExternalAppPackage(context,slot,source)),"restore "+source+"/"+slot);
            AppPreferences.saveShortcutSlots(context,source,launch,apps,empty,all,new boolean[]{false,false,true,true});
            check(apps[1].equals(AppPreferences.getExternalAppPackage(context,3,source)),"target inheritance");
        }
        AppPreferences.saveShortcutSlots(context,0,new int[]{3,3,3,3},empty,apps,all,none);
        check(apps[3].equals(AppPreferences.getExternalAssistantPackage(context,3,0)),"assistant");
    }

    private void gestures() throws Exception {
        float[] sample=new float[DrawGestureMatcher.POINTS*2];
        for(int i=0;i<sample.length;i++)sample[i]=(float)i/sample.length;
        var g=new DrawGestureStore.Gesture(1,"Example",true,1,new int[]{5,5,5,5},apps,
                new float[][]{sample},DrawGestureStore.RUN_RELEASE);
        check(DrawGestureStore.save(context,g),"save gesture");
        var saved=DrawGestureStore.find(context,1);
        check(DrawModeController.actionFor(saved,-1)<0,"unknown slot blocked");
        for(int slot:ShortcutSlots.ALL) {
            check(DrawModeController.actionFor(saved,slot)==5,"draw action");
            check(apps[slot].equals(saved.target(slot)),"draw target");
        }
        var legacy=new DrawGestureStore.Gesture(2,"Legacy",true,1,new int[]{11,5},
                new String[]{"",apps[1]},g.samples(),0);
        var old=DrawGestureStore.decode(DrawGestureStore.encode(List.of(legacy))).get(0);
        check(old.action(0)==6 && old.action(2)==11 && old.inherits(3) && old.target(3).equals(apps[1]),"older drawings");
        var invalid=new DrawGestureStore.Gesture(3,"Invalid",true,1,new int[]{5,5,31,5},apps,g.samples(),0);
        check(DrawGestureStore.validate(invalid)==null,"reject invalid 3D action");
        var hints=DrawHintCatalog.encode(List.of(saved),true,DrawGestureMatcher.NORMAL,(item,slot)->item.target(slot));
        check(hints[0]==5 && DrawHintCatalog.decode(hints)!=null,"4-way hint round trip");
        check(DrawHintCatalog.decode(java.util.Arrays.copyOf(hints,hints.length-1))==null,"truncated hints");
    }

    private void ui(Runnable job) throws Throwable {
        Throwable[] failure={null};
        host.runOnMainSync(()->{try{job.run();}catch(Throwable x){failure[0]=x;}});
        if(failure[0]!=null)throw failure[0];
        host.waitForIdleSync();
    }
    private View view(String tag) {
        View v=panel.findViewWithTag("shortcut-"+tag);
        check(v!=null,"missing "+tag);
        return v;
    }
    private void statuses(String... states) {
        int i=0;
        for (String tag : new String[]{"single","multi","2d","3d"}) {
            var label=(android.widget.TextView)view(tag);
            String want=states[i++];
            check(label.getText().toString().endsWith("\n"+want),tag+" should say "+want);
            check(label.getContentDescription().toString().endsWith(", "+want),"spoken status "+tag);
        }
    }

    private void click(String tag) {
        View v=view(tag);
        check(v.isShown()&&v.isEnabled()&&v.performClick(),"click "+tag);
    }
    private void pick(int code,int slot) {
        int i=draft.choices.get(slot).indexOf(AppPreferences.ShortcutAction.fromCode(code));
        picked=-1;
        click("menu-choice-"+i);
        check(picked==slot && draft.code(slot)==code,"choice "+slot+"/"+code);
    }
    private void open(Activity activity,boolean draw) {
        open(activity,draw?ShortcutActionChoices.DRAW:3);
    }
    private void open(Activity activity,int source) {
        draft=new ShortcutDraft(source,1,d->done++);
        for(int slot:ShortcutSlots.ALL) {
            var offered=draft.choices.get(slot);
            String[] labels=new String[offered.size()],details=new String[offered.size()];
            int[] sections=new int[offered.size()];
            for(int i=0;i<labels.length;i++) {
                var a=offered.get(i);
                labels[i]=source==0 ? AppPreferences.HomeAction.fromCode(a.code).label
                        + (a.code==0 ? "  ·  Default" : "") : ShortcutActionChoices.label(a,source);
                details[i]=ShortcutActionChoices.detail(a,source);
                sections[i]=ShortcutActionChoices.slotSection(a,slot);
            }
            draft.rows[slot]=new ShortcutActionMenu.ModeList(labels,slot==0 ? -1 : offered.indexOf(AppPreferences.ShortcutAction.APP_DRAWER),
                    sections,details,slot).withDestinations(offered);
            draft.linked[slot]=slot>=2;
        }
        dialog=ShortcutActionMenu.showSlots(activity,source==0?"Long-press Home":
                source==ShortcutActionChoices.DRAW?"What this gesture does":"Bottom edge hold",draft,
                (slot,i,stage)->{picked=slot;stage.run();});
        panel=dialog.getWindow().getDecorView();
    }
    private void remoteChecks() throws Exception {
        check(ShortcutSlots.applies(1,true).equals("Single-window · 2D & 3D")
                && ShortcutSlots.applies(0,false).equals("Multi-window · 2D")
                && ShortcutSlots.applies(3,false).equals("Single-window · 3D"),"shared and separate mode labels");
        for (var kind : RemoteShortcut.Kind.values()) {
            for (boolean approved : new boolean[]{false,true}) {
                var seen=new java.util.HashSet<String>();
                for (var o:RemoteShortcut.options(kind,approved,approved,approved))
                    check(VoiceTv.COMMANDS.contains(o.command()) && seen.add(o.command()),"unique known command");
                check(seen.contains("tv_play"),"play control");
                boolean tv=kind==RemoteShortcut.Kind.SAMSUNG || kind==RemoteShortcut.Kind.VIZIO
                        || kind==RemoteShortcut.Kind.LG && approved;
                check(seen.contains("tv_input")==tv,"input filtered");
                check(seen.contains("tv_channel")==((tv && kind!=RemoteShortcut.Kind.VIZIO)
                        || kind==RemoteShortcut.Kind.ROKU),"channel entry filtered");
                if (kind==RemoteShortcut.Kind.LG || kind==RemoteShortcut.Kind.SAMSUNG)
                    check(seen.contains("tv_on")==approved,"wake setup first");
            }
        }
        for (String bad:new String[]{"rc:","rc:123","rc:"+"z".repeat(32),"rc:"+"a".repeat(32)+"|power"})
            check(!RemoteShortcut.valid(bad),"malformed reference");
        check(RemoteShortcut.valid("ir:3|power")&&!RemoteShortcut.network("ir:3|power"),"legacy IR");
        String id="webos:fake1231";
        check(!new RemoteShortcut.Binding(id,"tv_play","7").allowed()
                && !new RemoteShortcut.Binding(id,"tv_channel","-").allowed()
                && !new RemoteShortcut.Binding(id,"tv_reset","").allowed()
                && new RemoteShortcut.Binding(id,"tv_channel","11-1").allowed(),"exact commands and channel bounds");
        boolean enabled=AppPreferences.areRemoteCastControlsEnabled(context);
        var records=WebOsDevices.records(context);
        try {
            AppPreferences.setRemoteCastControlsEnabled(context,true);
            records.edit().putString(id,new org.json.JSONObject().put("name","Test TV").put("host","invalid").toString()).apply();
            var play=new RemoteShortcut.Binding(id,"tv_play","");
            String key=RemoteShortcut.bind(context,play);
            check(RemoteShortcut.network(key)&&!IrSend.valid(key)&&key.equals(RemoteShortcut.bind(context,play)),"stable binding");
            check(RemoteShortcut.title(context,key).equals("Test TV · Play"),"label");
            String unavailable=RemoteShortcut.bind(context,new RemoteShortcut.Binding(id,"tv_on",""));
            check(RemoteShortcut.title(context,unavailable).equals("Test TV · Command unavailable"),
                    "missing wake prevents misleading label");
            check(RemoteShortcut.run(context,unavailable,()->true).startsWith("Check permissions"),
                    "missing wake rejected before transport");
            check(VoiceTv.STOPPED.equals(RemoteShortcut.run(context,key,()->false)),"cancel before transport");
            String[] refs={key,key,key,key}, blank={"","","",""};
            AppPreferences.saveShortcutSlots(context,0,new int[]{29,29,29,29},refs,blank,
                    new boolean[]{true,true,true,true},new boolean[4]);
            var data=SettingsBackup.encode(SettingsBackup.capture(context));
            var decoded=SettingsBackup.decode(data);
            SettingsBackup.restore(context,decoded);
            for (int slot:ShortcutSlots.ALL) check(AppPreferences.getExternalAppPackage(context,slot,0).equals(key),
                    "remote reference backup");
            AppPreferences.setRemoteCastControlsEnabled(context,false);
            check(RemoteShortcut.DISABLED.equals(RemoteShortcut.run(context,key,()->true)),"off prevents dispatch");
            AppPreferences.setRemoteCastControlsEnabled(context,true);
            VoiceTv.forget(context,id);
            check(RemoteShortcut.MISSING.equals(RemoteShortcut.run(context,key,()->true))
                    && !RemoteShortcut.bind(context,play).equals(key),"forget and re-add cannot redirect");
        } finally {
            RemoteShortcut.clear(context);
            records.edit().remove(id).apply();
            AppPreferences.setRemoteCastControlsEnabled(context,enabled);
        }
    }

    private View caption() {
        return panel.findViewWithTag("external-mode-tabs-caption");
    }

    // draft.current is the initial slot until Done. Follow what the user sees while editing.
    private int visibleMode() {
        return (view("3d").isSelected() ? 2 : 0) | (view("single").isSelected() ? 1 : 0);
    }

    private View selectedRow() {
        return view("menu-choice-"+draft.indices[visibleMode()]);
    }

    private boolean visible(View row) {
        var scroll=(android.widget.ScrollView)view("menu-scroll");
        var bounds=new android.graphics.Rect();
        row.getDrawingRect(bounds);
        scroll.offsetDescendantRectToMyCoords(row,bounds);
        return bounds.top>=scroll.getScrollY()+scroll.getPaddingTop()
                && bounds.bottom<=scroll.getScrollY()+scroll.getHeight()-scroll.getPaddingBottom();
    }

    // The caption shares the scrolling area with the list on short screens.
    private void showCaption() {
        var scroll=(android.widget.ScrollView)view("menu-scroll");
        View link=caption();
        if (scroll.findViewWithTag("external-mode-tabs-caption")!=null) {
            var bounds=new android.graphics.Rect();
            link.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(link,bounds);
            scroll.scrollTo(0, bounds.top-PodUi.dp(context,4));
        }
        var visibleArea=new android.graphics.Rect();
        check(link.getLocalVisibleRect(visibleArea) && visibleArea.contains(link.getWidth()/2,link.getHeight()/2),
                "caption tap point clipped "+visibleArea+" view="+link.getWidth()+"x"+link.getHeight()
                        +" in viewport "+scroll.getHeight()+" at "+scroll.getScrollY());
    }

    private void waitForFocus(View target,String stage) throws Throwable {
        boolean[] ready={false};
        // Focus can flicker while Android switches windows: wait until it has stayed for 200 ms.
        for(int i=0,steady=0;i<100;i++){
            host.runOnMainSync(()->ready[0]=target.hasWindowFocus() && target.isShown());
            steady=ready[0]?steady+1:0;
            if(steady>5) return;
            android.os.SystemClock.sleep(40);
        }
        ui(()->{throw new AssertionError("focus timeout at "+stage+" active="+target.hasWindowFocus()
                +" shown="+target.isShown()+" attached="+target.isAttachedToWindow()+" dialog="+dialog.isShowing()
                +" owner="+target.getContext().getClass().getSimpleName());});
    }

    private void checkGearReturn(String tag, Class<?> type) throws Throwable {
        var monitor=host.addMonitor(type.getName(),null,false);
        try {
            waitForFocus(panel,"origin "+tag);
            int[] state=new int[3];
            ui(()->{
                state[0]=view("menu-scroll").getScrollY();
                state[1]=draft.code(0);
                state[2]=draft.code(2);
                check(view("single").isSelected() && view("3d").isSelected(),"initial slot");
                check(view(tag).performClick(),"open "+tag);
            });
            var page=host.waitForMonitorWithTimeout(monitor,5000);
            check(page!=null && type.isInstance(page),"activity for "+tag);
            waitForFocus(page.getWindow().getDecorView(),"settings "+tag);
            ui(page::onBackPressed);
            waitForFocus(panel,"picker "+tag);
            ui(()->{
                check(dialog.isShowing() && panel.hasWindowFocus() && view("single").isSelected()
                        && view("3d").isSelected(),"return to picker "+tag+" dialog="+dialog.isShowing()
                        +" focus="+panel.hasWindowFocus()+" single="+view("single").isSelected()+" 3d="+view("3d").isSelected());
                check(state[0]==view("menu-scroll").getScrollY() && state[1]==draft.code(0)
                        && state[2]==draft.code(2) && done==0,"draft and scroll after "+tag);
            });
        } finally { host.removeMonitor(monitor); }
    }

    private void verifyTracking(String phrase,VoiceWindow expected) {
        var heard=VoiceWindow.parse(phrase,null);
        check(heard!=null && VoiceWindow.from(heard.command().id())==expected,"voice action for "+phrase);
    }

    private void verifyPositions(Activity activity) throws Throwable {
        for (int source : new int[]{ShortcutActionChoices.DRAW, 0, 3}) {
            ui(()->{
                open(activity,source);
                check(panel.findViewWithTag("shortcut-menu-position-header")==null,"no position in Single");
                click("multi");
                check(panel.findViewWithTag("shortcut-menu-position-header")!=null,"missing Set window position");
                picked=-1;
            });
            android.os.SystemClock.sleep(280);
            ui(()->{
                View row=view("menu-position-header");
                check(!row.isSelected() && row.isFocusable() && row.getHeight()>=PodUi.dp(context,48),"position header");
                check(!view("menu-position-panel").isShown(),"starts folded");
                row.requestRectangleOnScreen(new android.graphics.Rect(0,0,row.getWidth(),row.getHeight()),true);
                check(row.requestFocusFromTouch(),"D-pad can reach position");
                click("menu-position-header");
                check(picked==-1 && done==0 && draft.indices[0]<0 && draft.pending().isEmpty(),"opening never edits");
            });
            android.os.SystemClock.sleep(240);
            ui(()->{
                var options=(android.view.ViewGroup)view("menu-position-panel");
                check(options.isShown() && options.getChildCount()==3,"three positions");
                View head=view("menu-position-header"), group=view("menu-position-group");
                View hint=view("menu-position-detail");
                check(hint.isShown() && "Applies to the focused app window".contentEquals(
                        ((android.widget.TextView)hint).getText().toString().replace(LastWords.NO_BREAK,' ')),
                        "focused app hint stays above the choices "+hint.isShown()+" "+((android.widget.TextView)hint).getText());
                check(head.getParent()==group && options.getParent()==group && group.getBackground()!=null,
                        "one outlined group");
                check(head.getWidth()==options.getWidth() && options.getTop()==head.getBottom()
                        && options.getPaddingLeft()>0 && group.getWidth()==((View)group.getParent()).getWidth()
                        -((View)group.getParent()).getPaddingLeft()-((View)group.getParent()).getPaddingRight(),
                        "full width header attached to inset choices");
                check(((android.widget.LinearLayout)options).getOrientation()==android.widget.LinearLayout.VERTICAL
                        && ((android.widget.LinearLayout)options).getDividerDrawable()!=null, "one divided position list");
                int[] codes={26,27,25};
                for(int k=0;k<3;k++) {
                    View child=options.getChildAt(k);
                    int i=draft.choices.get(0).indexOf(AppPreferences.ShortcutAction.fromCode(codes[k]));
                    check(child==view("menu-choice-"+i) && child.isFocusable(),"matches original id");
                    check(child.getWidth()==options.getWidth()-options.getPaddingLeft()-options.getPaddingRight()
                            && (k==0 || child.getTop()>options.getChildAt(k-1).getBottom()), "stacked positions span available width");
                    check(child.getHeight()>=PodUi.dp(context,48) && child.getWidth()>0,"position hit area");
                    check(child.getContentDescription().toString().startsWith(
                            WindowPositionRules.label(WindowPositionRules.ORDER[k])),"matches Set position");
                    check(child.getLeft()>=0 && child.getRight()<=options.getWidth() && child.getBottom()<=options.getHeight(),"no clipping");
                    pick(codes[k],0);
                    check(view("menu-position-header").isSelected() && view("menu-position-header")
                            .getContentDescription().toString().contains(WindowPositionRules.label(WindowPositionRules.ORDER[k])),
                            "header matches choice");
                    check(draft.linked[2] && draft.code(2)==codes[k],"3D follows 2D position");
                }
                check(view("menu-choice-"+draft.choices.get(0).indexOf(AppPreferences.ShortcutAction.RECENTER_VIEW))
                        .getParent()!=options,"Recenter view independent");
                if(source==ShortcutActionChoices.DRAW) check(!view("copy-window").isShown(),"no Single copy");
                pick(27,0);
            });
            android.os.SystemClock.sleep(220);
            ui(()->{
                var option=selectedRow();
                option.requestFocusFromTouch();
                option.requestRectangleOnScreen(new android.graphics.Rect(0,0,option.getWidth(),option.getHeight()),true);
                if(source==ShortcutActionChoices.DRAW) {
                    View group=view("menu-position-group");
                    if(group.getHeight()<=view("menu-scroll").getHeight())
                        group.requestRectangleOnScreen(new android.graphics.Rect(0,0,group.getWidth(),group.getHeight()),true);
                    capture("positions");
                }
                click("menu-position-header");
                check(!option.isShown() && view("menu-position-header").isSelected()
                        && view("menu-position-detail").isShown() && view("menu-position-group").getBackground()==null,
                        "collapsed selected summary");
            });
            android.os.SystemClock.sleep(210);
            ui(()->{
                View row=view("menu-position-header");
                row.requestRectangleOnScreen(new android.graphics.Rect(0,0,row.getWidth(),row.getHeight()),true);
                if(source==ShortcutActionChoices.DRAW) capture("folded");
                showCaption();
                check(caption().performClick(),"reveal position");
            });
            android.os.SystemClock.sleep(320);
            ui(()->{
                check(selectedRow().isShown() && visible(selectedRow()) && selectedRow().getForeground()!=null,
                        "find the actual position inside a folded group");
                check(draft.code(0)==27 && done==0,"reveal position has no side effect");
                click("3d");
                check(view("menu-position-header").isSelected(),"inherited summary");
                click("menu-position-header");
                pick(26,2);
                check(!draft.linked[2] && draft.code(0)==27 && draft.code(2)==26,"independent 3D position");
                pick(8,2);
                check(!view("menu-position-header").isSelected(),"clear stale position state");
                click("single");
                check(panel.findViewWithTag("shortcut-menu-position-header")==null,"no position in Single 3D");
                int ir=draft.choices.get(3).indexOf(AppPreferences.ShortcutAction.SEND_IR);
                check(view("menu-choice-"+ir).getContentDescription().toString().contains(
                        "saved TV, streaming device or IR button"),"sender explanation");
                View gear=view("remote-settings");
                check(gear.isShown() && gear.isFocusable() && gear.isClickable()
                        && "Paired devices".contentEquals(gear.getContentDescription())
                        && gear.getLayoutParams().width>=PodUi.dp(context,48),"independent remote gear");
                check(!view("menu-choice-"+ir).isSelected(),"gear available before mapping");
                check(gear.getParent()!=view("menu-choice-"+ir),"remote gear anchored to title");
            });
            host.waitForIdleSync();
            ui(()->{
                View gear=view("remote-settings");
                var heading=(android.widget.LinearLayout)gear.getParent();
                var title=(android.widget.TextView)heading.getChildAt(0);
                var lines=title.getLayout();
                for(int l=1;l<lines.getLineCount();l++)
                    if(!Character.isWhitespace(title.getText().charAt(lines.getLineStart(l)-1)))
                        throw new AssertionError("mid-word break in remote title");
                check(lines.getLineCount()<=3,"whole words in remote title");
                check(gear.getHeight()>=PodUi.dp(context,48) && gear.getLeft()==title.getRight()
                        && title.getWidth()>0 && gear.getRight()<=heading.getWidth(),"remote title and gear fit");
                var scroll=(android.widget.ScrollView)view("menu-scroll");
                var area=new android.graphics.Rect();
                gear.getDrawingRect(area);
                scroll.offsetDescendantRectToMyCoords(gear,area);
                scroll.scrollTo(0,area.top-PodUi.dp(context,20));
                centered(gear,"remote gear");
                centered(view("voice-settings"),"voice gear");
                if(source==ShortcutActionChoices.DRAW)capture("gear-draw");
                if(source==0)capture("gear-button");
                View voice=view("voice-settings");
                check(voice.isShown() && voice.isClickable() && voice.isFocusable()
                        && "Open voice commands".contentEquals(voice.getContentDescription())
                        && voice.getWidth()>=PodUi.dp(context,48),"voice gear opens list separately");
                voice.getDrawingRect(area);
                scroll.offsetDescendantRectToMyCoords(voice,area);
                scroll.scrollTo(0,area.top-PodUi.dp(context,36));
                if(source==0)capture("gear-voice");
                voice.setHovered(true);gear.setHovered(true);
                voice.jumpDrawablesToCurrentState();gear.jumpDrawablesToCurrentState();
                if(source==0)capture("gear-hover");
                voice.setHovered(false);gear.setHovered(false);
            });
            if(source==0) {
                checkGearReturn("voice-settings",VoiceCommandsActivity.class);
                checkGearReturn("remote-settings",TvRemoteSetupActivity.class);
            }
            ui(()->{
                dialog.cancel();
                check(done==0,"cancel discards position changes");
            });
        }
        var missing=IrBlaster.State.NONE;
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_AUTO,missing,true)==null,"idle hub usable");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_AUTO,missing,false)!=null,"no sender");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_AUTO,null,false)==null,"unknown not a warning");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_USB,missing,true)!=null,"USB only");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_HUB,IrBlaster.State.READY,false)!=null,"hub only");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_AUTO,IrBlaster.State.READY,false)==null,"ready USB");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_USB,IrBlaster.State.CONNECTING,false)==null,"connecting");
        check(ShortcutActionMenu.senderWarning(IrBlaster.VIA_USB,IrBlaster.State.FAILED,false)!=null,"unavailable USB");
    }

    /** How far the gear sits from the middle of its touch area, negative to the left. */
    private static float gearOffset(View gear) {
        return (gear.getPaddingLeft()-gear.getPaddingRight())/2f;
    }

    /** The hover highlight is drawn around the gear, not around its larger touch area. */
    private void centered(View gear,String name) {
        float[] at=HighlightCenter.measure(gear);
        check(at!=null,name+" has a highlight");
        check(Math.abs(at[0])<=1f && Math.abs(at[1])<=1f,"highlight centered on "+name+" "+at[0]+","+at[1]);
        check(at[2]>at[4]+PodUi.dp(context,8) && at[3]>at[5]+PodUi.dp(context,8),"room around "+name);
        // Starts 4 dp or more after the title.
        check((gear.getWidth()-at[2])/2f+gearOffset(gear)>=PodUi.dp(context,4),"highlight clear of the title, "+name);
        check(gear.getWidth()>=PodUi.dp(context,48) && gear.getHeight()>=PodUi.dp(context,48),"touch area "+name);
    }

    private void verifyReveal(Activity activity) throws Throwable {
        ui(()->open(activity,true));
        android.os.SystemClock.sleep(350);
        ui(()->pick(6,1)); // Nothing is at the far end of the Draw list.
        android.os.SystemClock.sleep(300);
        int[] at={0};
        ui(()->{
            View scroll=view("menu-scroll");
            scroll.scrollTo(0,0);
            showCaption();
            check(caption().getHeight()>=PodUi.dp(context,48),"full touch area");
            check(!visible(selectedRow()) || scroll.getHeight()>=((android.view.ViewGroup)scroll).getChildAt(0).getHeight(),
                    "last action starts offscreen unless the list fits");
            picked=-1;
            check(caption().performClick(),"caption click");
        });
        // An unattached view measured immediately after click misses a later scroll rollback.
        android.os.SystemClock.sleep(250);
        ui(()->{
            View row=selectedRow();
            at[0]=view("menu-scroll").getScrollY();
            check(visible(row),"Show selection settled outside viewport at y="+at[0]);
            check(row.isSelected() && row.getForeground()!=null,"Show selection settled without feedback");
            check(picked==-1 && done==0 && draft.code(1)==6,"jump does not stage or commit");
            capture("arrival");
            check(caption().performClick(),"repeat jump");
        });
        android.os.SystemClock.sleep(180);
        ui(()->{
            check(view("menu-scroll").getScrollY()==at[0] && selectedRow().getForeground()!=null,
                    "visible choice stays still and lights up");
            click("multi");
        });
        ui(()->{
            check(!caption().isEnabled() && !caption().isClickable() && !caption().isFocusable(),"no selection");
            click("single");
        });
        android.os.SystemClock.sleep(220);
        ui(()->{
            check(view("menu-scroll").getScrollY()==at[0] && visible(selectedRow()),"return after redraw");
            check(selectedRow().getForeground()==null,"no stale flash on tab change");
            check(caption().requestFocusFromTouch(),"keyboard caption");
            check(caption().performClick(),"keyboard reveal");
        });
        android.os.SystemClock.sleep(230);
        ui(()->check(selectedRow().isFocused() && visible(selectedRow()),"keyboard focus on checked action"));
        android.os.SystemClock.sleep(800);
        ui(()->{
            check(selectedRow().getForeground()==null && selectedRow().isSelected(),"temporary highlight expires");
            check(done==0 && picked==-1,"no callbacks from finding the selection");
            dialog.cancel();
        });
    }

    private void checkPair(View a, View b, View card) {
        check(a.getParent()==b.getParent(),"both Home actions share one group");
        if (card.getWidth()<PodUi.dp(context,320)) {
            check(a.getLeft()==b.getLeft() && a.getBottom()<b.getTop(),"stack on very narrow windows");
        } else {
            check(a.getRight()<b.getLeft() && a.getTop()==b.getTop() && a.getHeight()==b.getHeight(),
                    "equal-height Home actions side by side");
        }
    }

    private void verifyHome(Activity activity) throws Throwable {
        ui(()->open(activity,0));
        android.os.SystemClock.sleep(220);
        ui(()->{
            showCaption();
            caption().setHovered(true);
            capture("hover");
            Bitmap b=Bitmap.createBitmap(caption().getWidth(),caption().getHeight(),Bitmap.Config.ARGB_8888);
            caption().getBackground().draw(new Canvas(b));
            int min=b.getWidth(),max=-1;
            for(int x=0;x<b.getWidth();x++) for(int y=0;y<b.getHeight();y++) {
                if (android.graphics.Color.alpha(b.getPixel(x,y))>0) {min=Math.min(x,min);max=Math.max(x,max);}
            }
            b.recycle();
            check(max-min>PodUi.dp(context,40) && max-min<caption().getWidth()*0.65,"compact link feedback");
            var label=(android.widget.TextView)caption();
            int dot=label.getText().toString().indexOf('·');
            int space=label.getWidth()-label.getCompoundPaddingLeft()-label.getCompoundPaddingRight();
            boolean fits=label.getPaint().measureText("Show selection\u2002   ·   App drawer")<=space;
            check(fits ? label.getLineCount()==1 && dot>0 : label.getLineCount()==2 && dot<0,
                    "one line when the action fits, wrap without a dot otherwise");
            check(dot<0 || label.getLayout().getPrimaryHorizontal(dot)+label.getCompoundPaddingLeft()-max
                    >=PodUi.dp(context,6),"clear gap before the middle dot");
            caption().setHovered(false);
            pick(0,1);
        });
        android.os.SystemClock.sleep(220);
        ui(()->{
            showCaption();
            capture("native-pair");
            check(caption().performClick(),"find INAIR default");
        });
        for(String next:new String[]{"","3d","multi","2d"}) {
            if(!next.isEmpty()) ui(()->click(next));
            android.os.SystemClock.sleep(150);
            ui(()->{
                int mode=visibleMode();
                check(mode==switch(next){case "3d"->3;case "multi"->2;case "2d"->0;default->1;},"visible mode");
                var actions=draft.choices.get(mode);
                View a=view("menu-choice-"+actions.indexOf(AppPreferences.ShortcutAction.NATIVE_DEFAULT));
                View b=view("menu-choice-"+actions.indexOf(AppPreferences.ShortcutAction.NONE));
                checkPair(a,b,panel);
                check(((android.view.ViewGroup)a.getParent()).getChildCount()==2,"only two Home choices");
                for(View choice:new View[]{a,b}) {
                    var label=(android.widget.TextView)((android.view.ViewGroup)choice).getChildAt(0);
                    check(label.getLayout()!=null && label.getLayout().getHeight()<=label.getHeight()+1,
                            "Home label fits "+mode);
                }
                if (next.isEmpty()) check(a.getForeground()!=null && visible(a),"native default arrival");
                pick(6,mode);
                check(!a.isSelected() && a.getForeground()==null && b.isSelected(),"block only");
                view("menu-scroll").scrollTo(0,10000);
                check(caption().performClick(),"jump after staging block");
            });
            android.os.SystemClock.sleep(200);
            ui(()->check(visible(selectedRow()) && selectedRow().getForeground()!=null &&
                    draft.code(visibleMode())==6 && done==0,"find block after layout"));
        }
        ui(()->{
            dialog.cancel();
            check(done==0,"cancel native changes");
            var offered=ShortcutActionChoices.choices(false,1,0);
            String[] labels=new String[offered.size()];
            int[] sections=new int[labels.length];
            for(int i=0;i<labels.length;i++) {
                labels[i]=AppPreferences.HomeAction.fromCode(offered.get(i).code).label;
                sections[i]=ShortcutActionChoices.section(offered.get(i));
            }
            var data=new ShortcutActionMenu.ModeList(labels,0,sections,null,1);
            int[] result={-1};
            View card=ShortcutActionMenu.content(activity,"Long-press Home",false,data,i->result[0]=i,()->{});
            int width=View.MeasureSpec.makeMeasureSpec(PodUi.dp(context,400),View.MeasureSpec.EXACTLY);
            int height=View.MeasureSpec.makeMeasureSpec(PodUi.dp(context,650),View.MeasureSpec.AT_MOST);
            card.measure(width,height);
            card.layout(0,0,card.getMeasuredWidth(),card.getMeasuredHeight());
            int last=offered.indexOf(AppPreferences.ShortcutAction.NONE);
            View a=card.findViewWithTag("shortcut-menu-choice-0");
            View b=card.findViewWithTag("shortcut-menu-choice-"+last);
            checkPair(a,b,card);
            check(b.performClick() && result[0]==last && a.performClick() && result[0]==0,"Pod-only callbacks");
        });
    }

    private void snapshot(String id) throws Throwable {
        android.os.SystemClock.sleep(300);
        ui(()->{
            View header=view("menu-mode-tabs");
            check(header.getWidth()>0 && view("menu-done").getHeight()>0,"measured");
            for(String name:new String[]{"single","multi","2d","3d"}) {
                View v=view(name);
                check(v.isFocusable() && v.getWidth()>0 && v.getHeight()>0,"accessible "+name);
                var label=(android.widget.TextView)v;
                check(label.getLineCount()==2 && label.getLayout().getLineEnd(1)==label.getText().length()
                        && label.getLayout().getEllipsisCount(0)==0 && label.getLayout().getEllipsisCount(1)==0
                        && label.getLayout().getHeight()<=v.getHeight()-v.getPaddingTop()-v.getPaddingBottom(),
                        "unclipped "+name+" / "+label.getText());
                check(label.getHeight()>=PodUi.dp(context,48),"tap height "+name);
                Bitmap face=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);
                v.getBackground().draw(new android.graphics.Canvas(face));
                int tint=face.getPixel(v.getWidth()/2,v.getHeight()/2);
                face.eraseColor(0);
                v.draw(new android.graphics.Canvas(face));
                // Use the rendered view's own padding. An application context can have another scale.
                int longest=0;
                for(int y=v.getHeight()-v.getPaddingBottom();y<v.getHeight()-PodUi.dp(v.getContext(),5);y++) {
                    int run=0;
                    for(int x=v.getWidth()/4;x<v.getWidth()*3/4;x++) {
                        int pixel=face.getPixel(x,y);
                        run=android.graphics.Color.alpha(pixel)>200 ? run+1 : 0;
                        longest=Math.max(run,longest);
                    }
                }
                check(v.isSelected() ? longest>=PodUi.dp(v.getContext(),22) : longest<PodUi.dp(v.getContext(),4),
                        "selection underline "+id+"/"+name+" selected="+v.isSelected()+" px="+longest+" h="+v.getHeight()+" pad="+v.getPaddingBottom());
                face.recycle();
                int alpha=android.graphics.Color.alpha(tint);
                String state=name+" selected="+v.isSelected()+" focused="+v.isFocused()
                        +" hover="+v.isHovered()+" pressed="+v.isPressed()+" alpha="+alpha;
                if (v.isSelected()) {
                    check(alpha==(v.isPressed() || v.isHovered() && !v.isFocused() ? 64 : 40),"selected tint "+state);
                    int blue=android.graphics.Color.blue(tint),green=android.graphics.Color.green(tint);
                    check(name.endsWith("d") ? Math.abs(blue-green)<12 : blue>green+40,"accent "+name);
                } else {
                    int expected=v.isPressed() ? 96 : !v.isFocused() && v.isHovered() ? 56 : 0;
                    check(alpha==expected,"inactive tint "+state);
                }
            }
            View window=(View)view("single").getParent(),display=(View)view("2d").getParent();
            check(window.getHeight()==display.getHeight(),"matched pair heights");
            boolean stacked=((View)display.getParent()).getTop()>0;
            if (stacked) check(window.getWidth()==display.getWidth(),"stacked width");
            else check(Math.abs(2*window.getWidth()-3*display.getWidth())<5,"60/40 split");
            check(PodUi.windowClass(context)!=PodUi.WindowClass.PORTRAIT || stacked,"portrait stack");
            check(view("menu-scroll").getHeight()>0,"choices reachable");
            capture(id);
        });
    }

    private void capture(String id) {
        Bitmap b=Bitmap.createBitmap(panel.getWidth(),panel.getHeight(),Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(b));
        try(var stream=new FileOutputStream(new File(context.getExternalFilesDir(null),id+".png"))) {
            b.compress(Bitmap.CompressFormat.PNG,100,stream);
        }catch(Exception e){throw new AssertionError(e);}
        b.recycle();
    }
}
