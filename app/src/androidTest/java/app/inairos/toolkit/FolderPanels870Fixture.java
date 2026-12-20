package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Opens populated folders in the actual drawer, including an identical screenshot setup on the previous APK. */
final class FolderPanels870Fixture {
    private static final String PERSONAL = "Field kit";
    private static final String DESCRIPTION_LABEL = "Show folder descriptions";
    private static final String DESCRIPTION_PREF = DrawerPrefs.SMART_DESCRIPTIONS;
    private static final DrawerSmartFolders.Kind SMART = DrawerSmartFolders.Kind.SMART_HOME;
    private static final Set<String> PERSONAL_APPS = Set.of("com.android.settings", "com.android.chrome");
    private static final String[] KEYS = {DrawerFolders.KEY, DrawerPrefs.SMART_ON, DrawerPrefs.SMART_OVERRIDES,
            DrawerPrefs.SMART_HIDDEN, DrawerPrefs.HIDDEN, DrawerPrefs.CONTENT, DrawerPrefs.LAYOUT, DrawerPrefs.SEARCH_KEYBOARD, DESCRIPTION_PREF};
    private final Instrumentation inst;
    private final Context context;
    private AppDrawerActivity drawer;
    private String personalTag;
    private final Set<String> smartApps = new LinkedHashSet<>();
    private final Map<String, String> labels = new HashMap<>();
    private int checks;

    private FolderPanels870Fixture(Instrumentation inst) { this.inst = inst; context = inst.getTargetContext(); }

    static int run(Instrumentation inst, boolean preview92) throws Exception {
        return run(inst, preview92, false, false);
    }

    static int smart871(Instrumentation inst) throws Exception {
        return run(inst, false, true, false);
    }

    static int glass888(Instrumentation inst) throws Exception {
        return run(inst, false, false, true);
    }

    private static int run(Instrumentation inst, boolean preview92, boolean settings, boolean glass) throws Exception {
        FolderPanels870Fixture test = new FolderPanels870Fixture(inst);
        SharedPreferences store = test.context.getSharedPreferences(DrawerPrefs.STORE, 0);
        SharedPreferences journal = test.context.getSharedPreferences("folder_panels_test_restore", Context.MODE_PRIVATE);
        restore(store, journal);
        SharedPreferences.Editor backup = journal.edit().clear();
        Map<String, ?> before = store.getAll();
        for (String key : KEYS) put(backup, key, before.get(key));
        if (!backup.putBoolean("ready", true).commit()) throw new AssertionError("Save original drawer settings before altering them");
        try {
            test.seed(store);
            test.startDrawer();
            if (glass) test.checkGlassWindows();
            else if (settings) test.checkDescriptions(store);
            else test.runChecks(preview92);
        } finally {
            try {
                if (test.drawer != null && !test.drawer.isFinishing()) test.onMain(test.drawer::finish);
                inst.waitForIdleSync();
            } finally { restore(store, journal); }
        }
        return test.checks;
    }

    private static void restore(SharedPreferences store, SharedPreferences journal) {
        if (!journal.getBoolean("ready", false)) return;
        Map<String, ?> before = journal.getAll();
        SharedPreferences.Editor editor = store.edit();
        for (String key : KEYS) put(editor, key, before.get(key));
        if (!editor.commit()) throw new AssertionError("Restore the original drawer settings");
        Map<String, ?> actual = store.getAll();
        for (String key : KEYS) if (!java.util.Objects.equals(before.get(key), actual.get(key)))
            throw new AssertionError("Restore the original value of " + key);
        if (!journal.edit().clear().commit()) throw new AssertionError("Clear the completed drawer recovery journal");
    }

    private static void put(SharedPreferences.Editor editor, String key, Object value) {
        if (value == null) editor.remove(key);
        else if (value instanceof Set<?> set) {
            Set<String> copy = new HashSet<>();
            for (Object item : set) copy.add((String) item);
            editor.putStringSet(key, copy);
        } else if (value instanceof Integer n) editor.putInt(key, n);
        else if (value instanceof Boolean b) editor.putBoolean(key, b);
        else if (value instanceof String s) editor.putString(key, s);
        else throw new AssertionError("Unexpected drawer preference type for " + key);
    }

    private void seed(SharedPreferences store) {
        check(store.edit().putBoolean(DrawerPrefs.SMART_ON, true).remove(DrawerPrefs.SMART_HIDDEN).remove(DrawerPrefs.HIDDEN).remove(DESCRIPTION_PREF)
                .putInt(DrawerPrefs.CONTENT, DrawerPrefs.CONTENT_FOLDERS).putInt(DrawerPrefs.LAYOUT, DrawerPrefs.LAYOUT_GRID)
                .putInt(DrawerPrefs.SEARCH_KEYBOARD, DrawerPrefs.KEYBOARD_SYSTEM_ONLY).commit(), "Set isolated drawer preferences");
        List<DrawerFolders.Folder> folders = DrawerFolders.createWith(List.of(), PERSONAL, PERSONAL_APPS);
        check(DrawerFolders.save(context, folders), "Seed the two-app personal folder");
        personalTag = "app-drawer-folder:" + folders.get(0).id();
        Map<String, String> overrides = new HashMap<>();
        smartApps.addAll(PERSONAL_APPS);
        for (LauncherAppPicker.App app : LauncherAppPicker.installedLaunchers(context.getPackageManager(), 0)) {
            String pkg = app.packageName();
            if (smartApps.size() < 6 && !pkg.equals(context.getPackageName())) smartApps.add(pkg);
            overrides.put(pkg, smartApps.contains(pkg) ? SMART.id : DrawerSmartFolders.NONE);
        }
        check(DrawerPrefs.saveSmartOverrides(context, overrides), "Assign a populated Smart folder");
    }

    private void startDrawer() {
        inst.setInTouchMode(true);
        drawer = (AppDrawerActivity) inst.startActivitySync(new Intent(context, AppDrawerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String smartTag = "app-drawer-smart:" + SMART.id;
        long expires = SystemClock.uptimeMillis() + 8000;
        while ((tag(smartTag) == null || tag(personalTag) == null) && SystemClock.uptimeMillis() < expires) settle();
        Set<String> listed = new HashSet<>();
        onMain(() -> { for (LauncherAppPicker.App app : drawer.appsForTest()) {
            listed.add(app.packageName());
            labels.put(app.packageName(), drawer.nameOf(app));
        } });
        smartApps.retainAll(listed);
        check(listed.containsAll(PERSONAL_APPS) && smartApps.size() >= 3, "Real launcher apps available for both folders");
    }

    private void runChecks(boolean preview92) throws Exception {
        String smartTag = "app-drawer-smart:" + SMART.id;
        // Capture both revisions before asserting any new styling.
        shot("folder870-plus");
        open(personalTag);
        shot("folder870-personal");
        if (preview92) previewPersonalFill();
        close();
        open(smartTag); shot("folder870-smart"); close();
        open(personalTag); panel(PERSONAL, PERSONAL_APPS, false); close();
        open(smartTag); panel(SMART.title, smartApps, true); close();
        String recentTag = "app-drawer-smart:" + DrawerSmartFolders.Kind.RECENT.id;
        if (tag(recentTag) != null) {
            open(recentTag);
            TextView note = tag("app-drawer-smart-note");
            check(note != null && words(note).equals(DrawerSmartFolders.Kind.RECENT.description + "."),
                    "Recently installed describes only the date range");
            shot("folder870-recent");
            click(tag("app-drawer-folder-more"));
            check(tag(DrawerMenu.TAG) != null && menuRow(tag(DrawerMenu.TAG), "Choose apps...") == null,
                    "Recently installed has no manual picker");
            onMain(drawer::closeNavigationMenus);
            settle();
            close();
        }
        plus();
    }

    private void checkGlassWindows() throws Exception {
        for (String folderTag : new String[]{personalTag, "app-drawer-smart:" + SMART.id}) {
            boolean smart = !personalTag.equals(folderTag);
            open(folderTag);
            View card = tag("app-drawer-folder-card");
            check(card.getBackground() instanceof GradientDrawable fill && fill.getColor() != null
                            && fill.getColor().getDefaultColor() == GlassSurface.PAGE_FILL,
                    "Folder windows use the All settings glass surface");
            View strip = tag("app-drawer-folder-strip");
            check(strip != null && strip.getWidth() == card.getWidth() && card.getClipToOutline()
                            && strip.getBackground() instanceof android.graphics.drawable.ColorDrawable color
                            && color.getColor() == AllSettingsActivity.STRIP_FILL,
                    "The All settings title strip spans the rounded folder card");
            View more = tag("app-drawer-folder-more"), close = tag("app-drawer-folder-close");
            check(more.getBackground() == null && close.getBackground() == null
                            && more.isFocusable() && close.isFocusable() && more.isClickable() && close.isClickable(),
                    "Folder actions are bare icons with accessible hit targets");
            onMain(() -> {
                ImageView dots = (ImageView) more;
                TextView cross = (TextView) close;
                more.setHovered(true);
                close.setHovered(true);
                check(dots.getImageTintList().getColorForState(more.getDrawableState(), Color.TRANSPARENT) == PodUi.CYAN
                                && cross.getCurrentTextColor() == PodUi.CYAN,
                        "Folder action glyphs highlight cyan on hover");
                more.setHovered(false);
                close.setHovered(false);
            });
            check(smart != dividerHidden(), "The folder divider is visible only below a description");
            TextView title = tag("app-drawer-folder-title"), count = tag("app-drawer-folder-count");
            int countExpected = smart ? smartApps.size() : PERSONAL_APPS.size();
            check((smart ? SMART.title : PERSONAL).equals(words(title)) && title.getLayout().getEllipsisCount(0) == 0
                            && (countExpected + " apps").contentEquals(count.getContentDescription()),
                    "Folder identity and app count fit before the actions");
            int overlay = ((android.graphics.drawable.ColorDrawable) tag(AppDrawerActivity.FOLDER_PANEL_TAG).getBackground()).getColor();
            int brightestBody = androidx.core.graphics.ColorUtils.compositeColors(GlassSurface.PAGE_FILL,
                    androidx.core.graphics.ColorUtils.compositeColors(overlay, Color.WHITE));
            check(androidx.core.graphics.ColorUtils.calculateContrast(PodUi.SECONDARY, brightestBody) >= 4.5,
                    "Secondary text remains readable over a bright drawer background");
            shot("folder888", smart ? "smart-folder-glass" : "personal-folder-glass");
            close();
        }
    }

    private void checkDescriptions(SharedPreferences store) throws Exception {
        open(personalTag);
        int personalHeight = tag("app-drawer-folder-card").getHeight();
        check(dividerHidden(), "Personal folders have no description divider");
        close();
        String category = "app-drawer-smart:" + SMART.id;
        open(category);
        TextView note = tag("app-drawer-smart-note");
        check(note != null && note.isShown() && note.getHeight() > 0 && startsManualHintLine(note),
                "The default category description and its manual hint are visible");
        int originalOffset = dividerOffset(), originalHeight = tag("app-drawer-folder-card").getHeight();
        int noteHeight = note.getHeight();
        shot("871", "smart-descriptions-on");
        openSmartSettings();
        TextView toggle = menuRow(tag(DrawerMenu.TAG), DESCRIPTION_LABEL);
        check(toggle != null, "Smart folder settings offer Show folder descriptions");
        check(announces(toggle, true) && !store.contains(DESCRIPTION_PREF),
                "With no stored preference, folder descriptions are enabled");
        shot("871", "smart-settings");
        click(toggle);
        check(announces(menuRow(tag(DrawerMenu.TAG), DESCRIPTION_LABEL), false) && !store.getBoolean(DESCRIPTION_PREF, true),
                "The menu keeps the new off setting");
        check(PopupPolishInstrumentation.portableBoolean(context, DrawerPrefs.STORE, DESCRIPTION_PREF, false),
                "The disabled folder descriptions round-trip through portable settings");
        dismissMenu();
        check(tag(AppDrawerActivity.FOLDER_PANEL_TAG) != null && noteHidden() && dividerHidden()
                        && originalHeight - tag("app-drawer-folder-card").getHeight() >= noteHeight,
                "The already-open category folder reclaims the description and divider height");
        check(words((TextView) tag("app-drawer-folder-title")).equals(SMART.title)
                        && tag("app-drawer-folder-identity").isShown() && tag("app-drawer-folder-count").isShown(),
                "The folder keeps its badge, name and app count");
        shot("871", "smart-descriptions-off");
        close();
        String recent = "app-drawer-smart:" + DrawerSmartFolders.Kind.RECENT.id;
        check(tag(recent) != null, "The emulator has a recently installed launcher to exercise its date note");
        open(recent);
        check(noteHidden() && dividerHidden(), "Recently installed hides its date description and divider too");
        close();
        open(personalTag);
        check(noteHidden() && dividerHidden() && tag("app-drawer-folder-card").getHeight() == personalHeight,
                "Personal folders retain their original size and layout");
        close();
        reopenDrawer();
        openMainSmartSettings();
        check(announces(menuRow(tag(DrawerMenu.TAG), DESCRIPTION_LABEL), false),
                "The drawer's main Smart folders menu remembers the disabled descriptions");
        dismissMenu();
        open(category);
        check(noteHidden() && dividerHidden(), "Description and divider visibility persist after the drawer is reopened");
        openSmartSettings();
        click(menuRow(tag(DrawerMenu.TAG), DESCRIPTION_LABEL));
        dismissMenu();
        note = tag("app-drawer-smart-note");
        check(note != null && note.isShown() && !dividerHidden() && startsManualHintLine(note) && dividerOffset() == originalOffset,
                "Re-enabling descriptions restores the current folder's text and spacing");
        close();
        open(recent);
        TextView recentNote = tag("app-drawer-smart-note");
        check(recentNote != null && recentNote.isShown() && words(recentNote).equals(DrawerSmartFolders.Kind.RECENT.description + "."),
                "Recently installed restores only its date note");
        close();
        reopenDrawer();
        openMainSmartSettings();
        check(store.getBoolean(DESCRIPTION_PREF, false) && announces(menuRow(tag(DrawerMenu.TAG), DESCRIPTION_LABEL), true),
                "Explicitly enabled descriptions persist in the main menu on another drawer launch");
        dismissMenu();
        open(category);
        check(!noteHidden() && startsManualHintLine(tag("app-drawer-smart-note")),
                "The reopened category displays the saved enabled description");
        close();
    }

    private void reopenDrawer() {
        onMain(drawer::finish);
        inst.waitForIdleSync();
        startDrawer();
    }
    private void openMainSmartSettings() {
        click(tag("app-drawer-menu-button"));
        click(menuRow(tag(DrawerMenu.TAG), "Smart folders"));
    }

    private void openSmartSettings() {
        click(tag("app-drawer-folder-more"));
        click(menuRow(tag(DrawerMenu.TAG), "Smart folder settings..."));
    }

    private void dismissMenu() {
        onMain(drawer::closeNavigationMenus);
        settle();
    }

    private static boolean announces(TextView row, boolean enabled) {
        return row != null && (DESCRIPTION_LABEL + (enabled ? ", on" : ", off")).contentEquals(row.getContentDescription());
    }
    private boolean noteHidden() { View note = tag("app-drawer-smart-note"); return note == null || !note.isShown(); }
    private boolean dividerHidden() { View divider = tag("app-drawer-folder-divider"); return divider == null || !divider.isShown(); }
    private int dividerOffset() { return y(tag("app-drawer-folder-divider")) - y(tag("app-drawer-folder-card")); }

    private void previewPersonalFill() throws Exception {
        View card = tag("app-drawer-folder-card");
        check(card != null && card.getBackground() instanceof GradientDrawable, "A personal folder is open for the opacity preview");
        GradientDrawable face = (GradientDrawable) card.getBackground();
        android.content.res.ColorStateList original = face.getColor();
        check(original != null && original.getDefaultColor() == 0xe01c1e22, "Preview starts from the approved 88 percent folder fill");
        int left = card.getPaddingLeft(), top = card.getPaddingTop(), right = card.getPaddingRight(), bottom = card.getPaddingBottom();
        try {
            onMain(() -> face.setColor(0xeb1c1e22));
            shot("folder870-personal-92");
            onMain(() -> {
                card.setBackground(GlassSurface.panel(drawer, 20));
                card.setPadding(left, top, right, bottom);
            });
            shot("folder870-personal-settings-glass");
        } finally {
            onMain(() -> {
                face.setColor(original);
                card.setBackground(face);
                card.setPadding(left, top, right, bottom);
            });
            settle();
        }
    }

    private void panel(String name, Set<String> expectedApps, boolean smart) {
        ViewGroup overlay = tag(AppDrawerActivity.FOLDER_PANEL_TAG);
        ViewGroup card = (ViewGroup) overlay.getChildAt(0);
        String kind = smart ? "Smart" : "Personal";
        check(card.getBackground() instanceof GradientDrawable bg && bg.getColor() != null
                        && bg.getColor().getDefaultColor() == 0xe01c1e22, kind + " folder uses the approved 88 percent charcoal panel fill");
        View identity = card.findViewWithTag("app-drawer-folder-identity");
        TextView title = card.findViewWithTag("app-drawer-folder-title"), count = card.findViewWithTag("app-drawer-folder-count");
        View more = card.findViewWithTag("app-drawer-folder-more"), close = card.findViewWithTag("app-drawer-folder-close");
        check(identity != null && identity.isShown() && title != null && name.equals(words(title)) && count != null
                        && words(count).matches("[·•]?\\s*" + expectedApps.size() + " apps"), kind + " header shows its identity, name and actual app count");
        check(identity instanceof ImageView icon && icon.getDrawable() != null
                        && !icon.isFocusable() && icon.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        && (expectedApps.size() + " apps").contentEquals(count.getContentDescription()),
                kind + " uses its distinct decorative icon and announces the count");
        ImageView headerIcon = (ImageView) identity;
        if (smart) {
            ViewGroup legend = tag("app-drawer-smart-legend");
            ImageView badge = (ImageView) legend.getChildAt(0);
            Bundle bounds = new Bundle();
            bounds.putString("folderBadgeBounds", "header " + bounds(headerIcon) + " legend " + bounds(badge));
            inst.sendStatus(0, bounds);
            check(headerIcon.getBackground() != null && badge.isShown() && badge.getBackground() != null && badge.getWidth() > 0
                            && headerIcon.getWidth() == badge.getWidth() && headerIcon.getHeight() == badge.getHeight()
                            && matchingBadge(headerIcon, badge), "Smart folder header uses the legend's ring-and-sparkle badge");
        } else {
            check(headerIcon.getBackground() == null && headerIcon.getImageTintList() != null
                            && headerIcon.getImageTintList().getDefaultColor() == PodUi.SECONDARY,
                    "Personal folder keeps a plain secondary-color outline");
        }
        check(x(identity) + identity.getWidth() <= x(title) && x(title) + title.getWidth() <= x(count)
                        && x(count) + count.getWidth() <= x(more) && x(more) + more.getWidth() <= x(close)
                        && Math.abs(centerY(identity) - centerY(title)) <= PodUi.dp(drawer, 3)
                        && Math.abs(centerY(title) - centerY(count)) <= PodUi.dp(drawer, 3), kind + " header items fit inline before its controls");
        check(title.getLineCount() == 1 && title.getLayout().getEllipsisCount(0) == 0 && count.getLineCount() == 1
                        && count.getLayout().getEllipsisCount(0) == 0, kind + " fixture title and count remain legible");
        View divider = card.findViewWithTag("app-drawer-folder-divider");
        check(divider != null && divider.isShown() && divider.getHeight() > 0 && divider.getHeight() <= PodUi.dp(drawer, 2),
                kind + " has a visible hairline divider");
        ViewGroup column = (ViewGroup) divider.getParent();
        int at = column.indexOfChild(divider);
        check(at > 0 && at + 1 < column.getChildCount(), kind + " divider separates its header from its app content");
        View above = column.getChildAt(at - 1), below = column.getChildAt(at + 1);
        int upper = y(divider) - y(above) - above.getHeight(), lower = y(below) - y(divider) - divider.getHeight();
        check(Math.abs(upper - PodUi.dp(drawer, 8)) <= 1 && Math.abs(upper - lower) <= 1,
                kind + " divider has balanced vertical spacing (" + upper + ", " + lower + ")");
        TextView note = card.findViewWithTag("app-drawer-smart-note");
        check(smart ? note != null && words(note).equals(SMART.description + ". Fills automatically.\nAdd more in ⋮ → Choose apps.")
                && startsManualHintLine(note)
                && y(note) + note.getHeight() <= y(divider) : note == null,
                kind + " has the appropriate description before its app list");
        List<View> cells = new ArrayList<>();
        LauncherAppPickerInstrumentation.collectCells(card, cells);
        Set<String> rendered = new HashSet<>();
        for (View cell : cells) rendered.add(((String) cell.getTag()).substring("app-drawer-cell:".length()));
        check(expectedApps.equals(rendered) && rendered.size() == cells.size(), kind + " displays exactly its assigned apps");
        if (!smart) {
            ViewGroup grid = (ViewGroup) ((ViewGroup) below).getChildAt(0);
            int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE;
            for (View cell : cells) { left = Math.min(left, x(cell)); right = Math.max(right, x(cell) + cell.getWidth()); }
            check(Math.abs((left + right) - (2 * x(grid) + grid.getWidth())) <= 4
                            && Math.abs(cells.get(0).getWidth() - cells.get(1).getWidth()) <= 1,
                    "Two equal-width personal folder tiles are centered within the grid");
        }
        click(more);
        check(tag(DrawerMenu.TAG) != null && tag(AppDrawerActivity.FOLDER_PANEL_TAG) == overlay, kind + " opens options without losing its panel");
        check(menuRow(tag(DrawerMenu.TAG), "Choose apps...") != null, kind + " offers the manual app picker in its options");
        if (!smart) {
            click(menuRow(tag(DrawerMenu.TAG), "Choose apps..."));
            for (String pkg : List.of("com.android.chrome", "com.android.settings")) {
                click(menuRow(tag(DrawerMenu.TAG), labels.get(pkg)));
                String actual = pkg.equals("com.android.chrome") ? "1 app" : "0 apps";
                check(words(count).matches("[·•]?\\s*" + actual) && actual.contentEquals(count.getContentDescription()),
                        "The open panel updates to " + actual + " when membership changes");
            }
        }
        onMain(drawer::closeNavigationMenus);
        settle();
        if (!smart) {
            List<DrawerFolders.Folder> current = DrawerFolders.load(context);
            String longName = "WWWWWWWWWWWWWWWWWWWWWWWWWWWWWW";
            check(DrawerFolders.save(context, DrawerFolders.rename(current, current.get(0).id(), longName)), "Set a long folder name");
            onMain(drawer::reloadFolders);
            settle();
            check(words(title).equals(longName) && title.getLayout().getEllipsisCount(0) > 0 && count.getLayout().getEllipsisCount(0) == 0,
                    "The long folder name shortens while the count stays visible");
        }
    }

    private static TextView menuRow(View view, String label) {
        if (view instanceof TextView text && text.isClickable() && label.equals(words(text))) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView match = menuRow(group.getChildAt(i), label);
            if (match != null) return match;
        }
        return null;
    }

    private boolean matchingBadge(ImageView header, ImageView legend) {
        boolean[] equal = {false};
        onMain(() -> {
            Bitmap actual = Bitmap.createBitmap(header.getWidth(), header.getHeight(), Bitmap.Config.ARGB_8888);
            Bitmap reference = Bitmap.createBitmap(legend.getWidth(), legend.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                header.draw(new Canvas(actual));
                legend.draw(new Canvas(reference));
                boolean ring = false, sparkle = false, darkFill = false;
                int w = reference.getWidth(), h = reference.getHeight();
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int pixel = reference.getPixel(x, y);
                    boolean cyan = Color.alpha(pixel) > 190 && Color.red(pixel) < 150
                            && Color.green(pixel) > 180 && Color.blue(pixel) > 190;
                    boolean edge = x < 2 || x >= w - 2 || y < 2 || y >= h - 2;
                    ring |= cyan && edge;
                    sparkle |= cyan && x >= w / 3 && x < 2 * w / 3 && y >= h / 3 && y < 2 * h / 3;
                    darkFill |= pixel == Color.rgb(24, 34, 52);
                }
                equal[0] = ring && sparkle && darkFill && actual.sameAs(reference);
            } finally { actual.recycle(); reference.recycle(); }
        });
        return equal[0];
    }

    private static String bounds(View v) { return x(v) + "," + y(v) + " " + v.getWidth() + "x" + v.getHeight(); }

    private void plus() {
        ImageView add = tag("app-drawer-new-folder");
        int idle = (PodUi.CYAN & 0xffffff) | 0xb3000000;
        check(add != null && add.getBackground() == null && add.getImageTintList() != null
                        && add.getImageTintList().getDefaultColor() == idle && "New folder".contentEquals(add.getContentDescription())
                        && add.isClickable() && add.isFocusable(), "The new-folder plus rests at 70% cyan with no border");
        for (int state : new int[]{android.R.attr.state_hovered, android.R.attr.state_focused, android.R.attr.state_pressed})
            check(add.getImageTintList().getColorForState(new int[]{state}, 0) == PodUi.TEXT, "The new-folder plus brightens on interaction");
        onMain(() -> add.setHovered(true));
        check(add.getImageTintList().getColorForState(add.getDrawableState(), 0) == PodUi.TEXT, "Pointer hover brightens the actual plus");
        onMain(() -> add.setHovered(false));
        check(add.getImageTintList().getColorForState(add.getDrawableState(), 0) == idle, "Leaving the plus restores its resting tint");
        click(add);
        View cancel = null;
        for (View window : WindowInspector.getGlobalWindowViews()) {
            if (window.findViewWithTag("app-drawer-folder-name") != null) cancel = window.findViewById(android.R.id.button2);
        }
        check(cancel != null, "The plus opens the folder-naming dialog");
        click(cancel);
        check(DrawerFolders.load(context).size() == 1, "Cancel preserves the personal folder");
    }

    private void shot(String name) throws Exception {
        shot("folder870", name);
    }

    private void shot(String directory, String name) throws Exception {
        settle();
        File dir = new File(context.getExternalFilesDir(null), "audit/" + directory);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new AssertionError("Create the folder screenshot directory");
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        check(image != null, "Capture " + name);
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Write " + name);
        } finally { image.recycle(); }
    }

    private static String words(TextView v) { return v.getText().toString().replace(LastWords.NO_BREAK, ' '); }
    static boolean startsManualHintLine(TextView note) {
        int paragraph = words(note).indexOf("\nAdd more");
        if (paragraph < 0 || note.getLayout() == null) return false;
        int offset = paragraph + 1;
        return note.getLayout().getLineStart(note.getLayout().getLineForOffset(offset)) == offset;
    }
    private static int x(View v) { int[] pos = new int[2]; v.getLocationOnScreen(pos); return pos[0]; }
    private static int y(View v) { int[] pos = new int[2]; v.getLocationOnScreen(pos); return pos[1]; }
    private static int centerY(View v) { return y(v) + v.getHeight() / 2; }
    private <T extends View> T tag(String name) { return drawer.getWindow().getDecorView().findViewWithTag(name); }
    private void open(String cell) { click(tag(cell)); check(tag(AppDrawerActivity.FOLDER_PANEL_TAG) != null, "Open a real drawer folder"); }
    private void close() { click(tag("app-drawer-folder-close")); check(tag(AppDrawerActivity.FOLDER_PANEL_TAG) == null, "Close folder"); }
    private void click(View v) {
        check(v != null && v.isShown() && v.isEnabled() && v.isClickable(), "Folder action is available");
        onMain(v::performClick);
        settle();
    }
    private void onMain(Runnable action) {
        java.util.concurrent.FutureTask<Void> call = new java.util.concurrent.FutureTask<>(action, null);
        inst.runOnMainSync(call);
        try { call.get(); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while using the drawer", e);
        } catch (java.util.concurrent.ExecutionException e) { throw new AssertionError(e.getCause()); }
    }
    private void settle() { inst.waitForIdleSync(); SystemClock.sleep(120); inst.waitForIdleSync(); }
    private void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); checks++; }
}
