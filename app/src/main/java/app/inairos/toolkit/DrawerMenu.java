package app.inairos.toolkit;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/**
 * Right-click / long-press menu for the app drawer: a card next to the item that was clicked,
 * with the item's icon and name at the top and rows below, risky rows in red. Menus opened
 * from a button (Sort, Keyboard, Menu, the selection bar) drop down under it instead. The item or
 * button that opened the menu stays highlighted while it is open. Like
 * {@link PodUi.Selector} it lives in an overlay inside the Activity's content frame (no
 * PopupWindow or Dialog), so a click outside or Back/Escape closes it and nothing leaks
 * through to the drawer underneath.
 */
final class DrawerMenu {
    /** One row. {@code stayOpen} rows swap the menu's rows (a submenu) instead of closing it.
     *  A CHOICE that is {@code checked} (the current one of a list) shows a check mark at the
     *  end and is bold; an OPTION is on/off and shows a switch at the end instead, so "pick
     *  one" and "turn on or off" never look alike. A SETTING is an on/off option that belongs
     *  to the menu as a whole rather than to its list (the keyboard menu's "Show when the drawer
     *  opens"): its own rounded card, no divider above it, and an optional quieter note below
     *  (the label's text after a line break). {@code icon} (0 for none) is a small gray icon at
     *  the start. A HEADER row is a group's name. A CHECK is one item of a list you pick several
     *  from (which smart folders show): a square box at the end, filled white with a dark check
     *  when picked, an empty gray outline when not; a SOME box (Select all while only some are
     *  picked) is filled white with a dark dash. A STATUS row opens a feature's own
     *  menu and shows its state at the end: a green dot and "On", or a gray dot and "Off"; a
     *  VALUE row opens a list of choices and shows the current one in gray at the end.
     *  Lines: rows have no line between them. A line goes under the title, above each
     *  HEADER, above a DIVIDER row (a group break the caller asks for), above the first of a run
     *  of DANGER rows and above BACK; a SETTING is set apart by its own card instead.
     *  Fixed rows: rows before a SCROLL row stay put above the list (Show smart folders and
     *  Select all), and a BACK row at the end stays put below it; only the rows between scroll. */
    record Row(String label, Style style, boolean stayOpen, boolean checked, int icon, Runnable action, String app) {
        Row(String label, Style style, boolean stayOpen, boolean checked, int icon, Runnable action) {
            this(label, style, stayOpen, checked, icon, action, null);
        }

        enum Style { NORMAL, DANGER, HEADER, CHOICE, OPTION, SETTING, CHECK, SOME, DIVIDER, BACK, SCROLL, STATUS,
            VALUE, CENTERED_HEADER, CAPTION }

        static Row of(String label, Runnable action) { return new Row(label, Style.NORMAL, false, false, 0, action); }
        static Row danger(String label, Runnable action) { return new Row(label, Style.DANGER, false, false, 0, action); }
        static Row submenu(String label, Runnable action) { return new Row(label, Style.NORMAL, true, false, 0, action); }
        /** One item of a list you pick several from; keeps the menu open. */
        static Row check(String label, boolean checked, Runnable action) {
            return new Row(label, Style.CHECK, true, checked, 0, action);
        }
        /** The Select all box over such a list: ticked when all {@code total} are picked, empty
         *  when none, a dash when only some. */
        static Row checkAll(String label, int picked, int total, Runnable action) {
            return picked > 0 && picked < total ? new Row(label, Style.SOME, true, false, 0, action)
                    : check(label, picked > 0 && picked == total, action);
        }
        /** Opens a feature's own menu; shows whether the feature is on at the end. */
        static Row status(String label, boolean on, Runnable action) {
            return new Row(label, Style.STATUS, true, on, 0, action);
        }
        /** Opens a list of choices; shows the current {@code value} at the end ("Icon size  Medium"). */
        static Row value(String label, String value, Runnable action) {
            return new Row(label + "\n" + value, Style.VALUE, true, false, 0, action);
        }
        /** A line between two groups of rows. */
        static Row divider() { return new Row("", Style.DIVIDER, true, false, 0, null); }
        /** The rows above this stay fixed at the top; only the rows below it scroll. A line
         *  separates the two. */
        static Row scrollFrom() { return new Row("", Style.SCROLL, true, false, 0, null); }
        /** Back to the menu this submenu came from; a line sits above it. */
        static Row back(String label, Runnable action) { return new Row(label, Style.BACK, true, false, 0, action); }
        /** One of a list of choices; keeps the menu open, so the new check mark shows straight away. */
        static Row choice(String label, boolean checked, Runnable action) {
            return new Row(label, Style.CHOICE, true, checked, 0, action);
        }
        /** One of a list of choices that closes the menu once picked (a dropdown such as Sort). */
        static Row pick(String label, boolean checked, Runnable action) {
            return new Row(label, Style.CHOICE, false, checked, 0, action);
        }
        /** An on/off option; keeps the menu open. */
        static Row option(String label, boolean on, Runnable action) {
            return new Row(label, Style.OPTION, true, on, 0, action);
        }
        /** An on/off setting for the whole menu, in its own card; {@code note} (or null) sits below. */
        static Row setting(String label, String note, boolean on, Runnable action) {
            return new Row(note == null ? label : label + "\n" + note, Style.SETTING, true, on, 0, action);
        }
        static Row header(String label) { return new Row(label, Style.HEADER, true, false, 0, null); }
        static Row centeredHeader(String label) { return new Row(label, Style.CENTERED_HEADER, true, false, 0, null); }
        static Row caption(String label) { return new Row(label, Style.CAPTION, true, false, 0, null); }

        Row icon(int resource) { return new Row(label, style, stayOpen, checked, resource, action, app); }
        /** Shows this app's icon at the row's start (lists of apps, not actions). */
        Row app(String packageName) { return new Row(label, style, stayOpen, checked, icon, action, packageName); }
        boolean danger() { return style == Style.DANGER; }
        boolean header() { return style == Style.HEADER || style == Style.CENTERED_HEADER; }
    }

    static final String TAG = "app-drawer-menu";
    /** Menus fit their longest row (was a fixed 280): a little wider than that row's text,
     *  its icon and its check mark or switch, so the Sort dropdown is narrow and the keyboard
     *  menu's "Show when the drawer opens" stays on one line. Never narrower than MIN or wider
     *  than MAX (or the window). */
    static final int MIN_WIDTH_DP = 160, MAX_WIDTH_DP = 360, SLACK_DP = 8;
    /** An app row's icon. */
    static final int APP_ICON_DP = 28;
    /** The footer note can wrap to this many lines before it widens the menu. */
    static final int NOTE_LINES = 2;

    private final Activity activity;
    private final View anchor;
    private final FrameLayout host;
    private final FrameLayout scrim;
    private final LinearLayout card;
    private final LinearLayout headerRow;
    private final LinearLayout rows;
    /** Rows fixed above and below the scrolling list (see {@link Row.Style#SCROLL}, BACK). */
    private final LinearLayout topRows, bottomRows;
    private final ToolkitScrollView rowScroll;
    private final TextView title;
    /** Small gray line under the title (an app's package name); hidden when there is none. */
    private final TextView subtitle;
    /** Read-only explanation below the Window choices. Hidden in other menus. */
    private final TextView note;
    private final Runnable onClosed;
    /** Loads the icons of app rows ({@link Row#app}); rows show none without it. */
    private AppIconLoader appIcons;
    /** True for menus opened from a button: placed under it rather than beside it. */
    private final boolean dropDown;
    /** Row-list height limit last applied for a drop-down, so it is only re-measured once. */
    private int rowsCap = -1;
    private boolean open;
    /** How many rows the list showed last, so refreshing the same list keeps its scroll place. */
    private int shownRows = -1;
    /** The card width that fits the rows, the most it may be, and whether it has grown by the
     *  scroll rail's gutter because the rows scroll (see {@link #widenForRail}). */
    private int fittedWidth, widestAllowed;
    private boolean railRoom;

    private DrawerMenu(Activity activity, View anchor, FrameLayout host, View icon,
            String titleText, Runnable onClosed, boolean dropDown) {
        this.activity = activity;
        this.anchor = anchor;
        this.host = host;
        this.onClosed = onClosed;
        this.dropDown = dropDown;
        scrim = new FrameLayout(activity) {
            @Override public boolean onTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_UP) close();
                return true;
            }

            @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
                super.dispatchGenericMotionEvent(event);
                return true;
            }

            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                int code = event.getKeyCode();
                if (code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                        close();
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }

            /** Keep keyboard focus inside the menu while it is open. */
            @Override public View focusSearch(View focused, int direction) {
                return FocusFinder.getInstance().findNextFocus(this, focused, direction);
            }
        };
        scrim.setTag(TAG);
        scrim.setFocusable(true);
        scrim.setFocusableInTouchMode(true);
        scrim.setDefaultFocusHighlightEnabled(false);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.BORDER, 14, activity, 1));
        card.setElevation(dp(8));
        card.setPadding(0, dp(6), 0, dp(6));
        card.setClickable(true);
        card.setTag(TAG + "-card");
        // Hidden until placed beside the item, so it never flashes at the top-left corner.
        card.setVisibility(View.INVISIBLE);
        LinearLayout header = new LinearLayout(activity);
        headerRow = header;
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(8), dp(14), dp(10));
        if (icon != null) {
            header.addView(icon, new LinearLayout.LayoutParams(dp(30), dp(30)));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        title = PodUi.readingText(activity, titleText, 16, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // Long package names lose their middle, keeping the start and the telling end.
        subtitle = PodUi.readingText(activity, "", 12.5f, PodUi.SECONDARY);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        subtitle.setTag(TAG + "-subtitle");
        subtitle.setVisibility(View.GONE);
        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(title, new LinearLayout.LayoutParams(-1, -2));
        titles.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        if (icon != null) titleParams.setMarginStart(dp(10));
        header.addView(titles, titleParams);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        note = PodUi.readingText(activity, "", 12.5f, PodUi.SECONDARY);
        note.setTag(TAG + "-note");
        note.setPadding(dp(10), dp(7), dp(10), dp(7));
        note.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        note.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        note.setVisibility(View.GONE);
        topRows = new LinearLayout(activity);
        topRows.setOrientation(LinearLayout.VERTICAL);
        topRows.setTag(TAG + "-top");
        card.addView(topRows, new LinearLayout.LayoutParams(-1, -2));
        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        // A long folder list scrolls inside the card instead of running off the window.
        rowScroll = new ToolkitScrollView(activity);
        rowScroll.setAdaptiveRailGutter(true);
        rowScroll.setPalette(PodUi.DIALOG_FILL, PodUi.BORDER, PodUi.BLUE);
        rowScroll.setHorizontalScrollBarEnabled(false);
        rowScroll.setMaximumHeight(Math.max(dp(160), host.getHeight() - dp(120)));
        rowScroll.addView(rows, new FrameLayout.LayoutParams(-1, -2));
        card.addView(rowScroll, new LinearLayout.LayoutParams(-1, -2));
        bottomRows = new LinearLayout(activity);
        bottomRows.setOrientation(LinearLayout.VERTICAL);
        bottomRows.setTag(TAG + "-bottom");
        card.addView(bottomRows, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.setMargins(dp(8), dp(4), dp(8), dp(2));
        card.addView(note, noteParams);
        scrim.addView(card, new FrameLayout.LayoutParams(dp(MIN_WIDTH_DP), -2, Gravity.TOP | Gravity.START));
    }

    /** Opens a menu next to {@code anchor}; null when the Activity has no content frame. */
    static DrawerMenu show(Activity activity, View anchor, View icon, String title,
            List<Row> rows, Runnable onClosed) {
        return open(activity, anchor, icon, title, null, rows, onClosed, false);
    }

    /** As {@link #show}, with a small gray line under the title. */
    static DrawerMenu show(Activity activity, View anchor, View icon, String title, String subtitle,
            List<Row> rows, Runnable onClosed) {
        return open(activity, anchor, icon, title, subtitle, rows, onClosed, false);
    }

    /** Opens a menu under the button {@code anchor}, its right edge lined up with the button's. */
    static DrawerMenu showBelow(Activity activity, View anchor, View icon, String title,
            List<Row> rows, Runnable onClosed) {
        return open(activity, anchor, icon, title, null, rows, onClosed, true);
    }

    /** As {@link #showBelow}, with a small gray line under the title. */
    static DrawerMenu showBelow(Activity activity, View anchor, View icon, String title, String subtitle,
            List<Row> rows, Runnable onClosed) {
        return open(activity, anchor, icon, title, subtitle, null, rows, onClosed, true);
    }

    /** As {@link #showBelow}, with a read-only information card after the choices. */
    static DrawerMenu showBelowWithNote(Activity activity, View anchor, View icon, String title,
            CharSequence note, List<Row> rows, Runnable onClosed) {
        return open(activity, anchor, icon, title, null, note, rows, onClosed, true);
    }

    private static DrawerMenu open(Activity activity, View anchor, View icon, String title,
            String subtitle, List<Row> rows, Runnable onClosed, boolean dropDown) {
        return open(activity, anchor, icon, title, subtitle, null, rows, onClosed, dropDown);
    }

    private static DrawerMenu open(Activity activity, View anchor, View icon, String title,
            String subtitle, CharSequence noteText, List<Row> rows, Runnable onClosed, boolean dropDown) {
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout host)) return null;
        DrawerMenu menu = new DrawerMenu(activity, anchor, host, icon, title, onClosed, dropDown);
        if (noteText != null) {
            menu.note.setBackground(menu.settingFill(Color.rgb(38, 40, 45)));
            menu.note.setText(noteText);
            menu.note.setVisibility(View.VISIBLE);
        }
        menu.setRows(title, subtitle, rows);
        host.addView(menu.scrim, new FrameLayout.LayoutParams(-1, -1));
        menu.open = true;
        anchor.setSelected(true);
        menu.scrim.requestFocus();
        menu.card.post(menu::position);
        return menu;
    }

    boolean isOpen() { return open; }

    /** The loader for app rows' icons (the page's own, closed with the page). */
    void setAppIcons(AppIconLoader loader) { appIcons = loader; }

    /** Replaces the title and rows, e.g. for the "Move to folder" list. */
    void setRows(String titleText, List<Row> list) { setRows(titleText, null, list); }

    /** Replaces the title, the line under it (none when null) and the rows. */
    void setRows(String titleText, String subtitleText, List<Row> list) {
        setRows(titleText, subtitleText, list, false);
    }

    /** A named settings list uses its heading as well as its choices to size the card. */
    void setChoiceRows(String titleText, List<Row> list) {
        setRows(titleText, null, list, true);
    }

    private void setRows(String titleText, String subtitleText, List<Row> list, boolean fitTitle) {
        // The same list redrawn (a box ticked further down) stays where it was scrolled to; a
        // different list (a submenu, Back) starts at the top.
        boolean sameList = titleText.contentEquals(title.getText()) && list.size() == shownRows;
        shownRows = list.size();
        title.setSingleLine(!fitTitle);
        if (fitTitle) title.setMaxLines(2);
        title.setText(titleText);
        subtitle.setText(subtitleText == null ? "" : subtitleText);
        subtitle.setVisibility(subtitleText == null ? View.GONE : View.VISIBLE);
        int split = -1;
        for (int index = 0; index < list.size() && split < 0; index++)
            if (list.get(index).style() == Row.Style.SCROLL) split = index;
        int end = list.size();
        if (end > 0 && list.get(end - 1).style() == Row.Style.BACK) end--;
        List<Row> top = split < 0 ? List.of() : list.subList(0, split);
        List<Row> middle = list.subList(split < 0 ? 0 : split + 1, Math.max(split + 1, end));
        List<Row> bottom = list.subList(end, list.size());
        topRows.removeAllViews();
        rows.removeAllViews();
        bottomRows.removeAllViews();
        fill(topRows, top, true);
        // The line between the fixed rows and the list stays with the fixed rows.
        if (!top.isEmpty() && !middle.isEmpty()) addLine(topRows, false, null);
        fill(rows, middle, top.isEmpty());
        fill(bottomRows, bottom, top.isEmpty() && middle.isEmpty());
        topRows.setVisibility(top.isEmpty() ? View.GONE : View.VISIBLE);
        bottomRows.setVisibility(bottom.isEmpty() ? View.GONE : View.VISIBLE);
        fitWidth(list, sameList, fitTitle);
        if (!sameList) rowScroll.scrollTo(0, 0);
        if (open) card.post(this::position);
    }

    /** Adds {@code list}'s rows to {@code target} with the lines between groups (see {@link Row});
     *  {@code first} when these are the menu's first rows, right under the title. */
    private void fill(LinearLayout target, List<Row> list, boolean first) {
        for (int index = 0; index < list.size(); index++) {
            Row row = list.get(index);
            Row before = index > 0 ? list.get(index - 1) : null;
            boolean top = first && index == 0;
            boolean line = row.style() != Row.Style.SETTING && (top || row.header()
                    || row.style() == Row.Style.DIVIDER || row.style() == Row.Style.BACK
                    || (row.danger() && (before == null || !before.danger())));
            // A DIVIDER row is only its line.
            if (line && !(before != null && before.style() == Row.Style.DIVIDER)) addLine(target, top, row.style());
            if (row.style() == Row.Style.DIVIDER) continue;
            if (row.style() == Row.Style.CAPTION) {
                TextView caption = PodUi.readingText(activity, row.label(), 12.5f, PodUi.SECONDARY);
                caption.setTag(TAG + "-current-window");
                caption.setPadding(dp(16), 0, dp(16), dp(6));
                target.addView(caption, new LinearLayout.LayoutParams(-1, -2));
                continue;
            }
            target.addView(row.header() ? headerView(row) : row.style() == Row.Style.SETTING ? settingView(row)
                    : rowView(row), new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** A hairline: flush under the title, with a little room around it between groups. */
    private void addLine(LinearLayout target, boolean underTitle, Row.Style following) {
        View divider = new View(activity);
        divider.setTag(TAG + "-line");
        divider.setBackgroundColor(PodUi.BORDER);
        if (following == Row.Style.CENTERED_HEADER) divider.setAlpha(.55f);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
        if (!underTitle) line.topMargin = line.bottomMargin = dp(4);
        if (!underTitle && following == Row.Style.HEADER) {
            line.topMargin = dp(6);
            line.bottomMargin = 0;
        }
        target.addView(divider, line);
    }

    /** Sizes the card to its longest row (see {@link #MIN_WIDTH_DP}). A choice row counts its
     *  check mark and bold text even when not picked, so the menu keeps its width when the
     *  check moves; a setting's note wraps instead of widening the menu. */
    private void fitWidth(List<Row> all, boolean sameList, boolean fitTitle) {
        List<Row> list = new java.util.ArrayList<>();
        for (Row row : all)
            if (row.style() != Row.Style.DIVIDER && row.style() != Row.Style.SCROLL) list.add(row);
        int widest = 0;
        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        headerRow.measure(unspecified, unspecified);
        widest = headerRow.getMeasuredWidth();
        if (fitTitle) {
            // The weighted title column can measure as zero before the card has a width.
            int labelWidth = (int) Math.ceil(android.text.Layout.getDesiredWidth(title.getText(), title.getPaint()));
            widest = Math.max(widest, labelWidth + headerRow.getPaddingLeft() + headerRow.getPaddingRight());
        }
        if (note.getVisibility() == View.VISIBLE) widest = Math.max(widest, noteWidth());
        int viewIndex = 0;
        List<View> children = new java.util.ArrayList<>();
        for (LinearLayout part : new LinearLayout[]{topRows, rows, bottomRows})
            for (int index = 0; index < part.getChildCount(); index++) children.add(part.getChildAt(index));
        for (View child : children) {
            if (child instanceof TextView text) {
                Row row = viewIndex < list.size() ? list.get(viewIndex) : null;
                viewIndex++;
                android.graphics.Paint paint = new android.graphics.Paint(text.getPaint());
                boolean choice = row != null && row.style() == Row.Style.CHOICE;
                if (choice) paint.setTypeface(Typeface.create(text.getTypeface(), Typeface.BOLD));
                int need = (int) Math.ceil(paint.measureText(text.getText().toString()))
                        + text.getCompoundPaddingLeft() + text.getCompoundPaddingRight();
                if (choice && !row.checked()) need += dp(16) + dp(10);
                widest = Math.max(widest, need);
            } else if (child instanceof LinearLayout box && box.getChildCount() > 0
                    && box.getChildAt(0) instanceof TextView label) {
                viewIndex++;
                int need = (int) Math.ceil(label.getPaint().measureText(label.getText().toString()))
                        + label.getCompoundPaddingLeft() + label.getCompoundPaddingRight()
                        + box.getPaddingLeft() + box.getPaddingRight();
                widest = Math.max(widest, need);
            }
        }
        int max = dp(MAX_WIDTH_DP);
        if (host.getWidth() > 0) max = Math.min(max, host.getWidth() - 2 * dp(8));
        widestAllowed = max;
        int desired = widest + dp(SLACK_DP);
        if (dropDown && note.getVisibility() == View.VISIBLE)
            desired = Math.max(desired, anchor.getWidth());
        fittedWidth = Math.min(max, Math.max(dp(MIN_WIDTH_DP), desired));
        // The same list redrawn keeps the rail's room it already had, so the card doesn't flicker.
        if (!sameList) railRoom = false;
        applyWidth();
    }

    /** The narrowest width (padding included) at which the note fits on {@link #NOTE_LINES}
     *  lines, so a short note never widens the menu to hold it on one line. */
    private int noteWidth() {
        CharSequence text = note.getText();
        android.text.TextPaint paint = note.getPaint();
        int full = (int) Math.ceil(android.text.Layout.getDesiredWidth(text, paint));
        int inner = Math.max(1, (full + NOTE_LINES - 1) / NOTE_LINES);
        for (int guard = 0; guard < 200 && inner < full; guard++, inner += dp(2)) {
            android.text.StaticLayout layout = android.text.StaticLayout.Builder
                    .obtain(text, 0, text.length(), paint, inner)
                    .setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE)
                    .setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE)
                    .setIncludePad(false).build();
            if (layout.getLineCount() <= NOTE_LINES) break;
        }
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) note.getLayoutParams();
        return Math.min(inner, full) + note.getPaddingLeft() + note.getPaddingRight()
                + params.leftMargin + params.rightMargin;
    }

    /** Sets the card to the fitted width, plus the scroll rail's gutter while the rows scroll:
     *  the rail sits inside the card, and without its room the longest rows were cut short with
     *  "...". */
    private boolean applyWidth() {
        int width = railRoom ? Math.min(widestAllowed, fittedWidth + dp(ScrollRailMetrics.GUTTER)) : fittedWidth;
        // The fixed rows keep the same right edge as the scrolling ones, so every box and switch
        // lines up in one column over the rail.
        int inset = railRoom ? dp(ScrollRailMetrics.GUTTER) : 0;
        topRows.setPadding(0, 0, inset, 0);
        bottomRows.setPadding(0, 0, inset, 0);
        ViewGroup.LayoutParams params = card.getLayoutParams();
        if (params == null || params.width == width) return false;
        params.width = width;
        card.setLayoutParams(params);
        return true;
    }

    /** After layout: once the rows turn out to scroll, make room for the rail. Only ever widens
     *  for one list, so a label that wraps differently can't make the width flip back and forth. */
    private boolean widenForRail() {
        if (railRoom || rows.getHeight() <= rowScroll.getHeight()) return false;
        railRoom = true;
        return applyWidth();
    }

    void close() {
        if (!open) return;
        open = false;
        anchor.setSelected(false);
        ViewGroup parent = (ViewGroup) scrim.getParent();
        if (parent != null) parent.removeView(scrim);
        if (onClosed != null) onClosed.run();
    }

    /** A group's name: small, gray and bold, like the drawer's section labels. */
    private View headerView(Row row) {
        TextView view = PodUi.text(activity, row.label(), 12, PodUi.SECONDARY);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setSingleLine(true);
        boolean centered = row.style() == Row.Style.CENTERED_HEADER;
        view.setGravity(centered ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
        view.setPadding(dp(16), dp(centered ? 10 : 8), dp(16), dp(2));
        view.setAccessibilityHeading(true);
        view.setTag(TAG + "-group:" + row.label());
        return view;
    }

    private View rowView(Row row) {
        TextView view = PodUi.readingText(activity, row.label(), 15,
                row.danger() ? PodUi.ERROR : PodUi.TEXT);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setMinHeight(dp(44));
        view.setPadding(dp(16), dp(10), dp(16), dp(10));
        view.setClickable(true);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setBackground(rowBackground());
        android.graphics.drawable.Drawable start = null, end = null;
        if (row.icon() != 0) {
            start = activity.getDrawable(row.icon());
            if (start != null) {
                start = start.mutate();
                start.setTint(row.danger() ? PodUi.ERROR : PodUi.SECONDARY);
                start.setBounds(0, 0, dp(20), dp(20));
            }
        }
        if (row.style() == Row.Style.OPTION) {
            end = switchMark(row.checked());
            view.setContentDescription(row.label() + (row.checked() ? ", on" : ", off"));
        } else if (row.style() == Row.Style.VALUE) {
            String[] parts = row.label().split("\n", 2);
            view.setText(parts[0]);
            end = new StatusMark(view.getPaint(), view.getTextSize() * 14f / 15f, parts.length > 1 ? parts[1] : "");
            end.setBounds(0, 0, end.getIntrinsicWidth(), end.getIntrinsicHeight());
            view.setContentDescription(parts[0] + (parts.length > 1 ? ", " + parts[1] : ""));
        } else if (row.style() == Row.Style.STATUS) {
            end = new StatusMark(view.getPaint(), view.getTextSize() * 14f / 15f, dp(8), dp(6), row.checked());
            end.setBounds(0, 0, end.getIntrinsicWidth(), end.getIntrinsicHeight());
            view.setContentDescription(row.label() + (row.checked() ? ", on" : ", off"));
        } else if (row.style() == Row.Style.CHECK || row.style() == Row.Style.SOME) {
            boolean some = row.style() == Row.Style.SOME;
            BoxMark box = new BoxMark(dp(18), dp(2), row.checked(), some);
            box.haloExtra = dp(PodUi.SWITCH_HALO_DP) / 2;  // a smaller reach: the menu row is compact
            end = box;
            end.setBounds(0, 0, dp(18), dp(18));
            view.setContentDescription(row.label() + (some ? ", partly checked" : row.checked() ? ", checked" : ", not checked"));
        } else if (row.checked()) {
            end = new CheckMark(dp(16), dp(2), PodUi.BLUE);
            end.setBounds(0, 0, dp(16), dp(16));
            view.setContentDescription(row.label() + ", selected");
            // The current choice of a list stands out in bold.
            if (row.style() == Row.Style.CHOICE) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        if (start != null || end != null) {
            view.setCompoundDrawables(start, null, end, null);
            view.setCompoundDrawablePadding(dp(start != null ? 12 : 10));
        }
        // A row that only turns its switch or box on or off shows the switch's or box's halo on hover,
        // not a row highlight (rows that open a menu, pick a choice or run an action keep theirs).
        if (row.style() == Row.Style.OPTION || row.style() == Row.Style.CHECK || row.style() == Row.Style.SOME)
            PodUi.stripHover(view);
        // An app row starts with the app's icon (a placeholder of the same size until it loads,
        // so the menu's width is measured right away).
        if (row.app() != null && appIcons != null) {
            appIcons.bindStart(view, row.app(), dp(APP_ICON_DP));
            view.setCompoundDrawablePadding(dp(12));
        }
        view.setOnClickListener(clicked -> {
            if (!open) return;
            if (!row.stayOpen()) close();
            if (row.action() != null) row.action().run();
        });
        return view;
    }

    /** The setting's card: the label and its switch on a slightly lighter rounded fill (brighter
     *  on focus/press; On hover only the switch's halo shows), with the note in small gray
     *  text under the card. */
    private View settingView(Row row) {
        String[] parts = row.label().split("\n", 2);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(8), dp(8), dp(4));
        TextView view = PodUi.readingText(activity, parts[0], 15, PodUi.TEXT);
        // Never cut short: a label too long for one line next to the switch takes two.
        view.setMaxLines(2);
        view.setMinHeight(dp(44));
        view.setPadding(dp(12), dp(10), dp(10), dp(10));
        view.setClickable(true);
        view.setFocusable(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setTag(TAG + "-setting");
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, settingFill(Color.rgb(36, 50, 76)));
        states.addState(new int[]{android.R.attr.state_focused}, settingFill(Color.rgb(34, 44, 62)));
        // No hover fill: the card only turns its switch on or off, so the switch shows its halo instead.
        states.addState(new int[]{}, settingFill(Color.rgb(38, 40, 45)));
        view.setBackground(states);
        view.setCompoundDrawables(null, null, switchMark(row.checked()), null);
        view.setCompoundDrawablePadding(dp(10));
        view.setContentDescription(parts[0] + (row.checked() ? ", on" : ", off")
                + (parts.length > 1 ? ". " + parts[1] : ""));
        view.setOnClickListener(clicked -> {
            if (open && row.action() != null) row.action().run();
        });
        box.addView(view, new LinearLayout.LayoutParams(-1, -2));
        if (parts.length > 1) {
            TextView note = PodUi.readingText(activity, parts[1], 12, PodUi.SECONDARY);
            note.setTag(TAG + "-setting-note");
            note.setPadding(dp(12), dp(6), dp(10), 0);
            note.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            box.addView(note, new LinearLayout.LayoutParams(-1, -2));
        }
        return box;
    }

    private android.graphics.drawable.GradientDrawable settingFill(int color) {
        android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
        fill.setColor(color);
        fill.setCornerRadius(dp(12));
        fill.setStroke(Math.max(1, dp(1) / 2), PodUi.BORDER);
        return fill;
    }

    /** A drawn switch in the app's shared look (PodUi.switchColors): on is a white thumb on a
     *  blue track, off a dark thumb on a mid-gray track. The row itself takes the click. */
    private android.graphics.drawable.Drawable switchMark(boolean on) {
        SwitchMark mark = new SwitchMark(dp(36), dp(14), dp(20), on);
        mark.haloExtra = dp(PodUi.SWITCH_HALO_DP) / 2;  // a smaller reach: the menu row is compact
        mark.setBounds(0, 0, dp(36), dp(20));
        return mark;
    }

    /** {@code on} is read by tests through the content description; drawing only here. */
    static final class SwitchMark extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int width, track, height;
        final boolean on;

        SwitchMark(int width, int track, int height, boolean on) {
            this.width = width;
            this.track = track;
            this.height = height;
            this.on = on;
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float cy = b.exactCenterY(), radius = height / 2f;
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(on ? PodUi.BLUE : PodUi.SWITCH_OFF_TRACK);
            canvas.drawRoundRect(b.left + radius * .3f, cy - track / 2f, b.right - radius * .3f, cy + track / 2f,
                    track / 2f, track / 2f, paint);
            float cx = on ? b.right - radius : b.left + radius;
            // The switch halo while its row is hovered or focused, as on every other switch.
            if (halo) PodUi.drawSwitchHalo(canvas, paint, cx, cy, radius + haloExtra);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(on ? PodUi.TEXT : PodUi.SWITCH_OFF_THUMB);
            canvas.drawCircle(cx, cy, radius, paint);
            if (!on) {
                // A thin ring keeps the dark thumb visible on the gray track and dark card.
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, radius / 8f));
                paint.setColor(PodUi.SWITCH_OFF_TRACK);
                canvas.drawCircle(cx, cy, radius - paint.getStrokeWidth() / 2f, paint);
            }
        }

        @Override public int getIntrinsicWidth() { return width; }
        @Override public int getIntrinsicHeight() { return height; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }

        /** The row passes its drawable state to this mark (a compound drawable), for the halo. */
        private boolean halo;
        int haloExtra = 0;
        boolean haloShown() { return halo; }
        @Override public boolean isStateful() { return true; }
        @Override protected boolean onStateChange(int[] state) {
            boolean next = PodUi.haloState(state);
            if (next == halo) return false;
            halo = next;
            invalidateSelf();
            return true;
        }
    }

    /** The state at the end of a STATUS row: a dot, green when on and gray when off, then the
     *  word On or Off in gray, so the state never rests on color alone. {@code on} is read
     *  by tests. */
    static final class StatusMark extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint dot = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint text;
        final String word;
        private final int dotSize, gap, width, height;
        final boolean on;

        /** A VALUE row's end: just the current choice in gray, no dot. */
        StatusMark(android.text.TextPaint base, float textSize, String value) {
            this(base, textSize, 0, 0, false, value);
        }

        StatusMark(android.text.TextPaint base, float textSize, int dotSize, int gap, boolean on) {
            this(base, textSize, dotSize, gap, on, on ? "On" : "Off");
        }

        private StatusMark(android.text.TextPaint base, float textSize, int dotSize, int gap, boolean on, String word) {
            this.on = on;
            this.dotSize = dotSize;
            this.gap = gap;
            this.word = word;
            text = new android.text.TextPaint(base);
            text.setTextSize(textSize);
            text.setColor(PodUi.SECONDARY);
            dot.setColor(on ? PodUi.SUCCESS : PodUi.SWITCH_OFF_TRACK);
            width = dotSize + gap + (int) Math.ceil(text.measureText(word));
            android.graphics.Paint.FontMetricsInt metrics = text.getFontMetricsInt();
            height = Math.max(dotSize, metrics.descent - metrics.ascent);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float cy = b.exactCenterY();
            if (dotSize > 0) canvas.drawCircle(b.left + dotSize / 2f, cy, dotSize / 2f, dot);
            android.graphics.Paint.FontMetrics metrics = text.getFontMetrics();
            canvas.drawText(word, b.left + dotSize + gap, cy - (metrics.ascent + metrics.descent) / 2f, text);
        }

        @Override public int getIntrinsicWidth() { return width; }
        @Override public int getIntrinsicHeight() { return height; }
        @Override public void setAlpha(int alpha) { dot.setAlpha(alpha); text.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) {
            dot.setColorFilter(filter);
            text.setColorFilter(filter);
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** A drawn checkbox: a rounded square outlined in gray, filled white with a dark check when
     *  picked, or filled white with a dark dash when only some are ({@code some}, 719).
     *  {@code checked} and {@code some} are read by tests. */
    static final class BoxMark extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path tick = new android.graphics.Path();
        private final int size, stroke;
        final boolean checked, some;
        /** Turns cyan while its view is hovered, focused or pressed (a box that is a
         *  button on its own, like Select all; A menu row's box shows its halo instead). */
        private final boolean hoverTint;
        private boolean lit;

        BoxMark(int size, int stroke, boolean checked) { this(size, stroke, checked, false); }

        BoxMark(int size, int stroke, boolean checked, boolean some) { this(size, stroke, checked, some, false); }

        BoxMark(int size, int stroke, boolean checked, boolean some, boolean hoverTint) {
            this.size = size;
            this.stroke = stroke;
            this.checked = checked;
            this.some = some;
            this.hoverTint = hoverTint;
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float half = stroke / 2f, radius = b.width() * .2f;
            // A menu row's box shows the switches' halo while its row is hovered or focused (past its corners).
            if (halo) PodUi.drawSwitchHalo(canvas, paint, b.exactCenterX(), b.exactCenterY(),
                    Math.min(b.width(), b.height()) * .5f * 1.42f + haloExtra);
            if (checked || some) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(lit ? PodUi.CYAN : PodUi.TEXT);
                canvas.drawRoundRect(b.left, b.top, b.right, b.bottom, radius, radius, paint);
                tick.rewind();
                if (some) {
                    tick.moveTo(b.left + b.width() * .27f, b.exactCenterY());
                    tick.lineTo(b.left + b.width() * .73f, b.exactCenterY());
                } else {
                    tick.moveTo(b.left + b.width() * .24f, b.top + b.height() * .52f);
                    tick.lineTo(b.left + b.width() * .43f, b.top + b.height() * .71f);
                    tick.lineTo(b.left + b.width() * .77f, b.top + b.height() * .31f);
                }
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setColor(PodUi.BG);
                canvas.drawPath(tick, paint);
            } else {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setColor(lit ? PodUi.CYAN : PodUi.SECONDARY);
                canvas.drawRoundRect(b.left + half, b.top + half, b.right - half, b.bottom - half,
                        radius, radius, paint);
            }
        }

        /** The halo of a menu row's box (not Select all's, which turns cyan instead). */
        private boolean halo;
        int haloExtra = 0;
        boolean haloShown() { return halo; }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            if (!hoverTint) {
                boolean next = PodUi.haloState(state);
                if (next == halo) return false;
                halo = next;
                invalidateSelf();
                return true;
            }
            boolean now = false;
            for (int value : state)
                now |= value == android.R.attr.state_hovered || value == android.R.attr.state_focused
                        || value == android.R.attr.state_pressed;
            if (now == lit) return false;
            lit = now;
            invalidateSelf();
            return true;
        }

        /** True while drawn in its hover color (tests). */
        boolean lit() { return lit; }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** A drawn check mark, so no image asset is needed. */
    private static final class CheckMark extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int size;

        CheckMark(int size, int stroke, int color) {
            this.size = size;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect b = getBounds();
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(b.left + b.width() * .15f, b.top + b.height() * .55f);
            path.lineTo(b.left + b.width() * .42f, b.top + b.height() * .8f);
            path.lineTo(b.left + b.width() * .88f, b.top + b.height() * .25f);
            canvas.drawPath(path, paint);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Fill on hover/focus/press only, like the drawer's cells. */
    private StateListDrawable rowBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                new android.graphics.drawable.ColorDrawable(Color.rgb(36, 50, 76)));
        states.addState(new int[]{android.R.attr.state_focused},
                new android.graphics.drawable.ColorDrawable(Color.rgb(34, 44, 62)));
        states.addState(new int[]{android.R.attr.state_hovered},
                new android.graphics.drawable.ColorDrawable(Color.rgb(46, 46, 50)));
        states.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    /** Beside the clicked item (right, else left, else centred on it), kept inside the window. */
    private void position() {
        if (!open || !anchor.isAttachedToWindow()) return;
        if (widenForRail()) {
            card.post(this::position);
            return;
        }
        int[] a = new int[2], h = new int[2];
        anchor.getLocationInWindow(a);
        host.getLocationInWindow(h);
        int ax = a[0] - h[0], ay = a[1] - h[1];
        if (dropDown) {
            placeBelow(ax, ay);
            return;
        }
        int margin = dp(8), gap = dp(4);
        // The list gets what the window has left after the title and the fixed rows.
        int fixed = card.getHeight() - rowScroll.getHeight();
        int cap = Math.max(dp(120), Math.min(Math.max(dp(160), host.getHeight() - dp(120)),
                host.getHeight() - 2 * margin - fixed));
        if (cap != rowsCap) {
            rowsCap = cap;
            rowScroll.setMaximumHeight(cap);
            rowScroll.requestLayout();
            card.post(this::position);
            return;
        }
        int width = card.getWidth(), height = card.getHeight();
        int maxX = host.getWidth() - width - margin, maxY = host.getHeight() - height - margin;
        int x = ax + anchor.getWidth() + gap;
        if (x > maxX) x = ax - width - gap;
        if (x < margin) x = ax + anchor.getWidth() / 2 - width / 2;
        x = Math.max(margin, Math.min(x, Math.max(margin, maxX)));
        int y = Math.max(margin, Math.min(ay, Math.max(margin, maxY)));
        card.setTranslationX(x);
        card.setTranslationY(y);
        card.setVisibility(View.VISIBLE);
    }

    /** Under the button, right edges lined up (left edges when that would run off the window).
     *  Above the button only when there is more room there. The row list is limited to the
     *  room on that side, so a long menu scrolls instead of covering the button. */
    private void placeBelow(int ax, int ay) {
        int margin = dp(8), gap = dp(6);
        int top = ay + anchor.getHeight() + gap;
        int below = host.getHeight() - margin - top;
        int above = ay - gap - margin;
        int height = card.getHeight();
        boolean down = below >= above || height <= below;
        int cap = Math.max(dp(120), (down ? below : above) - (height - rowScroll.getHeight()));
        if (cap != rowsCap) {
            // Re-measure with the new limit before placing; the card stays hidden until then.
            rowsCap = cap;
            rowScroll.setMaximumHeight(cap);
            rowScroll.requestLayout();
            card.post(this::position);
            return;
        }
        int width = card.getWidth();
        int x = ax + anchor.getWidth() - width;
        if (x < margin) x = ax;
        x = Math.max(margin, Math.min(x, Math.max(margin, host.getWidth() - width - margin)));
        int y = down ? top : ay - gap - height;
        y = Math.max(margin, Math.min(y, Math.max(margin, host.getHeight() - height - margin)));
        card.setTranslationX(x);
        card.setTranslationY(y);
        card.setVisibility(View.VISIBLE);
    }

    private int dp(float value) { return PodUi.dp(activity, value); }
}
