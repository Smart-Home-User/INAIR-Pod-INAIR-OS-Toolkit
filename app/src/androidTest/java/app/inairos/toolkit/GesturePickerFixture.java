package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Extended gesture mappings, owned canvas and synthetic input routing. */
final class GesturePickerFixture {
    private static void check(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
    }

    static void run(Context context) throws Exception {
        var controls=AppPreferences.ShortcutAction.GESTURE_CONTROLS;
        for (int mode : new int[]{ExternalShortcutPolicy.SINGLE,ExternalShortcutPolicy.MULTI}) {
            for (int source=0; source<ExternalShortcutPolicy.COUNT; source++) {
                check(ShortcutActionChoices.offered(true,mode,source,controls.code)
                                && ExternalShortcutPolicy.safeAction(mode,source,controls.code)==controls.code,
                        "Every external remapping source permits the gesture action");
                check(!ShortcutActionChoices.offered(false,mode,source,controls.code),
                        "The picker requires an external display");
                check(ShortcutActionChoices.label(controls,source).equals(source==ExternalShortcutPolicy.CENTER_VOLUME
                                ? "Cycle gesture modes" : "Open gesture list"), "Trigger-specific action label");
            }
            check(!DrawActions.valid(mode,controls.code),"Draw does not offer or dispatch the picker");
        }
        GestureModeOrder multi=GestureModeOrder.of(new int[]{0,2,3,4,8,5,6});
        GestureModeOrder single=multi.without(8);
        int[] cancels={0};
        GestureModePicker picker=new GestureModePicker(multi,4,SafeBitmapText.get(context),()->cancels[0]++);
        verifyFixedFooter(context, multi);
        check(picker.selected()==4,"Opening highlights the current mode");
        picker.step(1);
        check(picker.selected()==8,"Browse through Window distance in Multi-window");
        check(!picker.matches(single),"Changing available modes invalidates a stale picker");
        picker=new GestureModePicker(single,4,SafeBitmapText.get(context),()->cancels[0]++);
        List<Integer> cycle=new ArrayList<>();
        for (int index=0;index<=single.positions();index++) {
            picker.step(1);
            if (picker.footerAction() == GestureModePicker.FooterAction.NONE) cycle.add(picker.selected());
        }
        check(cycle.equals(List.of(5,6,-1,0,2,3,4)),"Hidden modes and Single-window-only exclusions are skipped");
        picker.step(-1);
        check(picker.selected()==3,"Stepping upward selects the previous row");
        picker.outsideClick();
        picker.back();
        check(cancels[0]==2 && picker.selected()==3,"Cancellation never changes the selected mode");

        File dir=new File(context.getExternalFilesDir(null),"audit/gesture-picker877");
        check(dir.isDirectory() || dir.mkdirs(),"Create picker evidence folder");
        for (int[] size : new int[][]{{810,1080},{1280,720},{1920,1080},{3840,1080}}) {
            Bitmap image=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
            try {
                picker.draw(new Canvas(image),size[0],size[1]);
                check(picker.containsPointer(size[0]/2f,size[1]/2f,size[0],size[1])
                                && !picker.containsPointer(0,0,size[0],size[1]),
                        "Picker render is centered and does not cover the view");
                int color=image.getPixel(size[0]/2,size[1]/2);
                check((color>>>24)>200 && image.getPixel(0,0)==0,"Canvas contains only the compact card");
                try(FileOutputStream output=new FileOutputStream(new File(dir,"picker-"+size[0]+".png"))) {
                    check(image.compress(Bitmap.CompressFormat.PNG,100,output),"Save picker render");
                }
            } finally {image.recycle();}
        }
        verifyKeyOwnership(context);
        verifyAdaptiveLayout(context, dir);
        verifyVisibility(context, dir);
    }

    private static void verifyFixedFooter(Context context, GestureModeOrder order) throws Exception {
        var text = new PickerText(SafeBitmapText.get(context));
        var picker = new GestureModePicker(order, GestureModeOrder.NATIVE, text, () -> {});
        Bitmap image = Bitmap.createBitmap(1280,720,Bitmap.Config.ARGB_8888);
        try {
            picker.draw(new Canvas(image),1280,720);
            check(text.labels.contains("Custom gestures"), "The picker has a fixed Custom gestures footer");
            var config = GesturePickerVisibility.of(GestureModeOrder.defaultOrder(), java.util.Set.of("DRAW"));
            picker.setVisibility(config,true);
            var chooser = new RailCanvas(image);
            text.labels.clear();
            picker.draw(chooser,1280,720);
            check(chooser.buttonWidths.equals(List.of(468f)) && !text.labels.contains("Show all"),
                    "Custom gestures fills the chooser footer");
            picker.step(-1);
            check(picker.footerAction() == GestureModePicker.FooterAction.CUSTOM_GESTURES,
                    "Volume reaches the fixed footer without changing the selected gesture");
            picker.openVisibility();
            var editor = new RailCanvas(image);
            picker.draw(editor,1280,720);
            check(editor.buttonWidths.equals(List.of(314f,146f)) && text.labels.contains("Show all"),
                    "Show/Hide offers the secondary Show all button when a mode is hidden");
            picker.step(-1);
            check(picker.footerAction() == GestureModePicker.FooterAction.SHOW_ALL, "Volume reaches Show all");
            picker.promptShowAll();
            check(!picker.confirmsShowAll(), "Show all confirmation starts on Cancel");
            picker.step(1);
            check(picker.confirmsShowAll(), "Volume selects the explicit Show all confirmation");
            picker.dismissConfirmation();
            picker.setVisibility(GesturePickerVisibility.of(GestureModeOrder.defaultOrder(), java.util.Set.of()),true);
            var expanded = new RailCanvas(image);
            text.labels.clear();
            picker.draw(expanded,1280,720);
            check(expanded.buttonWidths.equals(List.of(468f)) && !text.labels.contains("Show all"),
                    "Custom gestures expands when there are no hidden modes");
            verifyCursorScope();
        } finally { image.recycle(); }
    }

    private static void verifyCursorScope() throws Exception {
        var policy = new CursorVisibilityPolicy();
        policy.manual(true);
        policy.openPopup();
        check(policy.manualChoice() == null, "A popup takes temporary cursor ownership");
        policy.requested(false);
        check(Boolean.TRUE.equals(policy.closePopup(false)) && Boolean.TRUE.equals(policy.manualChoice()),
                "Cancelling restores the previous visible state and manual preference");
        policy.openPopup();
        check(policy.closePopup(true) == null && policy.manualChoice() == null,
                "Selecting a mode releases temporary cursor ownership to the normal mode policy");
    }

    private static void verifyVisibility(Context context, File dir) throws Exception {
        Context owner = new ContextWrapper(context) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return context.getSharedPreferences("picker_visibility_test_" + name, mode);
            }
        };
        var prefs = owner.getSharedPreferences(GestureModeSettings.STORE, Context.MODE_PRIVATE);
        int[] order = {3,8,0,2,4,5,1,6,7};
        prefs.edit().clear().putString(GestureModeSettings.KEY_ORDER, GestureModeOrder.encodeOrder(order)).commit();
        check(GestureModeSettings.setShown(owner, 8, false) && GestureModeSettings.setShown(owner, 4, false),
                "Seed the shared visibility settings");
        var choices = GestureModeSettings.pickerVisibility(owner);
        check(GesturePickerVisibility.decode(choices.encode()).matches(choices.encode())
                        && GesturePickerVisibility.decode(new int[]{8, -3}) == null,
                "Visibility payload accepts an exact snapshot and rejects malformed values");
        var text = new PickerText(SafeBitmapText.get(context));
        var picker = new GestureModePicker(choices.cycle(false), 3, text, () -> {});
        picker.setVisibility(choices, false);
        drawLayout(picker, text, dir, "picker-visibility-summary.png", 1920, 1080);
        check(text.labels.contains("7 shown · 2 hidden") && !text.labels.contains("Window distance"),
                "The picker summary counts eligible hidden modes and includes Native in shown");
        check(picker.openVisibility() && picker.editMode() == 3, "Show/Hide opens on the highlighted gesture");
        picker.step(1);
        check(picker.editMode() == 0, "Show/Hide skips Window distance when moving down in Single-window");
        picker.step(-1);
        check(picker.editMode() == 3, "Show/Hide skips Window distance when moving up in Single-window");
        drawLayout(picker, text, dir, "picker-visibility-single.png", 1280, 720);
        int distanceLabel = text.labels.indexOf("Window distance");
        check(distanceLabel >= 0 && text.labels.get(distanceLabel + 1).equals("Multi-window only"),
                "Single-window renders the disabled mode and explains why");
        check(GestureModeSettings.setShownFromPicker(owner, choices.encode(), 8, true, false) == null
                        && GestureModeSettings.setShownFromPicker(owner, choices.encode(), -1, false, false) == null,
                "Disabled Window distance and Native Air Mouse reject a visibility write");
        var updated = GestureModeSettings.setShownFromPicker(owner, choices.encode(), 4, true, false);
        check(updated != null && GestureModeSettings.isShown(owner, 4)
                        && updated.shownOrder().equals(GestureModeSettings.cycle(owner)),
                "A visibility change updates the same preferences and cycle as Custom gestures");
        check(GestureModeSettings.setShownFromPicker(owner, choices.encode(), 3, false, false) == null,
                "The older view cannot overwrite a newer setting");
        var multi = GestureModeSettings.setShownFromPicker(owner, updated.encode(), 8, true, true);
        check(multi != null && multi.cycle(true).isShown(8), "Multi-window can restore Window distance");
        picker.setVisibility(multi, true);
        picker.step(1);
        check(picker.editMode() == 8, "Multi-window makes Window distance focusable");
        drawLayout(picker, text, dir, "picker-visibility-multi.png", 1920, 1080);
        check(text.labels.get(text.labels.indexOf("Window distance") + 1).equals("Shown"),
                "Multi-window shows the saved visibility next to Window distance");
        check(picker.leaveVisibility() && picker.matches(GestureModeSettings.cycle(owner)),
                "Return to picker uses the newly saved visibility");

        prefs.edit().putString(GestureModeSettings.KEY_ORDER,
                GestureModeOrder.encodeOrder(new int[]{3,0,2,4,5,1,6,7,8})).commit();
        var end = GestureModeSettings.pickerVisibility(owner);
        var edge = new GestureModePicker(end.cycle(false), GestureModeOrder.NATIVE, text, () -> {});
        edge.setVisibility(end, false);
        edge.openVisibility();
        edge.step(-1);
        edge.step(-1);
        edge.step(-1);
        drawLayout(edge, text, dir, "picker-visibility-disabled-end.png", 1280, 720);
        check(edge.editMode() == 7 && text.labels.contains("Multi-window only"),
                "A skipped entry at the end of the order remains visible");
        for (int mode : order) if (mode != 3) GestureModeSettings.setShown(owner, mode, false);
        var last = GestureModeSettings.pickerVisibility(owner);
        check(GestureModeSettings.setShownFromPicker(owner, last.encode(), 3, false, true) == null,
                "The picker also protects the last shown custom mode");
        var all = GestureModeSettings.showAllFromPicker(owner, last.encode(), false);
        check(all != null && all.hiddenCount(true) == 0 && all.modeAt(0) == last.modeAt(0)
                        && all.modeAt(8) == last.modeAt(8)
                        && GestureModeSettings.showAllFromPicker(owner, last.encode(), true) == null,
                "Show all preserves order and rejects a stale confirmation");
    }

    private static void verifyAdaptiveLayout(Context context, File dir) throws Exception {
        var order = GestureModeOrder.of(new int[]{3,0,2,8,4,5,6});
        var text = new PickerText(SafeBitmapText.get(context));
        var picker = new GestureModePicker(order, GestureModeOrder.NATIVE, text, () -> {});
        var top = drawLayout(picker, text, dir, "picker-scroll-top.png", 1280, 720);
        check(text.numbers().equals(List.of("1.","2.","3.","4.","5.")),
                "Compact picker numbers exactly five rows in visible order");
        check(text.labels.indexOf("Native Air Mouse") == text.labels.indexOf("1.") + 1
                        && text.labels.indexOf("D-pad") == text.labels.indexOf("2.") + 1,
                "Native is first and the next number follows the saved arrangement");
        check(top.chevrons.size() == 2 && !top.chevrons.get(0).equals(top.chevrons.get(1)),
                "Only the down chevron is highlighted at the start");
        for (int step = 0; step < 5; step++) picker.step(1);
        var middle = drawLayout(picker, text, dir, "picker-scroll-middle.png", 1280, 720);
        check(text.numbers().equals(List.of("2.","3.","4.","5.","6."))
                        && middle.chevrons.equals(List.of(top.chevrons.get(1),top.chevrons.get(1))),
                "In the middle both chevrons are highlighted and numbering continues from the full list");
        picker.step(1);
        picker.step(1);
        var bottom = drawLayout(picker, text, dir, "picker-scroll-bottom.png", 1280, 720);
        check(text.numbers().equals(List.of("4.","5.","6.","7.","8."))
                        && bottom.chevrons.equals(List.of(top.chevrons.get(1),top.chevrons.get(0)))
                        && top.thumbTop < middle.thumbTop && middle.thumbTop < bottom.thumbTop,
                "At the bottom only the up chevron is highlighted and the thumb follows the viewport");
        drawLayout(picker, text, dir, "picker-scroll-tall.png", 1920, 1080);
        check(text.numbers().equals(List.of("2.","3.","4.","5.","6.","7.","8.")),
                "Taller canvas shows seven rows and keeps the selected last row in view");
        var single = new GestureModePicker(order.without(8), 4, text, () -> {});
        var full = drawLayout(single, text, dir, "picker-full-list.png", 1920, 1080);
        check(text.numbers().equals(List.of("1.","2.","3.","4.","5.","6.","7."))
                        && text.labels.indexOf("Media") == text.labels.indexOf("5.") + 1,
                "Removing Window distance closes the numbering gap");
        check(full.chevrons.isEmpty() && Float.isNaN(full.thumbTop), "The full list hides the scrollbar and chevrons");
    }

    private static RailCanvas drawLayout(GestureModePicker picker, PickerText text, File dir, String name,
                                        int width, int height) throws Exception {
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (var output = new FileOutputStream(new File(dir, name))) {
            var canvas = new RailCanvas(image);
            text.labels.clear();
            picker.draw(canvas, width, height);
            check(image.compress(Bitmap.CompressFormat.PNG, 100, output), "Save picker layout render");
            return canvas;
        } finally { image.recycle(); }
    }

    private static final class RailCanvas extends Canvas {
        final List<Integer> chevrons = new ArrayList<>();
        final List<Float> buttonWidths = new ArrayList<>();
        float thumbTop = Float.NaN;

        RailCanvas(Bitmap image) { super(image); }

        @Override public void drawPath(Path path, Paint paint) {
            chevrons.add(paint.getColor());
            super.drawPath(path, paint);
        }

        @Override public void drawRoundRect(float left, float top, float right, float bottom,
                                            float rx, float ry, Paint paint) {
            if (right - left == 5f) thumbTop = top;
            if (bottom - top == 37f) buttonWidths.add(right - left);
            super.drawRoundRect(left, top, right, bottom, rx, ry, paint);
        }
    }

    private static final class PickerText extends SafeBitmapText {
        final List<String> labels = new ArrayList<>();
        final SafeBitmapText actual;

        PickerText(SafeBitmapText actual) { this.actual = actual; }
        List<String> numbers() {
            return labels.stream().filter(label -> label.matches("[0-9]+\\.")).collect(Collectors.toList());
        }
        @Override boolean available() { return actual.available(); }
        @Override float width(String value, float size, boolean bold) { return actual.width(value, size, bold); }
        @Override String ellipsize(String value, float width, float size, boolean bold) {
            return actual.ellipsize(value, width, size, bold);
        }
        @Override RectF bounds(String value, float size, boolean bold) { return actual.bounds(value, size, bold); }
        @Override void draw(Canvas canvas, Paint paint, String value, float x, float y, float size,
                            int color, Paint.Align align, boolean bold) {
            labels.add(value);
            actual.draw(canvas, paint, value, x, y, size, color, align, bold);
        }
    }

    private static void verifyKeyOwnership(Context context) throws Exception {
        List<Integer> moves=new ArrayList<>();
        int[] backs={0};
        var listener=(RawPodInputController.Listener)Proxy.newProxyInstance(
                RawPodInputController.Listener.class.getClassLoader(),new Class<?>[]{RawPodInputController.Listener.class},
                (proxy,method,args)->{
                    if (method.getName().equals("onDisplayModeMenuNavigate")) moves.add((int)args[0]);
                    if (method.getName().equals("onGesturePickerBack")) backs[0]++;
                    return method.getReturnType()==boolean.class ? false : null;
                });
        var input=(CircularGestureView.Input)Proxy.newProxyInstance(CircularGestureView.Input.class.getClassLoader(),
                new Class<?>[]{CircularGestureView.Input.class},(proxy,method,args)->method.getReturnType()==boolean.class ? false : null);
        var raw=new RawPodInputController(context,listener,input,(code,value)->{});
        var active=RawPodInputController.class.getDeclaredField("gesturePickerInput");
        active.setAccessible(true);
        var key=RawPodInputController.class.getDeclaredMethod("handleGesturePickerKey",int.class,int.class);
        key.setAccessible(true);
        check(!(boolean)key.invoke(raw,115,1),"Volume is available for normal sound outside the picker");
        active.setBoolean(raw,true);
        check((boolean)key.invoke(raw,115,1) && (boolean)key.invoke(raw,115,2)
                && (boolean)key.invoke(raw,115,0) && (boolean)key.invoke(raw,114,1),
                "The open picker owns paired Volume keys and their repeats");
        check(moves.equals(List.of(RawPodInputController.MENU_UP,RawPodInputController.MENU_DOWN)),
                "Volume Up moves up once per press and Volume Down moves down");
        check((boolean)key.invoke(raw,158,1) && backs[0]==0
                && (boolean)key.invoke(raw,158,0) && backs[0]==1,"Back cancels after release");
        moves.clear();
        var frame=RawPodInputController.class.getDeclaredMethod("handleDisplayMenuFrame",
                int.class,int.class,float.class,float.class);
        frame.setAccessible(true);
        frame.invoke(raw,0,1,290f,210f);
        frame.invoke(raw,1,1,145f,210f);
        frame.invoke(raw,1,1,105f,210f);
        check(moves.isEmpty(),"A left swipe keeps the picker open while the finger is down");
        frame.invoke(raw,1,0,105f,210f);
        check(moves.equals(List.of(RawPodInputController.MENU_LEFT)),"Lifting cancels exactly once");
        moves.clear();
        frame.invoke(raw,0,1,105f,210f);
        frame.invoke(raw,1,1,265f,210f);
        check(moves.isEmpty(),"Switching to Show/Hide waits until the right swipe lifts");
        frame.invoke(raw,1,0,265f,210f);
        check(moves.equals(List.of(RawPodInputController.MENU_RIGHT)),"Right swipe changes the view once");
        active.setBoolean(raw,false);
        check((boolean)key.invoke(raw,114,0) && !(boolean)key.invoke(raw,114,1),
                "Closing during a hold drains the old release and restores normal Volume");
        verifyNativeCenterHandoff(raw);
    }

    private static void verifyNativeCenterHandoff(RawPodInputController raw) throws Exception {
        // Represent the live grabs just before the modal takes over, without real input devices.
        for (String name : List.of("running", "touchExclusive", "keysExclusive", "centerChordGrace")) {
            var flag = RawPodInputController.class.getDeclaredField(name);
            flag.setAccessible(true);
            flag.setBoolean(raw, true);
        }
        var mainField = RawPodInputController.class.getDeclaredField("main");
        mainField.setAccessible(true);
        Handler main = (Handler) mainField.get(raw);
        var timerField = RawPodInputController.class.getDeclaredField("releaseCenterChord");
        timerField.setAccessible(true);
        Runnable release = (Runnable) timerField.get(raw);
        main.postDelayed(release, 400L);
        try {
            check(raw.openGesturePickerInput(), "Picker takes over the existing Native shortcut grabs");
            check(!main.hasCallbacks(release), "Picker clears the pending Native center button release");
            check(raw.ownsGesturePickerInput(), "Picker keeps the touchscreen and button grabs");
        } finally {
            main.removeCallbacks(release);
        }
    }
}
