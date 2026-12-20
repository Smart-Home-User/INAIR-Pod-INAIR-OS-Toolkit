package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.TextView;
import org.json.JSONObject;
import org.json.JSONArray;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic namespace only. Auth/QR/device entries are forbidden even as preference reads. */
public final class BackupRestoreInstrumentation extends Instrumentation {
    private static final Set<String> FIXTURE_STORES=Set.of(RemoteShortcut.STORE,"inair_os_toolkit","toolkit_trackpad","toolkit_shortcut",
            "widget_display","widget_navigation","toolkit_ai3d","toolkit_window_position","toolkit_app_drawer",
            "toolkit_reader","toolkit_pointer_test",BluetoothMouseSettings.STORE,CompassNorthSettings.STORE,
            DrawGestureStore.STORE,WallpaperStore.PREFS,PerAppAutomationSettings.STORE,AutomationGroups.STORE,
            ScrollSettings.STORE,IrRemotes.STORE,  // Scroll settings; IR remotes and their learned buttons
            DeviceGroups.STORE,  // Device groups and their members
            IrSteps.STORE,  // Automations' IR buttons
            PrivilegeBridge.SHIZUKU_STOP_STORE);  // Read when the connection code starts; never in a backup (Checks1122)
    private Context fixture;
    private int writes;
    private boolean portable871;
    private boolean automations901;
    private boolean largeList909;
    private boolean automationsFan910;
    private boolean automationPreview918;
    private boolean automationSwitch924;
    private boolean automations927;
    private boolean automations928;
    private boolean automations931;
    private boolean automations932;
    private boolean topBarMockups;  // design mockups only, not a release check
    private boolean topBar930;
    private String mockupVariants;
    private String automationViewport;
    private String legacyFile;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        portable871=args!=null&&"portable871".equals(args.getString("fixture"));
        automations901=args!=null&&"automations901".equals(args.getString("fixture"));
        largeList909=args!=null&&"automationsLargeList909".equals(args.getString("fixture"));
        automationsFan910=args!=null&&"automationsFan910".equals(args.getString("fixture"));
        automationPreview918=args!=null&&"automationPreview918".equals(args.getString("fixture"));
        automationSwitch924=args!=null&&"automationSwitch924".equals(args.getString("fixture"));
        automations927=args!=null&&"automations927".equals(args.getString("fixture"));
        automations928=args!=null&&"automations928".equals(args.getString("fixture"));
        automations931=args!=null&&"automations931".equals(args.getString("fixture"));
        automations932=args!=null&&"automations932".equals(args.getString("fixture"));
        topBarMockups=args!=null&&"topBarMockups".equals(args.getString("fixture"));
        topBar930=args!=null&&"topBar930".equals(args.getString("fixture"));
        mockupVariants=args==null?null:args.getString("variants");
        automationViewport=args==null?null:args.getString("viewport");
        legacyFile=args==null?null:args.getString("legacyFile");
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35
                    &&android.os.Process.myUid()>=10000&&"app.inairos.toolkit".equals(getTargetContext().getPackageName()),
                    "Owned ordinary-UID API35 emulator fixture required before setup");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real backend/controller before setup");
            if(portable871||automations901||largeList909||automationsFan910||automationPreview918||automationSwitch924||automations927||automations928||automations931||automations932||topBarMockups||topBar930){
                check(!AppPreferences.isControllerRequested(getTargetContext()),"Use a stopped emulator controller");
                start();return;
            }
            check(getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit()
                    .putBoolean("controller_requested",false).putBoolean("start_on_boot",false).commit(),"Isolate auto-start");
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);
            start();
        }catch(Throwable failure){Bundle result=new Bundle();result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
    }
    @Override public boolean onException(Object source, Throwable error) {
        if (automationsFan910 && source instanceof PerAppAutomationsActivity
                && error instanceof SecurityException && error.getMessage() != null
                && error.getMessage().contains(InairSettings.FAN_AVAILABLE)) {
            Bundle result = new Bundle();
            result.putString("result", "FAIL: Automations read the restricted fan setting during launch");
            finish(0, result);
            return true;
        }
        return super.onException(source, error);
    }

    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real backend/controller");
        if (topBar930) {
            TopBarChecks930.check(this, getTargetContext());
            result.putString("result", "PASS: Clear top bar, Save hidden until changed, Settings tabs in one track, line on scroll");
            finish(-1, result);
            return;
        }
        if (topBarMockups) {
            String width = automationViewport == null ? "default" : automationViewport;
            if (mockupVariants == null) TopBarMockups.capture(this, getTargetContext(), width);
            else TopBarMockups.capture(this, getTargetContext(), width, mockupVariants.split(","));
            result.putString("result", "PASS: top bar mockups captured");
            finish(-1, result);
            return;
        }
        if (automations932) {
            AutomationsInstrumentation.check932(this, getTargetContext());
            result.putString("result", "PASS: Run automation (choices, edge holds, Draw, runner checks), recenter and fullscreen when an app opens, automation ran popup");
            finish(-1, result);
            return;
        }
        if (automations931) {
            AutomationsInstrumentation.check931(this, getTargetContext());
            result.putString("result", "PASS: 3D display mode triggers (cards, editor, window mode, helper logic), Pause media on disconnect, Copy to another app, Recent runs");
            finish(-1, result);
            return;
        }
        if (automations928) {
            AutomationsInstrumentation.check928(this, getTargetContext());
            result.putString("result", "PASS: External display section and connect editor (draft with Save and Discard), Run now at the far left with the unsaved hint");
            finish(-1, result);
            return;
        }
        if (automations927) {
            AutomationsInstrumentation.check927(this, getTargetContext());
            result.putString("result", "PASS: rules-not-running line, result lines and card issue, gesture mode action and filter, Test");
            finish(-1, result);
            return;
        }
        if (automationSwitch924) {
            AutomationsInstrumentation.checkSwitchPresent(this, getTargetContext());
            result.putString("result", "PASS: saved automations show an on/off switch");
            finish(-1, result);
            return;
        }
        if (automationPreview918) {
            AutomationsInstrumentation.captureFanConditions(this, getTargetContext());
            result.putString("result", "PASS: editor preview with simulated fan hardware and a competing visible app");
            finish(-1, result);
            return;
        }
        if (automationsFan910) {
            AutomationsInstrumentation.checkProtectedFanSetting(this);
            result.putString("result", "PASS: Automations opens with the protected fan setting and no helper");
            finish(-1, result);
            return;
        }
        if(largeList909){
            AutomationsInstrumentation.checkLargeSavedList(this, getTargetContext(), automationViewport);
            result.putString("result","PASS: virtual saved rules, recycled icons and actions, word search and retained list position");
            finish(-1,result);return;
        }
        if(automations901){
            AutomationsInstrumentation.run(this, automationViewport);
            result.putString("result","PASS: saved Settings rule, editable actions, separate manual dialog, responsive navigation, fan lease and recovery");
            finish(-1,result);return;
        }
        if(portable871){
            clean();
            try{
                fixture=guarded(fixture(),new AtomicBoolean(false));
                seedDeviceMarkers();
                if("write871".equals(legacyFile)){
                    java.io.File file=frozenDrawFile();
                    byte[] bytes=exportFixture();
                    JSONObject settings=new JSONObject(new String(bytes,StandardCharsets.UTF_8)).getJSONObject("settings");
                    check(settings.has("toolkit_draw/live_preview")&&settings.isNull("toolkit_draw/live_preview")
                            &&!settings.has("toolkit_draw/live_hint"),"Export an untouched preview with the real 871 exporter");
                    check(file.getParentFile().isDirectory()||file.getParentFile().mkdirs(),"Create 871 evidence directory");
                    try(java.io.FileOutputStream stream=new java.io.FileOutputStream(file)){stream.write(bytes);}
                    result.putString("result","PASS: authentic 871 null-preview export");
                }else{
                    if("write".equals(legacyFile))writeFrozenExample();
                    wallpaperOnly();
                    retiredRemaps();
                    gesturePickerRemaps();
                    restoredGestureVisibility();
                    automationRules();
                    portableCurrent();
                    DisplayApplyInstrumentation.checkOrderedBackup(fixture);
                    DisplayApplyInstrumentation.checkFocusBackup(fixture);
                    DisplayApplyInstrumentation.checkAi3dBackup1014(fixture);
                    if("read".equals(legacyFile))readFrozenExample();
                    if("read871".equals(legacyFile)){
                        try(java.io.FileInputStream in=new java.io.FileInputStream(frozenDrawFile())){
                            SettingsBackup.restore(fixture,SettingsBackup.decode(BackupDocumentIo.readBounded(in)));
                        }
                        check(!DrawGestureStore.livePreview(fixture)&&DrawGestureStore.liveHint(fixture),
                                "The authentic 871 file keeps its original preview off and leaves the newer hint alone");
                    }
                    widgetCloseBackup(fixture);
                    checkDeviceMarkers();
                    portableUi();
                    result.putString("result","PASS: Wallpaper-only full/partial restore and atomic rejection; schema-1 legacy, current portable round trip, real defaults, unchanged synthetic device/grant/runtime state; baseline file="+legacyFile);
                }
            }finally{clean();}
            finish(-1,result);return;
        }
        fixture=fixture();roundTrip();smoothingRoundTrip();externalModes();invalid();documents();
        for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{3840,2160},{3840,1080}})main(()->page(size[0],size[1]));
        clean();result.putString("result","PASS: settings-only round trip/defaults, forbidden auth/password/QR/runtime/startup/backend reads and writes, stop/reconfirm/cancel gates, malformed/oversize/depth/UTF/type/unknown/private-key rejection, widget invariants, commit-failure rollback, real bounded document I/O and picker Intents, actual responsive backup page; no real credentials/backend/native actions");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}}
    private void widgetCloseBackup(Context app)throws Exception{
        SettingsBackup.Snapshot original=SettingsBackup.capture(app);
        try{
            WidgetCloseButton.set(app,1);
            SettingsBackup.Snapshot saved=SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(app)));
            SettingsBackup.resetPortable(app);check(WidgetCloseButton.get(app)==0,"reset restores On touch");
            SettingsBackup.restore(app,saved);check(WidgetCloseButton.get(app)==1,"Always round trip");
            SettingsBackup.restore(app,new SettingsBackup.Snapshot(java.util.Map.of()));check(WidgetCloseButton.get(app)==1,"older backup keeps current choice");
        }finally{SettingsBackup.restore(app,original);}
    }
    private Context fixture(){Context base=getTargetContext();return new ContextWrapper(base){
        @Override public Context getApplicationContext(){return this;}
        @Override public Context createDeviceProtectedStorageContext(){return this;}
        @Override public SharedPreferences getSharedPreferences(String name,int mode){
            check(FIXTURE_STORES.contains(name),"Unknown store read: "+name);
            return raw(name);
        }
    };}
    private SharedPreferences raw(String store){return getTargetContext().getSharedPreferences("backup_fixture_"+store,0);}
    private static void guard(String key){check(!Set.of("shizuku_automation_auth_key","shizuku_automation_auth_encrypted_v1","qr_primary","qr_extra","privilege_mode","root_previously_granted","start_on_boot","boot_target_state","last_package_update").contains(key),"Private/device key accessed");}
    private Context guarded(Context base,AtomicBoolean fail){return new ContextWrapper(base){
        @Override public Context getApplicationContext(){return this;}
        @Override public SharedPreferences getSharedPreferences(String name,int mode){SharedPreferences real=raw(name);
            check(FIXTURE_STORES.contains(name),"Unknown store read/write: "+name);
            return (SharedPreferences)Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(proxy,method,args)->{
                check(!method.getName().equals("getAll"),"No full preference read");if(args!=null&&args.length>0&&args[0] instanceof String key)guard(key);
                if(method.getName().equals("edit")){
                    SharedPreferences.Editor edit=real.edit();AtomicReference<Object> self=new AtomicReference<>();
                    Object wrapped=Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},(p,m,a)->{
                        check(!m.getName().equals("clear") || RemoteShortcut.STORE.equals(name),"No clearing excluded keys");if(a!=null&&a.length>0&&a[0] instanceof String key)guard(key);
                        if(m.getName().startsWith("put")||m.getName().equals("remove"))writes++;
                        if(m.getName().equals("commit")&&name.equals("toolkit_trackpad")&&fail.compareAndSet(true,false))return false;
                        Object result=m.invoke(edit,a);return result==edit?self.get():result;
                    });self.set(wrapped);return wrapped;
                }
                return method.invoke(real,args);
            });
        }
    };}
    private static final String APP="inair_os_toolkit", TEST_APP="com.example.backup";

    private void seedDeviceMarkers(){
        check(raw(APP).edit().putString("privilege_mode","ROOT").putBoolean("root_previously_granted",true)
                .putBoolean("start_on_boot",true).putString("boot_target_state","NATIVE")
                .putBoolean("controller_requested",false).putString("controller_state","STOPPED")
                .putString("qr_extra","fixture-private").putString("shizuku_automation_auth_key","fixture-local-key").commit(),"Seed local-state markers");
        check(raw(CompassNorthSettings.STORE).edit().putFloat("declination",13.75f).commit(),"Seed local compass calibration");
        check(raw(WallpaperStore.PREFS).edit().putInt("photo_w",1234).putFloat("zoom",1.75f).commit(),"Seed local wallpaper framing");
        DrawerPrefs.recordOpened(fixture,TEST_APP,9876L);
    }

    private void checkDeviceMarkers(){
        SharedPreferences app=raw(APP);
        check(app.getBoolean("root_previously_granted",false)&&"ROOT".equals(app.getString("privilege_mode",""))
                        &&app.getBoolean("start_on_boot",false)&&"NATIVE".equals(app.getString("boot_target_state",""))
                        &&app.contains("controller_requested")&&!app.getBoolean("controller_requested",true)
                        &&"STOPPED".equals(app.getString("controller_state",""))
                        &&"fixture-local-key".equals(app.getString("shizuku_automation_auth_key",""))
                        &&"fixture-private".equals(app.getString("qr_extra","")),"Preserve synthetic access, credentials, boot and stopped runtime");
        check(raw(CompassNorthSettings.STORE).getFloat("declination",0)==13.75f
                        &&raw(WallpaperStore.PREFS).getInt("photo_w",0)==1234&&raw(WallpaperStore.PREFS).getFloat("zoom",0)==1.75f
                        &&DrawerPrefs.recent(fixture).containsKey(TEST_APP),"Preserve calibration, photo framing and drawer history");
    }

    private byte[] exportFixture()throws Exception{return SettingsBackup.encode(SettingsBackup.capture(fixture));}

    private void displaySkipBackups() throws Exception {
        var trigger = ConnectAutomation.Trigger.CONNECT;
        int mode = PerAppAutomationSettings.MULTI;
        String shared = trigger.key(ConnectAutomation.K_SKIP,mode);
        String app = trigger.key(ConnectAutomation.K_SKIP_APP,mode);
        String drawer = trigger.key(ConnectAutomation.K_SKIP_DRAWER,mode);
        String prefix = PerAppAutomationSettings.STORE + "/";
        SharedPreferences prefs = raw(PerAppAutomationSettings.STORE);
        SettingsBackup.Snapshot original = SettingsBackup.capture(fixture);
        try {
            check(prefs.edit().putBoolean(shared,false).remove(app).remove(drawer).commit(),"Seed old skip setting");
            var previous = ConnectAutomation.load(fixture,trigger,mode);
            check(!previous.skipAppWhenOpen() && !previous.skipDrawerWhenOpen(),"Upgrade preserves a disabled switch");
            check(prefs.edit().putBoolean(app,true).putBoolean(drawer,false).commit(),"Set independent switches");
            var saved = SettingsBackup.decode(exportFixture());
            SettingsBackup.resetPortable(fixture);
            var reset = ConnectAutomation.load(fixture,trigger,mode);
            check(reset.skipAppWhenOpen() && reset.skipDrawerWhenOpen(),"Reset restores both defaults");
            SettingsBackup.restore(fixture,saved);
            var restored = ConnectAutomation.load(fixture,trigger,mode);
            check(restored.skipAppWhenOpen() && !restored.skipDrawerWhenOpen(),"Independent backup round trip");
            var oldSettings = new JSONObject(new String(exportFixture(),StandardCharsets.UTF_8)).getJSONObject("settings");
            oldSettings.remove(prefix+app);
            oldSettings.remove(prefix+drawer);
            oldSettings.put(prefix+shared,false);
            SettingsBackup.restore(fixture,schemaOne(oldSettings));
            previous = ConnectAutomation.load(fixture,trigger,mode);
            check(!previous.skipAppWhenOpen() && !previous.skipDrawerWhenOpen(),"Old backup replaces both newer choices");
        } finally { SettingsBackup.restore(fixture,original); }
    }

    private void automationRules() throws Exception {
        displaySkipBackups();
        String pkg = "com.example.automated";
        String separator = "\u001f";
        // Single-window rules in the keys used before, Multi-window rules in the "_multi" keys.
        check(AppPreferences.saveWindowLayoutConfiguration(fixture, AppPreferences.WindowLayout.FOLLOW,
                java.util.Map.of(pkg, AppPreferences.WindowLayout.WIDE)), "Seed a Single-window layout");
        SharedPreferences automation = raw(PerAppAutomationSettings.STORE);
        check(automation.edit()
                .putStringSet(PerAppAutomationSettings.LAYOUT_MULTI,
                        Set.of(pkg + separator + AppPreferences.WindowLayout.LANDSCAPE.ordinal()))
                .putStringSet(PerAppAutomationSettings.AI3D_MULTI, Set.of(pkg + separator + Ai3dRules.ENABLE))
                .putStringSet(PerAppAutomationSettings.GESTURE_MULTI, Set.of(pkg + separator + "4"))
                .putStringSet(PerAppAutomationSettings.WAIT_GESTURE_MULTI, Set.of(pkg + separator + "5"))
                .putStringSet(PerAppAutomationSettings.FAN, Set.of(pkg + separator + "1")).commit(),
                "Seed Multi-window layout, AI 3D and gesture rules, and a fan rule");
        check(PerAppAutomationSettings.saveFanIdleMode(fixture, 2), "Save the fan fallback");
        check(Ai3dSettings.save(fixture, java.util.Map.of(pkg, Ai3dRules.DISABLE)), "Save a Single-window AI 3D rule");
        PerAppAutomationSettings.Rule bothModes = new PerAppAutomationSettings.Rule(AppPreferences.WindowLayout.WIDE,
                AppPreferences.WindowLayout.LANDSCAPE, WindowPositionRules.DEFAULT, Ai3dRules.DISABLE, Ai3dRules.ENABLE, 1,
                PerAppAutomationSettings.UNCHANGED, 4, 0, AutomationWait.NONE, 5, AutomationWait.NONE, AutomationWait.NONE);
        check(bothModes.equals(PerAppAutomationSettings.load(fixture).get(pkg)), "Both window modes load");
        byte[] backup = exportFixture();
        // Capacity is portable and old documents without this field preserve the current choice.
        AppPreferences.setFullWindowPolicy(fixture, WindowCapacity.KEEP);
        var capacityBackup = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(fixture)));
        SettingsBackup.resetPortable(fixture);
        check(AppPreferences.getFullWindowPolicy(fixture) == WindowCapacity.DEFAULT, "Reset full-window choice");
        SettingsBackup.restore(fixture, capacityBackup);
        check(AppPreferences.getFullWindowPolicy(fixture) == WindowCapacity.KEEP, "Restore full-window choice");
        SettingsBackup.restore(fixture, new SettingsBackup.Snapshot(java.util.Map.of()));
        check(AppPreferences.getFullWindowPolicy(fixture) == WindowCapacity.KEEP, "Older backup keeps the capacity choice");
        AppPreferences.setFullWindowPolicy(fixture, WindowCapacity.DEFAULT);
        // JSON writes "/" as "\/" in keys.
        String text = new String(backup, StandardCharsets.UTF_8).replace("\\/", "/");
        check(text.contains(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.LAYOUT_MULTI)
                && text.contains(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.AI3D_MULTI)
                && text.contains(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.GESTURE_MULTI)
                && !text.contains(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.LAYOUT_SCOPE)
                && !text.contains(Ai3dSettings.STORE + "/" + Ai3dSettings.KEY_WINDOW_SCOPE)
                && !text.contains(Ai3dSettings.STORE + "/" + Ai3dSettings.KEY_APP_SCOPES),
                "A backup has each window mode's rules and none of the older window-mode settings");
        SettingsBackup.resetPortable(fixture);
        check(!automation.contains(PerAppAutomationSettings.LAYOUT_MULTI)
                && !automation.contains(PerAppAutomationSettings.AI3D_MULTI)
                && !automation.contains(PerAppAutomationSettings.GESTURE_MULTI)
                && !automation.contains(PerAppAutomationSettings.FAN)
                && PerAppAutomationSettings.fanIdleMode(fixture) == -1,
                "Reset clears both window modes' rules, fan rules and the fallback");
        SettingsBackup.Snapshot snapshot = SettingsBackup.decode(backup);
        check(snapshot.fanWarning().contains("reduce cooling"), "Restore previews fan effect");
        SettingsBackup.restore(fixture, snapshot);
        check(PerAppAutomationSettings.fanIdleMode(fixture) == 2, "Restore the fan fallback");
        check(bothModes.equals(PerAppAutomationSettings.load(fixture).get(pkg)), "Restore both window modes' rules");

        // An older backup: one rule per app with the window modes it applied in.
        JSONObject older = new JSONObject(text);
        JSONObject settings = older.getJSONObject("settings");
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (java.util.Iterator<String> names = settings.keys(); names.hasNext(); ) ids.add(names.next());
        for (String id : ids) {
            if (id.endsWith("/" + PerAppAutomationSettings.LAYOUT_MULTI) || id.endsWith("/" + PerAppAutomationSettings.AI3D_MULTI)
                    || id.endsWith("/" + PerAppAutomationSettings.GESTURE_MULTI)
                    || id.endsWith("/" + PerAppAutomationSettings.WAIT_GESTURE_MULTI)
                    || id.contains("_" + ConnectAutomation.MULTI_PREFIX)) settings.remove(id);
        }
        String other = "com.example.other";
        settings.put("inair_os_toolkit/app_window_layouts", new JSONArray(List.of(pkg + separator + "WIDE",
                other + separator + "PORTRAIT")));
        settings.put(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.LAYOUT_SCOPE,
                new JSONArray(List.of(pkg + separator + PerAppAutomationSettings.MULTI)));
        settings.put(Ai3dSettings.STORE + "/" + Ai3dSettings.KEY, new JSONArray(new java.util.ArrayList<>(
                Ai3dRules.encode(java.util.Map.of(pkg, Ai3dRules.ENABLE, other, Ai3dRules.DISABLE)))));
        settings.put(Ai3dSettings.STORE + "/" + Ai3dSettings.KEY_APP_SCOPES,
                new JSONArray(List.of(pkg + separator + Ai3dWindowScope.BOTH)));
        settings.put(Ai3dSettings.STORE + "/" + Ai3dSettings.KEY_WINDOW_SCOPE, Ai3dWindowScope.MULTI);
        settings.put(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.GESTURE,
                new JSONArray(List.of(other + separator + "2")));
        settings.put(PerAppAutomationSettings.STORE + "/" + ConnectAutomation.Trigger.MODE3D_START.key(ConnectAutomation.K_OPEN),
                ConnectAutomation.APP_DRAWER);
        settings.put(PerAppAutomationSettings.STORE + "/" + ConnectAutomation.Trigger.MODE3D_START.key(ConnectAutomation.K_SCOPE),
                PerAppAutomationSettings.SINGLE);
        settings.put(PerAppAutomationSettings.STORE + "/" + ConnectAutomation.OPEN, ConnectAutomation.WINDOW_CONTROLS);
        SettingsBackup.restore(fixture, SettingsBackup.decode(older.toString().getBytes(StandardCharsets.UTF_8)));
        java.util.Map<String, PerAppAutomationSettings.Rule> converted = PerAppAutomationSettings.load(fixture);
        PerAppAutomationSettings.Rule first = converted.get(pkg), second = converted.get(other);
        check(first != null && first.layout() == AppPreferences.WindowLayout.DEFAULT
                        && first.layoutMulti() == AppPreferences.WindowLayout.WIDE,
                "An older Multi-window layout restores on the Multi-window tab only");
        check(second != null && second.layout() == AppPreferences.WindowLayout.PORTRAIT
                        && second.layoutMulti() == AppPreferences.WindowLayout.PORTRAIT,
                "An older layout for both window modes restores on both tabs");
        check(first.ai3d() == Ai3dRules.ENABLE && first.ai3dMulti() == Ai3dRules.ENABLE,
                "An older AI 3D rule for both modes restores on both tabs");
        check(second.ai3d() == Ai3dRules.UNCHANGED && second.ai3dMulti() == Ai3dRules.DISABLE,
                "An older AI 3D rule using the default (Multi-window here) restores on that tab");
        check(second.gesture() == 2 && second.gestureMulti() == 2, "An older gesture rule restores on both tabs");
        ConnectAutomation.Modes start = ConnectAutomation.modes(fixture, ConnectAutomation.Trigger.MODE3D_START);
        ConnectAutomation.Modes connect = ConnectAutomation.modes(fixture, ConnectAutomation.Trigger.CONNECT);
        check(start.single().open() == ConnectAutomation.APP_DRAWER && !start.multi().configured()
                        && connect.single().open() == ConnectAutomation.WINDOW_CONTROLS
                        && connect.multi().open() == ConnectAutomation.WINDOW_CONTROLS,
                "Older display automations restore on the tabs their condition named");
        check(!automation.contains(PerAppAutomationSettings.LAYOUT_SCOPE)
                        && !raw(Ai3dSettings.STORE).contains(Ai3dSettings.KEY_APP_SCOPES)
                        && !raw(Ai3dSettings.STORE).contains(Ai3dSettings.KEY_WINDOW_SCOPE)
                        && !automation.contains(ConnectAutomation.Trigger.MODE3D_START.key(ConnectAutomation.K_SCOPE)),
                "The older window-mode settings are converted, not kept");
        check(PerAppAutomationSettings.fanIdleMode(fixture) == 2, "An older backup keeps its fan fallback");
        SettingsBackup.restore(fixture, snapshot);
        check(bothModes.equals(PerAppAutomationSettings.load(fixture).get(pkg)), "A 945 backup restores after an older one");
        JSONObject malformed = new JSONObject(new String(backup, StandardCharsets.UTF_8));
        malformed.getJSONObject("settings").put(PerAppAutomationSettings.STORE + "/" + PerAppAutomationSettings.FAN,
                new JSONArray(List.of(pkg + separator + "9")));
        boolean rejected = false;
        try { SettingsBackup.decode(malformed.toString().getBytes(StandardCharsets.UTF_8)); }
        catch (SettingsBackup.Invalid expected) { rejected = true; }
        check(rejected, "Reject invalid fan modes");
        SettingsBackup.resetPortable(fixture);
    }

    private void gesturePickerRemaps() throws Exception {
        int mode=ExternalShortcutPolicy.MULTI, option=AppPreferences.ShortcutAction.GESTURE_CONTROLS.code;
        for (int source=0;source<ExternalShortcutPolicy.COUNT;source++)
            AppPreferences.setExternalActionCode(fixture,mode,source,option);
        byte[] saved=exportFixture();
        SettingsBackup.resetPortable(fixture);
        check(AppPreferences.getExternalActionCode(fixture,mode,ExternalShortcutPolicy.LONG_HOME)
                        ==AppPreferences.HomeAction.INAIR_DEFAULT.code
                        && AppPreferences.getExternalActionCode(fixture,mode,ExternalShortcutPolicy.LEFT_HOLD)
                        !=option,"Reset clears a mapped gesture picker");
        SettingsBackup.restore(fixture,SettingsBackup.decode(saved));
        for (int source=0;source<ExternalShortcutPolicy.COUNT;source++)
            check(AppPreferences.getExternalActionCode(fixture,mode,source)==option,
                    "Gesture-control choices survive backup and restore");
        SettingsBackup.resetPortable(fixture);
    }

    private void retiredRemaps() throws Exception {
        String app = "inair_os_toolkit";
        int multi = ExternalShortcutPolicy.MULTI;
        var old = raw(app);
        check(old.edit().putString("home_standalone_action", "PLAY_PAUSE")
                .putString("center_volume_standalone_action", "VOLUME_DOWN")
                .putString("bottom_hold_action", "NEXT_TRACK")
                .putString("center_home_external_action", "APP_DRAWER")
                .putString("center_home_external_action_multi", "MUTE")
                .putString("left_hold_action_multi", "PREVIOUS_TRACK")
                .putString("right_hold_action_single", "NATIVE_AIR_MOUSE").commit(),
                "Stage choices from an older install");
        check(AppPreferences.getStandaloneHomeAction(fixture) == AppPreferences.HomeAction.INAIR_DEFAULT
                        && AppPreferences.getCenterVolumeAction(fixture,false) == AppPreferences.ShortcutAction.NATIVE_DEFAULT
                        && AppPreferences.getBottomHoldAction(fixture) == AppPreferences.ShortcutAction.NONE
                        && AppPreferences.getExternalActionCode(fixture,multi,ExternalShortcutPolicy.CENTER_HOME) == 0
                        && AppPreferences.getExternalActionCode(fixture,multi,ExternalShortcutPolicy.LEFT_HOLD) == 6,
                "An upgrade deactivates obsolete mappings, even over an unrelated inherited action");
        JSONObject exported = new JSONObject(new String(exportFixture(), StandardCharsets.UTF_8)).getJSONObject("settings");
        check("INAIR_DEFAULT".equals(exported.getString(app+"/home_standalone_action"))
                        && "NATIVE_DEFAULT".equals(exported.getString(app+"/center_home_external_action_multi"))
                        && "NONE".equals(exported.getString(app+"/left_hold_action_multi"))
                        && "NATIVE_AIR_MOUSE".equals(exported.getString(app+"/right_hold_action_single")),
                "The backup exports effective choices and keeps supported mappings");
        SettingsBackup.restore(fixture, schemaOne(new JSONObject()
                .put(app+"/home_standalone_action","VOLUME_UP")
                .put(app+"/center_home_external_action_multi","PLAY_PAUSE")
                .put(app+"/left_hold_action_multi","MUTE")));
        check("INAIR_DEFAULT".equals(old.getString("home_standalone_action",null))
                        && "NATIVE_DEFAULT".equals(old.getString("center_home_external_action_multi",null))
                        && "NONE".equals(old.getString("left_hold_action_multi",null))
                        && "NATIVE_AIR_MOUSE".equals(old.getString("right_hold_action_single",null)),
                "An older partial backup restores safe fallbacks and preserves unrelated settings");
        SettingsBackup.resetPortable(fixture);
        check(!old.contains("home_standalone_action") && !old.contains("center_home_external_action_multi")
                        && !old.contains("left_hold_action_multi") && !old.contains("right_hold_action_single")
                        && AppPreferences.getCenterHomeAction(fixture,true) == AppPreferences.ShortcutAction.WINDOW_CONTROLS,
                "Reset clears stored actions and restores the usual button default");
    }
    private SettingsBackup.Snapshot schemaOne(JSONObject values)throws Exception{
        return SettingsBackup.decode(new JSONObject().put("format",SettingsBackup.FORMAT).put("schema",1)
                .put("settings",values).toString().getBytes(StandardCharsets.UTF_8));
    }
    private java.io.File frozenFile(){
        return new java.io.File(getTargetContext().getExternalFilesDir(null),"audit/portable871/frozen-870-settings.json");
    }
    private java.io.File frozenDrawFile(){
        return new java.io.File(getTargetContext().getExternalFilesDir(null),"audit/portable872/frozen-871-settings.json");
    }
    private void writeFrozenExample()throws Exception{
        check(DrawerPrefs.setCloseAfterOpen(fixture,DrawerPrefs.CLOSE_MULTI)&&DrawerPrefs.setWindowLayout(fixture,2)
                        &&DrawerPrefs.setSearchKeyboard(fixture,DrawerPrefs.KEYBOARD_COMPACT),"Seed 870 settings");
        byte[] bytes=exportFixture();
        JSONObject settings=new JSONObject(new String(bytes,StandardCharsets.UTF_8)).getJSONObject("settings");
        check(!settings.has("toolkit_draw/live_preview")&&!settings.has("toolkit_app_drawer/smart_descriptions"),"Generate the sample using the frozen pre-871 exporter");
        java.io.File file=frozenFile(),parent=file.getParentFile();
        check(parent.isDirectory()||parent.mkdirs(),"Create the isolated evidence directory");
        try(java.io.FileOutputStream stream=new java.io.FileOutputStream(file)){stream.write(bytes);}
    }
    private void readFrozenExample()throws Exception{
        byte[] bytes;
        try(java.io.FileInputStream in=new java.io.FileInputStream(frozenFile())){bytes=BackupDocumentIo.readBounded(in);}
        JSONObject settings=new JSONObject(new String(bytes,StandardCharsets.UTF_8)).getJSONObject("settings");
        check(!settings.has("toolkit_draw/live_preview")&&!settings.has("toolkit_app_drawer/smart_descriptions"),"The actual older file predates new switches");
        SettingsBackup.resetPortable(fixture);
        DrawGestureStore.setLivePreview(fixture,true);DrawerPrefs.setSmartDescriptions(fixture,false);
        SettingsBackup.restore(fixture,SettingsBackup.decode(bytes));
        check(DrawerPrefs.closeAfterOpen(fixture)==DrawerPrefs.CLOSE_MULTI&&DrawerPrefs.windowLayout(fixture)==2
                        &&DrawerPrefs.searchKeyboard(fixture)==DrawerPrefs.KEYBOARD_COMPACT,"Import an actual frozen 870 export");
        check(DrawGestureStore.livePreview(fixture)&&!DrawerPrefs.smartDescriptions(fixture),"Older complete exports leave newer unlisted settings intact");
    }

    private void wallpaperOnly()throws Exception{
        check(AppPreferences.setWidgetPageEnabled(fixture,AppPreferences.WidgetPage.WALLPAPER,true),"Enable Wallpaper");
        for(AppPreferences.WidgetPage page:AppPreferences.WidgetPage.deckValues())if(page!=AppPreferences.WidgetPage.WALLPAPER)
            check(AppPreferences.setWidgetPageEnabled(fixture,page,false),"Hide other page "+page);
        int[] wallpaper={WidgetPages.WALLPAPER};
        check(java.util.Arrays.equals(AppPreferences.getEnabledWidgetPageIds(fixture),wallpaper),"Ordinary settings allow Wallpaper as the sole page");
        SettingsBackup.Snapshot full=SettingsBackup.decode(exportFixture());
        SettingsBackup.resetPortable(fixture);
        try{SettingsBackup.restore(fixture,full);}catch(SettingsBackup.Invalid failure){
            throw new AssertionError("An explicitly enabled Wallpaper-only deck restores from a complete backup",failure);
        }
        check(java.util.Arrays.equals(AppPreferences.getEnabledWidgetPageIds(fixture),wallpaper),"Restore the same Wallpaper-only deck");
        JSONObject sparse=new JSONObject().put(APP+"/haptic_strength","LOW");
        SettingsBackup.restore(fixture,schemaOne(sparse));
        check(AppPreferences.getHapticStrength(fixture)==AppPreferences.HapticStrength.LOW,"Sparse import uses the existing enabled Wallpaper");
        JSONArray hidden=new JSONArray();
        for(int id:WidgetPages.defaultOrder())if(id!=WidgetPages.WALLPAPER)hidden.put(Integer.toString(id));
        // Wallpaper is shown by default: a backup without its flag keeps it, so that deck is usable.
        SettingsBackup.resetPortable(fixture);
        SettingsBackup.restore(fixture,schemaOne(new JSONObject().put(APP+"/hidden_widget_pages",new JSONArray(hidden.toString()))
                .put(APP+"/time_tools_enabled",false).put(APP+"/android_widget_page_enabled",false)
                .put(APP+"/"+AppPreferences.CAMERA_PAGE_ENABLED,false)));
        check(java.util.Arrays.equals(AppPreferences.getEnabledWidgetPageIds(fixture),wallpaper),
                "A backup without the Wallpaper flag shows Wallpaper, as by default");
        for(String invalid:List.of("disabled","hidden")){
            SettingsBackup.resetPortable(fixture);
            JSONObject values=new JSONObject().put(APP+"/hidden_widget_pages",new JSONArray(hidden.toString()))
                    .put(APP+"/time_tools_enabled",false).put(APP+"/android_widget_page_enabled",false)
                    .put(APP+"/"+AppPreferences.CAMERA_PAGE_ENABLED,false).put(APP+"/haptic_strength","HIGH");
            if(!"absent".equals(invalid))values.put(APP+"/"+AppPreferences.WALLPAPER_PAGE_ENABLED,"hidden".equals(invalid));
            if("hidden".equals(invalid))values.getJSONArray(APP+"/hidden_widget_pages").put(Integer.toString(WidgetPages.WALLPAPER));
            byte[] before=exportFixture();writes=0;
            reject(()->SettingsBackup.restore(fixture,schemaOne(values)));
            check(writes==0&&java.util.Arrays.equals(before,exportFixture()),"Reject no-content "+invalid+" Wallpaper atomically");
        }
        checkDeviceMarkers();
    }

    private void portableCurrent()throws Exception{
        check(DrawerPrefs.setSmartDescriptions(fixture,false)&&DrawerPrefs.setCloseAfterOpen(fixture,DrawerPrefs.CLOSE_NEVER)
                &&DrawerPrefs.setWindowLayout(fixture,1)&&DrawerPrefs.setSearchKeyboard(fixture,DrawerPrefs.KEYBOARD_COMPACT),"Set current drawer choices");
        DrawerPrefs.setHideKeyboardOutside(fixture,false);
        check(DrawerPrefs.saveFavorites(fixture,List.of(TEST_APP))
                &&DrawerFolders.save(fixture,DrawerFolders.create(List.of(),"Test folder",TEST_APP))
                &&DrawerPrefs.saveSmartOverrides(fixture,java.util.Map.of(TEST_APP,"tools")),"Seed personal and Smart drawer data");
        DrawGestureStore.setResultCard(fixture,DrawGestureStore.RESULT_OFF);
        DrawGestureStore.setStrictness(fixture,DrawGestureMatcher.VERY_STRICT);
        DrawGestureStore.setLivePreview(fixture,false);
        DrawGestureStore.setLiveHint(fixture,true);
        float[] sample=DrawGestureMatcher.normalize(new float[]{0,0,20,30,40,60,70,100,90,110,120,120});
        check(DrawGestureStore.save(fixture,new DrawGestureStore.Gesture(73,"Test line",true,1,
                new int[]{DrawActions.RECENTER_CURSOR,DrawActions.RECENTER_CURSOR},new String[]{"",""},
                new float[][]{sample,sample,sample},DrawGestureStore.RUN_RELEASE)),"Store a synthetic Draw gesture");
        check(GestureModeSettings.move(fixture,1,-1)&&GestureModeSettings.setShown(fixture,0,false)
                &&GestureModeSettings.setShown(fixture,GestureModeOrder.ordinalOf("DRAW"),true)
                &&GestureModeSettings.setShown(fixture,GestureModeOrder.ordinalOf("WINDOW_DISTANCE"),true),"Set gesture order, visibility and Draw opt-in");
        AppPreferences.setGestureMode(fixture,"WINDOW_DISTANCE");
        check(GestureModeSettings.move(fixture,8,1),"Save an explicit Window distance position after Volume");
        WindowDistanceFeedbackSettings.setEnabled(fixture,false);
        List<AppPreferences.WidgetPage> order=new java.util.ArrayList<>(AppPreferences.getWidgetPageOrder(fixture));
        java.util.Collections.swap(order,0,1);AppPreferences.setWidgetPageOrder(fixture,order);
        check(AppPreferences.getWidgetPageOrder(fixture).equals(order)
                &&AppPreferences.setWidgetPageEnabled(fixture,AppPreferences.WidgetPage.QR,false),"Set grouped widget order and visibility");
        check(raw("widget_navigation").edit().putBoolean("independent",true).putString("order","5,4,0")
                .putStringSet("hidden",Set.of("5")).commit(),"Set independent shortcut ordering and visibility");
        int[] pages=AppPreferences.getEnabledWidgetPageIds(fixture);
        WidgetNavigationState nav=WidgetNavigationSettings.snapshot(fixture);
        byte[] current=exportFixture();
        JSONObject settings=new JSONObject(new String(current,StandardCharsets.UTF_8)).getJSONObject("settings");
        check(!settings.getBoolean("toolkit_draw/live_preview")&&settings.getBoolean("toolkit_draw/live_hint")
                &&!settings.getBoolean("toolkit_shortcut/window_distance_popup")
                &&!settings.getBoolean("toolkit_app_drawer/smart_descriptions")
                &&settings.getInt("toolkit_app_drawer/close_after_open")==DrawerPrefs.CLOSE_NEVER,"New saved choices are present in the file");
        for(String excluded:new String[]{"inair_os_toolkit/privilege_mode","inair_os_toolkit/controller_requested","inair_os_toolkit/controller_state",
                "inair_os_toolkit/start_on_boot","toolkit_compass/declination","toolkit_wallpaper/photo_w","toolkit_wallpaper/zoom","toolkit_app_drawer/recent"})
            check(!settings.has(excluded),"Export omits local "+excluded);
        SettingsBackup.resetPortable(fixture);
        check(DrawGestureStore.livePreview(fixture)&&!DrawGestureStore.liveHint(fixture)
                &&DrawGestureStore.resultCard(fixture)==DrawGestureStore.RESULT_ALWAYS
                &&DrawGestureStore.strictness(fixture)==DrawGestureMatcher.NORMAL&&DrawGestureStore.all(fixture).isEmpty(),"Global reset restores Draw defaults and clears saved gestures");
        check(DrawerPrefs.smartDescriptions(fixture)&&DrawerPrefs.closeAfterOpen(fixture)==DrawerPrefs.CLOSE_BOTH
                &&DrawerPrefs.searchKeyboard(fixture)==DrawerPrefs.KEYBOARD_COMPACT&&DrawerPrefs.hideKeyboardOutside(fixture)
                &&DrawerPrefs.windowLayout(fixture)==-1&&DrawerPrefs.favorites(fixture).isEmpty()&&DrawerFolders.load(fixture).isEmpty()
                &&DrawerPrefs.smartOverrides(fixture).isEmpty(),"Global reset restores drawer defaults and clears saved customizations");
        check(GestureModeSettings.orderIsDefault(fixture)&&GestureModeSettings.hidden(fixture).equals(Set.of("DRAW"))
                &&WindowDistanceFeedbackSettings.enabled(fixture)
                &&java.util.Arrays.equals(AppPreferences.getEnabledWidgetPageIds(fixture),WidgetPages.defaultVisible())
                &&!WidgetNavigationSettings.snapshot(fixture).independent,"Global reset restores default modes, widget layout and shortcut linking");
        checkDeviceMarkers();
        SettingsBackup.restore(fixture,SettingsBackup.decode(current));
        check(!DrawGestureStore.livePreview(fixture)&&DrawGestureStore.liveHint(fixture)&&DrawGestureStore.resultCard(fixture)==DrawGestureStore.RESULT_OFF
                &&DrawGestureStore.strictness(fixture)==DrawGestureMatcher.VERY_STRICT&&DrawGestureStore.all(fixture).size()==1
                &&DrawGestureStore.all(fixture).get(0).name().equals("Test line"),"Restore preview, result, strictness and recorded gesture");
        check(!DrawerPrefs.smartDescriptions(fixture)&&DrawerPrefs.closeAfterOpen(fixture)==DrawerPrefs.CLOSE_NEVER
                &&DrawerPrefs.searchKeyboard(fixture)==DrawerPrefs.KEYBOARD_COMPACT&&!DrawerPrefs.hideKeyboardOutside(fixture)
                &&DrawerPrefs.windowLayout(fixture)==1&&DrawerPrefs.favorites(fixture).equals(List.of(TEST_APP))
                &&DrawerFolders.load(fixture).size()==1&&"tools".equals(DrawerPrefs.smartOverrides(fixture).get(TEST_APP)),"Restore drawer options and customizations");
        check(java.util.Arrays.equals(GestureModeSettings.fullOrder(fixture),new int[]{1,0,2,3,4,5,8,6,7})
                &&GestureModeSettings.hidden(fixture).equals(Set.of("TRACKPAD"))&&"WINDOW_DISTANCE".equals(GestureModeSettings.startingMode(fixture))
                &&!WindowDistanceFeedbackSettings.enabled(fixture)
                &&java.util.Arrays.equals(pages,AppPreferences.getEnabledWidgetPageIds(fixture))
                &&WidgetNavigationSettings.snapshot(fixture).wire().equals(nav.wire()),"Restore exact gesture, widget and shortcut arrangements");
        JSONObject old=new JSONObject().put("toolkit_trackpad/tap",false).put("toolkit_app_drawer/search_keyboard",DrawerPrefs.KEYBOARD_KEYPAD);
        SettingsBackup.restore(fixture,schemaOne(old));
        check(!WindowDistanceFeedbackSettings.enabled(fixture),"An older backup without a distance popup keeps the current preference");
        SettingsBackup.Snapshot popupOnly=schemaOne(new JSONObject().put("toolkit_shortcut/window_distance_popup",true));
        check("Gesture, feedback and button preferences".equals(popupOnly.summary()),"The backup describes the distance popup as feedback");
        SettingsBackup.restore(fixture,popupOnly);
        check(WindowDistanceFeedbackSettings.enabled(fixture)&&"WINDOW_DISTANCE".equals(GestureModeSettings.startingMode(fixture)),
                "Restoring just the popup leaves the chosen gesture mode active");
        check(DrawerPrefs.searchKeyboard(fixture)==DrawerPrefs.KEYBOARD_KEYPAD&&!raw("toolkit_trackpad").contains("tap")
                        &&!DrawGestureStore.livePreview(fixture)&&DrawGestureStore.liveHint(fixture),"Older schema-one input keeps new settings and ignores obsolete tap setting");
        String preview="toolkit_draw/live_preview";
        SettingsBackup.restore(fixture,schemaOne(new JSONObject().put(preview,true)));
        check(DrawGestureStore.livePreview(fixture)&&DrawGestureStore.liveHint(fixture),"Old explicit on restores independently of hint");
        SettingsBackup.restore(fixture,schemaOne(new JSONObject().put(preview,false)));
        check(!DrawGestureStore.livePreview(fixture),"Old explicit off still means off");
        DrawGestureStore.setLivePreview(fixture,true);
        SettingsBackup.restore(fixture,schemaOne(new JSONObject().put(preview,JSONObject.NULL)));
        check(!DrawGestureStore.livePreview(fixture)&&DrawGestureStore.liveHint(fixture),"Old null restores 871's implicit off");
        raw(DrawGestureStore.STORE).edit().remove(DrawGestureStore.KEY_LIVE_PREVIEW).apply();
        check(new JSONObject(new String(exportFixture(),StandardCharsets.UTF_8)).getJSONObject("settings").getBoolean(preview),
                "The current default is exported explicitly for portable round trips");
        SettingsBackup.Snapshot window=schemaOne(new JSONObject().put("toolkit_app_drawer/window",1));
        check("App drawer".equals(window.summary()),"Drawer-window-only backup reviews under App drawer");
    }

    private void restoredGestureVisibility()throws Exception{
        SettingsBackup.resetPortable(fixture);
        String hiddenKey=APP+"/"+GestureModeSettings.KEY_HIDDEN, optedKey=APP+"/"+GestureModeSettings.KEY_OPTED_IN;
        String orderKey=APP+"/"+GestureModeSettings.KEY_ORDER;
        String oldOrder="VOLUME,DRAW,TRACKPAD,DPAD,SCROLL,READER,SWIPE,MEDIA";
        SettingsBackup.restore(fixture,schemaOne(new JSONObject().put(orderKey,oldOrder)
                .put(hiddenKey,new JSONArray().put("WINDOW_DISTANCE"))
                .put(optedKey,new JSONArray().put("DRAW")).put(APP+"/gesture_mode","DRAW")));
        check(java.util.Arrays.equals(GestureModeSettings.fullOrder(fixture),new int[]{5,7,0,3,1,6,2,4,8})
                &&GestureModeSettings.hidden(fixture).isEmpty()&&"DRAW".equals(GestureModeSettings.startingMode(fixture)),
                "An old order and active Draw survive import, and an implicit hide becomes shown after Media");
        check(GestureModeSettings.setShown(fixture,8,false),"Hide Window distance explicitly");
        byte[] hiddenBackup=exportFixture();
        SettingsBackup.resetPortable(fixture);
        check(GestureModeSettings.isShown(fixture,8),"Reset shows Window distance again");
        SettingsBackup.restore(fixture,SettingsBackup.decode(hiddenBackup));
        check(!GestureModeSettings.isShown(fixture,8),"An explicit Hide survives backup and restore");
        SettingsBackup.resetPortable(fixture);
        java.util.Set<String> regular=Set.of("TRACKPAD","SCROLL","SWIPE","DPAD","MEDIA","VOLUME","READER");
        JSONObject hideRegular=new JSONObject().put(hiddenKey,new JSONArray(regular)).put(APP+"/haptic_strength","HIGH");
        SettingsBackup.restore(fixture,schemaOne(hideRegular));
        check(java.util.Arrays.equals(GestureModeSettings.cycle(fixture).shown(),new int[]{8}),
                "Window distance remains available by default when other gestures are hidden");
        JSONArray hideWindow=new JSONArray(regular).put("WINDOW_DISTANCE");
        JSONObject allEffective=new JSONObject().put(hiddenKey,hideWindow)
                .put(optedKey,new JSONArray().put("WINDOW_DISTANCE"));
        byte[] before=exportFixture();writes=0;
        reject(()->SettingsBackup.restore(fixture,schemaOne(allEffective)));
        check(writes==0&&java.util.Arrays.equals(before,exportFixture()),"Hiding the last effective mode is rejected atomically");
        SettingsBackup.restore(fixture,schemaOne(allEffective.put(optedKey,new JSONArray().put("DRAW").put("WINDOW_DISTANCE"))));
        check(java.util.Arrays.equals(GestureModeSettings.cycle(fixture).shown(),new int[]{7})&&GestureModeSettings.hidden(fixture).contains("WINDOW_DISTANCE"),
                "Explicit Draw opt-in permits an explicit Window distance Hide");
        check(raw(APP).edit().putStringSet(GestureModeSettings.KEY_OPTED_IN,Set.of("WINDOW_DISTANCE")).commit(),
                "Simulate pre-existing inconsistent local gesture visibility");
        SettingsBackup.restore(fixture,schemaOne(new JSONObject().put(APP+"/haptic_strength","LOW")));
        check(AppPreferences.getHapticStrength(fixture)==AppPreferences.HapticStrength.LOW
                        &&GestureModeSettings.hidden(fixture).size()==GestureModeOrder.COUNT,"Unrelated old imports remain possible with pre-existing inconsistent gesture visibility");
        SettingsBackup.resetPortable(fixture);
    }

    private void portableUi()throws Exception{
        BackupRestoreActivity page=(BackupRestoreActivity)startActivitySync(new Intent(getTargetContext(),BackupRestoreActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        android.app.AlertDialog[] confirmation=new android.app.AlertDialog[1];
        boolean[] invoked={false};
        try{
            waitForIdleSync();
            main(()->{
                View root=page.getWindow().getDecorView();
                View toggle=root.findViewWithTag("backup-contents-disclosure");
                ViewGroup body=root.findViewWithTag("backup-contents-body");
                check(!body.isShown()&&toggle.performClick()&&body.isShown(),"Expand What a backup contains");
                String includes=visibleCopy(body);
                for(String words:List.of("recorded Draw gestures","drawer folders and descriptions","drawer launch and close behavior","widget pages and shortcuts","device access"))
                    check(includes.contains(words),"Backup disclosure explains "+words);
                View reset=(View)field(page,"reset");
                boolean stopped=SettingsBackup.canRestore(page);
                check(reset.performClick(),"Use Reset preferences on the actual page");
                android.app.AlertDialog dialog=(android.app.AlertDialog)field(page,"review");
                if(!stopped){
                    TextView status=(TextView)field(page,"status");
                    check(dialog==null&&status.isShown()&&visibleCopy(status).equals("Stop Toolkit service before resetting settings."),
                            "The real service-state gate blocks Reset and explains why");
                    dialog=BackupRestoreActivity.resetConfirmation(page,()->invoked[0]=true);
                    dialog.show();
                }
                check(dialog!=null&&dialog.isShowing(),"Reset confirmation is displayed");
                confirmation[0]=dialog;
                String message=visibleCopy(dialog.getWindow().getDecorView());
                for(String words:List.of("clears recorded Draw gestures","Smart folder customizations","widget bindings","startup setup"))
                    check(message.contains(words),"Reset confirmation explains "+words);
                check(dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick(),"Cancel Reset preferences");
            });
            waitForIdleSync();main(()->check(!confirmation[0].isShowing()&&!invoked[0],"Cancel dismisses the confirmation without confirming Reset"));
        }finally{
            main(()->{if(confirmation[0]!=null&&confirmation[0].isShowing())confirmation[0].dismiss();page.finish();});
            waitForIdleSync();
        }
    }

    private static String visibleCopy(View view){
        if(view instanceof TextView label)return label.getText().toString().replace('\u00a0',' ');
        StringBuilder out=new StringBuilder();
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)out.append(' ').append(visibleCopy(group.getChildAt(i)));
        return out.toString();
    }

    private void roundTrip()throws Exception{
        clean();fixture=guarded(fixture,new AtomicBoolean(false));
        check(AppPreferences.getDefaultWindowLayout(fixture)==AppPreferences.WindowLayout.FOLLOW,
                "New window layout default follows INAIR");
        raw("inair_os_toolkit").edit().putString("shizuku_automation_auth_key","synthetic-auth").putString("shizuku_automation_auth_encrypted_v1","synthetic-cipher")
                .putString("qr_extra","synthetic-password").putString("qr_primary","synthetic-private-url").putString("privilege_mode","ROOT").putBoolean("root_previously_granted",true)
                .putBoolean("start_on_boot",false).putString("boot_target_state","NATIVE").putBoolean("controller_requested",false).putString("controller_state","STOPPED")
                .putString("haptic_strength","LOW").putString("gesture_popup_style","FULL_GUIDE").putBoolean("bottom_center_recenter",true)
                .putBoolean("startup_recenter_scene",true).putBoolean("app_drawer_keyboard",true)
                .putString("left_hold_action","LAUNCH_APP").putString("left_hold_app","com.example.left")
                .putString("right_hold_action","WINDOW_CONTROLS").putString("widget_page_order","0,8,1,2,3,4,5,6,7,9,10").putStringSet("hidden_widget_pages",Set.of("4","10")).putInt("home_widget_page",2)
                .putStringSet("app_window_layouts",Set.of("com.example.app\u001fPORTRAIT")).commit();
        raw("toolkit_trackpad").edit().putFloat("speed",3f).putBoolean("tap",false).putBoolean("smooth_pointer",false)
                .putInt("slow_drag_assist",TrackpadSlowDragAssist.HIGH)
                .putInt("pointer_pacing",TrackpadPointerPacing.BALANCED)
                .putBoolean("acceleration_compensation",true).commit();
        raw("widget_navigation").edit().putBoolean("independent",true).putStringSet("hidden",Set.of("3")).commit();
        raw("widget_display").edit().putBoolean("utilities_keep_awake",false).commit();
        check(Ai3dSettings.loadWindowScope(fixture)==Ai3dWindowScope.SINGLE,
                "AI 3D defaults to single-window rules");
        Ai3dSettings.save(fixture,java.util.Map.of("com.example.app",Ai3dRules.ENABLE));
        java.util.List<DrawerFolders.Folder> folders=DrawerFolders.create(DrawerFolders.create(
                new java.util.ArrayList<>(),"Games","com.example.game"),"Work",null);
        check(DrawerFolders.save(fixture,folders),"Drawer folders saved");
        check(DrawerPrefs.saveFavorites(fixture,java.util.List.of("com.example.game","com.example.app","f0123abcd","smart:tools"))
                &&DrawerPrefs.saveHidden(fixture,java.util.Set.of("com.example.hidden"))
                &&DrawerPrefs.saveNames(fixture,java.util.Map.of("com.example.app","Work app"))
                &&DrawerPrefs.setChoice(fixture,DrawerPrefs.SORT,DrawerPrefs.SORT_INSTALLED)
                &&DrawerPrefs.setChoice(fixture,DrawerPrefs.ICON_SIZE,DrawerPrefs.ICON_LARGE)
                &&DrawerPrefs.setShowRecent(fixture,false)
                &&DrawerPrefs.setSearchKeyboard(fixture,DrawerPrefs.KEYBOARD_KEYPAD),"Drawer choices saved");
        DrawerPrefs.recordOpened(fixture,"com.example.app",123L);
        check(AppPreferences.saveWindowLayoutConfiguration(fixture,
                AppPreferences.WindowLayout.FOLLOW,
                java.util.Map.of("com.example.app",AppPreferences.WindowLayout.WIDE,
                        "com.duoping.light",AppPreferences.WindowLayout.ULTRAWIDE)),
                "Toolkit default and per-app layout save together");
        check(AppPreferences.getAppWindowLayout(fixture,"com.duoping.light")
                ==AppPreferences.WindowLayout.ULTRAWIDE,"INAIR Space saves an Ultra-wide rule");
        check(AppPreferences.saveWindowLayoutConfiguration(fixture,AppPreferences.WindowLayout.FOLLOW,
                java.util.Map.of("com.example.app",AppPreferences.WindowLayout.WIDE,
                        "com.duoping.light",AppPreferences.WindowLayout.ULTRAWIDE,
                        "com.example.other",AppPreferences.WindowLayout.ULTRAWIDE))
                &&AppPreferences.getAppWindowLayout(fixture,"com.example.other")
                        ==AppPreferences.WindowLayout.DEFAULT,
                "Ultra-wide is never saved for another app");
        check(AppPreferences.getDefaultWindowLayout(fixture)==AppPreferences.WindowLayout.FOLLOW
                &&AppPreferences.getAppWindowLayout(fixture,"com.example.app")
                    ==AppPreferences.WindowLayout.WIDE
                &&Ai3dSettings.load(fixture).get("com.example.app")==Ai3dRules.ENABLE,
                "Window-layout save does not disturb AI 3D rules");
        byte[] encoded=SettingsBackup.encode(SettingsBackup.capture(fixture));String text=new String(encoded,StandardCharsets.UTF_8);
        check(!text.contains("startup_recenter_scene"),"Removed automatic recenter is not backed up");
        check(text.contains("ULTRAWIDE"),"INAIR Space Ultra-wide rule is backed up");
        // The backup's JSON writes "/" as "\\/" in names.
        check(text.contains("toolkit_app_drawer\\/favorites")&&text.contains("toolkit_app_drawer\\/app_names")
                &&!text.contains("toolkit_app_drawer\\/recent"),"Drawer favorites and names are backed up; recent apps stay on the Pod");
        reject(()->SettingsBackup.decode(text.replace("com.example.game,com.example.app","com.example.game,com.example.game")
                .getBytes(StandardCharsets.UTF_8)));
        check(true,"A backup with a repeated favorite is rejected");
        reject(()->SettingsBackup.decode(text.replace("smart:tools","smart:nope").getBytes(StandardCharsets.UTF_8)));
        check(true,"724: a backup with an unknown smart folder favorite is rejected");
        reject(()->SettingsBackup.decode(text.replace("com.duoping.light","com.example.wide")
                .getBytes(StandardCharsets.UTF_8)));
        check(true,"A backup with Ultra-wide for another app is rejected");
        for(String forbidden:new String[]{"synthetic-auth","synthetic-cipher","synthetic-password","synthetic-private-url","controller_requested","controller_state","privilege_mode","start_on_boot","shizuku_automation"})check(!text.contains(forbidden),"Excluded data leaked into backup");
        SettingsBackup.Snapshot snapshot=SettingsBackup.decode(encoded);
        check(!text.contains(BluetoothMouseSettings.DEVICE_MODES),"Receiver identifiers and use order stay device-local");
        reject(()->SettingsBackup.decode(payload(BluetoothMouseSettings.DEVICE_MODES+"/recent","AA:BB:CC:DD:EE:01")));
        reject(()->SettingsBackup.decode(payload(BluetoothMouseSettings.DEVICE_MODES+"/AA:BB:CC:DD:EE:01",1)));
        check(!BackupRestoreActivity.reviewText(snapshot).contains("com.example.app")&&!BackupRestoreActivity.reviewText(snapshot).contains("synthetic"),"Review describes categories, not personal values");
        raw("inair_os_toolkit").edit().putString("haptic_strength","HIGH").putString("gesture_popup_style","AUTOMATIC").putBoolean("bottom_center_recenter",false).putBoolean("app_drawer_keyboard",false).putString("left_hold_action","NONE").putString("left_hold_app","").putString("right_hold_action","NONE").putBoolean("sketch_shake_clear",false).commit();raw("toolkit_trackpad").edit().putFloat("speed",1f).putInt("slow_drag_assist",TrackpadSlowDragAssist.OFF).putInt("pointer_pacing",TrackpadPointerPacing.OFF).putBoolean("acceleration_compensation",false).commit();
        raw("widget_display").edit().putBoolean("utilities_keep_awake",true).commit();
        Ai3dSettings.save(fixture,java.util.Map.of());
        DrawerFolders.save(fixture,new java.util.ArrayList<>());
        DrawerPrefs.saveFavorites(fixture,java.util.List.of());DrawerPrefs.saveHidden(fixture,java.util.Set.of());
        DrawerPrefs.saveNames(fixture,java.util.Map.of());DrawerPrefs.setChoice(fixture,DrawerPrefs.SORT,0);
        DrawerPrefs.setChoice(fixture,DrawerPrefs.ICON_SIZE,1);DrawerPrefs.setShowRecent(fixture,true);
        DrawerPrefs.setSearchKeyboard(fixture,DrawerPrefs.KEYBOARD_SYSTEM);
        check(SettingsBackup.decode(payload("toolkit_app_drawer/search_keyboard",DrawerPrefs.KEYBOARD_SYSTEM_ONLY))!=null,
                "745: System keyboard alone restores");
        check(SettingsBackup.decode(payload("toolkit_app_drawer/search_keyboard",DrawerPrefs.KEYBOARD_COMPACT))!=null,
                "Compact built-in keyboard is supported in backups");
        reject(()->SettingsBackup.decode(payload("toolkit_app_drawer/search_keyboard",4)));
        SettingsBackup.restore(fixture,snapshot);
        check(DrawerPrefs.favorites(fixture).equals(java.util.List.of("com.example.game","com.example.app","f0123abcd","smart:tools"))
                &&DrawerPrefs.hidden(fixture).equals(java.util.Set.of("com.example.hidden"))
                &&DrawerPrefs.names(fixture).equals(java.util.Map.of("com.example.app","Work app"))
                &&DrawerPrefs.sort(fixture)==DrawerPrefs.SORT_INSTALLED&&DrawerPrefs.iconSize(fixture)==DrawerPrefs.ICON_LARGE
                &&!DrawerPrefs.showRecent(fixture)&&DrawerPrefs.searchKeyboard(fixture)==DrawerPrefs.KEYBOARD_KEYPAD,
                "Drawer favorites, hidden apps, names, view choices and search keyboard round-trip");
        check(DrawerPrefs.recent(fixture).containsKey("com.example.app"),"Restore leaves the recent list alone");
        check(!raw("inair_os_toolkit").contains("startup_recenter_scene"),
                "Restoring current settings clears the retired recenter toggle");
        check(AppPreferences.getBottomCenterRecenter(fixture),"Opt-in recenter shortcut round-trips as a preference");
        check(AppPreferences.isAppDrawerKeyboardEnabled(fixture),"App drawer keyboard choice round-trips");
        check(DrawerFolders.sorted(DrawerFolders.load(fixture)).equals(DrawerFolders.sorted(folders)),
                "App drawer folders round-trip");
        check(!DrawerFolders.valid(java.util.Set.of("f00000001Acom.a.b","f00000002Bcom.a.b"))
                        &&!DrawerFolders.valid(java.util.Set.of("badA"))
                        &&!DrawerFolders.valid(java.util.Set.of("f00000001")),
                "Folder backups reject shared apps, bad ids and empty names");
        check(AppPreferences.getSideHoldAction(fixture,false)==AppPreferences.ShortcutAction.LAUNCH_APP
                        && AppPreferences.getSideHoldAppPackage(fixture,false).equals("com.example.left")
                        && AppPreferences.getSideHoldAction(fixture,true)==AppPreferences.ShortcutAction.WINDOW_CONTROLS,
                "Left/right edge assignments round-trip without backend state");
        check(Ai3dSettings.load(fixture).equals(java.util.Map.of("com.example.app",Ai3dRules.ENABLE)),"AI3D rules round-trip without native state");
        check(AppPreferences.getAppWindowLayout(fixture,"com.duoping.light")
                ==AppPreferences.WindowLayout.ULTRAWIDE,"INAIR Space Ultra-wide rule round-trips");
        check(!raw(Ai3dSettings.STORE).contains(Ai3dSettings.KEY_WINDOW_SCOPE),
                "945: AI 3D has no window-mode default to back up");
        check(!WidgetScreenAwakeSettings.utilitiesEnabled(fixture),"Utilities keep-awake choice round-trips independently");
        check(AppPreferences.getHapticStrength(fixture)==AppPreferences.HapticStrength.LOW
                &&TrackpadSettings.speed(fixture)==3f
                &&TrackpadSettings.slowDragAssist(fixture)==TrackpadSlowDragAssist.HIGH
                &&!TrackpadSettings.smoothPointer(fixture)
                &&TrackpadSettings.pointerPacing(fixture)==TrackpadPointerPacing.BALANCED
                &&TrackpadSettings.accelerationCompensation(fixture),
                "753: round trip restores precision, smoothing and compensation independently");
        check(AppPreferences.getGesturePopupStyle(fixture)==AppPreferences.GesturePopupStyle.FULL_GUIDE,
                "Gesture popup style round-trips as a portable preference");
        raw("inair_os_toolkit").edit().putString("gesture_popup_style","COMPACT_EXCEPT_3D").commit();
        check(AppPreferences.getGesturePopupStyle(fixture)==AppPreferences.GesturePopupStyle.COMPACT,
                "Earlier compact choice maps to compact-only behavior");
        SettingsBackup.Snapshot legacyCompact=SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(fixture)));
        raw("inair_os_toolkit").edit().putString("gesture_popup_style","AUTOMATIC").commit();
        SettingsBackup.restore(fixture,legacyCompact);
        check(AppPreferences.getGesturePopupStyle(fixture)==AppPreferences.GesturePopupStyle.COMPACT,
                "Earlier compact backup remains readable");
        AppPreferences.setGesturePopupStyle(fixture,AppPreferences.GesturePopupStyle.COMPACT);
        check(raw("inair_os_toolkit").getString("gesture_popup_style","").equals("COMPACT"),
                "New compact choice saves without a 3D exception");
        check(!raw("inair_os_toolkit").contains("sketch_shake_clear"),"Absent backup setting returns to its default");
        check(raw("inair_os_toolkit").getString("shizuku_automation_auth_key","").equals("synthetic-auth")&&raw("inair_os_toolkit").getString("qr_extra","").equals("synthetic-password"),"Secrets preserved exactly without reads through engine");
        check(raw("inair_os_toolkit").getString("privilege_mode","").equals("ROOT")&&!raw("inair_os_toolkit").getBoolean("start_on_boot",true)&&!AppPreferences.isControllerRequested(fixture),"Device/backend/startup and stopped state unchanged");
        writes=0;reject(()->SettingsBackup.restore(fixture,snapshot,()->false));check(writes==0,"Lifecycle cancellation before write");
        raw("inair_os_toolkit").edit().putBoolean("controller_requested",true).commit();reject(()->SettingsBackup.restore(fixture,snapshot));check(writes==0,"Requested service blocks restore");raw("inair_os_toolkit").edit().putBoolean("controller_requested",false).putString("controller_state","NATIVE").commit();reject(()->SettingsBackup.restore(fixture,snapshot));check(writes==0,"Live state blocks restore");raw("inair_os_toolkit").edit().putString("controller_state","STOPPED").commit();
        raw("inair_os_toolkit").edit().putString("haptic_strength","HIGH").commit();raw("toolkit_trackpad").edit().putFloat("speed",1.5f).commit();
        Context failing=guarded(fixture,new AtomicBoolean(true));reject(()->SettingsBackup.restore(failing,snapshot));
        check(AppPreferences.getHapticStrength(fixture)==AppPreferences.HapticStrength.HIGH&&TrackpadSettings.speed(fixture)==1.5f,"Failed commit rolls portable values back");
        check(raw("inair_os_toolkit").getString("shizuku_automation_auth_key","").equals("synthetic-auth"),"Rollback also leaves auth untouched");
        writes=0;reject(()->SettingsBackup.resetPortable(fixture,()->false));
        check(writes==0,"Cancelled preferences reset writes nothing");
        raw("inair_os_toolkit").edit().putBoolean("controller_requested",true).commit();
        writes=0;reject(()->SettingsBackup.resetPortable(fixture));
        check(writes==0,"Running-service request blocks preferences reset");
        raw("inair_os_toolkit").edit().putBoolean("controller_requested",false).commit();
        raw("toolkit_trackpad").edit().putFloat("speed",3f).commit();
        raw(RemoteShortcut.STORE).edit().putString("test","local only").commit();
        reject(()->SettingsBackup.resetPortable(guarded(fixture,new AtomicBoolean(true))));
        check(raw(RemoteShortcut.STORE).contains("test"),"Failed reset keeps local remote bindings");
        check(AppPreferences.getHapticStrength(fixture)==AppPreferences.HapticStrength.HIGH
                &&TrackpadSettings.speed(fixture)==3f,"Failed preferences reset rolls back");
        raw("toolkit_reader").edit().putInt("turn_pages",ReaderGesture.PAGE_KEYS).putInt("zoom_style",ReaderGesture.ZOOM_ONE_STEP).commit();
        SettingsBackup.resetPortable(fixture);
        check(!raw(RemoteShortcut.STORE).contains("test"),"Successful reset clears local remote bindings");
        check(ReaderSettings.turnMethod(fixture)==ReaderGesture.LEFT_RIGHT,"734/735: Reset preferences returns Reader to Left/Right keys");
        check(ReaderSettings.zoomStyle(fixture)==ReaderGesture.ZOOM_CONTINUOUS,"742: Reset preferences returns Reader zoom to Continuous");
        check(AppPreferences.getHapticStrength(fixture)==AppPreferences.HapticStrength.MEDIUM
                &&TrackpadSettings.speed(fixture)==2f
                &&TrackpadSettings.slowDragAssist(fixture)==TrackpadSlowDragAssist.STANDARD
                &&TrackpadSettings.smoothPointer(fixture)
                &&AppPreferences.getDefaultWindowLayout(fixture)==AppPreferences.WindowLayout.FOLLOW
                &&AppPreferences.getAppWindowLayout(fixture,"com.example.app")==AppPreferences.WindowLayout.DEFAULT
                &&Ai3dSettings.load(fixture).isEmpty()
                &&Ai3dSettings.loadWindowScope(fixture)==Ai3dWindowScope.SINGLE,
                "Portable preferences return to actual app defaults");
        check(raw("inair_os_toolkit").getString("shizuku_automation_auth_key","").equals("synthetic-auth")
                &&raw("inair_os_toolkit").getString("qr_extra","").equals("synthetic-password")
                &&raw("inair_os_toolkit").getString("privilege_mode","").equals("ROOT"),
                "Preferences reset preserves auth, password and backend choice");
    }
    private void externalModes()throws Exception{
        clean();
        fixture=guarded(fixture,new AtomicBoolean(false));
        raw("inair_os_toolkit").edit()
                .putString("home_external_action","WINDOW_CONTROLS")
                .putString("bottom_hold_action","RECENTER_VIEW")
                .putBoolean("bottom_center_recenter",true).commit();
        check(AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.MULTI,
                        ExternalShortcutPolicy.BOTTOM_HOLD)==AppPreferences.ShortcutAction.RECENTER_VIEW.code,
                "Old recenter assignment remains available in Multi-window");
        check(AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.BOTTOM_HOLD)==AppPreferences.ShortcutAction.NONE.code,
                "Old recenter assignment is unavailable in Single-window");
        AppPreferences.setExternalActionCode(fixture,ExternalShortcutPolicy.SINGLE,
                ExternalShortcutPolicy.LONG_HOME,AppPreferences.HomeAction.LAUNCH_APP.code);
        AppPreferences.setExternalAppPackage(fixture,ExternalShortcutPolicy.SINGLE,
                ExternalShortcutPolicy.LONG_HOME,"com.example.single");
        AppPreferences.setExternalActionCode(fixture,ExternalShortcutPolicy.MULTI,
                ExternalShortcutPolicy.LONG_HOME,AppPreferences.HomeAction.NONE.code);
        check(AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.LAUNCH_APP.code
                        &&AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.MULTI,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.NONE.code
                        &&AppPreferences.getExternalAppPackage(fixture,ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.LONG_HOME).equals("com.example.single"),
                "Single and Multi assignments stay independent");
        SettingsBackup.Snapshot saved=SettingsBackup.capture(fixture);
        AppPreferences.resetExternalActions(fixture,ExternalShortcutPolicy.SINGLE);
        check(AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.INAIR_DEFAULT.code
                        &&AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.MULTI,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.NONE.code,
                "Reset only changes the selected mode");
        SettingsBackup.restore(fixture,saved);
        check(AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.LAUNCH_APP.code
                        &&AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.MULTI,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.NONE.code,
                "Backup restores both mode assignments");
        SettingsBackup.restore(fixture,SettingsBackup.decode(payload(
                "inair_os_toolkit/home_external_action","WINDOW_CONTROLS")));
        check(AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.SINGLE,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.WINDOW_CONTROLS.code
                        &&AppPreferences.getExternalActionCode(fixture,ExternalShortcutPolicy.MULTI,
                        ExternalShortcutPolicy.LONG_HOME)==AppPreferences.HomeAction.WINDOW_CONTROLS.code,
                "Older backup clears mode overrides and restores legacy choice");
        raw("inair_os_toolkit").edit().putBoolean("startup_recenter_scene",true).commit();
        SettingsBackup.restore(fixture,SettingsBackup.decode(payload(
                "inair_os_toolkit/startup_recenter_scene",true)));
        check(!raw("inair_os_toolkit").contains("startup_recenter_scene"),
                "Older backup accepts but discards retired recenter option");
        clean();
    }
    private void smoothingRoundTrip()throws Exception{
        clean();
        int fine=TrackpadPointerPacing.fromSliderProgress(11);
        for(int legacy:new int[]{0,1,2}){
            raw("toolkit_trackpad").edit().putInt("pointer_pacing",legacy).commit();
            check(TrackpadSettings.pointerPacing(fixture)==legacy,"766: old stored preset retains meaning");
            SettingsBackup.Snapshot old=SettingsBackup.decode(payload("toolkit_trackpad/pointer_pacing",legacy));
            raw("toolkit_trackpad").edit().putInt("pointer_pacing",fine).commit();
            SettingsBackup.restore(fixture,old);
            check(TrackpadSettings.pointerPacing(fixture)==legacy,"766: old backup overrides current fine strength");
        }
        for(int progress=0;progress<=TrackpadPointerPacing.SLIDER_MAX;progress++){
            int setting=TrackpadPointerPacing.fromSliderProgress(progress);
            raw("toolkit_trackpad").edit().putInt("pointer_pacing",setting).commit();
            SettingsBackup.Snapshot saved=SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(fixture)));
            raw("toolkit_trackpad").edit().putInt("pointer_pacing",setting==0?fine:0).commit();
            SettingsBackup.restore(fixture,saved);
            check(TrackpadSettings.pointerPacing(fixture)==setting,"766: every fine strength round-trips");
        }
        for(int alias:new int[]{1012,1016}){
            SettingsBackup.restore(fixture,SettingsBackup.decode(payload("toolkit_trackpad/pointer_pacing",alias)));
            check(TrackpadSettings.pointerPacing(fixture)==(alias==1012?1:2),"766: tagged legacy anchor has canonical effective value");
        }
        raw("toolkit_trackpad").edit().putInt("pointer_pacing",fine).commit();
        SettingsBackup.restore(fixture,SettingsBackup.decode(payload("inair_os_toolkit/haptic_strength","LOW")));
        check(TrackpadSettings.pointerPacing(fixture)==fine,"766: unrelated partial restore preserves smoothing");
        SettingsBackup.restore(fixture,SettingsBackup.decode(payload("toolkit_trackpad/pointer_pacing",JSONObject.NULL)));
        check(!raw("toolkit_trackpad").contains("pointer_pacing")&&TrackpadSettings.pointerPacing(fixture)==0,
                "766: explicit absent smoothing restores Off default");
        raw("toolkit_trackpad").edit().putInt("pointer_pacing",fine).commit();
        SettingsBackup.resetPortable(fixture);
        check(!raw("toolkit_trackpad").contains("pointer_pacing")&&TrackpadSettings.pointerPacing(fixture)==0,
                "766: portable reset clears fine smoothing");
        clean();
    }
    private interface Checked{void run()throws Exception;}
    private static void reject(Checked work)throws Exception{boolean rejected=false;try{work.run();}catch(SettingsBackup.Invalid expected){rejected=true;}check(rejected,"Bad/stale operation rejected");}
    private byte[] payload(String id,Object value)throws Exception{return new JSONObject().put("format",SettingsBackup.FORMAT).put("schema",1).put("settings",new JSONObject().put(id,value)).toString().getBytes(StandardCharsets.UTF_8);}
    private void invalid()throws Exception{
        for(int level=TrackpadPointerPacing.OFF;level<=TrackpadPointerPacing.BALANCED;level++)
            check(SettingsBackup.decode(payload("toolkit_trackpad/pointer_pacing",level))!=null,
                    "747: valid smoothing level restores");
        for(int setting=1004;setting<=1024;setting++)
            check(SettingsBackup.decode(payload("toolkit_trackpad/pointer_pacing",setting))!=null,
                    "766: bounded tagged smoothing setting restores");
        for(Object value:new Object[]{Integer.MIN_VALUE,-1,3,4,12,16,24,999,1000,1003,1025,Integer.MAX_VALUE,1.5,"Balanced",true})
            reject(()->SettingsBackup.decode(payload("toolkit_trackpad/pointer_pacing",value)));
        for(byte[] value:new byte[][]{new byte[0],new byte[SettingsBackup.MAX_BYTES+1],new byte[]{(byte)0xC3,(byte)0x28},"{bad".getBytes(),"[[[[[[[[[]]]]]]]]]".getBytes(),(new String(payload("inair_os_toolkit/haptic_strength","LOW"),StandardCharsets.UTF_8)+" trailing").getBytes()})reject(()->SettingsBackup.decode(value));
        // The Favorites tab (3) can be the saved opening tab; Hidden (4) never is.
        check(SettingsBackup.decode(payload("toolkit_app_drawer/content",3))!=null,"722: Favorites tab restores");
        reject(()->SettingsBackup.decode(payload("toolkit_app_drawer/content",4)));
        // The drawer's own window shape is backed up, -1 (INAIR default) to 2 (Widescreen).
        check(SettingsBackup.decode(payload("toolkit_app_drawer/window",2))!=null
                &&SettingsBackup.decode(payload("toolkit_app_drawer/window",-1))!=null,"722: drawer window shape restores");
        reject(()->SettingsBackup.decode(payload("toolkit_app_drawer/window",3)));
        check(SettingsBackup.decode(payload("toolkit_reader/turn_pages",ReaderGesture.SCROLL))!=null
                &&SettingsBackup.decode(payload("inair_os_toolkit/gesture_mode_order","READER,VOLUME"))!=null,
                "734/735: Reader's turn method and a mode order with Reader restore");
        reject(()->SettingsBackup.decode(payload("toolkit_reader/turn_pages",3)));
        check(SettingsBackup.decode(payload("toolkit_reader/zoom_style",ReaderGesture.ZOOM_ONE_STEP))!=null,
                "742: Reader zoom style restores");
        reject(()->SettingsBackup.decode(payload("toolkit_reader/zoom_style",2)));
        // A backup made before Tap to click became always on still restores; the old key is skipped.
        byte[] older=new JSONObject().put("format",SettingsBackup.FORMAT).put("schema",1).put("settings",new JSONObject()
                .put("toolkit_trackpad/tap",false).put("inair_os_toolkit/haptic_strength","LOW")).toString().getBytes(StandardCharsets.UTF_8);
        check(SettingsBackup.decode(older)!=null,"718: an old Tap to click setting is skipped, not refused");
        check(!new String(SettingsBackup.encode(SettingsBackup.capture(fixture)),StandardCharsets.UTF_8).contains("toolkit_trackpad/tap"),
                "718: backups no longer save Tap to click");
        for(var entry:List.of(new Object[]{"inair_os_toolkit/shizuku_automation_auth_key","malicious"},new Object[]{"inair_os_toolkit/controller_requested",true},new Object[]{"inair_os_toolkit/haptic_strength","INVALID"},new Object[]{"toolkit_trackpad/speed",20},new Object[]{"toolkit_trackpad/slow_drag_assist",6},new Object[]{"inair_os_toolkit/home_widget_page",2.5},new Object[]{"inair_os_toolkit/widget_deck_enabled","true"},new Object[]{"inair_os_toolkit/widget_page_order","0,0"},new Object[]{"inair_os_toolkit/home_external_app","bad/url"},new Object[]{"widget_navigation/hidden",new JSONArray(List.of("8"))}))reject(()->SettingsBackup.decode(payload((String)entry[0],entry[1])));
        JSONObject wrong=new JSONObject(new String(payload("inair_os_toolkit/haptic_strength","LOW"),StandardCharsets.UTF_8));wrong.put("schema",2);reject(()->SettingsBackup.decode(wrong.toString().getBytes()));wrong.put("schema",1).put("format","other-app");reject(()->SettingsBackup.decode(wrong.toString().getBytes()));
        List<String> contentPages=java.util.Arrays.stream(WidgetPages.defaultOrder())
                .filter(page->page!=WidgetPages.SHORTCUTS).mapToObj(Integer::toString)
                .collect(java.util.stream.Collectors.toList());
        var hide=SettingsBackup.decode(payload("inair_os_toolkit/hidden_widget_pages",new JSONArray(contentPages)));
        writes=0;reject(()->SettingsBackup.restore(fixture,hide));check(writes==0,"Cannot hide all content widgets");
        check(SettingsBackup.decode(payload("inair_os_toolkit/widget_page_order","10,9,0,8,1,2,3,4,5,6,7"))!=null,"Two-digit page ID round trip");
        check(SettingsBackup.decode(payload("inair_os_toolkit/usb_camera_style",2))!=null,"On INAIR Pod camera style is portable");
        reject(()->SettingsBackup.decode(payload("inair_os_toolkit/usb_camera_style",3)));
        reject(()->SettingsBackup.decode(payload("inair_os_toolkit/widget_page_order","00,10")));
        reject(()->SettingsBackup.decode(payload("inair_os_toolkit/hidden_widget_pages",new JSONArray(List.of(""+WidgetPages.COUNT)))));
        check(BackupRestoreActivity.reviewText(SettingsBackup.decode(payload("inair_os_toolkit/previous_window_policy",2))).contains("Unsaved work"),"Automatic closing gets an explicit restore warning");
        try{BackupDocumentIo.readBounded(new java.io.ByteArrayInputStream(new byte[SettingsBackup.MAX_BYTES+1]));throw new AssertionError("Oversize stream accepted");}catch(java.io.IOException expected){}
    }
    private void documents()throws Exception{
        android.net.Uri uri=android.net.Uri.parse("content://app.inairos.toolkit.test.backups/synthetic.json");byte[] bytes=SettingsBackup.encode(SettingsBackup.capture(fixture));
        try(BackupDocumentIo io=new BackupDocumentIo()){io.write(getContext().getContentResolver(),uri,bytes);}
        try(BackupDocumentIo io=new BackupDocumentIo()){check(java.util.Arrays.equals(io.read(getContext().getContentResolver(),uri),bytes),"Actual ContentResolver document round trip");}
        BackupDocumentIo cancelled=new BackupDocumentIo();cancelled.close();boolean rejected=false;try{cancelled.read(getContext().getContentResolver(),uri);}catch(Exception expected){rejected=true;}check(rejected,"Cancelled access cannot open a document");
        Intent save=BackupRestoreActivity.saveIntent("synthetic.json"),open=BackupRestoreActivity.openIntent();
        check(Intent.ACTION_CREATE_DOCUMENT.equals(save.getAction())&&"application/json".equals(save.getType())&&"synthetic.json".equals(save.getStringExtra(Intent.EXTRA_TITLE)),"User-selected save location/name");
        check(Intent.ACTION_OPEN_DOCUMENT.equals(open.getAction())&&open.hasCategory(Intent.CATEGORY_OPENABLE)&&save.hasCategory(Intent.CATEGORY_OPENABLE),"User-selected restore file; no broad permission");
    }
    private void page(int width,int height)throws Exception{
        Context base=fixture;android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new android.content.res.Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}};
        WindowManager manager=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class<?>[]{WindowManager.class},(p,m,a)->new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED));
        Context geometry=new ContextWrapper(base){@Override public Resources getResources(){return resources;}@Override public Object getSystemService(String name){return Context.WINDOW_SERVICE.equals(name)?manager:Context.DISPLAY_SERVICE.equals(name)?null:super.getSystemService(name);}@Override public android.view.Display getDisplay(){throw new UnsupportedOperationException();}};
        BackupRestoreActivity activity=new BackupRestoreActivity();Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);attach.setAccessible(true);attach.invoke(activity,geometry);
        framework(activity,"mWindow",org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Class.forName("com.android.internal.policy.PhoneWindow"),new android.view.ContextThemeWrapper(geometry,R.style.Theme_INAIROSToolkit)));framework(activity,"mWindowManager",manager);activity.setTheme(R.style.Theme_INAIROSToolkit);
        Method content=BackupRestoreActivity.class.getDeclaredMethod("content");content.setAccessible(true);View view=(View)content.invoke(activity);view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);
        check(view.getWidth()==width,"Page follows window, not native scale");verifyText(view);
        View disclosure=view.findViewWithTag("backup-contents-disclosure");
        if(disclosure!=null){
            disclosure.performClick();view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);verifyText(view);
            disclosure.performClick();view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);
        }
        check(((View)field(activity,"reset")).getHeight()>=PodUi.dp(activity,44)
                &&((View)field(activity,"erase")).getHeight()>=PodUi.dp(activity,44),
                "Reset actions retain full-height touch targets");
        if(width==1920&&height==1080){
            CapturePicker picker=new CapturePicker();framework(activity,"mInstrumentation",picker);framework(activity,"mMainThread",org.lsposed.hiddenapibypass.HiddenApiBypass.invoke(Class.forName("android.app.ActivityThread"),null,"currentActivityThread"));framework(activity,"mToken",new android.os.Binder());
            invoke(activity,"chooseSave");check(picker.last!=null&&Intent.ACTION_CREATE_DOCUMENT.equals(picker.last.getAction()),"Actual backup button opens save picker only");
            invoke(activity,"chooseRestore");check(picker.count==2&&Intent.ACTION_OPEN_DOCUMENT.equals(picker.last.getAction()),"Actual restore button opens chooser only; count="+picker.count+", gate="+SettingsBackup.canRestore(activity)+", requested="+AppPreferences.isControllerRequested(activity)+", state="+AppPreferences.getControllerState(activity)+", running="+ControlOverlayService.isRunning()+", fixtureGate="+SettingsBackup.canRestore(fixture)+", status="+((TextView)field(activity,"status")).getText());
            raw("inair_os_toolkit").edit().putBoolean("controller_requested",true).commit();invoke(activity,"chooseRestore");check(picker.count==2,"Live controller cannot open restore workflow");raw("inair_os_toolkit").edit().putBoolean("controller_requested",false).commit();
            Method callback=BackupRestoreActivity.class.getDeclaredMethod("onActivityResult",int.class,int.class,Intent.class);callback.setAccessible(true);writes=0;
            callback.invoke(activity,BackupRestoreActivity.OPEN,android.app.Activity.RESULT_CANCELED,null);check(writes==0&&((TextView)field(activity,"status")).getText().toString().startsWith("Cancelled"),"Picker cancellation changes nothing");
            callback.invoke(activity,BackupRestoreActivity.OPEN,android.app.Activity.RESULT_OK,new Intent().setData(android.net.Uri.parse("file:///synthetic.json")));check(writes==0,"Non-picker filesystem URI is rejected");
        }
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));try(var out=new java.io.FileOutputStream(new java.io.File(getTargetContext().getCacheDir(),"backup-page-"+width+"x"+height+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
        ((Handler)field(activity,"main")).removeCallbacksAndMessages(null);((ExecutorService)field(activity,"worker")).shutdownNow();
    }
    private static void verifyText(View view){if(view.getVisibility()!=View.VISIBLE)return;if(view instanceof TextView text&&text.length()>0){var layout=text.getLayout();check(layout!=null&&layout.getLineEnd(layout.getLineCount()-1)==text.length(),"Full backup label visible: "+text.getText());check(layout.getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom(),"Backup label not cropped: "+text.getText());}if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)verifyText(group.getChildAt(i));}
    private void clean(){for(String store:FIXTURE_STORES)check(raw(store).edit().clear().commit(),"Clean synthetic store "+store);}
    private static void framework(Object o,String name,Object value)throws Exception{for(Field f:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(android.app.Activity.class))if(f.getName().equals(name)){f.setAccessible(true);f.set(o,value);return;}throw new NoSuchFieldException(name);}
    private static Object field(Object o,String name)throws Exception{Field f=BackupRestoreActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static Object invoke(Object o,String name)throws Exception{Method m=BackupRestoreActivity.class.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(o);}
    private static final class CapturePicker extends Instrumentation {
        Intent last;int count;
        public ActivityResult execStartActivity(Context c,android.os.IBinder thread,android.os.IBinder token,android.app.Activity owner,Intent intent,int request,Bundle options){last=intent;count++;return null;}
    }
    private void main(Checked work)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
