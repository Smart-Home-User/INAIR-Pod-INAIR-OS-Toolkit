package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Window Controls in 991: AI 3D (3D display mode only; a tap changes it at once, the state shown is what the host
 * reports, the window that lost it says "AI 3D moved from ..."), one shape dropdown with a menu, the Window tab's row
 * (AI 3D, shape, position) in each mode, and AI 3D turned back on after a new shape reopens the app. Checked with the
 * real panel and a stand-in host. Run by PopupPolishInstrumentation with "-e fixture fixes991"; pictures go to the app's
 * external files folder, fixes991/.
 */
final class Fixes991Fixture {
    private int checks;
    private final List<DisplayModePanel.WindowTarget> live = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Integer> ai3d = new ConcurrentHashMap<>();
    private final List<String> setCalls = Collections.synchronizedList(new ArrayList<>());
    private final List<String> moved = Collections.synchronizedList(new ArrayList<>());
    private final List<String> applied = Collections.synchronizedList(new ArrayList<>());
    /** Moves and AI 3D changes in the order the host got them. */
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private final Map<Integer, Integer> known = new ConcurrentHashMap<>();
    private final AtomicInteger reads = new AtomicInteger();
    private volatile int threeD = 1;
    private volatile String pinnedPackage;
    private final AtomicInteger pictures = new AtomicInteger();

    private Fixes991Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes991Fixture().runAll(instrumentation);
    }

    static void verifyStack(Instrumentation instrumentation) {
        var fixture = new Fixes991Fixture();
        fixture.main(instrumentation, "stacked app windows", () -> {
            var panel = new DisplayModePanel(instrumentation.getTargetContext(),fixture.host(),backend());
            try {
                Window979Fixture.reset(panel, 0);
                var list = windows(panel);
                for(boolean single : new boolean[]{false,true}) {
                    mode(panel,single);
                    list.clear();
                    for(int count=0; count<=2; count++) {
                        fixture.check(((Boolean)invoke(panel,"hasWindowSelector",new Class[]{}))==(count>1),
                                "Stacked windows link uses the same two-window threshold");
                        list.add(window(25+count,201+count,"fixture.app"+count,"App "+count,1920,1080,true,false));
                    }
                }
                list.clear();
                for(int i=0;i<10;i++)
                    list.add(window(25+i,201+i,"fixture.app"+i,"App "+(i+1),1920,1080,true,false));
                Window979Fixture.set(panel,"selectedWindowIndex",0);
                invoke(panel,"openTargetPicker",new Class[]{});
                fixture.check(list.get(0).taskId==205,"Verified front window is first");
                fixture.check(((Integer)invoke(panel,"pickerVisibleCount",new Class[]{}))==6,"Six visible rows");
                float scale=PopupSizing.controls(1920,1080);
                float left=(1920f-760f*scale)/2f;
                float top=(1080f-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2f;
                RectF sheet=shade(panel,left,top,scale), first=row(panel,sheet,0,scale);
                long now=SystemClock.uptimeMillis();
                float x=first.centerX(), y=first.centerY()+PopupControlLayout.PICKER_PITCH_COMPACT*scale*4;
                int[] actions={android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_MOVE,
                        android.view.MotionEvent.ACTION_UP};
                for(int action:actions){
                    var event=android.view.MotionEvent.obtain(now,now+20,action,x,
                            action==android.view.MotionEvent.ACTION_DOWN?y:first.centerY(),0);
                    try {
                        boolean consumed=panel.handleResolutionScroll(event);
                        fixture.check(consumed==(action!=android.view.MotionEvent.ACTION_DOWN),
                                "Taps pass through, dragging suppresses the close or selection click");
                    } finally {event.recycle();}
                }
                fixture.check((Integer)invoke(panel,"pickerStart",new Class[]{})>=3,"Pointer drag reaches later windows");
                invoke(panel,"closeTargetPicker",new Class[]{});
                invoke(panel,"openTargetPicker",new Class[]{});
                Window979Fixture.set(panel,"pointerActive",false);
                for(int i=0;i<9;i++) panel.navigate(RawPodInputController.MENU_DOWN);
                fixture.check(intField(panel,"pickerIndex")==9 &&
                        (Integer)invoke(panel,"pickerStart",new Class[]{})==4,"D-pad reaches last of ten rows");
                var dir=new File(instrumentation.getTargetContext().getExternalFilesDir(null),"bundle1017");
                if(!dir.isDirectory()&&!dir.mkdirs()) throw new AssertionError("Create stack preview directory");
                Window979Fixture.save(panel,new File(dir,"stacked-windows-1017.png"),1920,1080);
                var focused=list.get(9);
                invoke(panel,"removeClosedWindow",new Class[]{DisplayModePanel.WindowTarget.class},focused);
                fixture.check(boolField(panel,"targetPickerOpen") && list.size()==9,"List stays open after close");
                while(list.size()>1)
                    invoke(panel,"removeClosedWindow",new Class[]{DisplayModePanel.WindowTarget.class},list.get(list.size()-1));
                fixture.check(!(Boolean)invoke(panel,"hasWindowSelector",new Class[]{}),"Link hides at one after close");
            } finally { panel.destroy(); }
        });
    }

    private interface Step { void run() throws Exception; }

    private void main(Instrumentation instrumentation, String what, Step step) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { step.run(); } catch (Throwable e) { failure.set(e); }
        });
        Throwable e = failure.get();
        if (e instanceof AssertionError) throw (AssertionError) e;
        if (e != null) throw new AssertionError(what + ": " + e, e);
    }

    private static DisplayModePanel.WindowTarget window(int display, int task, String pkg, String label, int width,
            int height, boolean changeable, boolean ultraWide) {
        return new DisplayModePanel.WindowTarget(display, task, pkg, pkg + "/.Main", label, width, height,
                changeable, ultraWide);
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        try {
            DisplayModePanel.class.getDeclaredField("ai3dStates");
        } catch (NoSuchFieldException missing) {
            throw new AssertionError("991: Window Controls shows each window's AI 3D", missing);
        }
        Context context = instrumentation.getTargetContext();
        File folder = new File(context.getExternalFilesDir(null), "fixes991");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
        live.add(window(25, 201, "synthetic.video", "Video player", 1920, 1080, true, false));
        live.add(window(26, 202, BuildConfig.APPLICATION_ID, "INAIR OS Toolkit", 1440, 1080, true, false));
        live.add(window(27, 203, "synthetic.longname", "Example app with a much longer window title", 1440, 1080,
                true, false));
        live.add(window(28, 204, "synthetic.locked", "Locked example", 1080, 1440, false, false));
        live.add(window(29, 205, "com.android.settings", "Settings", 1920, 1080, true, false));
        live.add(window(30, 206, "synthetic.files", "Files", 1440, 1080, true, false));
        known.put(203, WindowPositionRules.BOTTOM_CENTER);
        ai3d.put("synthetic.video", Ai3dReadPolicy.ON);
        ai3d.put("synthetic.longname", Ai3dReadPolicy.OFF);
        ai3d.put("synthetic.locked", Ai3dReadPolicy.OFF);
        ai3d.put("synthetic.files", Ai3dReadPolicy.OFF);

        DisplayModePanel[] holder = new DisplayModePanel[1];
        main(instrumentation, "Panel", () -> holder[0] = new DisplayModePanel(context, host(), backend()));
        DisplayModePanel panel = holder[0];
        int saved = 0;
        float s = PopupSizing.controls(1920, 1080);
        float left = (1920f - 760f * s) / 2f, top = (1080f - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
        float contentLeft = left + 32f * s, contentRight = left + (760f - 32f) * s;
        try {
            main(instrumentation, "Open", () -> {
                panel.setNativePointerView(new View(context));
                Display.Mode m90 = Window979Fixture.mode(2, 1920, 1080, 90f);
                Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42,
                        "XREAL One Pro", m90, new Display.Mode[]{m90}, true, true));
                Window979Fixture.set(panel, "pendingCapabilities", null);
                strings();
            });
            // ---- the App windows list in 3D display mode, Multi-window
            openList(instrumentation, panel, false);
            main(instrumentation, "3D list", () -> listIn3d(panel, left, top, s));
            main(instrumentation, "Picture", () -> Window979Fixture.save(panel, new File(folder, "list-3d.png"), 1920, 1080));
            saved++;
            toggles(instrumentation, panel, left, top, s);
            main(instrumentation, "Picture", () -> Window979Fixture.save(panel, new File(folder, "list-moved.png"),
                    1920, 1080));
            saved++;
            main(instrumentation, "Menu", () -> {
                RectF shade = shade(panel, left, top, s);
                click(panel, pill(panel, row(panel, shade, 2, s), s));
                check(intField(panel, "shapeMenuWindow") == 2, "991: the shape dropdown opens its menu");
                Window979Fixture.save(panel, new File(folder, "list-menu.png"), 1920, 1080);
                panel.handlePointer(shade.left + 30f * s, shade.top + 96f * s, true);
            });
            saved++;
            reopenRestore(instrumentation, panel, left, top, s);
            // ---- the list in 2D display mode and in Single-window
            threeD = 0;
            openList(instrumentation, panel, false);
            main(instrumentation, "2D list", () -> {
                check(!(boolean) invoke(panel, "ai3dShown", new Class[]{}), "991: no AI 3D in 2D display mode");
                RectF item = row(panel, shade(panel, left, top, s), 0, s);
                check(Math.abs((float) invoke(panel, "listNameRight", new Class[]{RectF.class, float.class}, item, s)
                        - (pill(panel, item, s).left - 4f * s)) < .5f, "991: in 2D display mode the name runs up to the shape dropdown");
                Window979Fixture.save(panel, new File(folder, "list-2d.png"), 1920, 1080);
            });
            saved++;
            threeD = 1;
            openList(instrumentation, panel, true);
            main(instrumentation, "Single list", () -> {
                singleList(panel, left, top, s);
                Window979Fixture.save(panel, new File(folder, "list-single-3d.png"), 1920, 1080);
            });
            saved++;
            // ---- the Window tab in each mode
            saved += windowTab(instrumentation, panel, folder, contentLeft, contentRight, top, s);
        } finally {
            instrumentation.runOnMainSync(panel::destroy);
        }
        return checks + " checks, " + (saved + pictures.get()) + " pictures";
    }

    // ---- strings ----------------------------------------------------------------------------------------------------
    private void strings() {
        for (String text : new String[]{"AI 3D moved from Video player", "AI 3D doesn't work for INAIR OS Toolkit",
                "Couldn't confirm AI 3D for Files", "AI 3D needs 3D display mode", "INAIR kept AI 3D off for Files",
                "AI 3D didn't come back on for Files", "Window shape", "Window position"}) {
            check(!text.contains(","), "991: no comma in \"" + text + "\" (the popup font draws it raised)");
        }
    }

    // ---- list -------------------------------------------------------------------------------------------------------
    private void openList(Instrumentation instrumentation, DisplayModePanel panel, boolean single) {
        main(instrumentation, "Open list", () -> {
            Window979Fixture.reset(panel, 0);
            mode(panel, single);
            List<DisplayModePanel.WindowTarget> windows = windows(panel);
            windows.clear();
            windows.addAll(live);
            @SuppressWarnings("unchecked")
            Map<Integer, Integer> states = (Map<Integer, Integer>) Window979Fixture.field(panel, "ai3dStates");
            states.clear();
            Window979Fixture.set(panel, "threeDDisplay", -1);
            invoke(panel, "openTargetPicker", new Class[]{});
            Window979Fixture.set(panel, "pointerActive", true);
            Window979Fixture.set(panel, "statusMessage", null);
        });
        if (single) return;
        // The reads run off the main thread: the display mode, then each window that AI 3D works for.
        long end = SystemClock.uptimeMillis() + 8000L;
        while (true) {
            instrumentation.waitForIdleSync();
            boolean[] done = {false};
            main(instrumentation, "Reads", () -> {
                int mode = intField(panel, "threeDDisplay");
                @SuppressWarnings("unchecked")
                Map<Integer, Integer> states = (Map<Integer, Integer>) Window979Fixture.field(panel, "ai3dStates");
                boolean settled = mode == threeD;
                if (threeD == 1) for (Integer state : states.values()) if (state == 2) settled = false;
                done[0] = settled;
            });
            if (done[0]) return;
            if (SystemClock.uptimeMillis() > end) throw new AssertionError("991: the AI 3D reads didn't finish");
            SystemClock.sleep(60L);
        }
    }

    private void listIn3d(DisplayModePanel panel, float left, float top, float s) throws Exception {
        check((boolean) invoke(panel, "ai3dShown", new Class[]{}), "991: AI 3D shows in a confirmed 3D display mode");
        check(ai3dState(panel, live.get(0)) == Ai3dReadPolicy.ON && ai3dState(panel, live.get(5)) == Ai3dReadPolicy.OFF,
                "991: each window's AI 3D is what the host reports (Video player on, Files off)");
        check(!ai3d.containsKey(BuildConfig.APPLICATION_ID) && ai3dState(panel, live.get(1)) == Ai3dReadPolicy.UNKNOWN
                        && !(boolean) invoke(panel, "ai3dSupported", new Class[]{DisplayModePanel.WindowTarget.class},
                        live.get(1))
                        && !(boolean) invoke(panel, "ai3dSupported", new Class[]{DisplayModePanel.WindowTarget.class},
                        live.get(4)),
                "991: Toolkit and Settings aren't asked (AI 3D doesn't work for them)");
        RectF shade = shade(panel, left, top, s);
        for (int r = 0; r < 6; r++) {
            RectF item = row(panel, shade, r, s);
            RectF button = ai3dRect(panel, item, s), pill = pill(panel, item, s), pos = position(panel, item, s);
            check(Math.abs(button.width() - 44f * s) < .5f && Math.abs(pill.width() - 64f * s) < .5f
                            && button.right <= pill.left - 5f * s && pill.right < pos.left
                            && button.left - 12f * s - (item.left + 58f * s) >= 184f * s - .5f,
                    "991: row " + r + ": name, AI 3D (44 wide), shape (64 wide), position in order; the name keeps 184+");
        }
        RectF item = row(panel, shade, 0, s);
        RectF button = ai3dRect(panel, item, s);
        panel.handlePointer(button.centerX(), button.centerY(), false);
        check(intField(panel, "pointerHoverPickerAi3d") == 0 && intField(panel, "pointerHoverPickerShape") == -1,
                "991: pointing at AI 3D lights it");
        // D-pad: name, AI 3D, shape, position, close.
        Window979Fixture.set(panel, "pointerActive", false);
        Window979Fixture.set(panel, "pickerIndex", 0);
        Window979Fixture.set(panel, "pickerColumn", 0);
        int[] expected = {1, 2, 4};
        for (int column : expected) {
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(intField(panel, "pickerColumn") == column, "991: right goes along the row: " + column);
        }
        panel.navigate(RawPodInputController.MENU_RIGHT);
        check(boolField(panel, "pickerCloseFocused"), "991: then the close X");
        Window979Fixture.set(panel, "pickerCloseFocused", false);
        Window979Fixture.set(panel, "pickerColumn", 0);
        Window979Fixture.set(panel, "pointerActive", true);
    }

    private void toggles(Instrumentation instrumentation, DisplayModePanel panel, float left, float top, float s) {
        // Example app on: the tap waits for Apply. INAIR keeps one AI 3D window, so the video player's shows turning
        // off too, and the hint says only one window can have it.
        main(instrumentation, "Toggle on", () -> {
            RectF item = row(panel, shade(panel, left, top, s), 2, s);
            click(panel, ai3dRect(panel, item, s));
            check(setCalls.isEmpty(), "993: a tap sends nothing until Apply: " + setCalls);
            check(ai3dWaits(panel, live.get(2)) && ai3dWaits(panel, live.get(0))
                            && shownAi3d(panel, live.get(2)) == Ai3dReadPolicy.ON
                            && shownAi3d(panel, live.get(0)) == Ai3dReadPolicy.OFF,
                    "993: Example app turning on and Video player turning off both wait for Apply");
            check("Only one window can have AI 3D - Video player turns off".equals(
                    Window979Fixture.field(panel, "pickerNotice")),
                    "993: the hint says only one window can have AI 3D: " + Window979Fixture.field(panel, "pickerNotice"));
            check((boolean) invoke(panel, "applyShown", new Class[]{}), "993: Apply shows for an AI 3D change");
            // Toolkit: no change, a notice.
            RectF toolkit = row(panel, shade(panel, left, top, s), 1, s);
            click(panel, ai3dRect(panel, toolkit, s));
            check(setCalls.isEmpty() && String.valueOf(Window979Fixture.field(panel, "pickerNotice"))
                    .startsWith("AI 3D doesn't work for"), "991: AI 3D on Toolkit's row says it doesn't work there");
            check(ai3dWaits(panel, live.get(2)), "993: the Example app change still waits");
            click(panel, (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class},
                    shade(panel, left, top, s), s));
            check(ai3dState(panel, live.get(2)) == 2, "993: Apply shows AI 3D checking at once");
        });
        waitFor(instrumentation, panel, "the AI 3D change", () -> !boolFieldQuiet(panel, "applyingShapes")
                && intFieldQuiet(panel, "ai3dBusyKey") == Integer.MIN_VALUE);
        main(instrumentation, "After on", () -> {
            check(setCalls.size() == 1 && setCalls.get(0).equals("synthetic.longname:true"),
                    "991: Apply asked for AI 3D on for that window: " + setCalls);
            check(ai3dState(panel, live.get(2)) == Ai3dReadPolicy.ON && ai3dState(panel, live.get(0)) == Ai3dReadPolicy.OFF,
                    "991: the list shows the result (Example app on, Video player off)");
            check(String.valueOf(Window979Fixture.field(panel, "statusMessage")).startsWith("AI 3D moved from Video player to"),
                    "991: it says AI 3D moved: " + Window979Fixture.field(panel, "statusMessage"));
            check(!ai3dWaits(panel, live.get(2)) && !(boolean) invoke(panel, "applyShown", new Class[]{}),
                    "993: nothing waits after Apply");
        });
        // Off again (Apply); a refused change says so and shows INAIR's answer.
        main(instrumentation, "Toggle off", () -> {
            click(panel, ai3dRect(panel, row(panel, shade(panel, left, top, s), 2, s), s));
            check(setCalls.size() == 1 && ai3dWaits(panel, live.get(2))
                    && shownAi3d(panel, live.get(2)) == Ai3dReadPolicy.OFF, "993: a second tap waits to turn it off");
            click(panel, (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class},
                    shade(panel, left, top, s), s));
        });
        waitFor(instrumentation, panel, "AI 3D off", () -> !boolFieldQuiet(panel, "applyingShapes")
                && intFieldQuiet(panel, "ai3dBusyKey") == Integer.MIN_VALUE);
        main(instrumentation, "After off", () -> check(setCalls.size() == 2 && setCalls.get(1).equals("synthetic.longname:false")
                && ai3dState(panel, live.get(2)) == Ai3dReadPolicy.OFF, "991: Apply turns it off: " + setCalls));
        // A tap and a tap back leave nothing waiting.
        main(instrumentation, "Tap back", () -> {
            RectF item = ai3dRect(panel, row(panel, shade(panel, left, top, s), 2, s), s);
            click(panel, item);
            click(panel, item);
            check(!ai3dWaits(panel, live.get(2)) && !(boolean) invoke(panel, "applyShown", new Class[]{}),
                    "993: tapping AI 3D back to how INAIR has it leaves nothing to apply");
        });
        ai3d.put("synthetic.files", Ai3dReadPolicy.UNKNOWN);  // the host can't confirm Files
        main(instrumentation, "Unknown", () -> {
            @SuppressWarnings("unchecked")
            Map<Integer, Integer> states = (Map<Integer, Integer>) Window979Fixture.field(panel, "ai3dStates");
            states.put(206, Ai3dReadPolicy.OFF);
            click(panel, ai3dRect(panel, row(panel, shade(panel, left, top, s), 5, s), s));
            click(panel, (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class},
                    shade(panel, left, top, s), s));
        });
        waitFor(instrumentation, panel, "AI 3D unconfirmed", () -> !boolFieldQuiet(panel, "applyingShapes")
                && intFieldQuiet(panel, "ai3dBusyKey") == Integer.MIN_VALUE);
        main(instrumentation, "After unknown", () -> {
            check(ai3dState(panel, live.get(5)) == Ai3dReadPolicy.UNKNOWN
                            && "Couldn't confirm AI 3D for Files".equals(Window979Fixture.field(panel, "pickerNotice")),
                    "991: an unconfirmed change shows ? and says so: " + Window979Fixture.field(panel, "pickerNotice"));
        });
        ai3d.put("synthetic.files", Ai3dReadPolicy.OFF);
    }

    private static boolean ai3dWaits(DisplayModePanel panel, DisplayModePanel.WindowTarget target) throws Exception {
        return (boolean) invoke(panel, "ai3dWaits", new Class[]{DisplayModePanel.WindowTarget.class}, target);
    }

    private static int shownAi3d(DisplayModePanel panel, DisplayModePanel.WindowTarget target) throws Exception {
        return (int) invoke(panel, "shownAi3d", new Class[]{DisplayModePanel.WindowTarget.class}, target);
    }

    /** A new shape reopens the app: an app that had AI 3D on gets it back for the reopened window. */
    private void reopenRestore(Instrumentation instrumentation, DisplayModePanel panel, float left, float top, float s) {
        ai3d.put("synthetic.longname", Ai3dReadPolicy.ON);
        ai3d.put("synthetic.video", Ai3dReadPolicy.OFF);
        openList(instrumentation, panel, false);
        int before = setCalls.size();
        main(instrumentation, "Reshape", () -> {
            check(ai3dState(panel, live.get(2)) == Ai3dReadPolicy.ON, "991: Example app has AI 3D on before the reshape");
            RectF shade = shade(panel, left, top, s);
            pickShape(panel, shade, top, s, 2, DisplayModePanel.LAYOUT_WIDE);
            click(panel, (RectF) invoke(panel, "targetPickerApply", new Class[]{RectF.class, float.class}, shade, s));
        });
        waitFor(instrumentation, panel, "the reshape", () -> !boolFieldQuiet(panel, "applyingShapes"));
        waitFor(instrumentation, panel, "AI 3D restored", () -> setCalls.size() > before
                && intFieldQuiet(panel, "ai3dBusyKey") == Integer.MIN_VALUE && ai3dStateQuiet(panel, 203) != 2);
        main(instrumentation, "Restored", () -> {
            check(applied.contains("203:" + DisplayModePanel.LAYOUT_WIDE), "991: the shape went to Example app: " + applied);
            check(setCalls.get(setCalls.size() - 1).equals("synthetic.longname:true")
                    && ai3dState(panel, windows(panel).get(2)) == Ai3dReadPolicy.ON,
                    "991: AI 3D came back on for the reopened window: " + setCalls);
        });
    }

    private void singleList(DisplayModePanel panel, float left, float top, float s) throws Exception {
        RectF shade = shade(panel, left, top, s);
        RectF item = row(panel, shade, 0, s);
        RectF close = (RectF) invoke(panel, "targetPickerClose", new Class[]{RectF.class, float.class}, item, s);
        RectF formerShape = pill(panel, item, s);
        panel.handlePointer(formerShape.centerX(),item.centerY(),false);
        check(intField(panel,"pointerHoverPickerIndex")==0 && intField(panel,"pointerHoverPickerShape")==-1,
                "Single-window row selects its target across the full name area");
        check(close.left > formerShape.centerX(),"Close retains its own hit area");
        panel.clearPointerHover();
        Window979Fixture.set(panel,"pointerActive",false);
        Window979Fixture.set(panel,"pickerColumn",4);
        invoke(panel,"keepPickerBarFocusValid",new Class[]{});
        check(intField(panel,"pickerColumn")==0,"Single-window normalizes focus to the name");
        panel.navigate(RawPodInputController.MENU_RIGHT);
        check(boolField(panel,"pickerCloseFocused"),"Single-window right from the name reaches Close");
        Window979Fixture.set(panel, "pickerCloseFocused", false);
        Window979Fixture.set(panel, "pointerActive", true);
    }

    // ---- Window tab -------------------------------------------------------------------------------------------------
    private int windowTab(Instrumentation instrumentation, DisplayModePanel panel, File folder, float contentLeft,
            float contentRight, float top, float s) {
        int saved = 0;
        boolean[][] modes = {{false, true}, {false, false}, {true, true}, {true, false}};  // {single, 3D}
        String[] names = {"window-multi-3d", "window-multi-2d", "window-single-3d", "window-single-2d"};
        for (int m = 0; m < modes.length; m++) {
            boolean single = modes[m][0], three = modes[m][1];
            threeD = three ? 1 : 0;
            openWindowTab(instrumentation, panel, single);
            int index = m;
            main(instrumentation, "Window row " + names[m], () -> {
                // Since 993 the controls sit in the Target window bar, as in an App windows row.
                RectF[] row = rowRects(panel, contentLeft, contentRight, top, s);
                check((row[0] != null) == three && (row[2] != null) == !single && row[3] != null,
                        "991: " + names[index] + ": AI 3D " + three + ", position " + !single + ", close");
                check(single || Math.abs(row[1].width() - 64f * s) < .5f, "the Multi-window shape button is the list's pill");
                if (row[0] != null) check(Math.abs(row[0].width() - 44f * s) < .5f, "the bar's AI 3D is 44 wide");
                if (row[2] != null) check(Math.abs(row[2].width() - 220f * s) < .5f, "the bar's position is 220 wide");
                Window979Fixture.save(panel, new File(folder, names[index] + ".png"), 1920, 1080);
            });
            saved++;
        }
        // Multi-window and 3D: D-pad along the row, the shape menu, the position menu, AI 3D.
        threeD = 1;
        openWindowTab(instrumentation, panel, false);
        main(instrumentation, "Window D-pad", () -> {
            Window979Fixture.set(panel, "pointerActive", false);
            Window979Fixture.set(panel, "focus", 1);
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(intField(panel, "focus") == 2, "991: down from App windows lands on the shape button");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(intField(panel, "focus") == 9, "991: left reaches AI 3D");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(intField(panel, "focus") == 10, "991: right goes on to the position dropdown");
            panel.navigate(RawPodInputController.MENU_RIGHT);
            check(intField(panel, "focus") == 11, "993: right goes on to the close X");
            panel.navigate(RawPodInputController.MENU_LEFT);
            check(intField(panel, "draftWindowLayout") == DisplayModePanel.LAYOUT_LANDSCAPE,
                    "991: moving along the row changes no shape");
            panel.navigate(RawPodInputController.MENU_DOWN);
            check(intField(panel, "focus") == 3, "991: down from the row goes to the distance slider");
            panel.navigate(RawPodInputController.MENU_UP);
            check(intField(panel, "focus") == 2, "991: up comes back to the shape dropdown");
            panel.select();
            check(intField(panel, "windowMenu") == 11 && intField(panel, "windowShapeFocus") == 1,
                    "991: OK opens the shape menu on the shape now (Landscape)");
            panel.navigate(RawPodInputController.MENU_DOWN);
            panel.select();
            check(intField(panel, "windowMenu") == 0 && intField(panel, "draftWindowLayout") == DisplayModePanel.LAYOUT_WIDE
                    && intField(panel, "focus") == 5, "991: a shape from the menu waits, and the D-pad goes to Apply");
        });
        main(instrumentation, "Picture", () -> {
            Window979Fixture.set(panel, "pointerActive", true);
            Window979Fixture.set(panel, "focus", -1);
            Window979Fixture.save(panel, new File(folder, "window-pending.png"), 1920, 1080);
        });
        saved++;
        main(instrumentation, "Window pointer", () -> {
            RectF[] row = rowRects(panel, contentLeft, contentRight, top, s);
            Window979Fixture.set(panel, "draftWindowLayout", DisplayModePanel.LAYOUT_LANDSCAPE);
            Window979Fixture.set(panel, "statusMessage", null);
            click(panel, row[1]);
            check(intField(panel, "windowMenu") == 11, "991: clicking the shape dropdown opens its menu");
            Window979Fixture.save(panel, new File(folder, "window-shape-menu.png"), 1920, 1080);
            panel.handlePointer(contentLeft + 10f * s, top + 200f * s, true);
            check(intField(panel, "windowMenu") == 0, "991: a tap outside closes only the menu");
            click(panel, row[2]);
            check(intField(panel, "windowMenu") == 12 && intField(panel, "positionMenuWindow") == 5,
                    "991: clicking the position dropdown opens the Set position menu for the Target window");
            Window979Fixture.save(panel, new File(folder, "window-position-menu.png"), 1920, 1080);
            pictures.addAndGet(2);
            RectF menu = (RectF) invoke(panel, "positionMenuRect",
                    new Class[]{RectF.class, RectF.class, float.class, float.class},
                    new RectF(contentLeft, top, contentRight, top), row[2], top, s);
            RectF first = (RectF) invoke(panel, "positionMenuItem", new Class[]{RectF.class, int.class, float.class}, menu, 0, s);
            click(panel, first);
            check(!boolField(panel, "movingWindow") && intField(panel, "windowMenu") == 0 && moved.isEmpty(),
                    "993: a position from the Window tab waits for Apply changes: " + moved);
            check((boolean) invoke(panel, "barPending", new Class[]{})
                            && "Top center - tap Apply changes".equals(Window979Fixture.field(panel, "statusMessage")),
                    "993: the status line says to tap Apply changes: " + Window979Fixture.field(panel, "statusMessage"));
        });
        // AI 3D from the Window tab waits too; Apply changes sends the position first, then AI 3D.
        int before = setCalls.size();
        main(instrumentation, "Window AI 3D", () -> {
            click(panel, rowRects(panel, contentLeft, contentRight, top, s)[0]);
            check(setCalls.size() == before && ai3dWaits(panel, live.get(5)),
                    "993: AI 3D on the Window tab waits for Apply changes: " + setCalls);
            invoke(panel, "applyWindowPageChanges", new Class[]{});
        });
        waitFor(instrumentation, panel, "the Window tab changes", () -> setCalls.size() > before
                && !boolFieldQuiet(panel, "applying") && !boolFieldQuiet(panel, "movingWindow")
                && intFieldQuiet(panel, "ai3dBusyKey") == Integer.MIN_VALUE);
        main(instrumentation, "Window AI 3D on", () -> {
            check(moved.contains("206:" + WindowPositionRules.TOP_CENTER),
                    "991: Top center went to the Target window: " + moved);
            check(setCalls.get(setCalls.size() - 1).equals("synthetic.files:true")
                            && ai3dState(panel, live.get(5)) == Ai3dReadPolicy.ON,
                    "991: AI 3D on the Window tab turns it on for the Target window: " + setCalls);
            check(events.indexOf("move:206") >= 0 && events.indexOf("move:206") < events.lastIndexOf("ai3d:synthetic.files"),
                    "993: Apply changes moves the window before AI 3D: " + events);
            pinnedPackage = "synthetic.files";
            invoke(panel, "loadListPositions", new Class[]{});
            Window979Fixture.set(panel, "statusMessage", null);
            Window979Fixture.save(panel, new File(folder, "window-all-now.png"), 1920, 1080);
        });
        saved++;
        pinnedPackage = null;
        // Apply layout with AI 3D on: it comes back for the reopened window.
        int beforeApply = setCalls.size();
        main(instrumentation, "Window apply", () -> {
            Window979Fixture.set(panel, "draftWindowLayout", DisplayModePanel.LAYOUT_WIDE);
            invoke(panel, "applyWindowPageChanges", new Class[]{});
        });
        waitFor(instrumentation, panel, "the Window tab reshape and AI 3D", () -> setCalls.size() > beforeApply);
        check(applied.contains("206:" + DisplayModePanel.LAYOUT_WIDE)
                        && setCalls.get(setCalls.size() - 1).equals("synthetic.files:true"),
                "991: after Apply layout AI 3D is turned back on for the reopened window: " + setCalls);
        return saved;
    }

    private void openWindowTab(Instrumentation instrumentation, DisplayModePanel panel, boolean single) {
        main(instrumentation, "Open Window tab", () -> {
            Window979Fixture.reset(panel, 0);
            mode(panel, single);
            List<DisplayModePanel.WindowTarget> windows = windows(panel);
            windows.clear();
            windows.addAll(live);
            Window979Fixture.set(panel, "selectedWindowIndex", 5);
            Window979Fixture.set(panel, "actualWindowLayout", DisplayModePanel.LAYOUT_LANDSCAPE);
            Window979Fixture.set(panel, "draftWindowLayout", DisplayModePanel.LAYOUT_LANDSCAPE);
            Window979Fixture.set(panel, "windowMenu", 0);
            @SuppressWarnings("unchecked")
            Map<Integer, Integer> states = (Map<Integer, Integer>) Window979Fixture.field(panel, "ai3dStates");
            states.clear();
            Window979Fixture.set(panel, "threeDDisplay", -1);
            invoke(panel, "loadListPositions", new Class[]{});
            invoke(panel, "refreshAi3d", new Class[]{List.class}, new ArrayList<>(live));
            Window979Fixture.set(panel, "pointerActive", true);
            Window979Fixture.set(panel, "statusMessage", null);
        });
        waitFor(instrumentation, panel, "the Window tab reads", () -> intFieldQuiet(panel, "threeDDisplay") == threeD
                && (threeD != 1 || ai3dStateQuiet(panel, 206) != 2));
    }

    private static void mode(DisplayModePanel panel, boolean single) throws Exception {
        DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(3, true, single, "1920x1080x60", true);
        Window979Fixture.set(panel, "actual", state);
        Window979Fixture.set(panel, "draft", state.copy());
        if (single) {
            Window979Fixture.set(panel, "openingWindowDistance", Float.NaN);
            Window979Fixture.set(panel, "draftWindowDistance", Float.NaN);
        }
    }

    // ---- helpers ----------------------------------------------------------------------------------------------------
    private interface Condition { boolean met() throws Exception; }

    private void waitFor(Instrumentation instrumentation, DisplayModePanel panel, String what, Condition condition) {
        long end = SystemClock.uptimeMillis() + 10000L;
        while (true) {
            instrumentation.waitForIdleSync();
            boolean[] met = {false};
            main(instrumentation, what, () -> met[0] = condition.met());
            if (met[0]) return;
            if (SystemClock.uptimeMillis() > end) throw new AssertionError("Timed out: " + what);
            SystemClock.sleep(60L);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<DisplayModePanel.WindowTarget> windows(DisplayModePanel panel) throws Exception {
        return (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
    }

    private static int ai3dState(DisplayModePanel panel, DisplayModePanel.WindowTarget target) throws Exception {
        return (int) invoke(panel, "ai3dState", new Class[]{DisplayModePanel.WindowTarget.class}, target);
    }

    @SuppressWarnings("unchecked")
    private static int ai3dStateQuiet(DisplayModePanel panel, int task) throws Exception {
        Integer state = ((Map<Integer, Integer>) Window979Fixture.field(panel, "ai3dStates")).get(task);
        return state == null ? Ai3dReadPolicy.UNKNOWN : state;
    }

    private static int intField(DisplayModePanel panel, String name) throws Exception {
        return Window979Fixture.intField(panel, name);
    }

    private static int intFieldQuiet(DisplayModePanel panel, String name) throws Exception {
        return Window979Fixture.intField(panel, name);
    }

    private static boolean boolField(DisplayModePanel panel, String name) throws Exception {
        return Window979Fixture.boolField(panel, name);
    }

    private static boolean boolFieldQuiet(DisplayModePanel panel, String name) throws Exception {
        return Window979Fixture.boolField(panel, name);
    }

    private static void click(DisplayModePanel panel, RectF rect) {
        panel.handlePointer(rect.centerX(), rect.centerY(), true);
    }

    private static RectF shade(DisplayModePanel panel, float left, float top, float s) throws Exception {
        return (RectF) invoke(panel, "targetPickerShade", new Class[]{float.class, float.class, float.class, float.class},
                left, 760f * s, top, s);
    }

    private static RectF row(DisplayModePanel panel, RectF shade, int row, float s) throws Exception {
        return (RectF) invoke(panel, "targetPickerRow", new Class[]{RectF.class, int.class, float.class}, shade, row, s);
    }

    private static RectF position(DisplayModePanel panel, RectF item, float s) throws Exception {
        return (RectF) invoke(panel, "listPositionRect", new Class[]{RectF.class, float.class}, item, s);
    }

    private static RectF pill(DisplayModePanel panel, RectF item, float s) throws Exception {
        return (RectF) invoke(panel, "listShapeRect", new Class[]{RectF.class, float.class}, item, s);
    }

    private static RectF ai3dRect(DisplayModePanel panel, RectF item, float s) throws Exception {
        return (RectF) invoke(panel, "listAi3dRect", new Class[]{RectF.class, float.class}, item, s);
    }

    private static RectF[] rowRects(DisplayModePanel panel, float contentLeft, float contentRight, float top, float s)
            throws Exception {
        return (RectF[]) invoke(panel, "windowRowRects", new Class[]{float.class, float.class, float.class, float.class},
                contentLeft, contentRight, top, s);
    }

    private static void pickShape(DisplayModePanel panel, RectF shade, float top, float s, int row, int layout)
            throws Exception {
        click(panel, pill(panel, row(panel, shade, row, s), s));
        int[] choices = (int[]) invoke(panel, "shapeChoices", new Class[]{DisplayModePanel.WindowTarget.class},
                windows(panel).get(row));
        int index = -1;
        for (int i = 0; i < choices.length; i++) if (choices[i] == layout) index = i;
        RectF anchor = (RectF) invoke(panel, "shapeAnchor", new Class[]{RectF.class, float.class}, shade, s);
        RectF menu = (RectF) invoke(panel, "shapeMenuRect",
                new Class[]{RectF.class, int.class, float.class, float.class, float.class}, anchor, choices.length, 250f, top, s);
        click(panel, (RectF) invoke(panel, "shapeMenuItem", new Class[]{RectF.class, int.class, float.class}, menu, index, s));
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    private static int[] size(int layout) {
        return layout == DisplayModePanel.LAYOUT_PORTRAIT ? new int[]{810, 1080}
                : layout == DisplayModePanel.LAYOUT_LANDSCAPE ? new int[]{1440, 1080}
                : layout == DisplayModePanel.LAYOUT_WIDE ? new int[]{1920, 1080} : new int[]{3840, 1080};
    }

    private DisplayModePanel.Host host() {
        return new DisplayModePanel.Host() {
            public int focusedWindowTaskId() { return 205; }
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() {
                synchronized (live) { return new ArrayList<>(live); }
            }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return -1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) {
                applied.add(target.taskId + ":" + layout);
                synchronized (live) {
                    for (int i = 0; i < live.size(); i++) {
                        DisplayModePanel.WindowTarget old = live.get(i);
                        if (old.taskId != target.taskId) continue;
                        int[] wh = size(layout);
                        live.set(i, new DisplayModePanel.WindowTarget(old.displayId, old.taskId, old.packageName,
                                old.componentName, old.label, wh[0], wh[1], old.layoutChangeSupported,
                                old.ultraWideSupported));
                    }
                }
                return true;
            }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean closeWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean moveWindow(DisplayModePanel.WindowTarget target, int rule) {
                moved.add(target.taskId + ":" + rule);
                events.add("move:" + target.taskId);
                known.put(target.taskId, rule);
                return true;
            }
            public int lastKnownPosition(DisplayModePanel.WindowTarget target) {
                Integer rule = known.get(target.taskId);
                return rule == null ? WindowPositionRules.DEFAULT : rule;
            }
            public boolean pinnedNow(DisplayModePanel.WindowTarget target) {
                return target.packageName.equals(pinnedPackage);
            }
            public int readThreeDDisplay() { return threeD; }
            public int readAi3d(DisplayModePanel.WindowTarget target) {
                reads.incrementAndGet();
                Integer state = ai3d.get(target.packageName);
                return state == null ? Ai3dReadPolicy.DENIED : state;
            }
            public int setAi3d(DisplayModePanel.WindowTarget target, boolean on) {
                setCalls.add(target.packageName + ":" + on);
                events.add("ai3d:" + target.packageName);
                Integer current = ai3d.get(target.packageName);
                if (current == null) return Ai3dReadPolicy.DENIED;
                if (current == Ai3dReadPolicy.UNKNOWN) return Ai3dReadPolicy.UNKNOWN;
                // INAIR keeps one AI 3D window.
                if (on) for (Map.Entry<String, Integer> entry : ai3d.entrySet())
                    if (entry.getValue() == Ai3dReadPolicy.ON) entry.setValue(Ai3dReadPolicy.OFF);
                ai3d.put(target.packageName, on ? Ai3dReadPolicy.ON : Ai3dReadPolicy.OFF);
                return on ? Ai3dReadPolicy.ON : Ai3dReadPolicy.OFF;
            }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) {}
            public void onDismissRequested(DisplayModePanel.DismissReason reason) {}
            public void onHaptic(int type) {}
            public void onDpadSelectArmed() {}
            public void onResultReady(String title, String detail) {}
        };
    }

    private static DisplayModePanel.ModeBackend backend() {
        return new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() { throw new AssertionError("Native read"); }
            public void prepare(boolean reconnect) { throw new AssertionError("Native prepare"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Native write"); }
            public void transition(boolean reconnect) { throw new AssertionError("Display transition"); }
        };
    }

}
