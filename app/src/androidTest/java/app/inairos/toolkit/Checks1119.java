package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1119: Fan and Light remotes (ceiling and tower fans, color and Mode and Speed lights, their pages, Buttons lists and
 * last-sent highlight), Send through per IR remote, and Send an IR button in Automations (the step store, which steps
 * the helper gets, the editors, cards, backup, reset). The hub's connection fix is checked in the source checks: the
 * emulator has no hub or blaster.
 */
final class Checks1119 {
    private Checks1119() {}

    private static final String APP = "com.example.checks1119.app";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;
    private static final int[] CODE = Checks1116.frame(9000, 4500, 1, 2, 3, 4);

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1118 fails here: it has no IR steps.
        try {
            Class.forName("app.inairos.toolkit.IrSteps");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No IR steps in Automations");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1119");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        SharedPreferences ir = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE);
        SharedPreferences steps = app.getSharedPreferences(IrSteps.STORE, Context.MODE_PRIVATE);
        SharedPreferences last = app.getSharedPreferences(IrRemotes.LAST_STORE, Context.MODE_PRIVATE);
        Map<String, ?> irBefore = ir.getAll(), stepsBefore = steps.getAll(), lastBefore = last.getAll();
        boolean remoteControls = AppPreferences.areRemoteCastControlsEnabled(app);
        boolean requested = AppPreferences.isControllerRequested(app);
        AppPreferences.ControllerState state = AppPreferences.getControllerState(app);
        stopControls(app);
        try {
            ir.edit().clear().commit();
            steps.edit().clear().commit();
            last.edit().clear().commit();
            int storage = storage(app);
            int layouts = layouts();
            int fans = fans(test, app, folder);
            int lights = lights(test, app, folder);
            int via = route(test, app, folder);
            int store = steps(app);
            int editor = editor(test, app, folder);
            int settings = settings(app);
            return storage + " storage checks, " + layouts + " layout checks, " + fans + " fan page checks, " + lights
                    + " light page checks, " + via + " Send through checks, " + store + " IR step checks, " + editor
                    + " automation editor checks, " + settings + " settings checks";
        } catch (Throwable failure) {
            Throwable cause = failure;
            while ((cause instanceof java.lang.reflect.InvocationTargetException
                    || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null)
                cause = cause.getCause();
            if (cause instanceof AssertionError assertion) throw assertion;
            Throwable root = cause;
            while (root.getCause() != null && root.getCause() != root) root = root.getCause();
            String trace = android.util.Log.getStackTraceString(root).replace('\n', ' ');
            throw new AssertionError(cause + " / " + trace.substring(0, Math.min(900, trace.length())), failure);
        } finally {
            restore(ir, irBefore);
            restore(steps, stepsBefore);
            restore(last, lastBefore);
            PerAppAutomationSettings.Rule stored = PerAppAutomationSettings.load(app).getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
            PerAppAutomationSettings.remove(app, APP, stored);
            AutomationNames.set(app, APP, "");
            AppPreferences.setRemoteCastControlsEnabled(app, remoteControls);
            AppPreferences.setControllerState(app, state);
            AppPreferences.setControllerRequested(app, requested);
        }
    }

    private static void restore(SharedPreferences prefs, Map<String, ?> before) {
        SharedPreferences.Editor e = prefs.edit().clear();
        for (Map.Entry<String, ?> v : before.entrySet()) {
            if (v.getValue() instanceof String s) e.putString(v.getKey(), s);
            else if (v.getValue() instanceof Integer i) e.putInt(v.getKey(), i);
            else if (v.getValue() instanceof Boolean b) e.putBoolean(v.getKey(), b);
        }
        e.commit();
    }

    // ----- Storage -----

    private static int storage(Context app) throws Exception {
        int n = 0;
        IrRemotes.Remote fan = IrRemotes.add(app, "Bedroom fan", IrRemotes.Kind.FAN);
        IrRemotes.Remote light = IrRemotes.add(app, "Strip", IrRemotes.Kind.LIGHT);
        try {
            require(fan.fanMask() == IrRemotes.FAN_TOWER, "A fan without buttons chosen is a tower fan (as before)");
            IrRemotes.setCode(app, fan.id, IrRemotes.LOW, CODE);
            require(IrRemotes.find(app, fan.id).fanMask() == IrRemotes.FAN_CEILING, "...a ceiling fan once Low is learned");
            require(light.lightMask() == IrRemotes.LIGHT_COLOR && light.colorCount() == IrRemotes.COLOR_COUNT,
                    "A light starts as a color light with 20 colors");
            n += 3;
            IrRemotes.update(app, fan.id, x -> { x.fanButtons = IrRemotes.FAN_CEILING | IrRemotes.F_DIM; x.via = IrBlaster.VIA_HUB; });
            IrRemotes.update(app, light.id, x -> { x.lightButtons = IrRemotes.LIGHT_WHEEL; x.lightColors = 0; x.via = IrBlaster.VIA_USB; });
            IrRemotes.Remote f = IrRemotes.find(app, fan.id), l = IrRemotes.find(app, light.id);
            require(f.fanMask() == (IrRemotes.FAN_CEILING | IrRemotes.F_DIM) && f.via == IrBlaster.VIA_HUB, "Fan buttons and route saved");
            require(l.lightMask() == IrRemotes.LIGHT_WHEEL && l.colorCount() == 0 && l.via == IrBlaster.VIA_USB, "Light buttons and route saved");
            n += 2;
            // JSON: through a round trip; bad values fall back.
            org.json.JSONArray json = IrRemotes.toJson(IrRemotes.all(app));
            List<IrRemotes.Remote> back = IrRemotes.parse(json.toString());
            require(back.size() == 2 && back.get(0).fanButtons == f.fanButtons && back.get(0).via == IrBlaster.VIA_HUB
                    && back.get(1).lightButtons == IrRemotes.LIGHT_WHEEL && back.get(1).lightColors == 0, "JSON round trip");
            org.json.JSONObject bad = json.getJSONObject(1);
            bad.put("via", 7).put("lightColors", 99);
            org.json.JSONObject badFan = json.getJSONObject(0);
            badFan.put("fanButtons", 1 << 12);
            List<IrRemotes.Remote> fixed = IrRemotes.parse(json.toString());
            require(fixed.get(1).via == IrBlaster.VIA_AUTO && fixed.get(1).lightColors == -1 && fixed.get(0).fanButtons == -1,
                    "Out-of-range route, colors and buttons fall back");
            IrRemotes.update(app, fan.id, x -> x.via = IrBlaster.VIA_AUTO);
            require(!IrRemotes.toJson(List.of(IrRemotes.find(app, fan.id))).toString().contains("\"via\""),
                    "Automatic isn't written (older builds read the same file)");
            n += 3;
            // The last speed and color, device-only.
            IrRemotes.Remote ceiling = IrRemotes.find(app, fan.id);
            IrRemotes.noteSent(app, ceiling, IrRemotes.MED);
            require(IrRemotes.MED.equals(IrRemotes.lastSent(app, fan.id)), "A fan's speed is remembered");
            IrRemotes.noteSent(app, ceiling, IrRemotes.LIGHT);
            require(IrRemotes.MED.equals(IrRemotes.lastSent(app, fan.id)), "...not its light");
            IrRemotes.noteSent(app, ceiling, IrRemotes.POWER);
            require(IrRemotes.lastSent(app, fan.id).isEmpty(), "...and a ceiling fan's Off clears it");
            IrRemotes.update(app, light.id, x -> { x.lightButtons = IrRemotes.LIGHT_COLOR; x.lightColors = 20; });
            IrRemotes.noteSent(app, IrRemotes.find(app, light.id), IrRemotes.LIGHT_COLORS[0]);
            require(IrRemotes.LIGHT_COLORS[0].equals(IrRemotes.lastSent(app, light.id)), "A light's color is remembered");
            n += 4;
            // Labels and holds.
            require("Off".equals(IrRemotes.label(ceiling, IrRemotes.POWER)), "A ceiling fan's Power is Off");
            require(!IrRemotes.asksHold(ceiling, IrRemotes.POWER), "...and learns no hold code");
            IrRemotes.update(app, light.id, x -> x.lightButtons = IrRemotes.LIGHT_COLOR | IrRemotes.L_ON_OFF);
            require(!IrRemotes.asksHold(IrRemotes.find(app, light.id), IrRemotes.POWER), "A light with On and Off asks for no hold");
            require(IrRemotes.repeats(IrRemotes.LIGHT_DIM) && IrRemotes.repeats("red_up"), "Dimmer and My colors repeat");
            require(IrRemotes.LIGHT_COLORS.length == 20 && IrRemotes.LIGHT_COLORS[0].equals("c_red")
                    && IrRemotes.LIGHT_COLORS[4].equals("c_warm"), "The first five colors keep their 1118 keys");
            n += 5;
        } finally {
            IrRemotes.delete(app, fan.id);
            IrRemotes.delete(app, light.id);
        }
        require(IrRemotes.lastSent(app, fan.id).isEmpty(), "Deleting a remote forgets its last speed");
        return n + 1;
    }

    // ----- Every Buttons choice fits the round page -----

    private static int layouts() {
        int n = 0;
        int fits = 0;
        for (int mask = 1; mask <= IrRemotes.FAN_ALL; mask++) {
            if (!IrPanels.fanFits(mask)) continue;
            fits++;
            IrRemotes.Remote probe = new IrRemotes.Remote("ir:900", "Probe", IrRemotes.Kind.FAN);
            probe.fanButtons = mask;
            List<IrPanels.Spot> spots = IrPanels.spots(LgRemotePanel.IR_FAN, probe);
            inside(spots, "fan " + mask, true);
        }
        require(IrPanels.fanFits(IrRemotes.FAN_CEILING) && IrPanels.fanFits(IrRemotes.FAN_TOWER) && !IrPanels.fanFits(0),
                "Both fan layouts fit, an empty one doesn't");
        require(fits > 100, "Most fan button choices fit: " + fits);
        n += 2;
        int[] modes = {LgRemotePanel.IR_LIGHT, LgRemotePanel.IR_LIGHT_COLORS, LgRemotePanel.IR_LIGHT_EFFECTS, LgRemotePanel.IR_LIGHT_MINE};
        for (int mask = 0; mask <= IrRemotes.LIGHT_ALL; mask++)
            for (int colors : IrRemotes.COLOR_CHOICES) {
                IrRemotes.Remote probe = new IrRemotes.Remote("ir:901", "Probe", IrRemotes.Kind.LIGHT);
                probe.lightButtons = mask;
                probe.lightColors = colors;
                int main = IrPanels.lightMain(probe);
                inside(IrPanels.spots(main, probe), "light " + mask + "/" + colors, true);
                if (main == LgRemotePanel.IR_LIGHT)
                    for (int i = 1; i < modes.length; i++) inside(IrPanels.spots(modes[i], probe), "light page " + modes[i], false);
            }
        return n + 1;
    }

    /** Every button inside the round screen, under the header, apart from the others. */
    private static void inside(List<IrPanels.Spot> spots, String what, boolean main) {
        for (int i = 0; i < spots.size(); i++) {
            RectF r = spots.get(i).rect();
            for (float[] corner : new float[][]{{r.left, r.top}, {r.right, r.top}, {r.left, r.bottom}, {r.right, r.bottom}}) {
                boolean round = spots.get(i).shape() == IrFace.Shape.CIRCLE;
                float x = round ? r.centerX() + (corner[0] - r.centerX()) * 0.7071f : corner[0];
                float y = round ? r.centerY() + (corner[1] - r.centerY()) * 0.7071f : corner[1];
                require(Math.hypot(x - 208, y - 208) <= 202, what + ": " + spots.get(i).key() + " leaves the screen");
            }
            require(r.top >= (main ? 128 : 118) && r.bottom <= 372, what + ": " + spots.get(i).key() + " at " + r.top + ".." + r.bottom);
            for (int j = i + 1; j < spots.size(); j++)
                require(!RectF.intersects(r, spots.get(j).rect()), what + ": " + spots.get(i).key() + " overlaps " + spots.get(j).key());
        }
    }

    // ----- Fan pages -----

    private static int fans(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        AppPreferences.setRemoteCastControlsEnabled(app, true);
        IrRemotes.Remote ceiling = IrRemotes.add(app, "Living room fan", IrRemotes.Kind.FAN);
        IrRemotes.Remote tower = IrRemotes.add(app, "Desk fan", IrRemotes.Kind.FAN);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            IrRemotes.update(app, ceiling.id, x -> x.fanButtons = IrRemotes.FAN_CEILING | IrRemotes.F_DIM);
            for (String key : new String[]{IrRemotes.POWER, IrRemotes.LOW, IrRemotes.MED, IrRemotes.HIGH, IrRemotes.LIGHT,
                    IrRemotes.FAN_TIMERS[0], IrRemotes.FAN_TIMERS[1]})
                IrRemotes.setCode(app, ceiling.id, key, CODE);
            IrRemotes.noteSent(app, IrRemotes.find(app, ceiling.id), IrRemotes.MED);
            IrRemotes.update(app, tower.id, x -> x.fanButtons = IrRemotes.FAN_TOWER);
            for (String key : new String[]{IrRemotes.POWER, IrRemotes.SPEED_DOWN, IrRemotes.SPEED_UP, IrRemotes.OSCILLATE})
                IrRemotes.setCode(app, tower.id, key, CODE);
            open(test, app, remote);
            openRow(test, remote.get(), "Living room fan");
            LgRemotePanel.Frame page = remote.get().frame();
            int[] k = page.keys();
            require(k[0] == LgRemotePanel.IR_FAN && LgRemotePanel.valid(k), "Fan page: " + k[0]);
            require(k[2] != 0 && k[8] != 0 && k[9] != 0 && k[10] != 0 && k[11] != 0 && k[12] != 0 && k[13] != 0 && k[18] != 0,
                    "Off, Low, Med, High, Light, Dimmer and the timers are buttons");
            require(k[3] == 0 && k[5] == 0 && k[7] == 0, "No Slower, Oscillate or Mode on a ceiling fan");
            require(page.ir() != null && IrRemotes.MED.equals(page.ir().last()), "The last speed is shown");
            n += 4 + hits(LgRemotePanel.IR_FAN, k, "ceiling fan");
            shot(test, app, folder, page, "fan-ceiling");
            act(test, remote.get(), LgRemotePanel.IR_LINK);
            act(test, remote.get(), LgRemotePanel.FIRST);
            LgRemotePanel.Frame learning = remote.get().frame();
            require(learning.ir() != null && learning.ir().learning() && learning.keys()[12] != 0,
                    "Learning: the Dimmer (not learned yet) is a button");
            shot(test, app, folder, learning, "fan-learning");
            n++;
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            openRow(test, remote.get(), "Desk fan");
            LgRemotePanel.Frame towerPage = remote.get().frame();
            int[] t = towerPage.keys();
            require(t[0] == LgRemotePanel.IR_FAN && LgRemotePanel.valid(t) && t[2] != 0 && t[3] != 0 && t[4] != 0 && t[5] != 0
                    && t[6] != 0 && t[7] != 0 && t[8] == 0 && t[11] == 0, "Tower fan: Power, Slower, Faster, Oscillate, Timer, Mode");
            n += 1 + hits(LgRemotePanel.IR_FAN, t, "tower fan");
            shot(test, app, folder, towerPage, "fan-tower");
            // Buttons: untick Mode, then try to untick the last button.
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            holdRow(test, remote.get(), "Desk fan");
            tapRow(test, remote.get(), "Buttons");
            require("Buttons your fan has".equals(remote.get().frame().title()), "Buttons opens the fan's list");
            shot(test, app, folder, remote.get().frame(), "fan-buttons");
            tapRow(test, remote.get(), DeviceListScroll.check(true) + "Mode");
            require((IrRemotes.find(app, tower.id).fanMask() & IrRemotes.F_MODE) == 0, "Unticking Mode saves it: "
                    + remote.get().frame().hint() + " " + Arrays.toString(remote.get().frame().rows()) + " mask "
                    + IrRemotes.find(app, tower.id).fanMask());
            IrRemotes.update(app, tower.id, x -> x.fanButtons = IrRemotes.F_POWER);
            test.runOnMainSync(() -> {
                try {
                    Method m = LgRemoteController.class.getDeclaredMethod("irFanButtons", String.class);
                    m.setAccessible(true);
                    m.invoke(remote.get(), "");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("irFanButtons", e);
                }
            });
            tapRow(test, remote.get(), DeviceListScroll.check(true) + "Power");
            require("Keep at least one button".equals(remote.get().frame().hint())
                    && IrRemotes.find(app, tower.id).fanMask() == IrRemotes.F_POWER, "The last button stays");
            n += 3;
        } finally {
            if (remote.get() != null) test.runOnMainSync(() -> remote.get().visible(false));
            IrRemotes.delete(app, ceiling.id);
            IrRemotes.delete(app, tower.id);
        }
        return n;
    }

    // ----- Light pages -----

    private static int lights(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        IrRemotes.Remote strip = IrRemotes.add(app, "Strip", IrRemotes.Kind.LIGHT);
        IrRemotes.Remote bulb = IrRemotes.add(app, "Bulb", IrRemotes.Kind.LIGHT);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            IrRemotes.update(app, strip.id, x -> { x.lightButtons = IrRemotes.LIGHT_COLOR; x.lightColors = 20; });
            for (String key : new String[]{IrRemotes.POWER, IrRemotes.BRIGHTER, IrRemotes.DIMMER})
                IrRemotes.setCode(app, strip.id, key, CODE);
            for (int i = 0; i < 9; i++) IrRemotes.setCode(app, strip.id, IrRemotes.LIGHT_COLORS[i], CODE);
            IrRemotes.setCode(app, strip.id, IrRemotes.EFFECTS[0], CODE);
            IrRemotes.noteSent(app, IrRemotes.find(app, strip.id), IrRemotes.LIGHT_COLORS[2]);
            IrRemotes.update(app, bulb.id, x -> { x.lightButtons = IrRemotes.LIGHT_WHEEL; x.lightColors = 0; });
            IrRemotes.setCode(app, bulb.id, IrRemotes.POWER, CODE);
            IrRemotes.setCode(app, bulb.id, IrRemotes.MODE, CODE);
            open(test, app, remote);
            openRow(test, remote.get(), "Strip");
            LgRemotePanel.Frame main = remote.get().frame();
            int[] k = main.keys();
            require(k[0] == LgRemotePanel.IR_LIGHT && LgRemotePanel.valid(k), "Light page: " + k[0]);
            int colors = 0;
            for (int s : new int[]{6, 7, 8, 9, 10, 11, 12, 13, 14, 16, 18, 20}) if (k[s] != 0) colors++;
            require(colors == 12 && k[2] != 0 && k[3] != 0 && k[4] != 0 && k[22] != 0 && k[23] != 0,
                    "Power, Dimmer, Brighter, 12 colors, Colors and Effects");
            require(IrRemotes.LIGHT_COLORS[2].equals(main.ir().last()), "The last color is shown");
            n += 3 + hits(LgRemotePanel.IR_LIGHT, k, "light");
            shot(test, app, folder, main, "light-main");
            act(test, remote.get(), 22);
            LgRemotePanel.Frame all = remote.get().frame();
            int[] c = all.keys();
            int allColors = 0;
            for (int s : new int[]{2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 16, 18, 20, 22, 23, 24, 25}) if (c[s] != 0) allColors++;
            require(c[0] == LgRemotePanel.IR_LIGHT_COLORS && LgRemotePanel.valid(c) && allColors == 20 && c[26] != 0
                    && c[LgRemotePanel.NAVIGATE] != 0, "Colors: all 20 and My colors");
            require(LgRemotePanel.slot(c, 96, 54) == LgRemotePanel.NAVIGATE, "The back chevron is a button");
            n += 2 + hits(LgRemotePanel.IR_LIGHT_COLORS, c, "colors page");
            shot(test, app, folder, all, "light-colors");
            act(test, remote.get(), 26);
            LgRemotePanel.Frame mine = remote.get().frame();
            require(mine.keys()[0] == LgRemotePanel.IR_LIGHT_MINE && LgRemotePanel.valid(mine.keys()) && mine.keys()[2] != 0
                    && mine.keys()[13] != 0, "My colors: arrows and DIY");
            n += 1 + hits(LgRemotePanel.IR_LIGHT_MINE, mine.keys(), "my colors");
            shot(test, app, folder, mine, "light-mine");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            require(remote.get().frame().keys()[0] == LgRemotePanel.IR_LIGHT_COLORS, "Back to Colors");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            require(remote.get().frame().keys()[0] == LgRemotePanel.IR_LIGHT, "Back to the light");
            act(test, remote.get(), 23);
            LgRemotePanel.Frame effects = remote.get().frame();
            require(effects.keys()[0] == LgRemotePanel.IR_LIGHT_EFFECTS && LgRemotePanel.valid(effects.keys())
                    && effects.keys()[2] != 0 && effects.keys()[10] != 0 && effects.keys()[11] != 0 && effects.keys()[13] != 0,
                    "Effects: nine effects, Slower, Pause, Faster");
            n += 3 + hits(LgRemotePanel.IR_LIGHT_EFFECTS, effects.keys(), "effects");
            shot(test, app, folder, effects, "light-effects");
            act(test, remote.get(), LgRemotePanel.NAVIGATE);
            act(test, remote.get(), LgRemotePanel.IR_LINK);
            act(test, remote.get(), LgRemotePanel.FIRST);
            LgRemotePanel.Frame learning = remote.get().frame();
            require(learning.ir() != null && learning.ir().learning(), "Learning the light");
            shot(test, app, folder, learning, "light-learning");
            n++;
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            openRow(test, remote.get(), "Bulb");
            LgRemotePanel.Frame wheel = remote.get().frame();
            int[] w = wheel.keys();
            require(w[0] == LgRemotePanel.IR_LIGHT_WHEEL && LgRemotePanel.valid(w) && w[6] != 0 && w[9] != 0 && w[10] != 0
                    && w[20] != 0 && w[22] == 0, "Mode and Speed light: Mode, Speed and scenes, no color links");
            n += 1 + hits(LgRemotePanel.IR_LIGHT_WHEEL, w, "wheel light");
            shot(test, app, folder, wheel, "light-wheel");
            // Buttons: the layout switch keeps colors, and On and Off adds a button.
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            holdRow(test, remote.get(), "Bulb");
            tapRow(test, remote.get(), "Buttons");
            require("Buttons your light has".equals(remote.get().frame().title()), "Buttons opens the light's list");
            shot(test, app, folder, remote.get().frame(), "light-buttons");
            tapRow(test, remote.get(), "Layout: Mode and Speed");
            IrRemotes.Remote changed = IrRemotes.find(app, bulb.id);
            require((changed.lightMask() & IrRemotes.L_WHEEL) == 0 && changed.colorCount() == IrRemotes.COLOR_COUNT,
                    "Switching to color buttons brings all 20 colors");
            tapRow(test, remote.get(), "Power: One button");
            require((IrRemotes.find(app, bulb.id).lightMask() & IrRemotes.L_ON_OFF) != 0, "On and Off saved");
            tapRow(test, remote.get(), "Colors: 20");
            require(IrRemotes.find(app, bulb.id).colorCount() == 16, "Colors steps 20 to 16");
            n += 4;
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            openRow(test, remote.get(), "Bulb");
            int[] onOff = remote.get().frame().keys();
            require(onOff[0] == LgRemotePanel.IR_LIGHT && onOff[5] != 0 && onOff[2] != 0, "On and Off are two buttons");
            shot(test, app, folder, remote.get().frame(), "light-on-off");
            n++;
        } finally {
            if (remote.get() != null) test.runOnMainSync(() -> remote.get().visible(false));
            IrRemotes.delete(app, strip.id);
            IrRemotes.delete(app, bulb.id);
        }
        return n;
    }

    /** Each button's middle selects its own slot. */
    private static int hits(int mode, int[] keys, String what) {
        int n = 0;
        for (IrPanels.Spot s : IrPanels.spots(mode, keys)) {
            int at = LgRemotePanel.slot(keys, s.rect().centerX(), s.rect().centerY());
            require(at == s.slot(), what + ": " + s.key() + " hits slot " + at + ", not " + s.slot());
            n++;
        }
        return n;
    }

    // ----- Send through -----

    private static int route(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        IrBlaster blaster = IrBlaster.get(app);
        require(!blaster.ready(IrBlaster.VIA_AUTO) && !blaster.ready(IrBlaster.VIA_USB) && !blaster.ready(IrBlaster.VIA_HUB),
                "No blaster or hub on the emulator");
        require(IrBlaster.NEEDS.equals(blaster.status(IrBlaster.VIA_AUTO)), "Automatic: needs a blaster");
        require(blaster.status(IrBlaster.VIA_USB).startsWith("Plug in the USB IR blaster"), "USB IR only: plug it in");
        require(blaster.status(IrBlaster.VIA_HUB).startsWith("Pair an IR hub first"), "Hub only: pair a hub first");
        n += 4;
        IrRemotes.Remote tv = IrRemotes.add(app, "Den TV", IrRemotes.Kind.TV);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            AppPreferences.setRemoteCastControlsEnabled(app, true);
            open(test, app, remote);
            holdRow(test, remote.get(), "Den TV");
            require(Arrays.asList(remote.get().frame().rows()).contains("Send through: Automatic"), "Remote options has Send through");
            tapRow(test, remote.get(), "Send through: Automatic");
            require(IrRemotes.find(app, tv.id).via == IrBlaster.VIA_USB
                    && Arrays.asList(remote.get().frame().rows()).contains("Send through: USB IR"), "Tap: USB IR");
            tapRow(test, remote.get(), "Send through: USB IR");
            require(IrRemotes.find(app, tv.id).via == IrBlaster.VIA_HUB, "Tap again: IR hub");
            shot(test, app, folder, remote.get().frame(), "send-through");
            n += 3;
            // The remote's page says which device it's waiting for.
            test.runOnMainSync(() -> remote.get().visible(false));
            open(test, app, remote);
            openRow(test, remote.get(), "Den TV");
            String status = remote.get().frame().hint() + " " + remote.get().frame().input();
            require(status.contains("Pair an IR hub first"), "The hub-only remote says to pair a hub: " + status);
            shot(test, app, folder, remote.get().frame(), "send-through-page");
            n++;
        } finally {
            if (remote.get() != null) test.runOnMainSync(() -> remote.get().visible(false));
            IrRemotes.delete(app, tv.id);
        }
        return n;
    }

    // ----- The IR step store and the helper's keys -----

    private static int steps(Context app) {
        int n = 0;
        String open = IrSteps.open(APP, S), close = IrSteps.close(APP, M);
        String connect = IrSteps.display(ConnectAutomation.Trigger.CONNECT, M);
        String start = IrSteps.display(ConnectAutomation.Trigger.MODE3D_START, S);
        require(IrSteps.validKey(open) && IrSteps.validKey(close) && IrSteps.validKey(connect) && IrSteps.validKey(start)
                && IrSteps.validKey(IrSteps.disconnect()), "Keys are valid");
        require(!IrSteps.validKey("open:bad name|s") && !IrSteps.validKey("open:" + APP) && !IrSteps.validKey("nope|m"),
                "Malformed keys aren't");
        require(APP.equals(IrSteps.resultKey(open)) && APP.equals(IrSteps.resultKey(close)) && IrSteps.closeKey(close)
                && ConnectAutomation.Trigger.CONNECT.resultKey.equals(IrSteps.resultKey(connect)), "Result keys");
        n += 3;
        IrRemotes.Remote tv = IrRemotes.add(app, "Hall TV", IrRemotes.Kind.TV);
        try {
            IrRemotes.setCode(app, tv.id, IrRemotes.POWER, CODE);
            String target = IrSend.target(tv.id, IrRemotes.POWER);
            Map<String, String> changes = new HashMap<>();
            changes.put(open, target);
            changes.put(close, target);
            changes.put(connect, target);
            changes.put(IrSteps.disconnect(), target);
            changes.put("open:bad name|s", target);
            require(IrSteps.apply(app, changes), "Steps saved");
            Map<String, String> all = IrSteps.all(app);
            require(all.size() == 4 && target.equals(all.get(open)), "Only valid keys are stored");
            require(IrSteps.app(all, APP) && IrSteps.apps(all).contains(APP), "The app has a step");
            require(IrSteps.validEncoded(IrSteps.encode(all)) && !IrSteps.validEncoded("{\"open:x|s\":\"nope\"}")
                    && !IrSteps.validEncoded("[]"), "Backup check");
            n += 4;
            // The helper gets the steps whose remote and automation are there.
            List<String> keys = Arrays.asList(PrivilegeBridge.irStepKeys(app));
            require(keys.containsAll(List.of(open, close, connect)), "Steps go to the helper: " + keys);
            require(PerAppAutomationSettings.setTurnedOff(app, APP, true), "Turn the app off");
            keys = Arrays.asList(PrivilegeBridge.irStepKeys(app));
            require(!keys.contains(open) && !keys.contains(close) && keys.contains(connect), "A turned-off app's steps don't");
            require(PerAppAutomationSettings.setTurnedOff(app, APP, false), "Turn it back on");
            n += 2;
            // Editor changes: only what changed, a cleared one removes it.
            Map<String, String> saved = Map.of(open, target, close, "");
            Map<String, String> draft = Map.of(open, "", close, target);
            Map<String, String> diff = IrSteps.changes(saved, draft);
            require(diff.size() == 2 && "".equals(diff.get(open)) && target.equals(diff.get(close)), "Changes: " + diff);
            require(IrSteps.removeApp(app, APP) && !IrSteps.app(IrSteps.all(app), APP)
                    && IrSteps.all(app).containsKey(connect), "Removing the app's steps keeps the display's");
            n += 2;
            // Deleting the remote: its steps stay stored but don't reach the helper.
            IrRemotes.delete(app, tv.id);
            require(!Arrays.asList(PrivilegeBridge.irStepKeys(app)).contains(connect), "A deleted remote's step doesn't go");
            n++;
        } finally {
            IrRemotes.delete(app, tv.id);
            app.getSharedPreferences(IrSteps.STORE, Context.MODE_PRIVATE).edit().clear().commit();
        }
        // Recent runs words.
        require(AutomationResults.actionName(AutomationResults.IR).equals("Send an IR button")
                && AutomationResults.actionName(AutomationResults.CLOSE_IR).startsWith("When it closes"), "Recent runs names it");
        return n + 1;
    }

    // ----- The automation editors -----

    private static int editor(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        IrRemotes.Remote tv = IrRemotes.add(app, "Office TV", IrRemotes.Kind.TV);
        IrRemotes.setCode(app, tv.id, IrRemotes.POWER, CODE);
        String target = IrSend.target(tv.id, IrRemotes.POWER);
        String open = IrSteps.open(APP, S);
        PerAppAutomationSettings.Rule stored = PerAppAutomationSettings.load(app).getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.remove(app, APP, stored);
        Activity page = test.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            require(onMain(test, () -> page.getWindow().getDecorView().findViewWithTag("automation-ir") != null),
                    "The app editor has Send an IR button");
            saveView(test, page.getWindow().getDecorView(), folder, "editor-app-unset");
            // Choose a button (as the picker would), then save.
            onMain(test, () -> {
                @SuppressWarnings("unchecked") Map<String, String> draft = (Map<String, String>) get(page, "irDraft");
                draft.put(open, target);
                call(page, "renderEditor", new Class<?>[]{String.class}, (Object) null);
                call(page, "draftChanged", new Class<?>[0]);
                return null;
            });
            require(onMain(test, () -> (Boolean) call(page, "hasUnsavedChanges", new Class<?>[0])), "A chosen button is unsaved");
            saveView(test, page.getWindow().getDecorView(), folder, "editor-app-set");
            n += 2;
            // Made again (rotation): the choice stays.
            Activity fresh = recreate(test, page);
            try {
                require(onMain(test, () -> {
                    @SuppressWarnings("unchecked") Map<String, String> draft = (Map<String, String>) get(fresh, "irDraft");
                    return target.equals(draft.get(open)) && (Boolean) call(fresh, "hasUnsavedChanges", new Class<?>[0]);
                }), "The unsaved button survives a rebuilt page");
                onMain(test, () -> fresh.getWindow().getDecorView().findViewWithTag("automation-header-save").performClick());
                for (int i = 0; i < 50 && !target.equals(IrSteps.get(app, open)); i++) SystemClock.sleep(100L);
                require(target.equals(IrSteps.get(app, open)), "Save stores the step");
                require(AutomationNames.get(app, APP) != null, "The app keeps a name for its automation");
                n += 3;
                // The list shows the app with only an IR step.
                test.waitForIdleSync();
                for (int i = 0; i < 30 && onMain(test, () -> get(fresh, "selectedPackage") != null); i++) SystemClock.sleep(100L);
                onMain(test, () -> { call(fresh, "renderList", new Class<?>[0]); return null; });
                test.waitForIdleSync();
                require(onMain(test, () -> {
                    Object text = call(fresh, "irCardText", new Class<?>[]{String.class, int.class}, APP, 0);
                    return text instanceof String s && s.contains("IR: Power on Office TV");
                }), "The card names the button");
                saveView(test, fresh.getWindow().getDecorView(), folder, "automations-list");
                n++;
            } finally {
                onMain(test, () -> { fresh.finish(); return null; });
            }
            // Remove automation clears the step.
            Activity again = test.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                    .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                test.waitForIdleSync();
                require(onMain(test, () -> again.getWindow().getDecorView().findViewWithTag("automation-ir-value") != null),
                        "The editor shows the saved button");
                onMain(test, () -> {
                    call(again, "store", new Class<?>[]{PerAppAutomationSettings.Rule.class, boolean.class},
                            PerAppAutomationSettings.DEFAULT, true);
                    return null;
                });
                for (int i = 0; i < 50 && !IrSteps.get(app, open).isEmpty(); i++) SystemClock.sleep(100L);
                require(IrSteps.get(app, open).isEmpty(), "Remove automation clears its IR steps");
                n += 2;
            } finally {
                onMain(test, () -> { again.finish(); return null; });
            }
            // The display editor: its tabs have the row too.
            Activity display = test.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                test.waitForIdleSync();
                onMain(test, () -> { call(display, "openConnectEditor", new Class<?>[0]); return null; });
                test.waitForIdleSync();
                require(onMain(test, () -> display.getWindow().getDecorView().findViewWithTag("automation-ir") != null),
                        "The display editor has Send an IR button");
                saveView(test, display.getWindow().getDecorView(), folder, "editor-display");
                n++;
            } finally {
                onMain(test, () -> { display.finish(); return null; });
            }
        } finally {
            IrRemotes.delete(app, tv.id);
            app.getSharedPreferences(IrSteps.STORE, Context.MODE_PRIVATE).edit().clear().commit();
        }
        // No IR remote: no row.
        Activity none = test.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            require(onMain(test, () -> none.getWindow().getDecorView().findViewWithTag("automation-ir") == null),
                    "Without an IR remote there's no IR row");
            n++;
        } finally {
            onMain(test, () -> { none.finish(); return null; });
        }
        return n;
    }

    // ----- Backup, reset, searches -----

    private static int settings(Context app) throws Exception {
        int n = 0;
        stopControls(app);
        SettingsBackup.Snapshot original = SettingsBackup.capture(app);
        IrRemotes.Remote tv = IrRemotes.add(app, "Attic TV", IrRemotes.Kind.TV);
        IrRemotes.setCode(app, tv.id, IrRemotes.POWER, CODE);
        String target = IrSend.target(tv.id, IrRemotes.POWER);
        String key = IrSteps.display(ConnectAutomation.Trigger.CONNECT, S);
        IrSteps.apply(app, Map.of(key, target));
        try {
            SettingsBackup.Snapshot with = SettingsBackup.capture(app);
            String exported = new String(SettingsBackup.encode(with), StandardCharsets.UTF_8);
            require(exported.contains(ConnectAutomation.Trigger.CONNECT.resultKey + "|s"), "Backups have the IR steps");
            SettingsBackup.resetPortable(app);
            require(IrSteps.all(app).isEmpty(), "Reset clears them");
            SettingsBackup.restore(app, SettingsBackup.decode(SettingsBackup.encode(with)));
            require(target.equals(IrSteps.get(app, key)), "Restore brings them back");
            n += 3;
        } finally {
            SettingsBackup.restore(app, original);
            IrRemotes.delete(app, tv.id);
        }
        require(SettingsBackup.EXCLUSIONS.contains("each fan's last speed and light's last color"), "Device-only part named");
        String[][] searches = {{"send through", "Send through"}, {"ceiling fan", "Fan and light remotes"},
                {"rgb", "Fan and light remotes"}, {"ir button automation", PerAppAutomationsActivity.IR_SEARCH}, {"send an ir button", PerAppAutomationsActivity.IR_SEARCH}};
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> search[1].equals(e.title())), "Search \"" + search[0] + "\" finds " + search[1]);
            n++;
        }
        for (String title : new String[]{"Send through", "Fan and light remotes", PerAppAutomationsActivity.IR_SEARCH,
                AppPreferences.ShortcutAction.SEND_IR.label}) {
            AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream().filter(r -> title.equals(r.name())).findFirst().orElse(null);
            require(row != null && row.description() != null && !row.description().isEmpty(), "All settings: " + title);
            n++;
        }
        return n + 1;
    }

    // ----- Helpers -----

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static Object get(Object page, String name) throws Exception {
        Field f = PerAppAutomationsActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(page);
    }

    private static Object call(Object page, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = PerAppAutomationsActivity.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(page, args);
    }

    private static Activity recreate(Instrumentation test, Activity page) throws Exception {
        Instrumentation.ActivityMonitor monitor = test.addMonitor(PerAppAutomationsActivity.class.getName(), null, false);
        try {
            onMain(test, () -> { page.recreate(); return null; });
            Activity fresh = test.waitForMonitorWithTimeout(monitor, 10_000L);
            require(fresh != null && fresh != page, "The page is made again");
            test.waitForIdleSync();
            return fresh;
        } finally {
            test.removeMonitor(monitor);
        }
    }

    private static void saveView(Instrumentation test, android.view.View view, File folder, String name) {
        test.runOnMainSync(() -> {
            Bitmap image = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            image.eraseColor(PodUi.BG);
            view.draw(new android.graphics.Canvas(image));
            save(image, folder, name);
        });
    }

    private static void open(Instrumentation test, Context app, AtomicReference<LgRemoteController> remote) {
        test.runOnMainSync(() -> {
            LgRemoteController c = new LgRemoteController(app, () -> {}, (wire, ctx, host, pin) -> { throw new java.io.IOException(); });
            c.visible(true);
            remote.set(c);
        });
        if (remote.get().frame().keys()[0] != LgRemotePanel.PAIRED) act(test, remote.get(), LgRemotePanel.DEVICE);
        if (remote.get().frame().keys()[LgRemotePanel.IR_TAB] != 0) act(test, remote.get(), LgRemotePanel.IR_TAB);
    }

    private static void openRow(Instrumentation test, LgRemoteController remote, String name) {
        test.runOnMainSync(() -> remote.act(rowToken(remote, name, "listActions")));
    }

    private static void holdRow(Instrumentation test, LgRemoteController remote, String name) {
        test.runOnMainSync(() -> remote.act(rowToken(remote, name, "holdActions")));
    }

    /** A list row's tap: the first row starting with {@code label}, wherever the list is scrolled. */
    private static void tapRow(Instrumentation test, LgRemoteController remote, String label) {
        test.runOnMainSync(() -> remote.act(rowToken(remote, label, "listActions")));
    }

    private static int rowToken(LgRemoteController remote, String label, String field) {
        LgRemotePanel.Frame f = remote.frame();
        String[] rows = f.rows();
        int row = -1;
        for (int i = 0; rows != null && i < rows.length; i++) if (rows[i].startsWith(label)) { row = i; break; }
        if (row < 0) throw new AssertionError("No row " + label + " in " + Arrays.toString(rows) + " on " + f.title());
        // A short list (three rows or fewer) binds its rows straight to slots.
        if (f.keys()[0] == LgRemotePanel.LIST && field.equals("listActions")) {
            int token = f.keys()[LgRemotePanel.FIRST + row];
            if (token == 0) throw new AssertionError("Row " + label + " has no button");
            return token;
        }
        // Scroll the row into view first, as a finger would: the controller only takes rows on screen.
        int[] keys = f.keys();
        if (DeviceListScroll.enabled(keys)) {
            int limit = DeviceListScroll.limit(DeviceListScroll.geometry(keys), rows.length);
            int position = Math.min(limit, DeviceListScroll.rowTop(row));
            if (keys[DeviceListScroll.POS] - keys[DeviceListScroll.BASE] != position) {
                remote.act(keys[DeviceListScroll.BASE] + position);
                keys = remote.frame().keys();
            }
        }
        int slot = field.equals("holdActions") ? LgRemotePanel.HOLD_FIRST + row % DeviceListScroll.SLOTS : DeviceListScroll.slot(row);
        if (keys[slot] == 0) throw new AssertionError("Row " + label + " has no " + field);
        return keys[slot];
    }

    private static void act(Instrumentation test, LgRemoteController remote, int slot) {
        test.runOnMainSync(() -> {
            int token = remote.frame().keys()[slot];
            if (token == 0) throw new AssertionError("Nothing at slot " + slot + " on " + remote.frame().title());
            remote.act(token);
        });
    }

    private static void shot(Instrumentation test, Context app, File folder, LgRemotePanel.Frame frame, String name) {
        test.runOnMainSync(() -> {
            PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote = frame;
            save(PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state, WidgetPages.TV_REMOTE), folder, name);
        });
    }

    private static void save(Bitmap image, File folder, String name) {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException failed) {
            throw new AssertionError("Couldn't save " + name, failed);
        }
    }

    private static void stopControls(Context app) throws InterruptedException {
        for (int attempt = 0; attempt < 3; attempt++) {
            AppPreferences.setControllerRequested(app, false);
            AppPreferences.setControllerState(app, AppPreferences.ControllerState.STOPPED);
            if (ControlOverlayService.isRunning()) ControlOverlayService.stopController(app);
            long until = SystemClock.uptimeMillis() + 5000;
            while (ControlOverlayService.isRunning() && SystemClock.uptimeMillis() < until) Thread.sleep(50);
            Thread.sleep(400);
            if (!ControlOverlayService.isRunning() && !AppPreferences.isControllerRequested(app)) return;
        }
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
