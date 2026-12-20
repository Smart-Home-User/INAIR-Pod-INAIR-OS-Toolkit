package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.view.Display;
import android.view.View;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * "Center and recenter all" became "Center & recenter view" everywhere (the action: "Center window & recenter
 * all"), and the App windows list's Position box shrinks to fit it, giving app names the room. Searching with "and"
 * still finds both. Run by PopupPolishInstrumentation with "-e fixture fixes988"; pictures go to the external files
 * folder, fixes988/.
 */
final class Fixes988Fixture {
    private int checks;
    private final List<DisplayModePanel.WindowTarget> live = new ArrayList<>();
    private final Map<Integer, Integer> known = new HashMap<>();

    private Fixes988Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes988Fixture().runAll(instrumentation);
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        File folder = new File(context.getExternalFilesDir(null), "fixes988");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
        names();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { list(context, folder); } catch (Throwable thrown) { failure.set(thrown); }
        });
        if (failure.get() instanceof AssertionError) throw (AssertionError) failure.get();
        if (failure.get() != null) throw new AssertionError(failure.get());
        backdrop(context);
        return checks + " checks";
    }

    // Reference ARGB digests of the approved 4K artwork and its 1080p reduction.
    static final String FULL_PIXELS = "fc2ed5af81644f8e69740c78964bfa09c90419034e2191cd21528133f911afdc";
    static final String HALF_PIXELS = "922d4cca3994e1d6833e71b8a78cc67f6892500a7d2477fb034f14d4b4a7b0f7";

    private void backdrop(Context context) throws Exception {
        android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inScaled = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        android.content.res.Resources res = context.getResources();
        int fullId = res.getIdentifier("toolkit_starfield", "drawable", context.getPackageName());
        int halfId = res.getIdentifier("toolkit_starfield_half", "drawable", context.getPackageName());
        check(halfId != 0, "988: the half-size background ships with the app");
        Bitmap full = android.graphics.BitmapFactory.decodeResource(res, fullId, options);
        Bitmap half = android.graphics.BitmapFactory.decodeResource(res, halfId, options);
        check(full.getWidth() == 3840 && full.getHeight() == 2160 && FULL_PIXELS.equals(pixelDigest(full)),
                "988: the full background matches the approved picture");
        check(half.getWidth() == 1920 && half.getHeight() == 1080 && HALF_PIXELS.equals(pixelDigest(half)),
                "988: the shipped half copy has exactly the pixels the app made before");
        Bitmap scaled = Bitmap.createScaledBitmap(full, 1920, 1080, true);
        check(HALF_PIXELS.equals(pixelDigest(scaled)), "988: scaling the full picture here still gives the same pixels");
        scaled.recycle();
        full.recycle();
        half.recycle();
        // A 1080-high window draws the shipped half copy and never decodes the full picture; a bigger one decodes it.
        java.lang.reflect.Field fullField = ToolkitStarfield.class.getDeclaredField("sharedFull");
        java.lang.reflect.Field halfField = ToolkitStarfield.class.getDeclaredField("sharedHalf");
        java.lang.reflect.Field textureField = ToolkitStarfield.class.getDeclaredField("texture");
        fullField.setAccessible(true);
        halfField.setAccessible(true);
        textureField.setAccessible(true);
        Object keptFull = fullField.get(null), keptHalf = halfField.get(null);
        try {
            fullField.set(null, null);
            halfField.set(null, null);
            for (int[] size : new int[][]{{1440, 1080}, {810, 1080}, {1920, 1080}}) {
                ToolkitStarfield drawable = new ToolkitStarfield(context);
                drawable.setBounds(0, 0, size[0], size[1]);
                Bitmap texture = (Bitmap) textureField.get(drawable);
                check(texture != null && texture == halfField.get(null) && fullField.get(null) == null
                                && HALF_PIXELS.equals(pixelDigest(texture)),
                        "988: a " + size[0] + " x " + size[1] + " window draws the shipped half copy, no full decode");
            }
            ToolkitStarfield big = new ToolkitStarfield(context);
            big.setBounds(0, 0, 2880, 2160);
            Bitmap texture = (Bitmap) textureField.get(big);
            check(texture != null && texture == fullField.get(null) && texture.getWidth() == 3840,
                    "988: a bigger window still decodes the full picture");
        } finally {
            Object madeFull = fullField.get(null), madeHalf = halfField.get(null);
            fullField.set(null, keptFull);
            halfField.set(null, keptHalf);
            if (madeFull != null && madeFull != keptFull) ((Bitmap) madeFull).recycle();
            if (madeHalf != null && madeHalf != keptHalf) ((Bitmap) madeHalf).recycle();
        }
    }

    private void names() {
        check("Center & recenter view".equals(WindowPositionRules.label(WindowPositionRules.CENTER)),
                "988: the Window position name is Center & recenter view");
        check("Center window & recenter view".equals(WindowPositionRules.ACTION_CENTER)
                        && WindowPositionRules.ACTION_CENTER.equals(AppPreferences.ShortcutAction.CENTER_WINDOW.label),
                "988: the action is Center window & recenter view");
        check(!AllSettingsCatalog.DESCRIPTIONS.getOrDefault("Window position", "").contains("and recenter")
                        && AllSettingsCatalog.DESCRIPTIONS.get("Window position").contains("center & recenter view"),
                "988: All settings describes Window position with the new name");
        boolean position = false, action = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            String words = String.valueOf(entry.keywords());
            position |= "Window position".equals(entry.title()) && words.contains("& recenter all") && words.contains(" and ");
            action |= WindowPositionRules.ACTION_CENTER.equals(entry.title()) && words.contains(" and ");
        }
        check(position && action, "988: searching with \"and\" or \"&\" still finds both");
    }

    private void list(Context context, File folder) throws Exception {
        live.add(new DisplayModePanel.WindowTarget(25, 201, "example.calendar", "example.calendar/.Main",
                "Calendar and Reminders", 1440, 1080, true, false));
        live.add(new DisplayModePanel.WindowTarget(26, 202, "example.files", "example.files/.Main", "Files", 1440, 1080, true, false));
        live.add(new DisplayModePanel.WindowTarget(27, 203, "example.notes", "example.notes/.Main", "Notes", 1440, 1080, true, false));
        known.put(201, WindowPositionRules.CENTER);
        known.put(202, WindowPositionRules.BOTTOM_CENTER);
        for (int[] size : new int[][]{{1920, 1080}, {1440, 1080}, {810, 1080}}) {
            DisplayModePanel panel = new DisplayModePanel(context, host(), backend());
            try {
                panel.setNativePointerView(new View(context));
                Display.Mode m90 = Window979Fixture.mode(2, 1920, 1080, 90f);
                Window979Fixture.set(panel, "capabilities", new DisplayModePanel.DisplayCapabilities(42,
                        "XREAL One Pro", m90, new Display.Mode[]{m90}, true, true));
                Window979Fixture.set(panel, "pendingCapabilities", null);
                Window979Fixture.reset(panel, 0);
                @SuppressWarnings("unchecked")
                List<DisplayModePanel.WindowTarget> windows = (List<DisplayModePanel.WindowTarget>) Window979Fixture.field(panel, "windows");
                windows.clear();
                windows.addAll(live);
                invoke(panel, "openTargetPicker", new Class[]{});
                float s = PopupSizing.controls(size[0], size[1]);
                float left = (size[0] - 760f * s) / 2f, top = (size[1] - PopupControlLayout.MAX_CARD_HEIGHT * s) / 2f;
                RectF shade = (RectF) invoke(panel, "targetPickerShade",
                        new Class[]{float.class, float.class, float.class, float.class}, left, 760f * s, top, s);
                RectF item = (RectF) invoke(panel, "targetPickerRow", new Class[]{RectF.class, int.class, float.class}, shade, 0, s);
                RectF pos = (RectF) invoke(panel, "listPositionRect", new Class[]{RectF.class, float.class}, item, s);
                String label = WindowPositionRules.label(WindowPositionRules.CENTER);
                check(Math.abs(pos.width() - 227f * s) < .5f, "988: the Position box is 227 wide at " + size[0]);
                check(label.equals(invoke(panel, "fitLabel", new Class[]{String.class, float.class, float.class},
                        label, pos.width() - 46f * s, DisplayModePanel.POSITION_TEXT * s)), "988: Center & recenter view shows whole at " + size[0]);
                // 991: the shape dropdown and AI 3D button are narrower than the three shape buttons were.
                float nameRoom = DisplayModePanel.LIST_POSITION_LEFT - 10f - DisplayModePanel.LIST_SHAPE_WIDTH
                        - DisplayModePanel.LIST_CONTROL_GAP - DisplayModePanel.LIST_AI3D_WIDTH - 70f;
                check(nameRoom >= 184f - .01f, "988: app names get at least 184 units (168 before), now " + nameRoom);
                Bitmap image = Window979Fixture.draw(panel, size[0], size[1]).copy(Bitmap.Config.ARGB_8888, false);
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(folder, "list-" + size[0] + ".png"))) {
                    if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("PNG");
                }
                image.recycle();
            } finally {
                panel.destroy();
            }
        }
    }

    /**
     * 988, run once with "-e fixture backdrop988make" while the 3840 x 2160 PNG is still the shipped picture: writes
     * the full picture and the app's own 1920 x 1080 copy (ToolkitStarfield's createScaledBitmap, the same call) as
     * lossless WebP, then decodes both back and requires every pixel to match. The pixel digests go in digests.txt.
     */
    static String makeBackdrop(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        File folder = new File(context.getExternalFilesDir(null), "backdrop988");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No folder");
        android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inScaled = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        int id = context.getResources().getIdentifier("toolkit_starfield", "drawable", context.getPackageName());
        Bitmap full = android.graphics.BitmapFactory.decodeResource(context.getResources(), id, options);
        if (full == null || full.getWidth() != 3840 || full.getHeight() != 2160 || full.hasAlpha() && !opaque(full))
            throw new AssertionError("The shipped picture isn't an opaque 3840 x 2160");
        Bitmap half = Bitmap.createScaledBitmap(full, full.getWidth() / 2, full.getHeight() / 2, true);
        StringBuilder digests = new StringBuilder();
        for (Object[] item : new Object[][]{{"toolkit_starfield.webp", full}, {"toolkit_starfield_half.webp", half}}) {
            File file = new File(folder, (String) item[0]);
            Bitmap source = (Bitmap) item[1];
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                if (!source.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out)) throw new AssertionError("WebP " + file);
            }
            Bitmap back = android.graphics.BitmapFactory.decodeFile(file.getPath(), options);
            String expected = pixelDigest(source), got = pixelDigest(back);
            if (!expected.equals(got)) throw new AssertionError(item[0] + " isn't lossless: " + expected + " vs " + got);
            digests.append(item[0]).append(' ').append(source.getWidth()).append('x').append(source.getHeight())
                    .append(' ').append(expected).append(' ').append(file.length()).append('\n');
            back.recycle();
        }
        try (java.io.FileWriter out = new java.io.FileWriter(new File(folder, "digests.txt"))) {
            out.write(digests.toString());
        }
        half.recycle();
        full.recycle();
        return digests.toString().trim().replace('\n', ';');
    }

    private static boolean opaque(Bitmap image) {
        int[] row = new int[image.getWidth()];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getPixels(row, 0, image.getWidth(), 0, y, image.getWidth(), 1);
            for (int c : row) if ((c >>> 24) != 0xff) return false;
        }
        return true;
    }

    /** SHA-256 of a bitmap's ARGB pixels, row by row. */
    static String pixelDigest(Bitmap image) throws Exception {
        java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
        int[] row = new int[image.getWidth()];
        java.nio.ByteBuffer bytes = java.nio.ByteBuffer.allocate(row.length * 4);
        for (int y = 0; y < image.getHeight(); y++) {
            image.getPixels(row, 0, image.getWidth(), 0, y, image.getWidth(), 1);
            bytes.clear();
            bytes.asIntBuffer().put(row);
            sha.update(bytes.array());
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------
    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = DisplayModePanel.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    private void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private DisplayModePanel.Host host() {
        return new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{25, 1920, 1080}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { throw new AssertionError("Native read"); }
            public List<DisplayModePanel.WindowTarget> getAppWindows() { return new ArrayList<>(live); }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return -1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target, int layout) { return true; }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean closeWindow(DisplayModePanel.WindowTarget target) { return true; }
            public boolean moveWindow(DisplayModePanel.WindowTarget target, int rule) { return true; }
            public int lastKnownPosition(DisplayModePanel.WindowTarget target) {
                Integer rule = known.get(target.taskId);
                return rule == null ? WindowPositionRules.DEFAULT : rule;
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
