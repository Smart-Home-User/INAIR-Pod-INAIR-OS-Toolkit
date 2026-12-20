package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** Exercises the live slider's native renderer and output placement without creating a device surface. */
final class DistancePopup873Fixture {
    private static final float EPSILON = .04f;
    private static final int TRACK_ROW = 65;
    private static final int BODY_X = 180;
    private static final int BODY_Y = 52;

    private int checks;

    static int run(Instrumentation inst, Context context) throws Exception {
        DistancePopup873Fixture fixture = new DistancePopup873Fixture();
        fixture.verify(context);
        return fixture.checks;
    }

    private void verify(Context context) throws Exception {
        SafeBitmapText.Export exported = SafeBitmapText.export();
        check(exported != null, "Export the app font used by the privileged renderer");
        SafeBitmapText text = SafeBitmapText.decode(exported.png(), exported.codepoints(), exported.metrics());
        check(text != null && text.available(), "Load the helper's real bitmap font");
        File external = context.getExternalFilesDir(null);
        check(external != null, "Find the Window distance evidence directory");
        File evidence = new File(external, "audit/ordergrid");
        check(evidence.isDirectory() || evidence.mkdirs(), "Create the Window distance evidence directory");
        verifyReturnTitle(context, text, evidence);

        Bitmap card = Bitmap.createBitmap(WindowDistancePopup.WIDTH, WindowDistancePopup.HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            WindowDistancePopup.render(card, text, paint, WindowSceneControl.MIN_DISTANCE, 255,-1);
            check(WindowDistancePopup.feedback(1.3f,1).equals("Closest")
                    && WindowDistancePopup.feedback(9f,-1).equals("Farthest")
                    && WindowDistancePopup.feedback(4f,-1).equals("Moving closer")
                    && WindowDistancePopup.feedback(4f,1).equals("Moving farther")
                    && WindowDistancePopup.feedback(4f,0).isEmpty(), "Direction and endpoint feedback");
            float near = thumbCenter(card);
            WindowDistancePopup.render(card, text, paint, 4.5f, 255,-1);
            float middle = thumbCenter(card);
            WindowDistancePopup.render(card, text, paint, WindowSceneControl.MAX_DISTANCE, 255,-1);
            float far = thumbCenter(card);
            check(near < middle && middle < far, "The live thumb moves toward Closer and Farther with the value");
            check(near < card.getWidth() / 8f && far > card.getWidth() * .875f,
                    "The minimum and maximum distances reach opposite track endpoints");
            check(Math.abs(middle - (near + (far - near) * (4.5f - WindowSceneControl.MIN_DISTANCE)
                    / (WindowSceneControl.MAX_DISTANCE - WindowSceneControl.MIN_DISTANCE))) <= 1f,
                    "The visible thumb uses the Window Controls distance range");

            WindowDistancePopup.render(card, text, paint, 4.5f, 255,-1);
            int fullAlpha = Color.alpha(card.getPixel(BODY_X, BODY_Y));
            WindowDistancePopup.render(card, text, paint, 4.5f, 128,-1);
            int fadedAlpha = Color.alpha(card.getPixel(BODY_X, BODY_Y));
            check(fullAlpha > 220 && Math.abs(fadedAlpha - fullAlpha * (128f / 255f)) <= 2f,
                    "The card fades as a single composite without affecting thumb geometry");
            WindowDistancePopup.render(card, text, paint, 4.5f, 0,-1);
            check(Color.alpha(card.getPixel(BODY_X, BODY_Y)) == 0 && paintedBounds(card, 0, card.getWidth()).isEmpty(),
                    "The final fade leaves no popup pixels");
            WindowDistancePopup.render(card, text, paint, 4.5f, 255,-1);

            var mono = PhysicalFeedbackPlacement.Layout.TWO_D;
            var fullSbs = PhysicalFeedbackPlacement.Layout.FULL_SBS;
            var halfSbs = PhysicalFeedbackPlacement.Layout.HALF_SBS;
            verifyOutput(card, evidence, 1280, 720, mono, "720p");
            verifyOutput(card, evidence, 1920, 1080, mono, "1080p");
            verifyOutput(card, evidence, 3840, 1080, fullSbs, "full-sbs");
            verifyOutput(card, evidence, 1920, 1080, halfSbs, "half-sbs");
            verifyOutput(card, evidence, 810, 1080, mono, null);
            check(placements(card, 1920, 1080, null).isEmpty(), "Unknown output packing suppresses the readout");
        } finally {
            card.recycle();
        }
    }

    private void verifyReturnTitle(Context context, SafeBitmapText text, File evidence) throws Exception {
        String key = GestureNoticePolicy.homeReturnKey("WINDOW_DISTANCE");
        String title = GestureNoticePolicy.content(key).title();
        check("Back to Window distance".equals(title), "The Home return popup uses the short Window distance title");
        var assets = ControllerFeedbackAssets.render(PodUi.podBitmapContext(context));
        for (String name : new String[]{key, key + "_notice"}) {
            byte[] png = assets.get(name);
            check(png != null, "Generate Window distance return artwork for " + name);
            Bitmap image = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.length);
            try {
                if (name.endsWith("_notice")) {
                    check(title.equals(text.ellipsize(title, 800-40-134, 32f, true)), "The compact title fits in full");
                } else {
                    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    paint.setTextSize(24f);
                    check(28f+44f+paint.measureText(title)+28f < image.getWidth(), "The full title leaves both card padding and icon space");
                    check(28f+44f+paint.measureText("Switched back to Window distance gestures") > image.getWidth(),
                            "The previous title would overrun the full card");
                }
                for (var layout : PhysicalFeedbackPlacement.Layout.values()) {
                    int width = layout == PhysicalFeedbackPlacement.Layout.FULL_SBS ? 2560 : 1280;
                    int eyes = layout == PhysicalFeedbackPlacement.Layout.TWO_D ? 1 : 2;
                    var places = PhysicalFeedbackPlacement.place(image.getWidth(), image.getHeight(), width, 720, layout);
                    check(places.size() == eyes, "Return popup has the correct eye count in " + layout);
                    for (int eye = 0; eye < eyes; eye++) {
                        var place = places.get(eye);
                        float inset = place.x() - eye * width / eyes;
                        check(inset > 0 && inset + image.getWidth() * place.scaleX() < width / eyes,
                                "The return card and its title stay inside each eye in " + layout);
                    }
                }
                try (FileOutputStream file = new FileOutputStream(new File(evidence, name + ".png"))) {
                    file.write(png);
                }
            } finally {
                image.recycle();
            }
        }
    }

    private void verifyOutput(Bitmap card, File evidence, int width, int height,
            PhysicalFeedbackPlacement.Layout layout, String capture) throws Exception {
        String label = layout + " " + width + "×" + height;
        int eyes = layout == PhysicalFeedbackPlacement.Layout.TWO_D ? 1 : 2;
        int eyeWidth = width / eyes;
        float compression = layout == PhysicalFeedbackPlacement.Layout.HALF_SBS ? .5f : 1f;
        float decodedWidth = eyeWidth / compression;
        float inset = Math.min(decodedWidth, height) * .035f;
        List<PhysicalFeedbackPlacement.Placement> places = placements(card, width, height, layout);
        check(places.size() == eyes, label + " uses the confirmed number of eye viewports");

        Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(output);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            for (int eye = 0; eye < eyes; eye++) {
                var place = places.get(eye);
                float localLeft = place.x() - eye * eyeWidth;
                float rightInset = (eyeWidth - localLeft - card.getWidth() * place.scaleX()) / compression;
                float bottomInset = height - place.y() - card.getHeight() * place.scaleY();
                check(Math.abs(place.scaleX() / place.scaleY() - compression) <= EPSILON,
                        label + " packs only X for Half SBS");
                check(Math.abs(rightInset - inset) <= EPSILON && Math.abs(bottomInset - inset) <= EPSILON,
                        label + " has equal decoded lower and right margins in eye " + (eye + 1));
                check(localLeft > eyeWidth / 2f && place.y() > height / 2f,
                        label + " keeps the readout in the lower-right corner");
                check(card.getWidth() * place.scaleX() <= eyeWidth * .25f + EPSILON
                                && card.getHeight() * place.scaleY() <= height * .13f + EPSILON,
                        label + " fits the user's compact size");
                if (eye != 0) {
                    var first = places.get(0);
                    check(Math.abs(first.x() - localLeft) <= EPSILON && Math.abs(first.y() - place.y()) <= EPSILON
                                    && Math.abs(first.scaleX() - place.scaleX()) <= EPSILON
                                    && Math.abs(first.scaleY() - place.scaleY()) <= EPSILON,
                            label + " uses the same eye-local position and size without disparity");
                }
                canvas.drawBitmap(card, null, new RectF(place.x(), place.y(),
                        place.x() + place.scaleX() * card.getWidth(),
                        place.y() + place.scaleY() * card.getHeight()), paint);
            }
            for (int eye = 0; eye < eyes; eye++) {
                Rect ink = paintedBounds(output, eye * eyeWidth, (eye + 1) * eyeWidth);
                float rightMargin = ((eye + 1) * eyeWidth - ink.right) / compression;
                float bottomMargin = height - ink.bottom;
                check(!ink.isEmpty() && ink.left > eye * eyeWidth + eyeWidth / 2f && ink.top > height / 2f,
                        label + " actually paints in the intended eye corner");
                check(Math.abs(rightMargin - bottomMargin) <= 3f && rightMargin >= inset - 1f,
                        label + " composite ink retains the intended visible corner margin");
            }
            if (capture != null) {
                File file = new File(evidence, "distance873-live-" + capture + ".png");
                try (FileOutputStream out = new FileOutputStream(file)) {
                    check(output.compress(Bitmap.CompressFormat.PNG, 100, out), label + " writes the rendered evidence");
                }
            }
        } finally {
            output.recycle();
        }
    }

    private List<PhysicalFeedbackPlacement.Placement> placements(Bitmap card, int width, int height,
            PhysicalFeedbackPlacement.Layout layout) {
        return PhysicalFeedbackPlacement.place(card.getWidth(), card.getHeight(), width, height, layout,
                PhysicalFeedbackPlacement.Anchor.DISTANCE_SLIDER);
    }

    private float thumbCenter(Bitmap card) {
        int left = card.getWidth();
        int right = -1;
        for (int x = 0; x < card.getWidth(); x++) {
            int color = card.getPixel(x, TRACK_ROW);
            if (Color.alpha(color) > 240 && Color.red(color) > 224 && Color.green(color) > 224 && Color.blue(color) > 224) {
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        check(right - left >= 12, "Find painted thumb ink on the slider track");
        return (left + right + 1f) / 2f;
    }

    private static Rect paintedBounds(Bitmap bitmap, int left, int right) {
        int[] row = new int[right - left];
        Rect ink = new Rect();
        for (int y = 0; y < bitmap.getHeight(); y++) {
            bitmap.getPixels(row, 0, row.length, left, y, row.length, 1);
            for (int x = 0; x < row.length; x++) {
                if (Color.alpha(row[x]) > 64) ink.union(left + x, y, left + x + 1, y + 1);
            }
        }
        return ink;
    }

    private void check(boolean passed, String reason) {
        if (!passed) throw new AssertionError(reason);
        checks++;
    }
}
