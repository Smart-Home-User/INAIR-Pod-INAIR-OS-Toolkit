package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Text for Pod pages, in one font everywhere. The regular app process draws with
 * Android's system font ({@link PodFonts}). Isolated app_process helpers must never
 * initialize native fonts, so they draw an image of that same font, which the app
 * renders and sends once per connection; until it arrives they use the bundled atlas.
 */
abstract class SafeBitmapText {
    private static Legacy legacy;
    private static SystemFont system;
    private static SystemAtlas localAtlas;
    private static Export export;
    private static volatile SystemAtlas installed;

    static synchronized SafeBitmapText get(Context context) {
        if (!required(context)) {
            if (system == null) system = new SystemFont();
            return system;
        }
        SystemAtlas received = installed;
        if (received != null) return received;
        // A normal app process (tests and previews) can render the image a helper receives.
        if (fontsUsable()) {
            if (localAtlas == null) localAtlas = SystemAtlas.build();
            if (localAtlas != null) return localAtlas;
        }
        if (legacy == null) legacy = new Legacy(context);
        return legacy;
    }

    /** Package contexts preserve the installed app UID even in a root/shell process. */
    static boolean required(Context context) {
        return android.os.Process.myUid() != context.getApplicationInfo().uid;
    }

    /** Shell and root helpers are not app processes and must never touch native fonts. */
    private static boolean fontsUsable() {
        // App IDs repeat per Android user every 100000 UIDs.
        return android.os.Process.myUid() % 100000 >= android.os.Process.FIRST_APPLICATION_UID;
    }

    static synchronized void fontsChanged() {
        system = null;
        localAtlas = null;
        export = null;
    }

    /** Helper side: replaces the bundled fallback with the app's system-font image. */
    static void install(SafeBitmapText atlas) {
        if (!(atlas instanceof SystemAtlas received)) return;
        synchronized (SafeBitmapText.class) {
            installed = received;
            // get() never returns the bundled fallback again, so its 1.6 MB image can go.
            legacy = null;
        }
    }

    /** Tests: whether the bundled fallback is still held. */
    static synchronized boolean holdsLegacyForTest() { return legacy != null; }

    static boolean installedSystemFont() { return installed != null; }

    /** App side: the system-font image and metrics for the helper. Null if fonts are unusable. */
    static synchronized Export export() {
        if (export != null) return export;
        if (!fontsUsable()) return null;
        if (localAtlas == null) localAtlas = SystemAtlas.build();
        if (localAtlas == null) return null;
        export = localAtlas.toExport();
        return export;
    }

    /** Helper side: validates what the app sent. Returns null on any inconsistency. */
    static SafeBitmapText decode(byte[] png, int[] codepoints, float[] metrics) {
        return SystemAtlas.decode(png, codepoints, metrics);
    }

    record Export(byte[] png, int[] codepoints, float[] metrics) {}

    abstract boolean available();
    abstract float width(String value, float size, boolean bold);
    abstract String ellipsize(String value, float maxWidth, float size, boolean bold);
    /** Ink bounds relative to the left-aligned baseline, using the same geometry as draw. */
    abstract RectF bounds(String value, float size, boolean bold);
    abstract void draw(Canvas canvas, Paint paint, String value, float x, float baseline,
            float size, int color, Paint.Align align, boolean bold);

    static String normalize(String value) {
        if (value == null) return "";
        return value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
                .replace("…", "...").replace('−', '-').replace('—', '-')
                .replace('–', '-').replace('‹', '<').replace('›', '>');
    }

    private static String whitespace(String value) {
        if (value == null) return "";
        return value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
    }

    /** Android's own text drawing, used in the regular app process. */
    private static final class SystemFont extends SafeBitmapText {
        private final Typeface regular = PodFonts.regular(), bold = PodFonts.bold();
        private final ThreadLocal<Paint> measure = ThreadLocal.withInitial(() -> new Paint(Paint.ANTI_ALIAS_FLAG));

        private Paint metrics(float size, boolean strong) {
            Paint paint = measure.get();
            paint.setTypeface(strong ? bold : regular);
            paint.setTextSize(size);
            paint.setTextAlign(Paint.Align.LEFT);
            return paint;
        }

        @Override boolean available() { return true; }

        @Override float width(String value, float size, boolean strong) {
            String text = whitespace(value);
            return text.isEmpty() ? 0f : metrics(size, strong).measureText(text);
        }

        @Override String ellipsize(String value, float maxWidth, float size, boolean strong) {
            String text = whitespace(value);
            if (width(text, size, strong) <= maxWidth) return text;
            String suffix = "…";
            if (width(suffix, size, strong) > maxWidth) return "";
            int end = text.length();
            while (end > 0 && width(text.substring(0, end) + suffix, size, strong) > maxWidth)
                end = text.offsetByCodePoints(end, -1);
            return text.substring(0, end) + suffix;
        }

        @Override RectF bounds(String value, float size, boolean strong) {
            String text = whitespace(value);
            RectF result = new RectF();
            if (text.trim().isEmpty()) return result;
            Path glyphs = new Path();
            metrics(size, strong).getTextPath(text, 0, text.length(), 0f, 0f, glyphs);
            glyphs.computeBounds(result, true);
            return result;
        }

        @Override void draw(Canvas canvas, Paint paint, String value, float x, float baseline,
                float size, int color, Paint.Align align, boolean strong) {
            String text = whitespace(value);
            Typeface typeface = paint.getTypeface();
            float textSize = paint.getTextSize();
            Paint.Align textAlign = paint.getTextAlign();
            paint.setShader(null);
            paint.setColorFilter(null);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(strong ? bold : regular);
            paint.setTextSize(size);
            paint.setTextAlign(align);
            canvas.drawText(text, x, baseline, paint);
            paint.setTypeface(typeface);
            paint.setTextSize(textSize);
            paint.setTextAlign(textAlign);
        }
    }

    /** An image of the system font with its real advances and baseline, for isolated helpers. */
    private static final class SystemAtlas extends SafeBitmapText {
        private static final int VERSION = 2, HEADER = 8, PER_GLYPH = 5, PAD = 1;
        /** Android rounds small text's advances per size; these sizes carry Android's own widths. */
        private static final int MIN_SIZE = 8, MAX_SIZE = 40;
        private static final float EM = 48f;
        private static final int COLUMNS = 16, MAX_GLYPHS = 256, MAX_PNG = 1_500_000;
        /** Beyond ASCII: what Pod text actually uses. Symbols missing from a font fall back to drawn shapes. */
        private static final String EXTRAS = "‘’“”…–—−‹›·•°×µμΔ✓↑↓▾";
        private final Bitmap atlas;
        private final int[] codepoints;
        private final float[] metrics;
        private final int cellWidth, cellHeight, rows, minSize, maxSize;
        private final float em;

        private SystemAtlas(Bitmap atlas, int[] codepoints, float[] metrics) {
            this.atlas = atlas;
            this.codepoints = codepoints;
            this.metrics = metrics;
            em = metrics[1];
            cellWidth = (int) metrics[2];
            cellHeight = (int) metrics[3];
            rows = (codepoints.length + COLUMNS - 1) / COLUMNS;
            minSize = (int) metrics[6];
            maxSize = (int) metrics[7];
        }

        private static int length(int count, int minSize, int maxSize) {
            return HEADER + 2 * count * PER_GLYPH + (maxSize - minSize + 1) * 2 * count;
        }

        private int sized(int size, boolean strong, int index) {
            return HEADER + 2 * codepoints.length * PER_GLYPH
                    + ((size - minSize) * 2 + (strong ? 1 : 0)) * codepoints.length + index;
        }

        static SystemAtlas build() {
            try {
                Typeface[] faces = {PodFonts.regular(), PodFonts.bold()};
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(Color.WHITE);
                paint.setTextSize(EM);
                // Unrounded advances, for sizes outside the per-size table below.
                paint.setSubpixelText(true);
                paint.setLinearText(true);
                paint.setTextAlign(Paint.Align.LEFT);
                List<Integer> chosen = new ArrayList<>();
                for (int cp = 32; cp <= 126; cp++) chosen.add(cp);
                for (int offset = 0; offset < EXTRAS.length();) {
                    int cp = EXTRAS.codePointAt(offset);
                    offset += Character.charCount(cp);
                    String glyph = new String(Character.toChars(cp));
                    boolean both = true;
                    for (Typeface face : faces) { paint.setTypeface(face); both &= paint.hasGlyph(glyph); }
                    if (both) chosen.add(cp);
                }
                int[] codepoints = chosen.stream().mapToInt(Integer::intValue).sorted().toArray();
                int count = codepoints.length;
                float[] metrics = new float[length(count, MIN_SIZE, MAX_SIZE)];
                Rect bounds = new Rect();
                int widest = 1, tallest = 1;
                for (int weight = 0; weight < 2; weight++) {
                    paint.setTypeface(faces[weight]);
                    for (int i = 0; i < count; i++) {
                        String glyph = new String(Character.toChars(codepoints[i]));
                        int base = HEADER + (weight * count + i) * PER_GLYPH;
                        metrics[base] = paint.measureText(glyph);
                        paint.getTextBounds(glyph, 0, glyph.length(), bounds);
                        if (codepoints[i] == ' ' || bounds.isEmpty()) continue;
                        // One transparent pixel around the outline covers antialiasing.
                        metrics[base + 1] = bounds.left - 1;
                        metrics[base + 2] = bounds.top - 1;
                        metrics[base + 3] = bounds.right + 1;
                        metrics[base + 4] = bounds.bottom + 1;
                        widest = Math.max(widest, bounds.width() + 2);
                        tallest = Math.max(tallest, bounds.height() + 2);
                    }
                }
                int cellWidth = widest + 2 * PAD, cellHeight = tallest + 2 * PAD;
                int rows = (count + COLUMNS - 1) / COLUMNS;
                metrics[0] = VERSION; metrics[1] = EM; metrics[2] = cellWidth; metrics[3] = cellHeight;
                metrics[4] = COLUMNS; metrics[5] = count; metrics[6] = MIN_SIZE; metrics[7] = MAX_SIZE;
                Paint sized = new Paint(Paint.ANTI_ALIAS_FLAG);
                float[] advance = new float[2];
                int table = HEADER + 2 * count * PER_GLYPH;
                for (int size = MIN_SIZE; size <= MAX_SIZE; size++) {
                    sized.setTextSize(size);
                    for (int weight = 0; weight < 2; weight++) {
                        sized.setTypeface(faces[weight]);
                        for (int i = 0; i < count; i++) {
                            String glyph = new String(Character.toChars(codepoints[i]));
                            sized.getTextWidths(glyph, advance);
                            metrics[table + ((size - MIN_SIZE) * 2 + weight) * count + i] = advance[0];
                        }
                    }
                }
                Bitmap atlas = Bitmap.createBitmap(COLUMNS * cellWidth, 2 * rows * cellHeight,
                        Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(atlas);
                for (int weight = 0; weight < 2; weight++) {
                    paint.setTypeface(faces[weight]);
                    for (int i = 0; i < count; i++) {
                        int base = HEADER + (weight * count + i) * PER_GLYPH;
                        if (metrics[base + 3] <= metrics[base + 1]) continue;
                        int x = i % COLUMNS * cellWidth + PAD;
                        int y = (weight * rows + i / COLUMNS) * cellHeight + PAD;
                        canvas.drawText(new String(Character.toChars(codepoints[i])),
                                x - metrics[base + 1], y - metrics[base + 2], paint);
                    }
                }
                return new SystemAtlas(atlas, codepoints, metrics);
            } catch (RuntimeException failure) {
                Log.w("INAIRBitmapText", "System font image unavailable");
                return null;
            }
        }

        Export toExport() {
            ByteArrayOutputStream output = new ByteArrayOutputStream(256 * 1024);
            atlas.compress(Bitmap.CompressFormat.PNG, 100, output);
            return new Export(output.toByteArray(), codepoints.clone(), metrics.clone());
        }

        static SystemAtlas decode(byte[] png, int[] codepoints, float[] metrics) {
            if (png == null || codepoints == null || metrics == null || png.length == 0
                    || png.length > MAX_PNG || codepoints.length == 0 || codepoints.length > MAX_GLYPHS
                    || metrics.length < HEADER) return null;
            for (float value : metrics) if (!Float.isFinite(value)) return null;
            if (metrics[0] != VERSION || metrics[1] < 16f || metrics[1] > 128f
                    || metrics[4] != COLUMNS || metrics[5] != codepoints.length
                    || metrics[6] != MIN_SIZE || metrics[7] != MAX_SIZE
                    || metrics.length != length(codepoints.length, MIN_SIZE, MAX_SIZE)) return null;
            int table = HEADER + 2 * codepoints.length * PER_GLYPH;
            for (int i = table; i < metrics.length; i++) {
                int size = MIN_SIZE + (i - table) / (2 * codepoints.length);
                if (metrics[i] < 0f || metrics[i] > 4 * size) return null;
            }
            int cellWidth = (int) metrics[2], cellHeight = (int) metrics[3];
            if (cellWidth != metrics[2] || cellHeight != metrics[3] || cellWidth < 3 || cellHeight < 3
                    || cellWidth > 4 * metrics[1] || cellHeight > 4 * metrics[1]) return null;
            for (int i = 0; i < codepoints.length; i++) {
                if (codepoints[i] < 32 || codepoints[i] > Character.MAX_CODE_POINT
                        || (i > 0 && codepoints[i] <= codepoints[i - 1])) return null;
            }
            int limit = cellWidth - 2 * PAD, height = cellHeight - 2 * PAD;
            for (int glyph = 0; glyph < 2 * codepoints.length; glyph++) {
                int base = HEADER + glyph * PER_GLYPH;
                float left = metrics[base + 1], top = metrics[base + 2];
                float right = metrics[base + 3], bottom = metrics[base + 4];
                if (metrics[base] < 0f || metrics[base] > 4 * metrics[1]) return null;
                if (right <= left) continue;
                if (left != Math.floor(left) || top != Math.floor(top) || right != Math.floor(right)
                        || bottom != Math.floor(bottom) || right - left > limit || bottom - top > height
                        || bottom <= top) return null;
            }
            int rows = (codepoints.length + COLUMNS - 1) / COLUMNS;
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false;
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(png, 0, png.length, options);
                if (options.outWidth != COLUMNS * cellWidth || options.outHeight != 2 * rows * cellHeight)
                    return null;
                options.inJustDecodeBounds = false;
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap atlas = BitmapFactory.decodeByteArray(png, 0, png.length, options);
                if (atlas == null) return null;
                if (atlas.getWidth() != COLUMNS * cellWidth || atlas.getHeight() != 2 * rows * cellHeight) {
                    atlas.recycle();
                    return null;
                }
                return new SystemAtlas(atlas, codepoints.clone(), metrics.clone());
            } catch (RuntimeException | OutOfMemoryError failure) {
                return null;
            }
        }

        private int index(int cp) {
            int found = Arrays.binarySearch(codepoints, cp);
            return found < 0 ? -1 : found;
        }

        private int base(int index, boolean strong) {
            return HEADER + ((strong ? codepoints.length : 0) + index) * PER_GLYPH;
        }

        /** Whitespace becomes spaces; typographic marks the font lacks become plain ones. */
        private String clean(String value) {
            String text = whitespace(value);
            StringBuilder out = null;
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                int next = offset + Character.charCount(cp);
                String replacement = index(cp) >= 0 ? null : switch (cp) {
                    case '…' -> "...";
                    case '–', '—', '−' -> "-";
                    case '‹' -> "<";
                    case '›' -> ">";
                    case '‘', '’' -> "'";
                    case '“', '”' -> "\"";
                    default -> null;
                };
                if (replacement != null && out == null) out = new StringBuilder(text.substring(0, offset));
                if (out != null) out.append(replacement != null ? replacement : text.substring(offset, next));
                offset = next;
            }
            return out == null ? text : out.toString();
        }

        private float advance(int cp, float size, boolean strong) {
            int index = index(cp);
            if (index >= 0) {
                int whole = Math.round(size);
                if (whole == size && whole >= minSize && whole <= maxSize) return metrics[sized(whole, strong, index)];
                return metrics[base(index, strong)] * size / em;
            }
            return Legacy.symbolAdvance(cp, size) + size * .08f;
        }

        @Override boolean available() { return true; }

        @Override float width(String value, float size, boolean strong) {
            String text = clean(value);
            float width = 0f;
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                width += advance(cp, size, strong);
                offset += Character.charCount(cp);
            }
            return width;
        }

        @Override String ellipsize(String value, float maxWidth, float size, boolean strong) {
            String text = clean(value);
            if (width(text, size, strong) <= maxWidth) return text;
            String suffix = index('…') >= 0 ? "…" : "...";
            if (width(suffix, size, strong) > maxWidth) return "";
            int end = text.length();
            while (end > 0 && width(text.substring(0, end) + suffix, size, strong) > maxWidth)
                end = text.offsetByCodePoints(end, -1);
            return text.substring(0, end) + suffix;
        }

        /** Glyph ink relative to its pen position on the baseline; empty for spaces. */
        private RectF glyph(int cp, float size, boolean strong) {
            int index = index(cp);
            if (index < 0) return Legacy.symbolBox(cp, size);
            int base = base(index, strong);
            if (metrics[base + 3] <= metrics[base + 1]) return new RectF();
            float scale = size / em;
            return new RectF(metrics[base + 1] * scale, metrics[base + 2] * scale,
                    metrics[base + 3] * scale, metrics[base + 4] * scale);
        }

        @Override RectF bounds(String value, float size, boolean strong) {
            String text = clean(value);
            RectF result = new RectF();
            float cursor = 0f;
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                RectF rect = glyph(cp, size, strong);
                if (cp != ' ' && !rect.isEmpty()) {
                    rect.offset(cursor, 0f);
                    result.union(rect);
                }
                cursor += advance(cp, size, strong);
                offset += Character.charCount(cp);
            }
            return result;
        }

        @Override void draw(Canvas canvas, Paint paint, String value, float x, float baseline,
                float size, int color, Paint.Align align, boolean strong) {
            String text = clean(value);
            float width = width(text, size, strong);
            float cursor = x - (align == Paint.Align.CENTER ? width * .5f
                    : align == Paint.Align.RIGHT ? width : 0f);
            paint.setShader(null);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            paint.setFilterBitmap(true);
            PorterDuffColorFilter tint = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
            Rect source = new Rect();
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                int index = index(cp);
                RectF destination = glyph(cp, size, strong);
                destination.offset(cursor, baseline);
                if (index >= 0) {
                    int base = base(index, strong);
                    if (metrics[base + 3] > metrics[base + 1]) {
                        int left = index % COLUMNS * cellWidth + PAD;
                        int top = ((strong ? rows : 0) + index / COLUMNS) * cellHeight + PAD;
                        source.set(left, top, left + (int) (metrics[base + 3] - metrics[base + 1]),
                                top + (int) (metrics[base + 4] - metrics[base + 2]));
                        paint.setColorFilter(tint);
                        canvas.drawBitmap(atlas, source, destination, paint);
                        paint.setColorFilter(null);
                    }
                } else if (cp != ' ') {
                    Legacy.drawSymbol(canvas, paint, cp, destination, size, strong);
                }
                cursor += advance(cp, size, strong);
                offset += Character.charCount(cp);
            }
            paint.setColorFilter(null);
            paint.setFilterBitmap(false);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** The bundled atlas: the helper's fallback until the system-font image arrives. */
    private static final class Legacy extends SafeBitmapText {
        private static final int FIRST = 32, LAST = 126, COLUMNS = 16, ROWS = 6;
        private static final int CELL_WIDTH = 40, CELL_HEIGHT = 56, INK_TOP = 8, INK_BOTTOM = 48;
        private final Bitmap atlas;
        private final Rect[][] ink = new Rect[2][LAST - FIRST + 1];

        private Legacy(Context context) {
            Bitmap decoded = null;
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false;
                decoded = BitmapFactory.decodeResource(context.getResources(),
                        R.drawable.inair_font_atlas, options);
                if (decoded != null && (decoded.getWidth() != COLUMNS * CELL_WIDTH
                        || decoded.getHeight() != ROWS * 2 * CELL_HEIGHT)) {
                    decoded.recycle();
                    decoded = null;
                }
            } catch (RuntimeException failure) {
                Log.w("INAIRBitmapText", "Bundled bitmap font unavailable");
            }
            atlas = decoded;
            if (atlas == null) Log.w("INAIRBitmapText", "Showing missing-glyph boxes; no native-font fallback");
            for (int weight = 0; weight < 2; weight++) {
                for (int index = 0; index < ink[weight].length; index++) {
                    int left = CELL_WIDTH, top = INK_BOTTOM, right = -1, bottom = -1;
                    if (atlas != null) {
                        int cellX = index % COLUMNS * CELL_WIDTH;
                        int cellY = (weight * ROWS + index / COLUMNS) * CELL_HEIGHT;
                        for (int y = INK_TOP; y < INK_BOTTOM; y++) {
                            for (int x = 0; x < CELL_WIDTH; x++) {
                                if (Color.alpha(atlas.getPixel(cellX + x, cellY + y)) == 0) continue;
                                left = Math.min(left, x); right = Math.max(right, x);
                                top = Math.min(top, y); bottom = Math.max(bottom, y);
                            }
                        }
                    }
                    ink[weight][index] = right < left ? new Rect()
                            : new Rect(left, top, right + 1, bottom + 1);
                }
            }
        }

        @Override boolean available() { return atlas != null; }

        @Override float width(String value, float size, boolean bold) {
            String text = normalize(value);
            float width = 0f;
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                width += advance(cp, size, bold);
                offset += Character.charCount(cp);
                if (offset < text.length()) width += size * .08f;
            }
            return width;
        }

        @Override String ellipsize(String value, float maxWidth, float size, boolean bold) {
            String text = normalize(value);
            if (width(text, size, bold) <= maxWidth) return text;
            String suffix = "...";
            if (width(suffix, size, bold) > maxWidth) return "";
            int end = text.length();
            while (end > 0 && width(text.substring(0, end) + suffix, size, bold) > maxWidth)
                end = text.offsetByCodePoints(end, -1);
            return text.substring(0, end) + suffix;
        }

        @Override RectF bounds(String value, float size, boolean bold) {
            String text = normalize(value);
            RectF result = new RectF();
            float cursor = 0f;
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                float advance = advance(cp, size, bold);
                if (cp != ' ') {
                    RectF rect = glyphBounds(cp, size, bold);
                    rect.offset(cursor, 0f);
                    result.union(rect);
                }
                cursor += advance + size * .08f;
                offset += Character.charCount(cp);
            }
            return result;
        }

        @Override void draw(Canvas canvas, Paint paint, String value, float x, float baseline,
                float size, int color, Paint.Align align, boolean bold) {
            String text = normalize(value);
            float width = width(text, size, bold);
            float cursor = x - (align == Paint.Align.CENTER ? width * .5f
                    : align == Paint.Align.RIGHT ? width : 0f);
            paint.setShader(null);
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            paint.setFilterBitmap(true);
            PorterDuffColorFilter tint = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
            for (int offset = 0; offset < text.length();) {
                int cp = text.codePointAt(offset);
                RectF destination = glyphBounds(cp, size, bold);
                destination.offset(cursor, baseline);
                if (cp >= FIRST && cp <= LAST && atlas != null && !ink[bold ? 1 : 0][cp - FIRST].isEmpty()) {
                    int index = cp - FIRST;
                    Rect source = new Rect(ink[bold ? 1 : 0][index]);
                    source.offset(index % COLUMNS * CELL_WIDTH,
                            ((bold ? ROWS : 0) + index / COLUMNS) * CELL_HEIGHT);
                    paint.setColorFilter(tint);
                    canvas.drawBitmap(atlas, source, destination, paint);
                    paint.setColorFilter(null);
                } else if (cp != ' ') {
                    drawSymbol(canvas, paint, cp, destination, size, bold);
                }
                cursor += advance(cp, size, bold) + size * .08f;
                offset += Character.charCount(cp);
            }
            paint.setColorFilter(null);
            paint.setFilterBitmap(false);
            paint.setStyle(Paint.Style.FILL);
        }

        private float advance(int cp, float size, boolean bold) {
            if (cp == ' ') return size * .34f;
            if (cp >= FIRST && cp <= LAST && atlas != null) {
                Rect rect = ink[bold ? 1 : 0][cp - FIRST];
                if (!rect.isEmpty()) return rect.width() * size / (INK_BOTTOM - INK_TOP);
            }
            return symbolAdvance(cp, size);
        }

        private RectF glyphBounds(int cp, float size, boolean bold) {
            if (cp >= FIRST && cp <= LAST && atlas != null) {
                Rect rect = ink[bold ? 1 : 0][cp - FIRST];
                if (!rect.isEmpty()) {
                    float width = advance(cp, size, bold);
                    float scale = size / (INK_BOTTOM - INK_TOP);
                    if (cp == '.' || cp == ',') {
                        // Atlas cells center each character's ink independently. A decimal
                        // must sit on the digit baseline, not look like a middle dot; a
                        // comma alone extends slightly below that baseline.
                        float bottom = -size * .15f + (cp == ',' ? size * .15f : 0f);
                        return new RectF(0f, bottom - rect.height() * scale, width, bottom);
                    }
                    if (cp >= 'A' && cp <= 'Z' || cp >= 'a' && cp <= 'z' || cp >= '0' && cp <= '9') {
                        boolean descender = cp == 'g' || cp == 'j' || cp == 'p' || cp == 'q' || cp == 'y';
                        float bottom = -size * .15f + (descender ? size * .10f : 0f);
                        return new RectF(0f, bottom - rect.height() * scale * (descender ? .88f : 1f), width, bottom);
                    }
                    return new RectF(0f, -size + (rect.top - INK_TOP) * scale,
                            width, -size + (rect.bottom - INK_TOP) * scale);
                }
            }
            return symbolBox(cp, size);
        }

        static float symbolAdvance(int cp, float size) {
            if (cp == ' ') return size * .34f;
            if (cp == '°') return size * .28f;
            if (cp == '·' || cp == '•') return size * .18f;
            return size * .6f;
        }

        /** Drawn-shape box for a symbol the atlas lacks, relative to its pen position. */
        static RectF symbolBox(int cp, float size) {
            float width = symbolAdvance(cp, size);
            if (cp == ' ') return new RectF();
            if (cp == '°') return new RectF(0f, -size * .88f, width, -size * .60f);
            if (cp == '·' || cp == '•') return new RectF(0f, -size * .53f, width, -size * .35f);
            return new RectF(0f, -size * .85f, width, -size * .15f);
        }

        static void drawSymbol(Canvas canvas, Paint paint, int cp, RectF box,
                float size, boolean bold) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(.7f, size * (bold ? .075f : .06f)));
            paint.setStrokeCap(Paint.Cap.ROUND);
            if (cp == '°') canvas.drawOval(box, paint);
            else if (cp == '·' || cp == '•') {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawOval(box, paint);
            } else if (cp == 'µ' || cp == 'μ') {
                // The physical unit remains microtesla, not an omitted or substituted prefix.
                Path path = new Path();
                float left = box.left + box.width() * .15f, right = box.right - box.width() * .1f;
                float top = box.top + box.height() * .2f, bottom = box.bottom - box.height() * .2f;
                path.moveTo(left, box.bottom + size * .1f); path.lineTo(left, top);
                path.lineTo(left, bottom - size * .1f);
                path.quadTo((left + right) * .5f, bottom + size * .06f, right, bottom - size * .1f);
                path.lineTo(right, top); path.moveTo(right, bottom - size * .1f); path.lineTo(right, bottom);
                canvas.drawPath(path, paint);
            } else if (cp == '✓') {
                canvas.drawLine(box.left, box.centerY(), box.left + box.width() * .35f, box.bottom, paint);
                canvas.drawLine(box.left + box.width() * .35f, box.bottom, box.right, box.top, paint);
            } else if (cp == '↑' || cp == '↓' || cp == '▾') {
                float end = cp == '↑' ? box.top : box.bottom;
                float start = cp == '↑' ? box.bottom : box.top;
                if (cp != '▾') canvas.drawLine(box.centerX(), start, box.centerX(), end, paint);
                canvas.drawLine(box.left, box.centerY(), box.centerX(), end, paint);
                canvas.drawLine(box.right, box.centerY(), box.centerX(), end, paint);
            } else if (cp == 'Δ') {
                Path path = new Path();
                float inset = Math.max(.7f, size * .04f);
                path.moveTo(box.centerX(), box.top + inset);
                path.lineTo(box.right - inset, box.bottom - inset);
                path.lineTo(box.left + inset, box.bottom - inset);
                path.close();
                canvas.drawPath(path, paint);
            } else {
                // Unknown Unicode or a missing atlas is visibly unavailable; never invoke fonts.
                canvas.drawRect(box, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
