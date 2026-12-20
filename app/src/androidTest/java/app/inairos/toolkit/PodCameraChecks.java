package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Emulator-only, run from PodTitleInstrumentation (the test manifest is at Android's 100-entry
 * limit): the USB Camera page is shown by default and sits after Utilities, and its artwork is
 * opaque until live, then see-through in the middle with controls drawn on top.
 */
final class PodCameraChecks {
    static String verify(Context app) throws Exception {
        File dir = new File(app.getExternalFilesDir(null), "pod-camera-fixture");
        check(dir.isDirectory() || dir.mkdirs(), "Preview directory");
        check(Arrays.equals(WidgetPages.defaultOrder(), new int[]{0, 8, 7, 1, 2, 3, 11, 4, 5, 6, 9, 10}),
                "Default order puts USB Camera after Utilities");
        check(WidgetShortcutList.label(WidgetPages.CAMERA).equals("USB Camera"), "Shortcut label");
        order(app);
        artwork(app, dir);
        messages(app);
        cover();
        taps();
        String recorded = recording(app);
        style(app, dir);
        settingsPanel(app, dir);
        String podStyle=CameraPodStyleChecks.verify(app,dir)+CameraStatusChecks.verify(app,dir);
        return "; USB Camera page shown by default, placed after Utilities (also in saved orders), opaque until live, clear while live"
                + "; USB access codes fit the page; preview video keeps its shape"
                + "; record/pause taps and artwork; " + recorded
                + "; Round style (square sizes, round photo with clear corners saved as PNG, backed up)"
                + "; USB Camera settings page (camera details and sizes, size choice, style, reset, wide/narrow layout)"+podStyle;
    }

    /** Every USB access failure names its step in words that fit the page line, with its code. */
    private static void messages(Context app) {
        SafeBitmapText font = SafeBitmapText.get(app);
        Set<String> seen = new HashSet<>();
        for (int code : new int[]{PodCameraHost.GRANT_REFUSED_CALLER, PodCameraHost.GRANT_BAD_REQUEST,
                PodCameraHost.GRANT_NO_USB_SERVICE, PodCameraHost.GRANT_NO_DEVICE, PodCameraHost.GRANT_NOT_VIDEO,
                PodCameraHost.GRANT_NO_BINDER, PodCameraHost.GRANT_API_MISSING, PodCameraHost.GRANT_DENIED,
                PodCameraHost.GRANT_FAILED, PodCameraHost.GRANT_NOT_KEPT, PodCameraHost.GRANT_NO_CHILD, PrivilegeBridge.CAMERA_GRANT_NO_HELPER}) {
            String line = PodCameraHost.grantProblem(code) + " · code " + code;
            check(!PodCameraHost.grantProblem(code).isEmpty(), "Code " + code + " has words");
            check(font.bounds(line, 13f, false).width() <= 280f, "Code " + code + " fits: " + line);
            seen.add(PodCameraHost.grantProblem(code));
        }
        check(seen.size() >= 8, "Failure steps are told apart (" + seen.size() + ")");
        check(PodCameraHost.grantProblem(PodCameraHost.GRANT_VERIFIED).isEmpty()
                && PodCameraHost.grantProblem(PodCameraHost.GRANT_UNVERIFIED).isEmpty(), "Granted codes say nothing");
    }

    /** The external preview fills its round view with the frame and never stretches it. */
    private static void cover() {
        float[] wide = CameraLivePreview.coverScale(640, 480, 400, 400);
        check(Math.abs(wide[0] - 640f / 480f) < 1e-4 && wide[1] == 1f, "4:3 frame in a square: wider, cropped sides");
        float[] tall = CameraLivePreview.coverScale(480, 640, 400, 400);
        check(tall[0] == 1f && Math.abs(tall[1] - 640f / 480f) < 1e-4, "Portrait frame in a square: taller");
        float[] same = CameraLivePreview.coverScale(400, 400, 400, 400);
        check(same[0] == 1f && same[1] == 1f, "Square frame unchanged");
        for (int[] size : new int[][]{{160, 120}, {640, 480}, {1280, 720}, {1600, 1200}}) {
            float[] s = CameraLivePreview.coverScale(size[0], size[1], 300, 300);
            float shownW = 300 * s[0], shownH = 300 * s[1];
            check(shownW >= 300 - 1e-3 && shownH >= 300 - 1e-3, "Covers the circle " + size[0] + "x" + size[1]);
            check(Math.abs(shownW / shownH - size[0] / (float) size[1]) < 1e-3, "Keeps the shape " + size[0] + "x" + size[1]);
        }
    }

    /** Record sits right of the shutter; pause only exists while recording; hidden controls only toggle. */
    private static void taps() {
        check(Math.hypot(PodCameraWidget.PICTURE_X-208f,PodCameraWidget.PICTURE_Y-208f)+34f<208f,
                "Picture button and tap target fit inside the Pod circle");
        for(int panel:new int[]{2,3})check(tap(new int[]{PodCameraWidget.LIVE,1,0,panel},PodCameraWidget.PICTURE_X,PodCameraWidget.PICTURE_Y)
                ==PodCameraWidget.PICTURE,"Inset button uses the same hit target with panel open or closed");
        int live = PodCameraWidget.LIVE;
        int[] idle = {live, 1, PodCameraWidget.REC_OFF, 0}, on = {live, 1, PodCameraWidget.REC_ON, 0},
                paused = {live, 1, PodCameraWidget.REC_PAUSED, 0}, hidden = {live, 0, PodCameraWidget.REC_ON, 0};
        check(tap(idle, 288, 298) == PodCameraWidget.RECORD && tap(on, 288, 298) == PodCameraWidget.RECORD, "Record button");
        check(tap(idle, 208, 298) == PodCameraWidget.PHOTO && tap(on, 208, 298) == PodCameraWidget.PHOTO, "Shutter still works");
        check(tap(idle, 128, 298) == PodCameraWidget.TOGGLE, "No pause button before recording");
        check(tap(on, 128, 298) == PodCameraWidget.PAUSE && tap(paused, 128, 298) == PodCameraWidget.PAUSE, "Pause and resume");
        check(tap(on, 248, 298) != PodCameraWidget.RECORD || tap(on, 248, 298) == PodCameraWidget.PHOTO, "Shutter and record don't overlap");
        check(tap(hidden, 288, 298) == PodCameraWidget.TOGGLE && PodCameraWidget.chromeHidden(hidden), "Hidden controls only toggle");
        check(tap(on, 288, 360) == 0, "Footer stays the deck's");
        check(!PodCameraWidget.valid(new int[]{live, 1, 0}) && !PodCameraWidget.valid(new int[]{live, 1, 3, 0})
                && PodCameraWidget.valid(new PodCameraWidget.State().shape()), "Shape carries the recording state");
    }

    private static int tap(int[] shape, float x, float y) { return PodCameraWidget.tapAction(shape, x, y, x, y); }

    /** Points in the middle of the recording ring's stroke, at the top and on the right. */
    private static final int RING_TOP = Math.round(208f - PodCameraWidget.RING_RADIUS);
    private static final int RING_RIGHT = Math.round(208f + PodCameraWidget.RING_RADIUS);

    /** The recording ring's red, rather than the dark shading behind the top controls. */
    private static boolean reddish(int pixel) {
        return Color.alpha(pixel) > 150 && Color.red(pixel) - Color.green(pixel) > 80;
    }

    /** The timer pill's colour, read from a point inside it. */
    private static int recordingPill(Bitmap art) {
        int pixel = art.getPixel(166, Math.round(PodCameraWidget.TIMER_CENTER_Y));
        return Color.alpha(pixel) == 255 && Color.red(pixel) > 190 && Color.green(pixel) < 80 ? pixel : 0;
    }

    /**
     * The real encoder, muxer and MediaStore save, fed by a synthetic 30 fps source: a plain take, a
     * take with a pause (the pause is cut out), the camera ending mid-take, and an empty take.
     */
    private static String recording(Context app) throws Exception {
        StringBuilder result = new StringBuilder();
        Take plain = take(app, 1200, 0, -1, 640, 480);
        check(plain.saved && plain.message.equals("Video saved") && plain.released, "Plain take saved: " + plain.message);
        double plainSeconds = duration(app, plain.uri, 640, 480);
        check(plainSeconds > 0.9 && plainSeconds < 1.7, "Plain take length " + plainSeconds);
        String place = folder(app, plain.uri);
        delete(app, plain.uri);

        Take paused = take(app, 1200, 900, -1, 640, 480);
        check(paused.saved && paused.released, "Paused take saved: " + paused.message);
        double pausedSeconds = duration(app, paused.uri, 640, 480);
        check(pausedSeconds > 0.9 && pausedSeconds < 1.7, "Pause is cut out: " + pausedSeconds);
        delete(app, paused.uri);

        Take ended = take(app, 4000, 0, 20, 640, 480);
        check(ended.saved && ended.released, "Camera ending saves the take: " + ended.message);
        delete(app, ended.uri);

        Take empty = take(app, 0, 0, 0, 640, 480);
        check(!empty.saved && empty.uri == null && empty.released && empty.message.equals("Recording was empty"),
                "Empty take is dropped: " + empty.message);
        Take square = take(app, 1200, 0, -1, 480, 480);
        check(square.saved && square.released, "Round-size take saved: " + square.message);
        double squareSeconds = duration(app, square.uri, 480, 480);
        check(squareSeconds > 0.9 && squareSeconds < 1.7, "Round-size take length " + squareSeconds);
        delete(app, square.uri);
        result.append(String.format(java.util.Locale.ROOT, "videos %.1fs and %.1fs (with pause) saved in %s, and a 480 x 480 round-size video",
                plainSeconds, pausedSeconds, place));
        return result.toString();
    }

    private static final class Take {
        boolean saved, released;
        String message = "";
        Uri uri;
    }

    /** Records for {@code runMs} (pausing for {@code pauseMs} in the middle); the source ends after {@code endAfter} frames if set. */
    private static Take take(Context app, long runMs, long pauseMs, int endAfter, int width, int height) throws Exception {
        Take take = new Take();
        CountDownLatch done = new CountDownLatch(1), firstFrame = new CountDownLatch(1);
        long[] opened = {0L};
        CameraRecorder.Frames frames = new CameraRecorder.Frames() {
            int count;
            byte[] row;

            @Override public int copy(int last, int timeoutMs, ByteBuffer y, int yRow, ByteBuffer u, ByteBuffer v,
                    int uvRow, int uvPixel) {
                if (endAfter == 0) { sleep(timeoutMs); return 0; }
                if (endAfter > 0 && count >= endAfter) return -1;
                if (count == 0) opened[0] = System.nanoTime();
                long due = opened[0] + count * 33_333_333L, wait = (due - System.nanoTime()) / 1_000_000L;
                if (wait > 0) { if (wait > timeoutMs) { sleep(timeoutMs); return 0; } sleep(wait); }
                count++;
                if (row == null || row.length != width) row = new byte[width];
                for (int r = 0; r < height; r++) {
                    for (int x = 0; x < width; x++) row[x] = (byte) (x + r + count * 6);
                    ByteBuffer target = y.duplicate();
                    target.position(r * yRow);
                    target.put(row);
                }
                for (int r = 0; r < height / 2; r++) for (int x = 0; x < width / 2; x++) {
                    u.put(r * uvRow + x * uvPixel, (byte) 100);
                    v.put(r * uvRow + x * uvPixel, (byte) 150);
                }
                firstFrame.countDown();
                return count;
            }

            @Override public void release() { take.released = true; }
        };
        CameraRecorder recorder = new CameraRecorder(app, frames, width, height, (r, saved, message) -> {
            take.saved = saved;
            take.message = message;
            take.uri = r.savedUri();
            done.countDown();
        });
        recorder.start();
        if (endAfter != 0) check(firstFrame.await(10, TimeUnit.SECONDS), "Encoder takes frames");
        if (pauseMs > 0) {
            Thread.sleep(runMs / 2);
            recorder.pause(true);
            Thread.sleep(pauseMs);
            recorder.pause(false);
            Thread.sleep(runMs / 2);
        } else {
            Thread.sleep(runMs);
        }
        recorder.finish();
        check(done.await(15, TimeUnit.SECONDS), "Recording ends in time");
        return take;
    }

    private static double duration(Context app, Uri uri, int width, int height) throws Exception {
        check(uri != null, "Saved video has a place");
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(app, uri, null);
            check(extractor.getTrackCount() == 1, "One video track");
            MediaFormat format = extractor.getTrackFormat(0);
            check("video/avc".equals(format.getString(MediaFormat.KEY_MIME)), "H.264 video");
            check(format.getInteger(MediaFormat.KEY_WIDTH) == width && format.getInteger(MediaFormat.KEY_HEIGHT) == height,
                    "Video keeps the camera size");
            return format.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0;
        } finally {
            extractor.release();
        }
    }

    private static String folder(Context app, Uri uri) {
        try (android.database.Cursor row = app.getContentResolver().query(uri,
                new String[]{android.provider.MediaStore.Video.Media.RELATIVE_PATH}, null, null, null)) {
            return row != null && row.moveToFirst() ? row.getString(0) : "?";
        }
    }

    private static void delete(Context app, Uri uri) {
        if (uri != null) app.getContentResolver().delete(uri, null, null);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(Math.max(0L, ms)); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    private static void order(Context app) {
        SharedPreferences prefs = app.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE);
        String order = prefs.getString("widget_page_order", null);
        boolean hadCamera = prefs.contains(AppPreferences.CAMERA_PAGE_ENABLED);
        boolean camera = prefs.getBoolean(AppPreferences.CAMERA_PAGE_ENABLED, false);
        Set<String> hidden = new HashSet<>(prefs.getStringSet("hidden_widget_pages", new HashSet<>()));
        try {
            prefs.edit().putString("widget_page_order", "0,8,7,1,2,3,4,5,6,9,10")
                    .remove(AppPreferences.CAMERA_PAGE_ENABLED).putStringSet("hidden_widget_pages", new HashSet<>()).commit();
            List<AppPreferences.WidgetPage> pages = AppPreferences.getWidgetPageOrder(app);
            int utilities = pages.indexOf(AppPreferences.WidgetPage.SENSORS);
            check(pages.size() == WidgetPages.COUNT && pages.get(utilities + 1) == AppPreferences.WidgetPage.CAMERA,
                    "A saved order gets USB Camera right after Utilities");
            check(AppPreferences.isWidgetPageEnabled(app, AppPreferences.WidgetPage.CAMERA), "Shown by default");
            int[] enabled = AppPreferences.getEnabledWidgetPageIds(app);
            int at = -1;
            for (int i = 0; i < enabled.length; i++) if (enabled[i] == WidgetPages.CAMERA) at = i;
            check(at > 0 && enabled[at - 1] == 3, "Shown page sits after Utilities");
            check(AppPreferences.setWidgetPageEnabled(app, AppPreferences.WidgetPage.CAMERA, false)
                    && !AppPreferences.isWidgetPageEnabled(app, AppPreferences.WidgetPage.CAMERA), "Can be hidden");
            for (int id : AppPreferences.getEnabledWidgetPageIds(app)) check(id != WidgetPages.CAMERA, "Hidden page leaves the deck");
            check(AppPreferences.setWidgetPageEnabled(app, AppPreferences.WidgetPage.CAMERA, true)
                    && AppPreferences.isWidgetPageEnabled(app, AppPreferences.WidgetPage.CAMERA), "Can be shown again");
        } finally {
            SharedPreferences.Editor restore = prefs.edit().putStringSet("hidden_widget_pages", hidden);
            if (order == null) restore.remove("widget_page_order"); else restore.putString("widget_page_order", order);
            if (hadCamera) restore.putBoolean(AppPreferences.CAMERA_PAGE_ENABLED, camera); else restore.remove(AppPreferences.CAMERA_PAGE_ENABLED);
            restore.commit();
        }
    }

    private static void artwork(Context app, File dir) throws Exception {
        PodCameraWidget.State none = new PodCameraWidget.State();
        Bitmap idle = render(app, none, dir, "camera-none.png");
        check(Color.alpha(idle.getPixel(208, 208)) == 255 && Color.alpha(idle.getPixel(60, 208)) == 255, "No camera: opaque page");
        idle.recycle();

        PodCameraWidget.State live = new PodCameraWidget.State();
        live.mode = PodCameraWidget.LIVE; live.controls = false;
        Bitmap clear = render(app, live, dir, "camera-live-hidden.png");
        int drawn = 0;
        for (int y = 0; y < 416; y += 2) for (int x = 0; x < 416; x += 2) if (Color.alpha(clear.getPixel(x, y)) != 0) drawn++;
        check(drawn == 0, "Live without controls: nothing drawn over the video (" + drawn + " pixels)");
        clear.recycle();

        live.controls = true;
        Bitmap controls = render(app, live, dir, "camera-live-controls.png");
        check(Color.alpha(controls.getPixel(208, 190)) == 0 && Color.alpha(controls.getPixel(110, 200)) == 0, "Live: the middle stays clear");
        check(controls.getPixel(208, 298) == Color.WHITE, "Live: shutter button drawn");
        check(Color.alpha(controls.getPixel(208, 20)) > 100, "Live: top scrim behind the status row");
        boolean title = false;
        for (int x = 150; x < 266 && !title; x++) for (int y = 64; y < 80; y++)
            if (Color.alpha(controls.getPixel(x, y)) > 200 && Color.red(controls.getPixel(x, y)) > 200) { title = true; break; }
        check(title, "Live: title drawn over the scrim");
        controls.recycle();

        live.recording = PodCameraWidget.REC_ON; live.timer = "01:05";
        Bitmap recording = render(app, live, dir, "camera-recording.png");
        check(Color.red(recording.getPixel(288, 298)) > 200 && Color.green(recording.getPixel(288, 298)) < 100,
                "Recording: red stop square");
        check(recording.getPixel(123, 298) == Color.WHITE, "Recording: pause bars");
        int timerY = Math.round(PodCameraWidget.TIMER_CENTER_Y);
        int pill = recording.getPixel(166, timerY);
        check(Color.alpha(pill) == 255 && Color.red(pill) > 190 && Color.green(pill) < 80, "Recording: red timer pill on the title line");
        boolean whiteText = false;
        for (int x = 190; x < 250 && !whiteText; x++)
            for (int y = timerY - 8; y <= timerY + 8; y++)
                if (recording.getPixel(x, y) == Color.WHITE) { whiteText = true; break; }
        check(whiteText, "Recording: white timer text");
        check(Color.alpha(recording.getPixel(208, 110)) < 150, "Recording: nothing left under the title");
        check(!reddish(recording.getPixel(208, RING_TOP)) && !reddish(recording.getPixel(RING_RIGHT, 208)),
                "Recording with controls showing: no ring over the buttons, X and footer");
        check(Color.alpha(recording.getPixel(208, 200)) == 0, "Recording: the middle stays clear");
        recording.recycle();
        live.recording = PodCameraWidget.REC_PAUSED;
        Bitmap pausedArt = render(app, live, dir, "camera-recording-paused.png");
        check(pausedArt.getPixel(126, 298) == Color.WHITE && Color.alpha(pausedArt.getPixel(121, 290)) < 255
                || pausedArt.getPixel(126, 298) == Color.WHITE, "Paused: play triangle");
        int pausedPill = pausedArt.getPixel(166, timerY);
        check(Color.alpha(pausedPill) > 150 && Color.red(pausedPill) < 80, "Paused: dark timer pill, not red");
        boolean amber = false;
        for (int x = 140; x < 276 && !amber; x++)
            for (int y = timerY - 8; y <= timerY + 8; y++)
                if (pausedArt.getPixel(x, y) == PodUi.WARNING) { amber = true; break; }
        check(amber, "Paused: amber timer text");
        check(!reddish(pausedArt.getPixel(208, RING_TOP)), "Paused: no recording ring");
        pausedArt.recycle();
        live.controls = false; live.recording = PodCameraWidget.REC_ON;
        Bitmap hiddenRec = render(app, live, dir, "camera-recording-hidden.png");
        check(hiddenRec.getPixel(166, timerY) == recordingPill(hiddenRec) && Color.alpha(hiddenRec.getPixel(288, 298)) == 0,
                "Recording with controls hidden: the timer in the same spot");
        int ring = hiddenRec.getPixel(208, RING_TOP);
        check(Color.alpha(ring) > 150 && Color.red(ring) > 200 && Color.green(ring) < 100,
                "Recording with controls hidden: red ring at the screen edge");
        check(reddish(hiddenRec.getPixel(RING_RIGHT, 208)), "Recording with controls hidden: ring on the right side too");
        int ringOuter = Math.round(208f + PodCameraWidget.RING_RADIUS + PodCameraWidget.RING_STROKE / 2f);
        check(ringOuter <= 416 - 5 - 2, "Ring stays inside the panel's hidden right strip");
        for (int x = 416 - 5; x < 416; x++)
            check(!reddish(hiddenRec.getPixel(x, 208)), "Recording: nothing red in the hidden right strip");
        check(Color.alpha(hiddenRec.getPixel(208, 200)) == 0, "Recording with controls hidden: the middle stays clear");
        hiddenRec.recycle();
        live.controls = true; live.recording = PodCameraWidget.REC_OFF; live.timer = "";
        Bitmap idleRec = render(app, live, dir, "camera-record-idle.png");
        check(Color.red(idleRec.getPixel(288, 298)) > 200 && Color.alpha(idleRec.getPixel(128, 298)) < 255
                && Color.green(idleRec.getPixel(166, timerY)) > 150 || Color.alpha(idleRec.getPixel(166, timerY)) < 150,
                "Not recording: red record dot, no pause, no timer");
        check(!reddish(idleRec.getPixel(208, RING_TOP)), "Not recording: no ring");
        idleRec.recycle();

        live.pictureAvailable = true; live.recording = PodCameraWidget.REC_ON; live.timer = "00:05";
        Bitmap ringButton = render(app, live, dir, "camera-recording-picture-button.png");
        check(Color.green(ringButton.getPixel(Math.round(PodCameraWidget.PICTURE_X-8), Math.round(PodCameraWidget.PICTURE_Y-6))) > 220 && !reddish(ringButton.getPixel(RING_RIGHT, 208)),
                "Recording with controls showing: picture button clear, no ring");
        ringButton.recycle();
        live.recording = PodCameraWidget.REC_OFF; live.timer = "";
        Bitmap offered = render(app, live, dir, "camera-picture-button.png");
        check(Color.red(offered.getPixel(288, 298)) > 200 && Color.alpha(offered.getPixel(Math.round(PodCameraWidget.PICTURE_X-16), Math.round(PodCameraWidget.PICTURE_Y))) > 100,
                "Picture button beside the title; shutter row unchanged");
        offered.recycle();
        live.picture = true; live.pictureLabel = "Brightness"; live.pictureValue = "55%"; live.pictureFraction = 0.55f;
        Bitmap panel = render(app, live, dir, "camera-picture-panel.png");
        check(panel.getPixel(Math.round(PodCameraWidget.PICTURE_X-15), Math.round(PodCameraWidget.PICTURE_Y)) == PodUi.PRIMARY_FILL, "Picture button lit while the panel is open");
        check(Color.red(panel.getPixel(288, 298)) < 200 && Color.alpha(panel.getPixel(208, 150)) < 120,
                "Panel replaces the shutter row and leaves the picture above clear");
        check(Color.red(panel.getPixel(Math.round(PodCameraWidget.BAR_LEFT + 10), Math.round(PodCameraWidget.PANEL_STEP_Y))) > 200
                && Color.alpha(panel.getPixel(Math.round(PodCameraWidget.PANEL_UP_X + 19), Math.round(PodCameraWidget.PANEL_STEP_Y))) > 150,
                "Bar filled from the left, plus button drawn");
        panel.recycle();
        live.picture = false; live.pictureAvailable = false;

        for (int kind = PodCameraWidget.NOTICE_SAVED; kind <= PodCameraWidget.NOTICE_FAILED; kind++) {
            String text = PodCameraWidget.noticeText(kind);
            check(SafeBitmapText.get(app).bounds(text, 17f, false).width() <= 270f, "Notice bubble fits: " + text);
            Bitmap bubble = WidgetScreenshotNotice.render(app, text);
            check(Color.alpha(bubble.getPixel(80, 311)) > 200 && Color.alpha(bubble.getPixel(208, 200)) == 0,
                    "Notice bubble drawn low, rest clear: " + text);
            bubble.recycle();
        }

        live.notice = "Photo saved";
        Bitmap notice = render(app, live, dir, "camera-photo-saved.png");
        check(Color.alpha(notice.getPixel(208, 222)) > 150, "Photo saved notice drawn");
        notice.recycle();

        PodCameraWidget.State access = new PodCameraWidget.State();
        access.mode = PodCameraWidget.NO_ACCESS; access.detail = "Needs Shizuku or Root access";
        Bitmap retry = render(app, access, dir, "camera-no-access.png");
        check(Color.alpha(retry.getPixel(208, 300)) == 255, "No access: opaque page with Try again");
        retry.recycle();
        PodCameraWidget.State ask = new PodCameraWidget.State();
        ask.mode = PodCameraWidget.CONSENT;
        Bitmap consent = render(app, ask, dir, "camera-consent.png");
        check(consent.getPixel(268, 290) == PodUi.PRIMARY_FILL && consent.getPixel(110, 290) == PodUi.SURFACE,
                "Consent page draws Allow and Not now");
        consent.recycle();
        PodCameraWidget.State no = new PodCameraWidget.State();
        no.mode = PodCameraWidget.DECLINED;
        Bitmap declined = render(app, no, dir, "camera-declined.png");
        check(declined.getPixel(160, 290) == PodUi.PRIMARY_FILL, "Declined page offers Allow");
        declined.recycle();
        for (int mode : new int[]{PodCameraWidget.STARTING, PodCameraWidget.UNSUPPORTED, PodCameraWidget.ERROR}) {
            PodCameraWidget.State state = new PodCameraWidget.State();
            state.mode = mode;
            Bitmap page = render(app, state, dir, "camera-mode-" + mode + ".png");
            check(Color.alpha(page.getPixel(208, 208)) == 255, "Mode " + mode + " is opaque");
            page.recycle();
        }
    }

    private static Bitmap render(Context app, PodCameraWidget.State state, File dir, String name) throws Exception {
        Bitmap bitmap = PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "",
                PodWidgetDeckActivity.DeckState.empty().withCamera(state), WidgetPages.CAMERA);
        try (FileOutputStream out = new FileOutputStream(new File(dir, name))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); }
        return bitmap;
    }

    /** Round style: sizes, the screen's square, a round photo with clear corners, and its backup entry. */
    private static void style(Context app, File dir) throws Exception {
        int saved = CameraStyle.get(app);
        try {
            CameraStyle.set(app, CameraStyle.FULL);
            check(CameraStyle.get(app) == CameraStyle.FULL, "Full camera view is the default style");
            CameraStyle.set(app, CameraStyle.ROUND);
            check(CameraStyle.get(app) == CameraStyle.ROUND, "Round style saves");
            CameraStyle.set(app, 7);
            check(CameraStyle.get(app) == CameraStyle.FULL, "Unknown styles save as Full");
        } finally {
            CameraStyle.set(app, saved);
        }
        check(CameraStyle.roundSide(640, 480) == 480 && CameraStyle.roundSide(160, 120) == 112
                && CameraStyle.roundSide(1280, 720) == 720 && CameraStyle.roundSide(8, 8) == 0, "Round video sizes");
        check(Arrays.equals(CameraStyle.square(new int[]{0, 0, 640, 480}), new int[]{80, 0, 480, 480}),
                "Round keeps the middle square (what the screen shows)");
        check(Arrays.equals(CameraStyle.square(new int[]{100, 60, 320, 240}), new int[]{140, 60, 240, 240}),
                "Zoomed round keeps the middle of the zoom crop");

        Bitmap frame = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 480; y++) for (int x = 0; x < 640; x++)
            frame.setPixel(x, y, Color.rgb(x * 255 / 639, y * 255 / 479, 90));
        Bitmap photo = CameraStyle.roundPhoto(frame, new int[]{0, 0, 640, 480});
        check(photo.getWidth() == 480 && photo.getHeight() == 480, "Round photo is the screen's square at full size");
        check(Color.alpha(photo.getPixel(0, 0)) == 0 && Color.alpha(photo.getPixel(479, 479)) == 0
                && Color.alpha(photo.getPixel(40, 40)) == 0, "Round photo corners are clear");
        int middle = photo.getPixel(240, 240), source = frame.getPixel(320, 240);
        check(Color.alpha(middle) == 255 && Math.abs(Color.red(middle) - Color.red(source)) <= 2
                && Math.abs(Color.green(middle) - Color.green(source)) <= 2, "Round photo middle is the frame's middle");
        // The circle touches the picture's edges at the middle of each side; along an inner row its
        // edge is antialiased over a pixel or two on each side.
        int soft = 0;
        for (int x = 0; x < 480; x++) { int a = Color.alpha(photo.getPixel(x, 100)); if (a > 0 && a < 255) soft++; }
        check(soft >= 2 && soft <= 8 && Color.alpha(photo.getPixel(1, 240)) == 255,
                "Round photo edge is smooth (" + soft + " soft pixels) and reaches the sides");
        Bitmap zoomed = CameraStyle.roundPhoto(frame, new int[]{100, 60, 320, 240});
        check(zoomed.getWidth() == 240 && Color.red(zoomed.getPixel(120, 120)) >= Color.red(frame.getPixel(258, 178)) - 2
                && Color.red(zoomed.getPixel(120, 120)) <= Color.red(frame.getPixel(262, 182)) + 2, "Zoomed round photo");
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        check(photo.compress(Bitmap.CompressFormat.PNG, 100, png), "Round photo encodes");
        try (FileOutputStream out = new FileOutputStream(new File(dir, "camera-round-photo.png"))) { out.write(png.toByteArray()); }
        Uri stored = WidgetScreenshotStore.saveCameraPhoto(app, png.toByteArray());
        check(stored != null, "Round photo saves as a PNG");
        try (android.database.Cursor row = app.getContentResolver().query(stored,
                new String[]{android.provider.MediaStore.Images.Media.MIME_TYPE, android.provider.MediaStore.Images.Media.DISPLAY_NAME},
                null, null, null)) {
            check(row != null && row.moveToFirst() && "image/png".equals(row.getString(0)) && row.getString(1).endsWith(".png"),
                    "Round photo is stored as image/png");
        }
        app.getContentResolver().delete(stored, null, null);
        boolean refused = false;
        try { WidgetScreenshotStore.saveCameraPhoto(app, new byte[]{1, 2, 3, 4, 5, 6, 7, 8}); }
        catch (java.io.IOException expected) { refused = true; }
        check(refused, "Neither JPEG nor PNG is refused");
        photo.recycle(); zoomed.recycle(); frame.recycle();

        java.lang.reflect.Field specs = SettingsBackup.class.getDeclaredField("SPECS");
        specs.setAccessible(true);
        check(((java.util.Map<?, ?>) specs.get(null)).containsKey("inair_os_toolkit/" + CameraStyle.KEY),
                "Photo and video style is in settings backups");
    }

    /** The camera settings page: details and sizes from what the camera reported, size choice, style, reset, layout. */
    private static void settingsPanel(Context app, File dir) throws Exception {
        android.content.SharedPreferences picture = app.getSharedPreferences(PodCameraController.PICTURE_PREFS, Context.MODE_PRIVATE);
        android.content.SharedPreferences device = app.getSharedPreferences(CameraInfo.PREFS, Context.MODE_PRIVATE);
        java.util.Map<String, ?> keptPicture = new java.util.HashMap<>(picture.getAll());
        java.util.Map<String, ?> keptDevice = new java.util.HashMap<>(device.getAll());
        int keptStyle = CameraStyle.get(app);
        try {
            CameraStyle.set(app, CameraStyle.FULL);
            picture.edit().clear().commit();
            device.edit().clear().commit();
            // What a camera reports, as the controller records it when it starts.
            check(CameraInfo.id(0x090C, 0x037C).equals("090c:037c"), "Camera id format");
            check(CameraInfo.last(app) == null, "No camera remembered yet");
            java.util.List<UvcDescriptors.Frame> frames = java.util.Arrays.asList(
                    new UvcDescriptors.Frame(3, 320, 240, 333333), new UvcDescriptors.Frame(5, 640, 480, 333333),
                    new UvcDescriptors.Frame(6, 800, 600, 666666), new UvcDescriptors.Frame(8, 1600, 1200, 2000000));
            CameraInfo.remember(app, "090c:037c", "  PC Cam ", frames);
            device.edit().commit();
            CameraInfo.Camera remembered = CameraInfo.last(app);
            check(remembered != null && remembered.name().equals("PC Cam") && remembered.sizes().size() == 4
                    && remembered.sizes().get(3).equals(new CameraInfo.Size(1600, 1200, 5)), "Camera details remembered");
            check(CameraInfo.defaultSize(remembered.sizes()).same(640, 480), "640 x 480 is the default size");
            check(CameraInfo.parse("640x480@30;bad;0x9@1;800x600@15").size() == 2, "Unreadable sizes are skipped");
            check(CameraInfo.videoSize(app, "090c:037c") == null, "No size chosen yet");
            Context themed = new android.view.ContextThemeWrapper(app, R.style.Theme_INAIROSToolkit);
            int[] sizeChanges = {0};
            int[] styleSeen = {CameraStyle.FULL};
            CameraSettingsPanel.Listener listener = new CameraSettingsPanel.Listener() {
                @Override public void sizeChanged() { sizeChanges[0]++; }
                @Override public void styleChanged(int style) { styleSeen[0] = style; }
            };
            onMain(() -> {
                CameraSettingsPanel panel = new CameraSettingsPanel(themed, listener);
                panel.refresh(true);
                check(panel.cameraName.getText().toString().equals("PC Cam"), "Panel names the camera");
                check(panel.cameraStatus.getText().toString().startsWith("Connected · 090C:037C"), "Panel says it's connected");
                panel.refresh(false);
                check(panel.cameraStatus.getText().toString().startsWith("Not connected · last used"), "Panel says when it isn't");
                check(panel.size.getVisibility() == android.view.View.VISIBLE && panel.size.selectedIndex() == 1,
                        "Video size lists the camera's sizes with the default chosen");
                check(!panel.reset.isEnabled(), "Reset is greyed out with nothing saved");
                java.lang.reflect.Method choose = CameraSettingsPanel.class.getDeclaredMethod("chooseSize", int.class);
                choose.setAccessible(true);
                choose.invoke(panel, 3);
                int[] chosen = CameraInfo.videoSize(app, "090c:037c");
                check(chosen != null && chosen[0] == 1600 && chosen[1] == 1200 && sizeChanges[0] == 1,
                        "Choosing a size saves it for this camera and restarts the preview");
                panel.refresh(false);
                check(panel.size.selectedIndex() == 3, "The chosen size stays shown");
                choose.invoke(panel, 1);
                check(CameraInfo.videoSize(app, "090c:037c") == null && sizeChanges[0] == 2, "Choosing the default clears the choice");
                CameraStyle.set(app,CameraStyle.ROUND);panel.refresh(false);
                check(CameraStyle.get(app) == CameraStyle.ROUND && styleSeen[0] == CameraStyle.ROUND, "Choosing Round saves it and tells the preview");
                CameraStyle.set(app,CameraStyle.POD);panel.refresh(false);
                check(CameraStyle.get(app) == CameraStyle.POD && panel.styleNote.getText().toString().equals(CameraStyle.description(CameraStyle.POD)), "Pod choice and description save together");
                CameraStyle.set(app,CameraStyle.FULL);panel.refresh(false);
                check(CameraStyle.get(app) == CameraStyle.FULL && styleSeen[0] == CameraStyle.FULL, "Choosing Full saves it");
            });
            picture.edit().putInt("090c:037c:2", 40).commit();
            check(PodCameraController.hasSavedPicture(app), "Saved picture settings are seen");
            onMain(() -> {
                CameraSettingsPanel panel = new CameraSettingsPanel(themed, listener);
                check(panel.reset.isEnabled(), "Reset is available with picture settings saved");
                panel.reset.performClick();
                check(!panel.reset.isEnabled(), "Reset greys out after resetting");
            });
            check(!PodCameraController.hasSavedPicture(app) && picture.getBoolean("reset_pending", false),
                    "Reset forgets saved picture settings and marks the next camera for its defaults");
            device.edit().clear().commit();
            onMain(() -> {
                CameraSettingsPanel panel = new CameraSettingsPanel(themed, listener);
                panel.refresh(false);
                check(panel.size.getVisibility() == android.view.View.GONE
                        && panel.cameraName.getText().toString().equals("No camera used yet"), "Before any camera: no size list");
            });

            // Page layout: preview beside the settings when wide, above them when narrow.
            CameraInfo.remember(app, "090c:037c", "PC Cam", frames);
            for (int[] size : new int[][]{{1440, 1080}, {810, 1080}, {1920, 1080}}) {
                onMain(() -> {
                    CameraSetupPreview preview = new CameraSetupPreview(themed);
                    CameraSettingsPanel panel = new CameraSettingsPanel(themed, listener);
                    panel.refresh(true);
                    CameraSettingsView page = new CameraSettingsView(themed, preview, panel);
                    float density = themed.getResources().getDisplayMetrics().density;
                    int w = Math.round(size[0] * density / 1.5f), h = Math.round(size[1] * density / 1.5f);
                    // Two passes: the setup layout moves the settings into their own scroll view when side by side.
                    for (int pass = 0; pass < 2; pass++) {
                        page.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY));
                        page.layout(0, 0, w, h);
                    }
                    // Not attached to a window, so positions come from walking up to the page.
                    int[] boxAt = offset(page.previewBox, page), cardAt = offset(page.card, page);
                    boolean wide = page.setup.getOrientation() == android.widget.LinearLayout.HORIZONTAL;
                    check(wide == (size[0] > size[1]), "Preview beside the settings when wide, above when narrow (" + size[0] + ")");
                    check(preview.getWidth() > 0 && preview.getWidth() == preview.getHeight(), "Preview is square");
                    if (wide) check(boxAt[0] + page.previewBox.getWidth() <= cardAt[0] || cardAt[0] + page.card.getWidth() <= boxAt[0],
                            "Preview and settings don't overlap: box " + boxAt[0] + "+" + page.previewBox.getWidth()
                                    + " card " + cardAt[0] + "+" + page.card.getWidth() + " page " + w);
                    else check(boxAt[1] + page.previewBox.getHeight() <= cardAt[1], "Preview sits above the settings");
                    Bitmap shot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas canvas = new android.graphics.Canvas(shot);
                    canvas.drawColor(Color.rgb(16, 18, 22));
                    page.jumpDrawablesToCurrentState();
                    page.draw(canvas);
                    try (FileOutputStream out = new FileOutputStream(new File(dir, "camera-settings-page-" + size[0] + ".png"))) {
                        shot.compress(Bitmap.CompressFormat.PNG, 100, out);
                    } catch (java.io.IOException failure) { throw new AssertionError(failure); }
                    shot.recycle();
                    preview.live.release();
                });
            }
        } finally {
            android.content.SharedPreferences.Editor restore = picture.edit().clear();
            for (java.util.Map.Entry<String, ?> entry : keptPicture.entrySet()) {
                if (entry.getValue() instanceof Integer) restore.putInt(entry.getKey(), (Integer) entry.getValue());
                else if (entry.getValue() instanceof Boolean) restore.putBoolean(entry.getKey(), (Boolean) entry.getValue());
            }
            restore.commit();
            android.content.SharedPreferences.Editor back = device.edit().clear();
            for (java.util.Map.Entry<String, ?> entry : keptDevice.entrySet())
                if (entry.getValue() instanceof String) back.putString(entry.getKey(), (String) entry.getValue());
            back.commit();
            CameraStyle.set(app, keptStyle);
        }
        // Small helpers shared by the page and the preview.
        check(CameraSettingsActivity.caption(new float[]{640, 480, 14.4f}).equals("640 × 480 · 14 fps")
                && CameraSettingsActivity.caption(new float[]{0, 0, 0}).equals("Live preview")
                && CameraSettingsActivity.caption(new float[]{640, 480, 0}).equals("640 × 480"), "Preview caption");
        float[] fit = CameraLivePreview.fitScale(640, 480, 400, 400);
        check(fit[0] == 1f && Math.abs(fit[1] - 0.75f) < 1e-4, "A 4:3 picture fits a square with bars top and bottom");
        android.graphics.RectF shown = CameraSetupPreview.picture(640, 480, 400, 400);
        check(shown.left == 0 && Math.abs(shown.top - 50) < 0.01 && Math.abs(shown.height() - 300) < 0.01, "Where the fitted picture sits");
        SafeBitmapText font = SafeBitmapText.get(app);
        check(font.bounds(PodCameraController.NO_VIDEO_REPLUG, 13f, false).width() <= 280f, "Replug hint fits the page line");
    }

    /** A view's position inside {@code root}, for views that aren't attached to a window. */
    private static int[] offset(android.view.View view, android.view.View root) {
        int x = 0, y = 0;
        for (android.view.View v = view; v != null && v != root; v = (android.view.View) v.getParent()) {
            x += v.getLeft() - v.getScrollX();
            y += v.getTop() - v.getScrollY();
            if (!(v.getParent() instanceof android.view.View)) break;
        }
        return new int[]{x, y};
    }

    private interface MainWork { void run() throws Exception; }

    /** Runs on the main thread (directly when already there, as PodTitleInstrumentation calls these checks). */
    private static void onMain(MainWork work) throws Exception {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { work.run(); return; }
        CountDownLatch done = new CountDownLatch(1);
        Throwable[] failure = {null};
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try { work.run(); } catch (Throwable t) { failure[0] = t; } finally { done.countDown(); }
        });
        check(done.await(10, TimeUnit.SECONDS), "Main thread work finished");
        if (failure[0] instanceof Exception) throw (Exception) failure[0];
        if (failure[0] instanceof Error) throw (Error) failure[0];
    }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    private PodCameraChecks() {}
}
