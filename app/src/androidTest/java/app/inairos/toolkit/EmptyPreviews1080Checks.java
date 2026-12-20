package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * With nothing set up, the Android Widget and Wallpaper settings previews show the Pod's own empty page (icon,
 * "No widget yet" / "No photo yet", "+ Add widget" / "+ Choose photo" and its note), drawn by the Pod's page code.
 * Uses the cleared test app: no widget is bound and no photo is chosen.
 */
final class EmptyPreviews1080Checks {
    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    private static Object field(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    /** Pixels inside the circle of {@code radius} where a colour channel differs by more than 24. */
    static int differing(Bitmap a, Bitmap b, float radius) {
        int count = 0;
        for (int y = 0; y < 416; y++) for (int x = 0; x < 416; x++) {
            float dx = x + .5f - 208, dy = y + .5f - 208;
            if (dx * dx + dy * dy >= radius * radius) continue;
            int p = a.getPixel(x, y), q = b.getPixel(x, y);
            if (Math.abs(Color.red(p) - Color.red(q)) > 24 || Math.abs(Color.green(p) - Color.green(q)) > 24
                    || Math.abs(Color.blue(p) - Color.blue(q)) > 24) count++;
        }
        return count;
    }

    static String run(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        require(AndroidWidgetStore.get(context).id() < 0, "Precondition: no Android widget is set");
        require(!WallpaperStore.get(context).hasPhoto(), "Precondition: no wallpaper photo is chosen");

        // Android Widget settings: the preview with no widget against the Pod's own page.
        Bitmap[] android = onMain(test, () -> {
            AndroidWidgetPodPreview preview = new AndroidWidgetPodPreview(context, AndroidWidgetStore.get(context), false, () -> {});
            preview.measure(View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY));
            preview.layout(0, 0, 416, 416);
            Bitmap shown = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            preview.draw(new Canvas(shown));
            Bitmap pod = PodWidgetDeckActivity.renderPageBitmap(context, null, "",
                    PodWidgetDeckActivity.DeckState.empty(), AndroidWidgetStore.PAGE);
            return new Bitmap[]{shown, pod};
        });
        save(test, android[0], "android-preview");
        save(test, android[1], "android-pod");
        int androidDiff = differing(android[0], android[1], 200);
        require(androidDiff < 40, "Android Widget preview draws the Pod's empty page (" + androidDiff + " pixels differ)");

        // Wallpaper settings: the preview frame with no photo is the Pod's own Wallpaper page.
        Activity page = test.startActivitySync(new Intent(context, WallpaperSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            long end = SystemClock.uptimeMillis() + 6000;
            Bitmap frame = null;
            while (SystemClock.uptimeMillis() < end) {
                frame = onMain(test, () -> (Bitmap) field(field(page, "preview"), "frame"));
                if (frame != null) break;
                SystemClock.sleep(50);
            }
            require(frame != null, "Wallpaper preview draws the Pod's empty page (no frame without a photo)");
            Bitmap shownFrame = frame;
            Bitmap[] wallpaper = onMain(test, () -> {
                View preview = (View) field(page, "preview");
                Bitmap view = Bitmap.createBitmap(Math.max(1, preview.getWidth()), Math.max(1, preview.getHeight()), Bitmap.Config.ARGB_8888);
                preview.draw(new Canvas(view));
                Bitmap pod = PodWidgetDeckActivity.renderPageBitmap(context, null, "",
                        PodWidgetDeckActivity.DeckState.empty(), WidgetPages.WALLPAPER);
                return new Bitmap[]{shownFrame.copy(Bitmap.Config.ARGB_8888, false), pod, view};
            });
            save(test, wallpaper[0], "wallpaper-preview");
            save(test, wallpaper[1], "wallpaper-pod");
            save(test, wallpaper[2], "wallpaper-view");
            int wallpaperDiff = differing(wallpaper[0], wallpaper[1], 200);
            require(wallpaperDiff < 40, "Wallpaper preview frame is the Pod's empty page (" + wallpaperDiff + " pixels differ)");
        } finally {
            onMain(test, () -> { page.finish(); return null; });
            test.waitForIdleSync();
        }
        return "Android Widget and Wallpaper previews draw the Pod's own empty pages (" + androidDiff + " pixels differ)";
    }

    private static void save(Instrumentation test, Bitmap image, String name) throws Exception {
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/previews1080");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        }
    }
}
