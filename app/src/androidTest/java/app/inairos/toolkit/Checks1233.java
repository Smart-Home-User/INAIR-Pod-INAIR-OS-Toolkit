package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Settings searches, their hints and the remapping page's top bar. Synthetic only: no service, grants or Pod settings. */
final class Checks1233 {
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private int checks;

    private Checks1233(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst) throws Exception {
        Checks1233 test = new Checks1233(inst);
        test.index();
        test.allSettings();
        test.mainPage();
        test.remapping();
        return test.checks + " search, hint and top bar checks at " + test.width + " px";
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what + " (" + width + " px)");
        checks++;
    }

    private static boolean finds(String query, String title) {
        for (SettingsSearch.Entry entry : SettingsSearch.search(query)) if (entry.title().equals(title)) return true;
        return false;
    }

    private void index() {
        String voice = VoiceCommandsActivity.TITLE;
        for (String query : new String[]{"head tracking", "3dof", "0dof", "degrees of freedom", "side by side", "1080p", "4k",
                "widescreen", "ultrawide", "portrait", "landscape"})
            check(finds(query, "Window controls"), query + " finds Window controls");
        for (VoiceCommands.Command command : VoiceCommands.ALL) {
            check(finds(command.title(), voice), command.title() + " finds Voice commands");
            for (String example : command.examples())
                if (!example.isBlank()) check(finds(example, voice), example + " finds Voice commands");
        }
        for (String query : new String[]{"", "   ", "zzzz", "oot", "bubble zzzz", "q"})
            check(!finds(query, voice), "'" + query + "' doesn't find Voice commands");
        check(SettingsSearch.search("voice commands").get(0).title().equals(voice), "Its own name still comes first");
        for (String query : new String[]{"tra", "cursor", "backup", "boot", "camera"}) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(query);
            check(!found.isEmpty() && !found.get(0).title().equals(voice), query + ": other settings stay first");
        }
    }

    private void allSettings() throws Exception {
        Activity page = open(AllSettingsActivity.class);
        try {
            TextView field = (TextView) tagged(page, "all-settings-search");
            hintFits(page, field, "settings", "All settings");
            for (String[] pair : new String[][]{{"head tracking", "Window controls"}, {"windows closer", VoiceCommandsActivity.TITLE},
                    {"bubble level", VoiceCommandsActivity.TITLE}}) {
                inst.runOnMainSync(() -> field.setText(pair[0]));
                check(until(() -> shown(tagged(page, "all-settings-row:" + pair[1]))), "All settings: " + pair[0] + " shows " + pair[1]);
            }
            save(page, "search-all");
            inst.runOnMainSync(() -> field.setText("zzzz"));
            check(until(() -> shown(tagged(page, "all-settings-empty"))), "All settings: nothing for an unknown word");
        } finally {
            close(page);
        }
    }

    private void mainPage() throws Exception {
        Activity page = open(MainActivity.class);
        try {
            // A fresh emulator has no Shizuku or Root, so the page shows its setup guide. Show the everyday page instead.
            java.util.Map<String, Integer> rows = java.util.Map.of("serviceControlsRow", View.VISIBLE, "settingsSearchRow", View.VISIBLE,
                    "bodyRowView", View.VISIBLE, "setupBlock", View.GONE);  // setupNote stays, or the page puts its guide back
            for (String name : rows.keySet()) {
                java.lang.reflect.Field field = MainActivity.class.getDeclaredField(name);
                field.setAccessible(true);
                View row = (View) field.get(page);
                inst.runOnMainSync(() -> row.setVisibility(rows.get(name)));
            }
            TextView field = (TextView) tagged(page, "main-settings-search");
            android.os.SystemClock.sleep(300L);
            save(page, "main-hint");
            // The main page isn't laid out for windows narrower than portrait; its search still has to work there.
            if (width >= 800) hintFits(page, field, "apps", "Main page");
            for (String[] pair : new String[][]{{"degrees of freedom", "Window controls"}, {"windows closer", VoiceCommandsActivity.TITLE}}) {
                inst.runOnMainSync(() -> field.setText(pair[0]));
                boolean listed = until(() -> {
                    View list = tagged(page, "main-search-list");
                    return shown(list) && shown(said(list, pair[1]));
                });
                if (!listed) save(page, "search-main");
                check(listed, "Main page: " + pair[0] + " shows " + pair[1]);
            }
            save(page, "search-main");
            inst.runOnMainSync(() -> field.setText(""));
        } finally {
            close(page);
        }
    }

    private void remapping() throws Exception {
        Activity page = open(ButtonRemappingActivity.class);
        Instrumentation.ActivityMonitor voices = inst.addMonitor(VoiceCommandsActivity.class.getName(), null, true);
        try {
            android.os.SystemClock.sleep(400L);
            View[] found = new View[2];
            inst.runOnMainSync(() -> {
                found[0] = said(root(page), "Button & touch remapping");
                found[1] = described(root(page), "Open voice commands");
            });
            save(page, "remap-header");
            check(found[0] instanceof TextView && shown(found[0]), "Remapping title is there");
            Layout title = ((TextView) found[0]).getLayout();
            int cut = 0;
            for (int line = 0; line < title.getLineCount(); line++) cut += title.getEllipsisCount(line);
            check(title.getLineCount() == 1 && (cut == 0 || width < 800),
                    "The whole remapping title shows on one line, " + cut + " letters cut");
            check(shown(found[1]) && found[1].getWidth() >= PodUi.dp(page, 44), "Voice commands stays reachable");
            CharSequence words = ((TextView) found[1]).getText();
            check(VoiceCommandsActivity.TITLE.contentEquals(words) || words.length() == 0 && width < 800,
                    "Its words show when there is room, else the microphone: '" + words + "'");
            float[] at = HighlightCenter.measure(found[1]);
            check(at != null && Math.abs(at[0]) <= 1.5f && Math.abs(at[1]) <= 1.5f, "Its highlight is centered");
            inst.runOnMainSync(() -> found[1].performClick());
            check(inst.waitForMonitorWithTimeout(voices, 5000L) != null || voices.getHits() > 0, "It opens Voice commands");
        } finally {
            inst.removeMonitor(voices);
            close(page);
        }
    }

    private void hintFits(Activity page, TextView field, String word, String where) {
        check(until(() -> field.getWidth() > 0), where + " search is laid out");
        android.os.SystemClock.sleep(200L);
        boolean[] ok = new boolean[2];
        String[] hint = new String[1];
        inst.runOnMainSync(() -> {
            hint[0] = field.getHint().toString();
            float room = field.getWidth() - field.getCompoundPaddingLeft() - field.getCompoundPaddingRight();
            ok[0] = field.getPaint().measureText(hint[0]) <= room;
            ok[1] = width < 600 || hint[0].contains(word) && (width < 1400 || hint[0].contains("voice commands"));
        });
        check(ok[0], where + " hint isn't cut off: " + hint[0] + " in " + field.getWidth());
        check(ok[1], where + " hint names what it searches: " + hint[0]);
    }

    private Activity open(Class<? extends Activity> type) {
        Activity page = inst.startActivitySync(new Intent(app, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        inst.runOnMainSync(page::finish);
        inst.waitForIdleSync();
    }

    private boolean until(BooleanSupplier ready) {
        long end = android.os.SystemClock.uptimeMillis() + 4000L;
        boolean[] done = {false};
        while (android.os.SystemClock.uptimeMillis() < end) {
            inst.runOnMainSync(() -> done[0] = ready.getAsBoolean());
            if (done[0]) return true;
            android.os.SystemClock.sleep(50L);
        }
        return false;
    }

    private static View root(Activity page) { return page.getWindow().getDecorView(); }

    private static View tagged(Activity page, String tag) { return root(page).findViewWithTag(tag); }

    private static boolean shown(View view) { return view != null && view.isShown() && view.getWidth() > 0; }

    private static View said(View view, String words) {
        if (view instanceof TextView text && words.contentEquals(text.getText().toString().replace('\u00a0', ' ')) && view.isShown()) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = said(group.getChildAt(i), words);
            if (found != null) return found;
        }
        return null;
    }

    private static View described(View view, String words) {
        if (view.getContentDescription() != null && words.contentEquals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = described(group.getChildAt(i), words);
            if (found != null) return found;
        }
        return null;
    }

    private void save(Activity page, String name) throws Exception {
        Bitmap image = Bitmap.createBitmap(root(page).getWidth(), root(page).getHeight(), Bitmap.Config.ARGB_8888);
        inst.runOnMainSync(() -> root(page).draw(new Canvas(image)));
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
