package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/** Checks the shipped orbital wallpaper, horizon, translucency and shared bitmap sizes. */
final class Backdrop978Fixture {
    /** 48 reference points in the approved backdrop, each a 9 x 9 block mean. */
    private static final int[] X = {200, 690, 1180, 1670, 2160, 2650, 3140, 3630};
    private static final int[] Y = {150, 530, 910, 1290, 1670, 2050};
    private static final int[] V = {
            0x000104, 0x000109, 0x000003, 0x000003, 0x000104, 0x000209, 0x000103, 0x000001,
            0x000107, 0x01030a, 0x00030b, 0x000105, 0x000208, 0x00091a, 0x071a23, 0x000003,
            0x000105, 0x2e383d, 0x031c2d, 0x163644, 0x172f39, 0x031e2c, 0x010e1d, 0x00091a,
            0x060507, 0x000209, 0x021221, 0x000b1a, 0x000207, 0x000105, 0x00091b, 0x000511,
            0x140e13, 0x060d1b, 0x02050f, 0x040813, 0x000414, 0x16283b, 0x000414, 0x000107,
            0x000108, 0x2c282d, 0x010611, 0x47444b, 0x000003, 0x000002, 0x030e1d, 0x000511};
    /** The horizon's rim in the middle of the picture (row of its bluest pixel). */
    private static final int HORIZON = 1592;
    private final Context context;
    private int checks;

    private Backdrop978Fixture(Instrumentation inst) {
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Backdrop978Fixture f = new Backdrop978Fixture(inst);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap picture = BitmapFactory.decodeResource(f.context.getResources(), R.drawable.toolkit_starfield, options);
        f.check(picture != null && picture.getWidth() == 3840 && picture.getHeight() == 2160,
                "The backdrop picture is 3840 x 2160");
        f.chosen(picture);
        f.horizon(picture);
        picture.recycle();
        f.noCardLayer();
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            try {
                f.drawn();
                f.memory();
                f.rimThroughCards();
            } catch (Throwable e) {
                failure[0] = e;
            }
        });
        if (failure[0] instanceof Exception e) throw e;
        if (failure[0] instanceof Error e) throw e;
        return f.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static int blockMean(Bitmap image, int x, int y) {
        long r = 0, g = 0, b = 0;
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int c = image.getPixel(x + dx, y + dy);
                r += Color.red(c);
                g += Color.green(c);
                b += Color.blue(c);
            }
        return Color.rgb((int) (r / 81), (int) (g / 81), (int) (b / 81));
    }

    private static boolean near(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) <= 3 && Math.abs(Color.green(a) - Color.green(b)) <= 3
                && Math.abs(Color.blue(a) - Color.blue(b)) <= 3;
    }

    private void chosen(Bitmap picture) {
        int matched = 0;
        StringBuilder first = new StringBuilder();
        for (int row = 0; row < Y.length; row++)
            for (int col = 0; col < X.length; col++) {
                int expected = 0xff000000 | V[row * X.length + col], got = blockMean(picture, X[col], Y[row]);
                if (near(expected, got)) matched++;
                else if (first.length() == 0)
                    first.append(" (first difference at ").append(X[col]).append(',').append(Y[row]).append(": ")
                            .append(Integer.toHexString(got & 0xffffff)).append(" instead of ")
                            .append(Integer.toHexString(expected & 0xffffff)).append(')');
            }
        check(matched == V.length, "978: backdrop comparison: " + matched + " of "
                + V.length + " sample points match" + first);
    }

    /** The Earth's rim in the middle: a blue line at the approved row, dark sky above it, the lit night side below it. */
    private void horizon(Bitmap picture) {
        int best = 0, at = 0;
        for (int y = 1500; y < 2160; y++) {
            int blue = Color.blue(picture.getPixel(1920, y));
            if (blue > best) {
                best = blue;
                at = y;
            }
        }
        check(Math.abs(at - HORIZON) <= 4 && Math.abs(best - 69) <= 3, "The rim is at row " + at + " (blue " + best + ")");
        check(Color.blue(picture.getPixel(1920, at - 150)) <= 45, "Dark sky above it");
        int below = Color.blue(picture.getPixel(1920, Math.min(2159, at + 40)));
        check(Math.abs(below - 39) <= 3 && below < best, "The Earth below it is lit but darker than the rim (blue " + below + ")");
    }

    /** 976's layer that kept the glow behind cards stays gone (the picture shows through cards, as since 977). */
    private void noCardLayer() {
        boolean gone;
        try {
            Class.forName("app.inairos.toolkit.GlowPlates");
            gone = false;
        } catch (ClassNotFoundException expected) {
            gone = true;
        }
        check(gone, "No layer keeps the picture behind the cards");
    }

    /** As the app draws it: covering the window, centred, at the Pod's three window sizes and a wider window. */
    private void drawn() throws Exception {
        Field field = ToolkitStarfield.class.getDeclaredField("destination");
        field.setAccessible(true);
        for (int[] size : new int[][]{{1440, 1080}, {810, 1080}, {1920, 1080}, {1920, 944}}) {
            int w = size[0], h = size[1];
            ToolkitStarfield backdrop = new ToolkitStarfield(context);
            backdrop.setBounds(0, 0, w, h);
            RectF at = (RectF) field.get(backdrop);
            float scale = Math.max(w / 3840f, h / 2160f);
            check(Math.abs(at.width() - 3840 * scale) < 0.5f && Math.abs(at.height() - 2160 * scale) < 0.5f
                            && Math.abs(at.centerX() - w / 2f) < 0.5f && Math.abs(at.centerY() - h / 2f) < 0.5f,
                    "Drawn at " + w + " x " + h + ": covering the window, centred (" + at + ")");
            if (h != 1080) continue;
            Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            backdrop.draw(new Canvas(frame));
            File file = new File(context.getExternalFilesDir(null), "backdrop-978-" + w + ".png");
            try (FileOutputStream out = new FileOutputStream(file)) {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, out), "Save " + file.getName());
            } finally {
                frame.recycle();
            }
        }
    }

    /**
     * 977's memory saving still holds with the new picture: a window up to 1920 x 1080 draws a 1920 x 1080 copy shared
     * by every page; a bigger window draws the full picture; both look the same at a 1080-high window.
     */
    private void memory() throws Exception {
        Field textureField = ToolkitStarfield.class.getDeclaredField("texture");
        textureField.setAccessible(true);
        Bitmap shared = null;
        for (int[] size : new int[][]{{1440, 1080}, {810, 1080}, {1920, 1080}, {960, 540}}) {
            ToolkitStarfield backdrop = new ToolkitStarfield(context);
            backdrop.setBounds(0, 0, size[0], size[1]);
            Bitmap used = (Bitmap) textureField.get(backdrop);
            check(used != null && used.getWidth() == 1920 && used.getHeight() == 1080,
                    "A " + size[0] + " x " + size[1] + " window uses the 1920 x 1080 copy ("
                            + (used == null ? "none" : used.getWidth() + " x " + used.getHeight()) + ")");
            check(shared == null || used == shared, "...one copy shared by every window that size or smaller");
            shared = used;
        }
        ToolkitStarfield big = new ToolkitStarfield(context);
        big.setBounds(0, 0, 2880, 2160);
        Bitmap full = (Bitmap) textureField.get(big);
        check(full != null && full.getWidth() == 3840 && full.getHeight() == 2160,
                "A bigger window (2880 x 2160) uses the full 3840 x 2160 picture");
        ToolkitStarfield window = new ToolkitStarfield(context);
        window.setBounds(0, 0, 1440, 1080);
        Bitmap fromHalf = Bitmap.createBitmap(1440, 1080, Bitmap.Config.ARGB_8888);
        Bitmap fromFull = Bitmap.createBitmap(1440, 1080, Bitmap.Config.ARGB_8888);
        window.draw(new Canvas(fromHalf));
        textureField.set(window, full);
        window.draw(new Canvas(fromFull));
        try {
            int[] a = new int[1440], b = new int[1440];
            long sum = 0;
            int most = 0;
            for (int y = 0; y < 1080; y++) {
                fromHalf.getPixels(a, 0, 1440, 0, y, 1440, 1);
                fromFull.getPixels(b, 0, 1440, 0, y, 1440, 1);
                for (int x = 0; x < 1440; x++) {
                    int d = Math.max(Math.abs(Color.red(a[x]) - Color.red(b[x])), Math.max(
                            Math.abs(Color.green(a[x]) - Color.green(b[x])), Math.abs(Color.blue(a[x]) - Color.blue(b[x]))));
                    sum += d;
                    most = Math.max(most, d);
                }
            }
            double mean = sum / (1440.0 * 1080.0);
            check(mean <= 0.5 && most <= 24, "The copy looks the same as the full picture at 1440 x 1080 (mean "
                    + Math.round(mean * 100) / 100.0 + ", largest " + most + " levels)");
        } finally {
            fromHalf.recycle();
            fromFull.recycle();
        }
    }

    private static double meanBlue(Bitmap image, int x0, int y0, int w, int h) {
        long sum = 0;
        for (int y = y0; y < y0 + h; y++) for (int x = x0; x < x0 + w; x++) sum += Color.blue(image.getPixel(x, y));
        return sum / (double) (w * h);
    }

    /** A see-through card over the horizon shows the rim: the card's band at the rim is bluer than its sky above. */
    private void rimThroughCards() {
        int w = 1440, h = 1080;
        FrameLayout host = new FrameLayout(context);
        host.setBackground(new ToolkitStarfield(context));
        View card = new View(context);
        card.setBackground(GlassSurface.panel(context, 16));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(600, 160);
        params.leftMargin = 420;
        params.topMargin = HORIZON / 2 - 85;
        host.addView(card, params);
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, w, h);
        Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        host.draw(new Canvas(frame));
        try {
            double sky = meanBlue(frame, 500, HORIZON / 2 - 70, 440, 15), rim = meanBlue(frame, 500, HORIZON / 2 - 4, 440, 12);
            check(rim >= sky + 7 && rim <= sky + 12, "978: the rim shows through a card (blue " + Math.round(rim)
                    + " at the rim against " + Math.round(sky) + " in the sky above)");
        } finally {
            frame.recycle();
        }
    }
}
