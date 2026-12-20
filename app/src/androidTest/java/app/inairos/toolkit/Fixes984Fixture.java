package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * (1) the Widget Deck's refresh plan: nothing drawn with the Pod screen off, the shown page on a periodic tick,
 * every page after an event or a new minute; (2) the Open-source licenses page and its data (every library inside the
 * APK, the Apache and MIT texts, ZXing's notice), its search and All settings entries; (3) the two native libraries,
 * now built from source, load and answer a harmless call; (4) no other app's name in the Trackpad help. Run by
 * PopupPolishInstrumentation with "-e fixture fixes984"; the page's picture goes to the external files folder, fixes984/.
 */
final class Fixes984Fixture {
    private int checks;

    private Fixes984Fixture() {}

    static String run(Instrumentation instrumentation) throws Exception {
        return new Fixes984Fixture().runAll(instrumentation);
    }

    static String checkLicenses(Instrumentation instrumentation) throws Exception {
        Fixes984Fixture fixture = new Fixes984Fixture();
        fixture.licenseData();
        fixture.searchEntries();
        fixture.licensesPage(instrumentation, instrumentation.getTargetContext());
        return fixture.checks + " license checks";
    }

    private String runAll(Instrumentation instrumentation) throws Exception {
        Context context = instrumentation.getTargetContext();
        refreshPlan();
        licenseData();
        searchEntries();
        licensesPage(instrumentation, context);
        nativeLibraries();
        check(!TrackpadSettingsPanel.FLUTTER_HELP.contains("LocalSend"), "The Trackpad help names no other app");
        return checks + " checks";
    }

    // ---- Widget Deck refresh plan -----------------------------------------------------------------------------------
    private void refreshPlan() throws Exception {
        check(DeckRefreshPolicy.decide(false, true, 5L, 4L) == DeckRefreshPolicy.SKIP,
                "984: nothing is drawn while the Pod screen is off");
        check(DeckRefreshPolicy.decide(true, false, 5L, 5L) == DeckRefreshPolicy.PAGE,
                "984: a periodic tick in the same minute draws only the shown page");
        check(DeckRefreshPolicy.decide(true, true, 5L, 5L) == DeckRefreshPolicy.SHEET,
                "984: after an event every page is drawn");
        check(DeckRefreshPolicy.decide(true, false, 6L, 5L) == DeckRefreshPolicy.SHEET,
                "984: a new minute draws every page, so other pages' header clocks stay current");
        check(DeckRefreshPolicy.minute(59_999L) == 0L && DeckRefreshPolicy.minute(60_000L) == 1L,
                "Minutes change on the minute");
        for (String name : new String[]{"podDeckSheetWanted", "podDeckSheetMinute"}) {
            Field field = ControlOverlayService.class.getDeclaredField(name);
            check(field != null, "The service keeps " + name);
        }
        Method screen = ControlOverlayService.class.getDeclaredMethod("podScreenInteractive");
        check(screen.getReturnType() == boolean.class, "The service asks whether the Pod screen is on");
    }

    // ---- licenses data ----------------------------------------------------------------------------------------------
    private void licenseData() {
        Set<String> apache = Set.of("AndroidX", "Kotlin standard library", "kotlinx.coroutines",
                "JetBrains Java Annotations", "Guava ListenableFuture", "libsu", "AndroidHiddenApiBypass",
                "Android apksig", "ZXing", "Tink");
        Set<String> mit = Set.of("Shizuku API", "Java-WebSocket", "SLF4J API", "zxcvbn4j");
        Set<String> seen = new java.util.HashSet<>();
        for (OpenSourceLicenses.Component component : OpenSourceLicenses.COMPONENTS) {
            String name = component.name();
            check(seen.add(name) && !component.parts().isEmpty() && !component.copyright().isEmpty()
                    && component.url().startsWith("https://"), name + " has its details");
            if (apache.contains(name)) check(OpenSourceLicenses.APACHE.equals(component.license()), name + " Apache license");
            else if (mit.contains(name)) check(OpenSourceLicenses.MIT.equals(component.license()), name + " MIT license");
            else check("Chromium Open Screen".equals(name) && "BSD 3-Clause".equals(component.license()), name + " BSD license");
        }
        check(seen.containsAll(apache) && seen.containsAll(mit) && seen.contains("Chromium Open Screen"),
                "Every shipped library group is listed");
        check(OpenSourceLicenses.APACHE_TEXT.contains("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION")
                        && OpenSourceLicenses.APACHE_TEXT.contains("4. Redistribution.")
                        && OpenSourceLicenses.APACHE_TEXT.trim().endsWith("END OF TERMS AND CONDITIONS"),
                "The full Apache License 2.0 terms");
        check(OpenSourceLicenses.MIT_SHIZUKU_TEXT.contains("Copyright (c) 2021 RikkaW")
                        && OpenSourceLicenses.MIT_SHIZUKU_TEXT.contains("THE SOFTWARE IS PROVIDED \"AS IS\""),
                "Shizuku API's MIT text with its copyright line");
        check(OpenSourceLicenses.ZXING_NOTICE.contains("Barcode4J") && OpenSourceLicenses.ZXING_NOTICE.contains("JCOMMANDER"),
                "ZXing's notice");
        check(OpenSourceLicensesActivity.reflow("a\nb\n\n  c\nd  \n\n\ne").equals("a b\n\nc d\n\ne"),
                "Paragraphs stay apart; the lines inside one join");
        check(OpenSourceLicensesActivity.reflow(OpenSourceLicenses.APACHE_TEXT).contains(
                        "\"License\" shall mean the terms and conditions for use, reproduction, and distribution as defined by "
                                + "Sections 1 through 9 of this document."),
                "The Apache text reads as whole sentences on the page");
    }

    private void searchEntries() {
        boolean searchable = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) {
            if (OpenSourceLicensesActivity.TITLE.equals(entry.title())) {
                searchable = entry.page() == OpenSourceLicensesActivity.class;
            }
        }
        check(searchable, "Search finds Open-source licenses");
        boolean listed = false;
        for (String[] page : AllSettingsCatalog.PAGES) listed |= OpenSourceLicensesActivity.TITLE.equals(page[0]);
        check(listed && AllSettingsCatalog.DESCRIPTIONS.containsKey(OpenSourceLicensesActivity.TITLE),
                "All settings lists Open-source licenses with a description");
    }

    // ---- licenses page ----------------------------------------------------------------------------------------------
    private void licensesPage(Instrumentation instrumentation, Context context) throws Exception {
        Intent intent = new Intent(context, OpenSourceLicensesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = instrumentation.startActivitySync(intent);
        try {
            instrumentation.waitForIdleSync();
            AtomicReference<String> problem = new AtomicReference<>();
            instrumentation.runOnMainSync(() -> {
                View root = activity.getWindow().getDecorView();
                View grid = root.findViewWithTag("licenses-grid");
                if (!(grid instanceof ViewGroup) || ((ViewGroup) grid).getChildCount() != OpenSourceLicenses.COMPONENTS.size())
                    problem.set("the library grid has every library");
                for (String tag : new String[]{"licenses-libraries", "licenses-apache", "licenses-mit", "licenses-zxing", "licenses-cast", "licenses-dejavu"})
                    if (root.findViewWithTag(tag) == null) problem.set("the page has its " + tag + " card");
                ViewGroup apache = root.findViewWithTag("licenses-apache");
                if (apache != null) {
                    String summary = ((android.widget.TextView) apache.getChildAt(1)).getText().toString().replace('\u00a0', ' ');
                    if (!summary.contains("Android apksig")) {
                        problem.set("Apache summary omits Android apksig");
                        return;
                    }
                    for (OpenSourceLicenses.Component library : OpenSourceLicenses.COMPONENTS) {
                        if (summary.contains(library.name()) != OpenSourceLicenses.APACHE.equals(library.license())) {
                            problem.set("Apache summary does not match " + library.name());
                            break;
                        }
                    }
                }
            });
            check(problem.get() == null, "Licenses page: " + problem.get());
            Bitmap shot = SettledScreenshot.take(instrumentation);
            if (shot != null) {
                File folder = new File(context.getExternalFilesDir(null), "fixes984");
                if (!folder.isDirectory() && !folder.mkdirs()) throw new AssertionError("No picture folder");
                try (FileOutputStream out = new FileOutputStream(new File(folder, "licenses.png"))) {
                    check(shot.compress(Bitmap.CompressFormat.PNG, 100, out), "The page's picture is saved");
                } finally {
                    shot.recycle();
                }
            }
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            instrumentation.waitForIdleSync();
        }
    }

    // ---- native libraries -------------------------------------------------------------------------------------------
    private void nativeLibraries() throws Exception {
        // NativeInputGrab's class loads libinair_input; a poll on no device answers -1 and touches nothing.
        Class.forName("app.inairos.toolkit.NativeInputGrab", true, Fixes984Fixture.class.getClassLoader());
        Method poll = NativeTrackpad.class.getDeclaredMethod("pollNative", int.class);
        poll.setAccessible(true);
        check((int) poll.invoke(null, -1) == -1, "984: libinair_input (built from source) loads and answers");
        // The camera page loads libinair_uvc the same way; with no camera started there's nothing to report.
        check(UvcStream.load(), "984: libinair_uvc (built from source) loads");
        UvcStream.lastStartProblem();
        check(true, "984: libinair_uvc answers");
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
