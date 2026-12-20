package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The app drawer's A-Z rail: "#" then A-Z, always in the same places; letters with no apps are
 * dimmed. It stays put while the grid scrolls. Tap a letter to show only the apps whose name
 * starts with it; tap it again to show every app. Dragging along the rail changes the letter
 * as the finger passes letters that have apps; dimmed letters do nothing. The chosen letter
 * stays marked. When the window is too short for every letter at a comfortable size, every
 * other letter (or every third) is drawn, but dragging still reaches all of them. Hover lights
 * the letter under the pointer.
 *
 * <p>Typing keys (743, the main page's settings search): {@link #typing} keys type instead of
 * filtering. A tap types the key under the finger when it lifts (dragging only moves the
 * highlight), nothing stays marked, and the owner swaps "#" (then 0-9, topped by "ABC") and the
 * letters by passing other lists to {@link #setLetters}.
 */
final class DrawerLetterRail extends View {
    /** Smallest comfortable height for one drawn letter, and the most room one letter gets
     *  (a short list of letters stays together in the middle instead of spreading out). */
    static final int MIN_LETTER_DP = 13, MAX_LETTER_DP = 30;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeMark = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** "#" then A to Z. */
    static final List<String> ALL = allLetters();
    /** Typing keys: "#" swaps to {@link #DIGITS}, whose "ABC" swaps back. */
    static final String DIGITS_KEY = "#", LETTERS_KEY = "ABC";
    static final List<String> DIGITS = digitKeys();
    private final boolean typing;
    private final List<String> letters = new ArrayList<>();
    private final java.util.Set<String> available = new java.util.HashSet<>();
    /** Called with the chosen letter, or null to show every app again. */
    private final Consumer<String> onLetter;
    /** The letter the grid is filtered to, or null. */
    private String active;
    private int highlighted = -1;
    private boolean pressed;
    /** Touch state: where the finger went down, whether it has left that letter, and whether
     *  lifting it there clears the filter (it went down on the chosen letter). */
    private int downIndex = -1;
    private boolean moved, clearOnUp;

    DrawerLetterRail(Context context, Consumer<String> onLetter) {
        this(context, onLetter, false);
    }

    /** {@code typing}: each tap hands {@code onLetter} the key typed (see the class note). */
    DrawerLetterRail(Context context, Consumer<String> onLetter, boolean typing) {
        super(context);
        this.onLetter = onLetter;
        this.typing = typing;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(PodUi.dp(context, 12));
        // Cyan marks: a faint cyan circle under the pointer, a cyan one for the chosen letter.
        mark.setColor(Callout.withAlpha(PodUi.CYAN, 44));
        activeMark.setColor(PodUi.CYAN);
        setTag(typing ? "main-search-keys" : "app-drawer-letters");
        setContentDescription(typing ? "Type a letter into the search" : "Show apps starting with a letter");
        setClickable(true);
    }

    /** The letter an app name is filed under: A-Z (accents dropped), or "#" for anything else. */
    static String letterOf(String name) {
        if (name == null) return "#";
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return "#";
        String first = Normalizer.normalize(trimmed.substring(0, trimmed.offsetByCodePoints(0, 1)),
                Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
        return first.length() == 1 && first.charAt(0) >= 'A' && first.charAt(0) <= 'Z' ? first : "#";
    }

    /** Draw every {@code step}-th letter so each drawn letter gets at least {@code minPx}. */
    static int stepFor(int count, int heightPx, int minPx) {
        if (count <= 0 || heightPx <= 0 || minPx <= 0) return 1;
        return Math.max(1, (int) Math.ceil(count * (double) minPx / heightPx));
    }

    private static List<String> digitKeys() {
        List<String> out = new ArrayList<>();
        out.add(LETTERS_KEY);
        for (char digit = '0'; digit <= '9'; digit++) out.add(String.valueOf(digit));
        return java.util.Collections.unmodifiableList(out);
    }

    boolean typing() { return typing; }

    private static List<String> allLetters() {
        List<String> out = new ArrayList<>();
        out.add("#");
        for (char letter = 'A'; letter <= 'Z'; letter++) out.add(String.valueOf(letter));
        return java.util.Collections.unmodifiableList(out);
    }

    /** {@code list} in order; letters outside {@code withApps} are drawn dimmed, and
     *  {@code chosen} (or null) is marked as the letter the grid is filtered to. */
    void setLetters(List<String> list, java.util.Collection<String> withApps, String chosen) {
        boolean same = letters.equals(list) && available.equals(new java.util.HashSet<>(withApps))
                && java.util.Objects.equals(active, chosen);
        letters.clear();
        letters.addAll(list);
        available.clear();
        available.addAll(withApps);
        active = chosen;
        if (!pressed && !same) highlighted = -1;
        invalidate();
    }

    List<String> letters() { return new ArrayList<>(letters); }

    String active() { return active; }

    /** Whether {@code letter} has apps (is drawn bright and can be chosen). */
    boolean hasApps(String letter) { return available.contains(letter); }

    /** Height given to each letter: the space shared out, at most {@link #MAX_LETTER_DP}. */
    private float slot() {
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (letters.isEmpty() || height <= 0) return 0;
        return Math.min(height / (float) letters.size(), PodUi.dp(getContext(), MAX_LETTER_DP));
    }

    /** Top of the letter column, centred in the rail. */
    private float top() {
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        return getPaddingTop() + (height - slot() * letters.size()) / 2f;
    }

    /** Index of the letter at {@code y}; every letter is reachable even when some aren't drawn. */
    int indexAt(float y) {
        float slot = slot();
        if (slot <= 0) return -1;
        int index = (int) Math.floor((y - top()) / slot);
        return Math.max(0, Math.min(letters.size() - 1, index));
    }

    /** Centre of letter {@code index}, for tests and accessibility. */
    float centreOf(int index) { return top() + slot() * index + slot() / 2f; }

    @Override protected void onDraw(Canvas canvas) {
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (letters.isEmpty() || height <= 0) return;
        int step = stepFor(letters.size(), height, PodUi.dp(getContext(), MIN_LETTER_DP));
        float slot = slot(), top = top();
        // Letters shrink a little when they are packed tight, so they never touch.
        // Sized for the letters actually drawn (every step-th), so a short rail stays readable.
        paint.setTextSize(Math.min(PodUi.dp(getContext(), 12), slot * step * .82f));
        float x = getWidth() / 2f;
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float centre = -(metrics.ascent + metrics.descent) / 2f;
        float radius = Math.min(Math.min(getWidth(), PodUi.dp(getContext(), 26)), slot * step * 1.1f) / 2f;
        int chosenIndex = active == null ? -1 : letters.indexOf(active);
        for (int index = 0; index < letters.size(); index++) {
            boolean chosen = index == chosenIndex;
            boolean lit = index == highlighted;
            if (index % step != 0 && !lit && !chosen) continue;
            // A chosen or hovered letter between the drawn ones hides the neighbours it would touch.
            if (!chosen && !lit && (near(index, chosenIndex, step) || near(index, highlighted, step))) continue;
            float y = top + slot * index + slot / 2f;
            boolean usable = available.contains(letters.get(index));
            if (chosen) canvas.drawCircle(x, y, radius, activeMark);
            else if (lit && usable) canvas.drawCircle(x, y, radius, mark);
            // Dark text on the cyan chosen circle; a letter with apps under the pointer in cyan; letters you can tap
            // in muted cyan, the rest dark grey (also under the pointer: tapping them does nothing).
            paint.setColor(chosen ? DrawThumbnail.WELL : lit && usable ? PodUi.CYAN
                    : usable ? PodUi.CYAN_MUTED : Color.rgb(78, 82, 90));
            canvas.drawText(letters.get(index), x, y + centre, paint);
        }
    }

    /** Whether {@code index} is within {@code step} letters of {@code other} (not -1). */
    private static boolean near(int index, int other, int step) {
        return other >= 0 && index != other && Math.abs(index - other) < step;
    }

    @Override public boolean onHoverEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int index = action == MotionEvent.ACTION_HOVER_EXIT ? -1 : indexAt(event.getY());
        if (index != highlighted && !pressed) { highlighted = index; invalidate(); }
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (typing) return typingTouch(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                pressed = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                downIndex = indexAt(event.getY());
                moved = false;
                clearOnUp = downIndex >= 0 && letters.get(downIndex).equals(active);
                highlight(downIndex);
                // Down on the chosen letter waits for the lift (it clears) or a drag away.
                if (!clearOnUp) choose(downIndex);
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                int index = indexAt(event.getY());
                if (index != downIndex) moved = true;
                highlight(index);
                if (moved) choose(index);
                return true;
            }
            case MotionEvent.ACTION_UP -> {
                if (clearOnUp && !moved) onLetter.accept(null);
                performClick();
                release();
                return true;
            }
            case MotionEvent.ACTION_CANCEL -> { release(); return true; }
            default -> { return super.onTouchEvent(event); }
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    /** Typing keys: the key under the finger lights up, and is typed when the finger lifts there. */
    private boolean typingTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                pressed = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                highlight(indexAt(event.getY()));
                return true;
            }
            case MotionEvent.ACTION_MOVE -> { highlight(indexAt(event.getY())); return true; }
            case MotionEvent.ACTION_UP -> {
                int index = indexAt(event.getY());
                performClick();
                release();
                if (index >= 0 && available.contains(letters.get(index))) onLetter.accept(letters.get(index));
                return true;
            }
            case MotionEvent.ACTION_CANCEL -> { release(); return true; }
            default -> { return super.onTouchEvent(event); }
        }
    }

    private void highlight(int index) {
        if (index != highlighted) { highlighted = index; invalidate(); }
    }

    /** Filters to the letter at {@code index}; dimmed letters and the chosen one do nothing. */
    private void choose(int index) {
        if (index < 0) return;
        String letter = letters.get(index);
        if (available.contains(letter) && !letter.equals(active)) onLetter.accept(letter);
    }

    private void release() {
        pressed = false;
        downIndex = -1;
        moved = false;
        clearOnUp = false;
        highlighted = -1;
        invalidate();
    }
}
