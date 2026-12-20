package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * Accessibility &amp; restricted apps sections: Restricted / Not restricted by what Android reports (deny, allow, never
 * set), one list while the modes can't be read, Allow only where Android blocks the app, and none of the old
 * app-store wording. Synthetic apps only; no helper, no Android setting is read or changed.
 */
final class RestrictedSections1080Checks {
    private static final String FILED = "com.example.restricted.filed", STORE = "com.example.restricted.store",
            ADB = "com.example.restricted.adb";

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Object get(Object page, String name) throws Exception {
        return field(RestrictedSettingsActivity.class, name).get(page);
    }

    private static void set(Object page, String name, Object value) throws Exception {
        field(RestrictedSettingsActivity.class, name).set(page, value);
    }

    private static void call(Object page, String name) throws Exception {
        Method m = RestrictedSettingsActivity.class.getDeclaredMethod(name);
        m.setAccessible(true);
        m.invoke(page);
    }

    private static Object row(Object page, String pkg) throws Exception {
        for (Object row : (List<?>) get(page, "rows")) {
            RestrictedSettingsActivity.App app = (RestrictedSettingsActivity.App) field(row.getClass(), "app").get(row);
            if (pkg.equals(app.packageName)) return row;
        }
        throw new AssertionError("No row for " + pkg);
    }

    private static boolean shown(Object view) { return ((View) view).getVisibility() == View.VISIBLE; }
    /** Shown text with ReadingText's no-break space before the last word made an ordinary space. */
    private static String text(Object view) { return ((TextView) view).getText().toString().replace(' ', ' '); }

    private static boolean anyText(View view, String needle) {
        if (view instanceof TextView t && text(t).contains(needle)) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (anyText(group.getChildAt(i), needle)) return true;
        return false;
    }

    static String run(Instrumentation test) throws Exception {
        Activity page = test.startActivitySync(new Intent(test.getTargetContext(), RestrictedSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            long end = SystemClock.uptimeMillis() + 8000;
            while (!onMain(test, () -> (Boolean) get(page, "appsLoaded")) && SystemClock.uptimeMillis() < end) SystemClock.sleep(50);
            require(onMain(test, () -> (Boolean) get(page, "appsLoaded")), "The app list never loaded");
            onMain(test, () -> {
                @SuppressWarnings("unchecked") List<RestrictedSettingsActivity.App> apps = (List<RestrictedSettingsActivity.App>) get(page, "apps");
                apps.clear();
                RestrictedSettingsActivity.App filed = new RestrictedSettingsActivity.App(FILED, "Filed app", "Installed from a file", null);
                filed.services.add(new RestrictedSettingsActivity.Service(FILED + "/" + FILED + ".Reader", "Reader", false));
                RestrictedSettingsActivity.App store = new RestrictedSettingsActivity.App(STORE, "Store app", "From Google Play Store",
                        "com.android.vending");
                store.services.add(new RestrictedSettingsActivity.Service(STORE + "/" + STORE + ".Helper", "Helper", false));
                RestrictedSettingsActivity.App adb = new RestrictedSettingsActivity.App(ADB, "Adb app",
                        RestrictedSettingsActivity.NO_INSTALLER, null);
                adb.services.add(new RestrictedSettingsActivity.Service(ADB + "/" + ADB + ".Listener", "Listener", true));
                apps.add(filed); apps.add(store); apps.add(adb);
                @SuppressWarnings("unchecked") Map<String, String> modes = (Map<String, String>) get(page, "modes");
                modes.clear();
                modes.put(FILED, RestrictedSettingsCommand.DENY);
                modes.put(STORE, RestrictedSettingsCommand.ALLOW);  // ADB: never set ("default")
                set(page, "modesKnown", true);
                set(page, "statesKnown", true);
                set(page, "appsFailed", false);
                call(page, "renderApps");
                return null;
            });
            test.waitForIdleSync();
            onMain(test, () -> {
                ViewGroup restrictedHost = (ViewGroup) get(page, "restrictedHost"), openHost = (ViewGroup) get(page, "openHost");
                require(restrictedHost.getChildCount() == 1 && openHost.getChildCount() == 2,
                        "Deny goes to Restricted; allow and never set go to Not restricted");
                require(restrictedHost.getChildAt(0) == row(page, FILED), "The file install is the restricted one");
                require("Restricted · 1".equals(text(get(page, "restrictedHeading"))) && shown(get(page, "restrictedHeading")),
                        "Restricted heading: " + text(get(page, "restrictedHeading")));
                require("Not restricted · 2".equals(text(get(page, "openHeading"))) && shown(get(page, "openHeading")),
                        "Not restricted heading: " + text(get(page, "openHeading")));
                require(shown(get(page, "restrictedNote")) && RestrictedSettingsActivity.RESTRICTED_NOTE.equals(text(get(page, "restrictedNote"))),
                        "Restricted note");
                Object filed = row(page, FILED), store = row(page, STORE), adb = row(page, ADB);
                require(shown(field(filed.getClass(), "allow").get(filed)), "Allow on the restricted app");
                require(!shown(field(store.getClass(), "allow").get(store)) && !shown(field(adb.getClass(), "allow").get(adb)),
                        "No Allow where Android doesn't block the app");
                require("Restricted by Android".equals(text(field(filed.getClass(), "status").get(filed)))
                        && "Restricted settings allowed".equals(text(field(store.getClass(), "status").get(store)))
                        && "Not restricted".equals(text(field(adb.getClass(), "status").get(adb))), "Row status text");
                // Android restricts by how an app was installed, so an allowed app from a store can be restricted again.
                require(shown(field(store.getClass(), "restrict").get(store)), "Restrict again for an allowed app from a store");
                require(!shown(field(filed.getClass(), "restrict").get(filed)) && !shown(field(adb.getClass(), "restrict").get(adb)),
                        "Restrict again only where Android reports allow");
                // A restricted app's services turn on only after Allow (its switches can still turn them off).
                Object allowFirst = field(filed.getClass(), "allowFirst").get(filed);
                require(shown(allowFirst) && RestrictedSettingsActivity.ALLOW_FIRST.equals(text(allowFirst)), "Allow first under the restricted app");
                require(!shown(field(store.getClass(), "allowFirst").get(store)) && !shown(field(adb.getClass(), "allowFirst").get(adb)),
                        "No Allow first where Android doesn't restrict");
                require(!RestrictedSettingsActivity.switchUsable(true, true, false, false, true)
                        && RestrictedSettingsActivity.switchUsable(true, true, false, true, true)
                        && RestrictedSettingsActivity.switchUsable(true, true, false, false, false)
                        && !RestrictedSettingsActivity.switchUsable(false, true, false, false, false)
                        && !RestrictedSettingsActivity.switchUsable(true, true, true, true, false), "A restricted app's switch only turns off");
                // Allow only from deny / ignore, Restrict again only from allow (a mode changed meanwhile isn't overwritten).
                for (String[] c : new String[][]{{"deny", "allow", "true"}, {"ignore", "allow", "true"}, {"default", "allow", "false"},
                        {"allow", "allow", "false"}, {"allow", "deny", "true"}, {"default", "deny", "false"}, {"deny", "deny", "false"},
                        {"ignore", "deny", "false"}})
                    require(RestrictedSettingsCommand.changeable(c[0], c[1]) == Boolean.parseBoolean(c[2]), "changeable " + c[0] + " to " + c[1]);
                View decor = page.getWindow().getDecorView();
                for (String old : new String[]{"From an app store", "Installed from files", "never restricts", "may refuse"})
                    require(!anyText(decor, old), "Old wording still shown: " + old);
                return null;
            });
            picture(test, page, "sections");
            onMain(test, () -> {
                set(page, "filterIndex", 2);  // Needs Allow
                call(page, "refresh");
                require(shown(row(page, FILED)) && !shown(row(page, STORE)) && !shown(row(page, ADB)),
                        "Needs Allow shows only the restricted app");
                require(!shown(get(page, "openHeading")), "Empty Not restricted section hidden under Needs Allow");
                set(page, "filterIndex", 0);
                set(page, "modesKnown", false);  // Shizuku / Root not available: one list
                call(page, "renderApps");
                ViewGroup restrictedHost = (ViewGroup) get(page, "restrictedHost"), openHost = (ViewGroup) get(page, "openHost");
                require(restrictedHost.getChildCount() == 3 && openHost.getChildCount() == 0, "One list while modes are unknown");
                require("Apps · 3".equals(text(get(page, "restrictedHeading"))), "One list heading: " + text(get(page, "restrictedHeading")));
                require(!shown(get(page, "openHeading")) && !shown(get(page, "restrictedNote")), "No sections or note while unknown");
                for (String pkg : new String[]{FILED, STORE, ADB}) {
                    Object r = row(page, pkg);
                    require(!shown(field(r.getClass(), "allow").get(r)), "No Allow while modes are unknown");
                }
                return null;
            });
            picture(test, page, "unknown");
            List<String> found = SettingsSearch.search("not restricted").stream().map(SettingsSearch.Entry::title).toList();
            require(found.contains(RestrictedSettingsActivity.TITLE), "Main search finds the page for not restricted");
            return "Restricted / Not restricted by Android's mode, one list when unknown, Allow only when restricted, "
                    + "Allow first before turning on, Restrict again for any allowed app, no overwrite of a changed mode, old wording gone";
        } finally {
            onMain(test, () -> { page.finish(); return null; });
            test.waitForIdleSync();
        }
    }

    private static void picture(Instrumentation test, Activity activity, String name) throws Exception {
        View decor = activity.getWindow().getDecorView();
        java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
        onMain(test, () -> { decor.getViewTreeObserver().registerFrameCommitCallback(drawn::countDown); decor.invalidate(); return null; });
        require(drawn.await(4, java.util.concurrent.TimeUnit.SECONDS), "Preview frame was not drawn");
        Bitmap image = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        java.util.concurrent.CompletableFuture<Integer> copied = new java.util.concurrent.CompletableFuture<>();
        android.view.PixelCopy.request(activity.getWindow(), image, copied::complete,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        require(copied.get(4, java.util.concurrent.TimeUnit.SECONDS) == android.view.PixelCopy.SUCCESS, "Preview window copy failed");
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/restricted1080");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        } finally {
            image.recycle();
        }
    }
}
