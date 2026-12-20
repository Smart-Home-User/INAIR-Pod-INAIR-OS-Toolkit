package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;

/** Renders popup text for either the app UI or the persistent controller helper. */
final class ModeChipRenderer {
    private static final LruCache<String, byte[]> CACHE = new LruCache<>(16);

    private ModeChipRenderer() {}

    static byte[] render(Context context, String title, String hint, int accentColor) {
        return render(context, title, hint, accentColor, true);
    }

    /** {@code cache} false for cards that can show what was said, so heard words aren't kept in memory. */
    static byte[] render(Context context, String title, String hint, int accentColor, boolean cache) {
        float density = PodUi.scale(context);
        String key = density + "|" + accentColor + "|" + title + "|" + hint;
        byte[] cached = cache ? CACHE.get(key) : null;
        if (cached != null) return cached;

        int horizontalPadding = dp(density, 28);
        int verticalPadding = dp(density, 16);
        int gap = dp(density, 5);
        int maxContentWidth = dp(density, 720);
        TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(PodUi.TEXT);
        titlePaint.setTextSize(dp(density, 20));
        titlePaint.setTypeface(Typeface.DEFAULT_BOLD);
        titlePaint.setTextAlign(Paint.Align.CENTER);
        TextPaint hintPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        hintPaint.setColor(PodUi.SECONDARY);
        hintPaint.setTextSize(dp(density, 18));

        String safeTitle = title == null ? "" : title;
        String safeHint = hint == null ? "" : hint;
        StaticLayout hintLayout = buildHintLayout(safeHint, hintPaint, maxContentWidth);
        float widestHint = 0f;
        if (hintLayout != null) {
            for (int line = 0; line < hintLayout.getLineCount(); line++) {
                widestHint = Math.max(widestHint, hintLayout.getLineWidth(line));
            }
        }
        int contentWidth = Math.min(maxContentWidth, Math.max(dp(density, 440),
                Math.round(Math.max(titlePaint.measureText(safeTitle), widestHint))));
        // StaticLayout retains the width it was measured with. Rebuild it to the final
        // content width so its centered origin never starts outside the bitmap.
        hintLayout = buildHintLayout(safeHint, hintPaint, contentWidth);
        int titleHeight = Math.round(titlePaint.descent() - titlePaint.ascent());
        int hintHeight = hintLayout == null ? 0 : gap + hintLayout.getHeight();
        int width = contentWidth + horizontalPadding * 2;
        int height = verticalPadding * 2 + titleHeight + hintHeight;

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        float stroke = dp(density, 2);
        float radius = dp(density, 18);
        RectF bounds = new RectF(stroke / 2f, stroke / 2f,
                width - stroke / 2f, height - stroke / 2f);
        card.setStyle(Paint.Style.FILL);
        card.setColor(0xF21A2028);
        canvas.drawRoundRect(bounds, radius, radius, card);
        card.setStyle(Paint.Style.STROKE);
        card.setStrokeWidth(stroke);
        card.setColor(accentColor);
        canvas.drawRoundRect(bounds, radius, radius, card);
        float titleBaseline = verticalPadding - titlePaint.ascent();
        String fittedTitle = TextUtils.ellipsize(safeTitle, titlePaint, contentWidth,
                TextUtils.TruncateAt.END).toString();
        canvas.drawText(fittedTitle, width / 2f, titleBaseline, titlePaint);
        if (hintLayout != null) {
            canvas.save();
            canvas.translate((width - hintLayout.getWidth()) / 2f,
                    verticalPadding + titleHeight + gap);
            hintLayout.draw(canvas);
            canvas.restore();
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        bitmap.recycle();
        byte[] png = output.toByteArray();
        if (cache) CACHE.put(key, png);
        return png;
    }

    static byte[] renderGestureGuide(Context context, String title, GestureIconRenderer.Type icon,
            String[] rows, int accent) {
        return renderGestureGuide(context, title, icon, rows, accent, "Active");
    }

    static byte[] renderGestureGuide(Context context, String title, GestureIconRenderer.Type icon,
            String[] rows, int accent, String status) {
        float density = PodUi.scale(context);
        int padding = dp(density, 28), rowGap = dp(density, 10), header = dp(density, 64);
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(PodUi.TEXT); body.setTypeface(Typeface.DEFAULT);
        body.setTextSize(dp(density, 20));
        int content = dp(density, 440);
        for (String row : rows) content = Math.max(content, (int) Math.ceil(body.measureText(row)));
        content = Math.min(content, dp(density, 660));
        TextPaint statusPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        statusPaint.setColor(accent); statusPaint.setTextSize(dp(density, 19));
        statusPaint.setTypeface(Typeface.DEFAULT_BOLD);
        content = Math.min(dp(density, 660), Math.max(content, (int) Math.ceil(statusPaint.measureText(status))));
        StaticLayout statusLayout = StaticLayout.Builder.obtain(status, 0, status.length(), statusPaint, content)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
        int statusHeight = padding + statusLayout.getHeight() + dp(density, 8);
        StaticLayout[] layouts = new StaticLayout[rows.length];
        int height = statusHeight + header + padding;
        for (int i = 0; i < rows.length; i++) {
            layouts[i] = StaticLayout.Builder.obtain(rows[i], 0, rows[i].length(), body, content)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build();
            height += layouts[i].getHeight() + (i == 0 ? 0 : rowGap);
        }
        int width = content + padding * 2;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xF21A2028);
        RectF card = new RectF(density, density, width - density, height - density);
        canvas.drawRoundRect(card, dp(density, 18), dp(density, 18), paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(density, 2)); paint.setColor(accent);
        canvas.drawRoundRect(card, dp(density, 18), dp(density, 18), paint);
        paint.setStyle(Paint.Style.FILL); paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(dp(density, 24)); paint.setColor(PodUi.TEXT);
        float iconSpace = dp(density, 44);
        canvas.save(); canvas.translate(padding, padding); statusLayout.draw(canvas); canvas.restore();
        float start = padding, cy = statusHeight + dp(density, 31);
        canvas.drawText(title, start + iconSpace, cy - (paint.ascent() + paint.descent()) / 2f, paint);
        GestureIconRenderer.draw(canvas, new Paint(Paint.ANTI_ALIAS_FLAG), new android.graphics.Path(),
                icon, start + dp(density, 16), cy, accent, density * 1.3f);
        int y = statusHeight + header;
        for (StaticLayout row : layouts) {
            canvas.save(); canvas.translate(padding, y); row.draw(canvas); canvas.restore();
            y += row.getHeight() + rowGap;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle();
        return output.toByteArray();
    }

    static byte[] renderPodHint(String title, String hint) {
        TextPaint heading = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        heading.setTypeface(Typeface.DEFAULT_BOLD); heading.setTextSize(21); heading.setColor(PodUi.TEXT);
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setTextSize(19); body.setColor(PodUi.SECONDARY);
        // Balanced lines: these short texts wrapped with one word alone on the last line.
        StaticLayout a = StaticLayout.Builder.obtain(title, 0, title.length(), heading, 276)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED).build();
        StaticLayout b = StaticLayout.Builder.obtain(hint, 0, hint.length(), body, 276)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED).build();
        int height = a.getHeight() + b.getHeight() + 46;
        Bitmap bitmap = Bitmap.createBitmap(316, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint background = new Paint(Paint.ANTI_ALIAS_FLAG); background.setColor(0xF21A2028);
        canvas.drawRoundRect(new RectF(0, 0, 316, height), 20, 20, background);
        canvas.save(); canvas.translate(20, 18); a.draw(canvas); canvas.restore();
        canvas.save(); canvas.translate(20, 28 + a.getHeight()); b.draw(canvas); canvas.restore();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle();
        return output.toByteArray();
    }

    /** A card for the Pod's own round screen (316 px wide, like the Pod hints) with an accent edge; empty hint allowed. */
    static byte[] renderPodCard(String title, String hint, int accent) {
        String safeTitle = title == null ? "" : title, safeHint = hint == null ? "" : hint;
        TextPaint heading = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        heading.setTypeface(Typeface.DEFAULT_BOLD); heading.setTextSize(22); heading.setColor(PodUi.TEXT);
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setTextSize(19); body.setColor(PodUi.SECONDARY);
        StaticLayout a = StaticLayout.Builder.obtain(safeTitle, 0, safeTitle.length(), heading, 272)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END).build();
        StaticLayout b = safeHint.isEmpty() ? null : StaticLayout.Builder.obtain(safeHint, 0, safeHint.length(), body, 272)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).setMaxLines(7)
                .setEllipsize(TextUtils.TruncateAt.END).build();
        int height = 40 + a.getHeight() + (b == null ? 0 : 10 + b.getHeight());
        Bitmap bitmap = Bitmap.createBitmap(316, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF card = new RectF(1, 1, 315, height - 1);
        paint.setColor(0xF21A2028);
        canvas.drawRoundRect(card, 20, 20, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(accent);
        canvas.drawRoundRect(card, 20, 20, paint);
        canvas.save(); canvas.translate(22, 20); a.draw(canvas); canvas.restore();
        if (b != null) { canvas.save(); canvas.translate(22, 30 + a.getHeight()); b.draw(canvas); canvas.restore(); }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle();
        return output.toByteArray();
    }

    /**
     * A voice command's yes/no question for the Pod's own screen (VoiceQuestionLayout). {@code buttons}: with No and
     * Yes buttons (the Pod widgets are open, so they take taps); otherwise Volume + / Volume − and a tap answer it.
     * {@code micOn}: the microphone listens (the helper fills the bar as it runs out); off: tapping is the way now.
     * {@code danger}: Yes closes or turns something off, so it's red and No is the default.
     */
    static byte[] renderPodQuestion(String title, boolean danger, boolean micOn, boolean buttons) {
        String safeTitle = title == null ? "" : title;
        int width = VoiceQuestionLayout.CARD_WIDTH;
        int height = buttons ? VoiceQuestionLayout.BUTTONS_HEIGHT : VoiceQuestionLayout.PLAIN_HEIGHT;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        RectF card = new RectF(1, 1, width - 1, height - 1);
        paint.setColor(0xF21A2028);
        canvas.drawRoundRect(card, 20, 20, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2); paint.setColor(PodUi.ACTIVE);
        canvas.drawRoundRect(card, 20, 20, paint);
        paint.setStyle(Paint.Style.FILL);
        TextPaint heading = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        heading.setTypeface(Typeface.DEFAULT_BOLD); heading.setTextSize(22); heading.setColor(PodUi.TEXT);
        StaticLayout a = StaticLayout.Builder.obtain(safeTitle, 0, safeTitle.length(), heading, 272)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END).build();
        float titleTop = (VoiceQuestionLayout.TITLE_TOP + VoiceQuestionLayout.TITLE_BOTTOM - a.getHeight()) / 2f;
        canvas.save(); canvas.translate(22, titleTop); a.draw(canvas); canvas.restore();
        // The microphone and what to do, centered together.
        String say = micOn ? (buttons ? "Say yes or no, or tap" : "Say yes or no")
                : buttons ? "Tap Yes or No" : "Volume + for Yes, Volume − for No";
        TextPaint line = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        line.setTypeface(micOn ? Typeface.create(Typeface.DEFAULT, 600, false) : Typeface.DEFAULT);
        line.setColor(micOn ? PodUi.TEXT : PodUi.SECONDARY);
        line.setTextSize(18);
        while (line.getTextSize() > 13 && line.measureText(say) > 272 - 26) line.setTextSize(line.getTextSize() - 1);
        float group = 18 + 8 + line.measureText(say), start = (width - group) / 2f;
        float baseline = VoiceQuestionLayout.MIC_BASELINE;
        VoiceMicGlyph.draw(canvas, paint, start + 9, baseline - 6, .75f, micOn ? PodUi.CYAN : PodUi.DISABLED_TEXT, !micOn);
        canvas.drawText(say, start + 26, baseline, line);
        if (micOn) {  // The track; the helper fills it as the microphone's time runs out
            paint.setColor(0xFF26324A);
            canvas.drawRoundRect(new RectF(VoiceQuestionLayout.BAR_LEFT, VoiceQuestionLayout.BAR_TOP,
                    VoiceQuestionLayout.BAR_RIGHT, VoiceQuestionLayout.BAR_BOTTOM), 2, 2, paint);
        }
        TextPaint hint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        hint.setTextSize(14); hint.setColor(PodUi.SECONDARY); hint.setTextAlign(Paint.Align.CENTER);
        if (buttons) {
            canvas.drawText("Or press Volume + for Yes, Volume − for No", width / 2f, VoiceQuestionLayout.HINT_BASELINE, hint);
            podQuestionButton(canvas, paint, new RectF(VoiceQuestionLayout.NO_LEFT, VoiceQuestionLayout.BUTTON_TOP,
                    VoiceQuestionLayout.NO_RIGHT, VoiceQuestionLayout.BUTTON_BOTTOM), "No", danger, false);
            podQuestionButton(canvas, paint, new RectF(VoiceQuestionLayout.YES_LEFT, VoiceQuestionLayout.BUTTON_TOP,
                    VoiceQuestionLayout.YES_RIGHT, VoiceQuestionLayout.BUTTON_BOTTOM), "Yes", !danger, danger);
        } else {
            if (micOn) canvas.drawText("Volume + for Yes, Volume − for No", width / 2f,
                    VoiceQuestionLayout.HINT_BASELINE, hint);
            canvas.drawText("Tap the screen to cancel", width / 2f,
                    VoiceQuestionLayout.HINT_BASELINE + (micOn ? 22 : 0), hint);
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle();
        return output.toByteArray();
    }

    /** {@code main}: the default answer (blue, outlined); {@code danger}: a red Yes. */
    private static void podQuestionButton(Canvas canvas, Paint paint, RectF box, String text, boolean main,
            boolean danger) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(danger ? WindowPromptStyle.CLOSE : main ? WindowPromptStyle.ACTIVE : WindowPromptStyle.BUTTON);
        canvas.drawRoundRect(box, 16, 16, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(main ? 2f : 1f);
        paint.setColor(danger ? WindowPromptStyle.CLOSE_BORDER : main ? WindowPromptStyle.FOCUS : WindowPromptStyle.BUTTON_BORDER);
        canvas.drawRoundRect(box, 16, 16, paint);
        paint.setStyle(Paint.Style.FILL);
        TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        label.setTypeface(Typeface.DEFAULT_BOLD); label.setTextSize(21); label.setTextAlign(Paint.Align.CENTER);
        label.setColor(danger ? WindowPromptStyle.CLOSE_TEXT : WindowPromptStyle.BUTTON_TEXT);
        canvas.drawText(text, box.centerX(), box.centerY() - (label.ascent() + label.descent()) / 2f, label);
    }

    static byte[] renderCountdown(Context context, int step, boolean pod) {
        return renderCountdown(context, "Hold to stop Toolkit", Math.max(0, 2f - step * .5f), 2f, pod);
    }

    static byte[] renderCountdown(Context context, String title, float remaining, float total, boolean pod) {
        return renderCountdown(context, title, remaining, total, pod, PodUi.WARNING,
                "Keep holding the touchscreen", "center and Volume button");
    }

    static byte[] renderRecenterProgress(Context context, int step) {
        return renderCountdown(context, "Hold to recenter view", Math.max(.5f, 2f - step * .5f),
                2f, false, PodUi.ACTIVE, "Keep holding the Pod screen", "at the bottom center");
    }

    static byte[] renderEdgeHoldProgress(Context context, boolean top, int step) {
        return renderCountdown(context, top ? "Hold top shortcut" : "Hold bottom shortcut",
                Math.max(.5f, 2f - step * .5f), 2f, false, PodUi.ACTIVE,
                "Keep holding the Pod screen", top ? "at the top center" : "at the bottom center");
    }

    static byte[] renderSideHoldProgress(Context context, boolean right, int step) {
        return renderCountdown(context, right ? "Hold right shortcut" : "Hold left shortcut",
                Math.max(.5f, 2f - step * .5f), 2f, false, PodUi.ACTIVE,
                "Keep holding the Pod screen", right ? "at the right center" : "at the left center");
    }

    private static byte[] renderCountdown(Context context, String title, float remaining, float total,
            boolean pod, int accent, String instruction, String detail) {
        float unit = pod ? 1f : PodUi.scale(context);
        int width = Math.round((pod ? 300 : 496) * unit);
        int height = Math.round(210 * unit);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(unit, unit);
        float w = width / unit;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xF21A2028);
        canvas.drawRoundRect(new RectF(0, 0, w, 210), 20, 20, p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);p.setColor(accent);
        canvas.drawRoundRect(new RectF(1, 1, w-1, 209),20,20,p);p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(PodUi.TEXT); p.setTextSize(22);
        canvas.drawText(title, w / 2, 32, p);
        RectF ring = new RectF(w / 2 - 42, 47, w / 2 + 42, 131);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(6); p.setColor(0xFF6D7884);
        canvas.drawArc(ring, -90, 360, false, p);
        p.setStrokeCap(Paint.Cap.ROUND); p.setColor(accent);
        canvas.drawArc(ring, -90, 360 * remaining / total, false, p);
        p.setStyle(Paint.Style.FILL); p.setColor(PodUi.TEXT); p.setTextSize(24);
        canvas.drawText(String.format(java.util.Locale.ROOT, "%.1fs", remaining), w / 2,
                89 - (p.ascent() + p.descent()) / 2, p);
        p.setTypeface(Typeface.DEFAULT); p.setTextSize(18); p.setColor(PodUi.SECONDARY);
        canvas.drawText(instruction, w / 2, 163, p);
        canvas.drawText(detail, w / 2, 187, p);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output); bitmap.recycle();
        return output.toByteArray();
    }

    private static int dp(float density, float value) {
        return Math.round(density * value);
    }

    private static StaticLayout buildHintLayout(String text, TextPaint paint, int width) {
        if (text == null || text.isBlank()) return null;
        return StaticLayout.Builder
                .obtain(text, 0, text.length(), paint, Math.max(1, width))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }
}
