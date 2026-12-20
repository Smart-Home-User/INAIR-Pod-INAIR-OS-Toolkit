package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Real artwork, synthetic data, no attached window/native host/backend operation. */
public final class PopupPolishInstrumentation extends Instrumentation {
    private String phase;
    private int checks;
    /** "-e fixture draw865" runs DrawPagesFixture instead (the test APK has Android's maximum of 100 runners). */
    private boolean drawPages;
    /** "-e fixture gestures866" runs GesturePages866Fixture (gesture pages swap, test icon, rings, strictness). */
    private boolean gesturePages;
    /** "-e fixture draw867" runs DrawPages867Fixture (Normal default, Very strict, New gesture tile, card strips). */
    private boolean drawPages867;
    /** "-e fixture keypad868" runs KeypadPages868Fixture (search keypads and side keys, drawer and main page). */
    private boolean keypad868;
    private boolean drawer870;
    private boolean drawer870Shape, drawer870Select, drawer870Keyboards, drawer870Folders;
    private boolean folderPreview92;
    private boolean rootControls870;
    private boolean smart871, draw871, draw872, cohort872, drawHint933, root933, shizukuStart934, shizukuStart935,
            automationWait937, fullscreen938, waitEntry939, hover940, names941, run942, cards943, icon944, open944, tabs945, tabs946,
            unify947, polish948, restyle949, cards950, groups951, fullscreen952, groups953, retry954, window955, clarity956, confirm957, waits958, collision959, pickers960, trust961, input962, modeTap963, input964, input965, input966, input967, input968, haloPage, filters969, save969, repin970, feel971, tap972, backdrop978, shizuku974, shizuku974custom, memory978, memsweep978, window979, keyboard979, fixes980, fixes981, arrange983, fixes984, fixes985, fixes986, fixes987, fixes988, backdrop988make, fixes991, fixes993;
    private String expectedPreview;
    private boolean orderGrid, widgetGear872, filter872, widgetOptions872, distance873, distanceHold;
    private boolean distanceVisuals;
    static boolean portableBoolean(android.content.Context context, String store, String key, boolean value) throws Exception {
        byte[] captured = SettingsBackup.encode(SettingsBackup.capture(context));
        byte[] roundTrip = SettingsBackup.encode(SettingsBackup.decode(captured));
        org.json.JSONObject settings = new org.json.JSONObject(new String(roundTrip, java.nio.charset.StandardCharsets.UTF_8))
                .getJSONObject("settings");
        return Boolean.valueOf(value).equals(settings.opt(store + "/" + key));
    }
    @Override public void onCreate(Bundle args){
        super.onCreate(args);phase=args!=null&&"before".equals(args.getString("phase"))?"before":"after";
        drawPages=args!=null&&"draw865".equals(args.getString("fixture"));
        gesturePages=args!=null&&"gestures866".equals(args.getString("fixture"));
        drawPages867=args!=null&&"draw867".equals(args.getString("fixture"));
        keypad868=args!=null&&"keypad868".equals(args.getString("fixture"));
        drawer870=args!=null&&"drawer870".equals(args.getString("fixture"));
        drawer870Shape=args!=null&&"drawer870shape".equals(args.getString("fixture"));
        drawer870Select=args!=null&&"drawer870select".equals(args.getString("fixture"));
        drawer870Keyboards=args!=null&&"drawer870keyboards".equals(args.getString("fixture"));
        drawer870Folders=args!=null&&"drawer870folders".equals(args.getString("fixture"));
        folderPreview92=args!=null&&"true".equals(args.getString("folderPreview92"));
        rootControls870=args!=null&&"rootControls870".equals(args.getString("fixture"));
        smart871=args!=null&&"smart871".equals(args.getString("fixture"));
        draw871=args!=null&&"draw871".equals(args.getString("fixture"));
        draw872=args!=null&&"draw872".equals(args.getString("fixture"));
        drawHint933=args!=null&&"drawHint933".equals(args.getString("fixture"));
        root933=args!=null&&"root933".equals(args.getString("fixture"));
        shizukuStart934=args!=null&&"shizukuStart934".equals(args.getString("fixture"));
        shizukuStart935=args!=null&&"shizukuStart935".equals(args.getString("fixture"));
        automationWait937=args!=null&&"automationWait937".equals(args.getString("fixture"));
        fullscreen938=args!=null&&"fullscreen938".equals(args.getString("fixture"));
        names941=args!=null&&"names941".equals(args.getString("fixture"));
        run942=args!=null&&"run942".equals(args.getString("fixture"));
        cards943=args!=null&&"cards943".equals(args.getString("fixture"));
        icon944=args!=null&&"icon944".equals(args.getString("fixture"));
        open944=args!=null&&"open944".equals(args.getString("fixture"));
        tabs945=args!=null&&"tabs945".equals(args.getString("fixture"));
        tabs946=args!=null&&"tabs946".equals(args.getString("fixture"));
        unify947=args!=null&&"unify947".equals(args.getString("fixture"));
        polish948=args!=null&&"polish948".equals(args.getString("fixture"));
        restyle949=args!=null&&"restyle949".equals(args.getString("fixture"));
        cards950=args!=null&&"cards950".equals(args.getString("fixture"));
        groups951=args!=null&&"groups951".equals(args.getString("fixture"));
        fullscreen952=args!=null&&"fullscreen952".equals(args.getString("fixture"));
        groups953=args!=null&&"groups953".equals(args.getString("fixture"));
        retry954=args!=null&&"retry954".equals(args.getString("fixture"));
        window955=args!=null&&"window955".equals(args.getString("fixture"));
        clarity956=args!=null&&"clarity956".equals(args.getString("fixture"));
        confirm957=args!=null&&"confirm957".equals(args.getString("fixture"));
        waits958=args!=null&&"waits958".equals(args.getString("fixture"));
        collision959=args!=null&&"collision959".equals(args.getString("fixture"));
        pickers960=args!=null&&"pickers960".equals(args.getString("fixture"));
        trust961=args!=null&&"trust961".equals(args.getString("fixture"));
        input962=args!=null&&"input962".equals(args.getString("fixture"));
        modeTap963=args!=null&&"modeTap963".equals(args.getString("fixture"));
        input964=args!=null&&"input964".equals(args.getString("fixture"));
        input965=args!=null&&"input965".equals(args.getString("fixture"));
        input966=args!=null&&"input966".equals(args.getString("fixture"));
        input967=args!=null&&"input967".equals(args.getString("fixture"));
        input968=args!=null&&"input968".equals(args.getString("fixture"));
        haloPage=args!=null&&"haloPage".equals(args.getString("fixture"));
        filters969=args!=null&&"filters969".equals(args.getString("fixture"));
        save969=args!=null&&"save969".equals(args.getString("fixture"));
        repin970=args!=null&&"repin970".equals(args.getString("fixture"));
        feel971=args!=null&&"feel971".equals(args.getString("fixture"));
        tap972=args!=null&&"tap972".equals(args.getString("fixture"));
        backdrop978=args!=null&&"backdrop978".equals(args.getString("fixture"));
        memory978=args!=null&&"memory978".equals(args.getString("fixture"));
        memsweep978=args!=null&&"memsweep978".equals(args.getString("fixture"));
        window979=args!=null&&"window979".equals(args.getString("fixture"));
        keyboard979=args!=null&&"keyboard979".equals(args.getString("fixture"));
        fixes980=args!=null&&"fixes980".equals(args.getString("fixture"));
        fixes981=args!=null&&"fixes981".equals(args.getString("fixture"));
        arrange983=args!=null&&"arrange983".equals(args.getString("fixture"));
        fixes991=args!=null&&"fixes991".equals(args.getString("fixture"));
        fixes993=args!=null&&"fixes993".equals(args.getString("fixture"));
        fixes984=args!=null&&"fixes984".equals(args.getString("fixture"));
        fixes985=args!=null&&"fixes985".equals(args.getString("fixture"));
        fixes986=args!=null&&"fixes986".equals(args.getString("fixture"));
        fixes987=args!=null&&"fixes987".equals(args.getString("fixture"));
        fixes988=args!=null&&"fixes988".equals(args.getString("fixture"));
        backdrop988make=args!=null&&"backdrop988make".equals(args.getString("fixture"));
        shizuku974=args!=null&&"shizuku974".equals(args.getString("fixture"));
        shizuku974custom=args!=null&&"shizuku974custom".equals(args.getString("fixture"));
        waitEntry939=args!=null&&"waitEntry939".equals(args.getString("fixture"));
        hover940=args!=null&&"hover940".equals(args.getString("fixture"));
        cohort872=args!=null&&"drawCohort872".equals(args.getString("fixture"));
        expectedPreview=args==null?null:args.getString("expectedPreview");
        orderGrid=args!=null&&"ordergrid".equals(args.getString("fixture"));
        widgetGear872=args!=null&&"widgetGear872".equals(args.getString("fixture"));
        filter872=args!=null&&"filter872".equals(args.getString("fixture"));
        widgetOptions872=args!=null&&"widgetOptions872".equals(args.getString("fixture"));
        distance873=args!=null&&"distance873".equals(args.getString("fixture"));
        distanceHold=distance873&&"true".equals(args.getString("distanceHold"));
        distanceVisuals=distance873&&"true".equals(args.getString("distanceVisuals"));
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35
                    &&android.os.Process.myUid()>=10000,"Owned ordinary-UID API35 emulator only");
            if(orderGrid||widgetGear872||filter872||widgetOptions872||distance873||smart871||draw871||draw872||cohort872||drawHint933||root933||shizukuStart934||shizukuStart935||automationWait937||fullscreen938||waitEntry939||hover940||names941||run942||cards943||icon944||open944||tabs945||tabs946||unify947||polish948||restyle949||cards950||groups951||fullscreen952||groups953||retry954||window955||clarity956||confirm957||waits958||collision959||pickers960||trust961||input962||modeTap963||input964||input965||(args!=null&&"true".equals(args.getString("preserveSetup")))){
                check(!ControlOverlayService.isRunning()&&!AppPreferences.isControllerRequested(getTargetContext())
                                &&!rikka.shizuku.Shizuku.pingBinder()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),
                        "Use the isolated emulator with its controller and backends stopped");
                start();return;
            }
            check(getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit()
                    .putBoolean("controller_requested",false).putBoolean("start_on_boot",false).commit(),"Isolate auto-start");
            BootRecoveryCoordinator.startupSettingChanged(getTargetContext(),false);start();
        }catch(Throwable e){Bundle out=new Bundle();out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
    }
    @Override public void onStart(){Bundle out=new Bundle();
        if(shizuku974||shizuku974custom){
            // The Shizuku auth key guidance follows what the installed build accepts; the custom run has
            // the project's fake Shizuku installed in place of a listed build.
            try{
                int passed=shizuku974custom?Shizuku974Fixture.runCustom(this):Shizuku974Fixture.run(this);
                out.putString("result","PASS: "+passed+" Shizuku auth key checks (974"+(shizuku974custom?", custom build":"")+")");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(hover940){
            // Hover on every control, never touching its text or cut off; the Window Controls fix.
            try{
                int passed=Hover940Fixture.run(this);
                out.putString("result","PASS: "+passed+" hover checks (940)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(waitEntry939){
            // min/sec boxes with Android's number pad, a blue Done after a change, waits replace the
            // built-in time.
            try{
                int passed=WaitEntry939Fixture.run(this);
                out.putString("result","PASS: "+passed+" wait entry checks (939)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(input967){
            // The mode dropdown in Guide's place, Guide above it; no second Back in the mode list.
            try{
                int passed=Input967Fixture.run(this);
                out.putString("result","PASS: "+passed+" Bluetooth Input top row and mode list checks (967)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(memory978){
            // Smaller icon cache, reused Window Controls frame, compressed widget
            // sheet while closed, freed wallpaper buffers and font fallback; the bubble level always measures.
            try{
                out.putString("result","PASS: "+Memory978Fixture.run(this)+" memory and bubble level checks (978)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(window979){
            // The popup's new look, its band and tap areas.
            try{
                out.putString("result","PASS: "+Window979Fixture.run(getTargetContext())+" (979 Window & Display)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(backdrop988make){
            // One-off: the shipped backdrop and its half copy as lossless WebP (Fixes988Fixture.makeBackdrop).
            try{
                out.putString("result","PASS: "+Fixes988Fixture.makeBackdrop(this));
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes988){
            // "Center & recenter view" everywhere, and the App windows list's Position box fits it.
            try{
                out.putString("result","PASS: "+Fixes988Fixture.run(this)+" (988 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes987){
            // INAIR's pinned window as green Now in the App windows list; voice search in search fields.
            try{
                out.putString("result","PASS: "+Fixes987Fixture.run(this)+" (987 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes986){
            // Dragging a Pod widget slider never turns the page.
            try{
                out.putString("result","PASS: "+Fixes986Fixture.run(this)+" (986 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes985){
            // The camera picture bar drags like the Pod brightness slider; license cards end evenly.
            try{
                out.putString("result","PASS: "+Fixes985Fixture.run(this)+" (985 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }        if(fixes984){
            // Widget Deck refresh plan, open-source licenses page, native libraries built from source.
            try{
                out.putString("result","PASS: "+Fixes984Fixture.run(this)+" (984 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes993){
            // 993: the Target window bar, INAIR Space's stream menu, and every D-pad stop lighting where it is.
            try{
                out.putString("result","PASS: "+Fixes993Fixture.run(this)+" (993 Target window bar)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes991){
            // 991: AI 3D, the shape dropdown and the Window tab row in Window Controls, per mode.
            try{
                out.putString("result","PASS: "+Fixes991Fixture.run(this)+" (991 Window Controls)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(arrange983){
            // The App windows list (shapes, positions, D-pad) in Window Controls.
            try{
                out.putString("result","PASS: "+Arrange983Fixture.run(this)+" (App windows list)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes981){
            // 981 bundle: service-off status, Root to Shizuku popup, Native when the last app closes to INAIR Home.
            try{
                out.putString("result","PASS: "+Fixes981Fixture.run(this)+" (981 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fixes980){
            // 980 bundle: root retry, popup kept open on cursor drift, the window list, catch and re-send.
            try{
                out.putString("result","PASS: "+Fixes980Fixture.run(this)+" (980 fixes)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(keyboard979){
            // A tap on a scroll bar's arrows or track scrolls and keeps the built-in keyboard open.
            try{
                out.putString("result","PASS: "+Keyboard979Fixture.run(this)+" keyboard scroll bar checks (979)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(memsweep978){
            // Memory of every page, picker and search, open and closed; runs the same on 977 and 978.
            try{
                out.putString("result","PASS: "+MemorySweepFixture.run(this));
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(backdrop978){
            // Milky Way and night Earth background, toned for readable text,
            // drawn as 977 drew its picture (centred cover, through the cards, two shared sizes).
            try{
                out.putString("result","PASS: "+Backdrop978Fixture.run(this)+" backdrop checks (978)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(tap972){
            // The red Tap the Pod screen once card stays until the Pod screen is touched.
            try{
                out.putString("result","PASS: "+Tap972Fixture.run(this)+" tap reminder checks (972)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(feel971){
            // Scroll speed and direction, acceleration, Air mouse's settings, the Pod Trackpad's wheel.
            try{
                out.putString("result","PASS: "+Feel971Fixture.run(this)+" scroll and pointer feel checks (971)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(repin970){
            // Bottom center pins the other window again; When you leave the app for gesture modes.
            try{
                out.putString("result","PASS: "+Repin970Fixture.run(this)+" re-pin and leave checks (970)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(save969){
            // Changing an automation's app is a change (Discard/Save); the Unsaved changes prompt has Save.
            try{
                out.putString("result","PASS: "+Save969Fixture.run(this)+" save checks (969)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(filters969){
            // The display and 3D cards follow the filters.
            try{
                out.putString("result","PASS: "+Filters969Fixture.run(this)+" filter checks (969)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(haloPage){
            // Switch halos on real pages, through the activity's own hover path.
            try{
                out.putString("result","PASS: "+HaloPageFixture.run(this));
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(input968){
            // The Pod's switches, Clock Cast, the glasses guide wait, INAIR Settings buttons.
            try{
                int passed=Input968Fixture.run(this);
                out.putString("result","PASS: "+passed+" checks (968)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(input966){
            // The Pod's switches no taller than the compact buttons.
            try{
                int passed=Input966Fixture.run(this);
                out.putString("result","PASS: "+passed+" Pod switch size checks (966)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(input965){
            // Keys always on without letters, one-tap center, Re-pair button, settings tabs, each device's mode.
            try{
                int passed=Input965Fixture.run(this);
                out.putString("result","PASS: "+passed+" Bluetooth Input checks (965)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(input964){
            // D-pad, Media, Volume and Reader for Bluetooth Input; the mode grid, faces and settings.
            try{
                int passed=Input964Fixture.run(this);
                out.putString("result","PASS: "+passed+" Bluetooth Input key mode checks (964)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(modeTap963){
            // The mode name on the Bluetooth Input trackpad screen did nothing on the Pod.
            try{
                int passed=ModeTap963Fixture.run(this);
                out.putString("result","PASS: "+passed+" Bluetooth page tap checks (963)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(input962){
            // Bluetooth Input's modes, Air mouse, the icon, Run now's note and Edit source's place.
            try{
                int passed=Input962Fixture.run(this);
                out.putString("result","PASS: "+passed+" Bluetooth Input checks (962)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(trust961){
            // Trust on first download for a custom Shizuku source; a lone action in the middle.
            try{
                int passed=Trust961Fixture.run(this);
                out.putString("result","PASS: "+passed+" trust and centering checks (961)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(pickers960){
            // The pickers in 1, 2 or 3 columns: Run automation, the action list, Launch app.
            try{
                int passed=Pickers960Fixture.run(this);
                out.putString("result","PASS: "+passed+" picker checks (960)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(collision959){
            // "If it starts again before it's done", the editors' gear menu, the 3 s reconnect.
            try{
                int passed=Collision959Fixture.run(this);
                out.putString("result","PASS: "+passed+" run choice and gear menu checks (959)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(waits958){
            // Window position and AI 3D waits, for app rules and app groups.
            try{
                int passed=Waits958Fixture.run(this);
                out.putString("result","PASS: "+passed+" window position and AI 3D wait checks (958)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(confirm957){
            // Recording asks for a second tap before a tap throws something away.
            try{
                int passed=Confirm957Fixture.run(this);
                out.putString("result","PASS: "+passed+" Draw recording tap-again checks (957)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(clarity956){
            // Automations and app groups say what's going on (Smart folders, Has an automation, Turned off).
            try{
                int passed=Clarity956Fixture.run(this);
                out.putString("result","PASS: "+passed+" automation and group clarity checks (956)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(window955){
            // Window position wording, notes and the three window position actions.
            try{
                int passed=Window955Fixture.run(this);
                out.putString("result","PASS: "+passed+" window position wording and action checks (955)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(retry954){
            // Window Controls retries for an automation; the Widget Deck help lists its choices.
            try{
                int passed=Retry954Fixture.run(this);
                out.putString("result","PASS: "+passed+" Window Controls retry, help text and D-pad checks (954)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(groups953){
            // App groups on their own page.
            try{
                int passed=Groups953Fixture.run(this);
                out.putString("result","PASS: "+passed+" App groups page checks (953)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fullscreen952){
            // A Multi-window gesture mode says when the app isn't set to go fullscreen.
            try{
                int passed=Fullscreen952Fixture.run(this);
                out.putString("result","PASS: "+passed+" fullscreen line checks (952)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(groups951){
            // App groups.
            try{
                int passed=Groups951Fixture.run(this);
                out.putString("result","PASS: "+passed+" app group checks (951)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(cards950){
            // Display and 3D display mode automations name themselves in the gesture popup; cards follow a rename.
            try{
                int passed=Cards950Fixture.run(this);
                out.putString("result","PASS: "+passed+" automation popup card checks (950)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(restyle949){
            // The All settings look on every page, the automation popup card, the editor's title row.
            try{
                int passed=Restyle949Fixture.run(this);
                out.putString("result","PASS: "+passed+" see-through, popup card and title row checks (949)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(polish948){
            // Card details switch, Open gesture list, the ordered gesture list and the switch line.
            try{
                int passed=Polish948Fixture.run(this);
                out.putString("result","PASS: "+passed+" card details, gesture list and switch line checks (948)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(unify947){
            // One layout for every automation page: run order, waits, dividers, Leave unchanged, grey
            // notes, Clear this tab, recenter and fan mode on the display automations, cards and the migration.
            try{
                int passed=Unify947Fixture.run(this);
                out.putString("result","PASS: "+passed+" run order, editor, card and migration checks (947)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(tabs946){
            // An empty window-mode tab keeps the tabs, the editor's window-mode note, the disconnect card's
            // menu and card menus that never cut a row off.
            try{
                int passed=Tabs946Fixture.run(this);
                out.putString("result","PASS: "+passed+" empty tab, mode note and menu checks (946)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(tabs945){
            // Single-window and Multi-window tabs, per-mode rules and the conversion of older rules.
            try{
                int passed=Tabs945Fixture.run(this);
                out.putString("result","PASS: "+passed+" window-mode tab checks (945)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(open944){
            // "when it opens" actions run without a Window position rule.
            try{
                int passed=OpenActions944Fixture.run(this);
                out.putString("result","PASS: "+passed+" open action start checks (944)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(icon944){
            // The external display cards' icon is XR glasses in front of a monitor.
            try{
                int passed=Icon944Fixture.run(this);
                out.putString("result","PASS: "+passed+" display card icon checks (944)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(cards943){
            // Named cards (name as title, app or trigger and actions below); wait chips readable on hover.
            try{
                int passed=Cards943Fixture.run(this);
                out.putString("result","PASS: "+passed+" named card and chip hover checks (943)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(run942){
            // Window Controls keeps an app's own screen change; display cards keep Last triggered.
            try{
                int passed=Run942Fixture.run(this);
                out.putString("result","PASS: "+passed+" Window Controls and Last triggered checks (942)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(names941){
            // Automation names, why a display automation waited, renderer focus, wrap and 0 s chip.
            try{
                int passed=Names941Fixture.run(this);
                out.putString("result","PASS: "+passed+" automation name checks (941)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(fullscreen938){
            // One-way fullscreen actions, Go to desktop first, Shizuku stop reasons.
            try{
                int passed=Fullscreen938Fixture.run(this);
                out.putString("result","PASS: "+passed+" fullscreen checks (938)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(automationWait937){
            // Wait chips, seconds, per-action app waits, Pause media removed.
            try{
                int passed=AutomationWait937Fixture.run(this);
                out.putString("result","PASS: "+passed+" automation wait checks (937)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(shizukuStart935){
            // Background-first Start, quick return, ⋮ drawing, connect trigger window watch, search audit.
            try{
                int passed=ShizukuStart935Fixture.run(this);
                out.putString("result","PASS: "+passed+" Shizuku Start and audit checks (935)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(shizukuStart934){
            // Start opens Shizuku at once; Shizuku controls say when its server stopped.
            try{
                int passed=ShizukuStart934Fixture.run(this);
                out.putString("result","PASS: "+passed+" Shizuku Start checks (934)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(root933){
            // A refused or missing root says so at once; a new request asks su again.
            try{
                int passed=RootRefusal933Fixture.run(this);
                out.putString("result","PASS: "+passed+" Root refusal checks (933)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(drawHint933){
            // The ambiguity grace first, then the 872 hint checks against the same code.
            try{
                int passed=DrawHint872Fixture.run933(this)+DrawHint872Fixture.run(this);
                out.putString("result","PASS: "+passed+" Draw hint checks (933 ambiguity grace and 872)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(draw872||cohort872){
            try{
                if(cohort872){
                    android.content.Context c=getTargetContext();
                    var prefs=c.getSharedPreferences(DrawGestureStore.STORE,0);
                    String actual=prefs.contains(DrawGestureStore.KEY_LIVE_PREVIEW)
                            ?String.valueOf(prefs.getBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,false)):"unset";
                    check(actual.equals(expectedPreview),"Stored preview: expected "+expectedPreview+", found "+actual);
                    var info=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
                    out.putString("result","PASS: stored preview="+actual+" firstInstall="+info.firstInstallTime+" lastUpdate="+info.lastUpdateTime);
                }else{
                    int passed=DrawPreview871Fixture.settings872(this)+DrawHint872Fixture.run(this);
                    out.putString("result","PASS: "+passed+" Draw 872 checks");
                }
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(orderGrid||widgetGear872||filter872||widgetOptions872||distance873){
            try{
                int passed;
                String group;
                if(distance873){
                    passed=OrderGridFixture.runWindowDistance(this, distanceHold);
                    if(distanceVisuals)passed+=DistancePopup873Fixture.run(this,getTargetContext());
                    group="Window distance";
                }
                else if(filter872){passed=OrderGridFixture.runVisibilityFilter(this);group="visibility filter";}
                else if(widgetOptions872){passed=OrderGridFixture.runWidgetOptions(this);group="Widget options";}
                else if(widgetGear872){passed=OrderGridFixture.runWidgetGear(this);group="Widget gear";}
                else {passed=OrderGridFixture.run(this);group="order grid";}
                out.putString("result","PASS: "+passed+" "+group+" checks");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(smart871 || draw871){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=smart871 ? FolderPanels870Fixture.smart871(this) : DrawPreview871Fixture.run(this);
                out.putString("result","PASS: "+passed+(smart871 ? " Smart folder description" : " live Draw preview")+" checks (871)");
                finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(rootControls870){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=RootControls870Fixture.run(this);
                out.putString("result","PASS: "+passed+" Root controls presentation checks");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(drawPages){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=DrawPagesFixture.run(this);
                out.putString("result","PASS: "+passed+" Draw page header/Test card/Draw settings checks (865)");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(drawer870 || drawer870Shape || drawer870Select || drawer870Keyboards || drawer870Folders){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=drawer870 ? KeypadPages868Fixture.runDrawer870(this) : 0;
                if(drawer870 || drawer870Shape || drawer870Select)
                    passed+=DrawerShape870Fixture.run(this, drawer870 || drawer870Shape, drawer870 || drawer870Select);
                if(drawer870 || drawer870Keyboards) passed+=KeyboardGroups870Fixture.run(this);
                if(drawer870 || drawer870Folders) passed+=FolderPanels870Fixture.run(this, folderPreview92);
                out.putString("result","PASS: "+passed+" drawer checks (870)");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(keypad868){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=KeypadPages868Fixture.run(this);
                out.putString("result","PASS: "+passed+" search keypad/side key checks (868)");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(drawPages867){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=DrawPages867Fixture.run(this);
                out.putString("result","PASS: "+passed+" Draw page strictness/New gesture tile/card strip checks (867)");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        if(gesturePages){
            try{
                check(!ControlOverlayService.isRunning(),"No controller service");
                int passed=GesturePages866Fixture.run(this);
                out.putString("result","PASS: "+passed+" gesture pages/test icon/rings/strictness checks (866)");finish(-1,out);
            }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
            return;
        }
        try{
            check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No backend");
            Throwable[] failure={null};runOnMainSync(()->{try{render();}catch(Throwable e){failure[0]=e;}});
            if(failure[0]!=null)throw failure[0];
            check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"No rendering starts helper/service");
            out.putString("result","PASS: "+checks+" actual popup artwork/footprint checks; synthetic XR/HDMI/unknown, all tabs, pending/armed/picker/discard/long-name; no native host/input/backend");finish(-1,out);
        }catch(Throwable e){out.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,out);}
    }
    @SuppressWarnings("unchecked") private void render()throws Exception{
        var p=new DisplayModePanel(getTargetContext(),null);
        try{
            var hd=mode(1,1920,1080,60);var sbs=mode(2,3840,1080,60);var fourK=mode(3,3840,2160,30);
            var windows=(List<DisplayModePanel.WindowTarget>)get(p,"windows");
            windows.add(new DisplayModePanel.WindowTarget(25,101,"synthetic.one","synthetic.one/.Main","Example app",1080,810,true,false));
            windows.add(new DisplayModePanel.WindowTarget(26,102,"synthetic.two","synthetic.two/.Main","Another example application with a longer title",810,1080,true,false));
            set(p,"selectedWindowIndex",0);set(p,"actualWindowLayout",1);set(p,"draftWindowLayout",2);
            for(boolean xr:new boolean[]{false,true}){
                set(p,"capabilities",new DisplayModePanel.DisplayCapabilities(42,xr?"Example XR glasses":"Example HDMI display",hd,xr?new Display.Mode[]{hd,sbs}:new Display.Mode[]{hd,fourK},xr,true));
                set(p,"pendingCapabilities",null);
                for(int page=0;page<3;page++)for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{3840,2160},{3840,1080}}){
                    var actual=new DisplayModePanel.ModeState(0,false,true,"1920x1080x60",true);
                    set(p,"actual",actual);set(p,"draft",actual.copy());set(p,"page",page);
                    set(p,"statusMessage","Live system state");
                    panel(p,size[0],size[1],size[0]==1920?"panel-"+page+"-"+(xr?"xr":"hdmi"):null);
                }
            }
            set(p,"page",0);set(p,"targetPickerOpen",true);panel(p,1920,1080,"target-picker");
            set(p,"pointerActive",true);set(p,"pointerHoverPickerClose",1);panel(p,1920,1080,"target-picker-close-hover");
            set(p,"pointerHoverPickerClose",-1);set(p,"pointerActive",false);set(p,"pickerCloseFocused",true);
            panel(p,1920,1080,"target-picker-close-focus");set(p,"pickerCloseFocused",false);
            set(p,"closingWindow",true);set(p,"closingTarget",windows.get(0));panel(p,1920,1080,"target-picker-closing");
            set(p,"closingWindow",false);set(p,"closingTarget",null);
            // D-pad mode adds a second hint line; six rows still fit inside the list card.
            for(int extra=0;extra<4;extra++)windows.add(new DisplayModePanel.WindowTarget(30+extra,110+extra,"synthetic.x"+extra,"synthetic.x"+extra+"/.Main","Extra app "+extra,1080,810,true,false));
            set(p,"dpadNavigationEnabled",true);set(p,"pickerIndex",0);panel(p,1920,1080,"target-picker-dpad");
            for(boolean dpad:new boolean[]{false,true}){
                set(p,"dpadNavigationEnabled",dpad);
                float scale=PopupSizing.controls(1920,1080);float left=(1920-760*scale)/2f;
                float top=(1080-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2f;
                var shade=(android.graphics.RectF)invoke(p,"targetPickerShade",new Class[]{float.class,float.class,float.class,float.class},left,760*scale,top,scale);
                var first=(android.graphics.RectF)invoke(p,"targetPickerRow",new Class[]{android.graphics.RectF.class,int.class,float.class},shade,0,scale);
                var last=(android.graphics.RectF)invoke(p,"targetPickerRow",new Class[]{android.graphics.RectF.class,int.class,float.class},shade,5,scale);
                check(first.top-shade.top>=(dpad?112f:90f)*scale&&shade.bottom-last.bottom>=20f*scale,
                        "Picker rows clear the hint and fit in the card (dpad="+dpad+")");
            }
            set(p,"dpadNavigationEnabled",false);
            while(windows.size()>2)windows.remove(windows.size()-1);
            set(p,"targetPickerOpen",false);
            var multi=new DisplayModePanel.ModeState(0,false,false,"1920x1080x60",true);
            set(p,"actual",multi);set(p,"draft",multi.copy());
            check((Boolean)invoke(p,"hasWindowSelector",new Class[]{}),"Multi-window shows the Change control");
            panel(p,1920,1080,"target-card-change");
            check(DisplayModePanel.footerSlots(0f,696f,0f,68f,1f)[1].left>=124f,
                    "Footer: Apps comes before Cancel");
            for(float s:new float[]{1f,1.5f,2.25f}){
                var slots=DisplayModePanel.footerSlots(32f*s,728f*s,0f,68f*s,s);
                float cx=DisplayModePanel.appsCenterX(slots[0],s);
                check(Math.abs((cx-slots[0].left)-(slots[1].left-cx))<.5f,
                        "712: Apps icon and label are centred between the cards' edge and Cancel at scale "+s);
                // Icon, gap and the label's capitals (two thirds of its size) leave at least 8 units
                // above and below in the 68-unit row.
                check(DisplayModePanel.APPS_ICON+DisplayModePanel.APPS_ICON_GAP+DisplayModePanel.APPS_LABEL*2f/3f<=68f-16f
                        &&DisplayModePanel.APPS_LABEL>=14f,"712: the stacked Apps link fits the footer row, label still readable");
            }
            set(p,"targetPickerOpen",true);
            // A closed window leaves the list at once; the list stays open while windows remain.
            var closed=windows.get(0);set(p,"pickerIndex",0);
            invoke(p,"removeClosedWindow",new Class[]{DisplayModePanel.WindowTarget.class},closed);
            check(windows.size()==1&&windows.get(0).taskId==102&&(Boolean)get(p,"targetPickerOpen")
                    &&(Integer)get(p,"selectedWindowIndex")==0,"Closed window removed, list stays open");
            invoke(p,"removeClosedWindow",new Class[]{DisplayModePanel.WindowTarget.class},windows.get(0));
            check(windows.isEmpty()&&!(Boolean)get(p,"targetPickerOpen")&&(Integer)get(p,"selectedWindowIndex")==-1,
                    "Last window closed: list closes");
            windows.add(closed);
            windows.add(new DisplayModePanel.WindowTarget(26,102,"synthetic.two","synthetic.two/.Main","Another example application with a longer title",810,1080,true,false));
            set(p,"selectedWindowIndex",0);set(p,"targetPickerOpen",false);
            set(p,"page",1);set(p,"discardConfirmation",true);panel(p,1920,1080,"discard");set(p,"discardConfirmation",false);
            set(p,"selectionArmed",true);set(p,"inputToggleFocused",true);set(p,"dpadNavigationEnabled",true);panel(p,1920,1080,"armed");
            set(p,"capabilities",DisplayModePanel.DisplayCapabilities.unavailable());set(p,"page",2);panel(p,1920,1080,"unknown");
            for(String title:new String[]{"Example app","An unusually long example application name that must wrap safely rather than cover the confirmation controls"}){
                var prompt=new PreviousWindowPrompt(getTargetContext(),title,"synthetic.absent",()->{throw new AssertionError("Unexpected keep");},()->{throw new AssertionError("Unexpected close");},p);
                try{
                    for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{3840,2160},{3840,1080}}){
                        Bitmap image=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                        try{Canvas canvas=new Canvas(image);canvas.drawColor(PodUi.BG);prompt.drawPopup(canvas,size[0],size[1]);
                            check(image.getWidth()==size[0]&&image.getHeight()==size[1],"Prompt output footprint");
                            if(size[0]==1920)save(image,title.length()>30?"prompt-long":"prompt");
                        }finally{image.recycle();}
                    }
                }finally{prompt.release();}
            }
            var assets=ControllerFeedbackAssets.render(getTargetContext());
            check(assets.containsKey("native")&&assets.containsKey("mode_dpad")&&assets.containsKey("hold_progress_1"),"Existing feedback artwork retained");
        }finally{p.destroy();}
    }
    private void panel(DisplayModePanel p,int w,int h,String name)throws Exception{
        Bitmap image=(Bitmap)invoke(p,"drawPanel",new Class[]{int.class,int.class},w,h);
        try{check(image.getWidth()<=w&&image.getHeight()<=h&&image.getPixel(0,0)==0,"Native panel footprint and transparent gutter");if(name!=null)save(image,name);}
        finally{image.recycle();}
    }
    private void save(Bitmap image,String name)throws Exception{
        try(var out=new FileOutputStream(new File(getTargetContext().getCacheDir(),name+"-"+phase+".png"))){check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Save generated preview");}
    }
    private static Display.Mode mode(int id,int w,int h,float hz)throws Exception{return (Display.Mode)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(Display.Mode.class,id,w,h,hz);}
    private static Object get(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private static void set(Object o,String name,Object value)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    private static Object invoke(Object o,String name,Class<?>[] types,Object...args)throws Exception{Method m=o.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(o,args);}
    private void check(boolean okay,String message){checks++;if(!okay)throw new AssertionError(message);}
}
