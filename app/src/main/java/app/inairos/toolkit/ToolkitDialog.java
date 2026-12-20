package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Charcoal styling for Toolkit's ordinary message, confirmation and choice dialogs.
 *
 * <p>Callers keep using the AlertDialog.Builder API, so titles, messages, lists, buttons,
 * callbacks and cancel behavior are unchanged. Only presentation differs: the app's dialog
 * panel, app-scale text, sentence-case buttons (blue primary, outlined secondary, red for
 * destructive actions) and a width cap for wide windows. Dialogs that already build their own
 * charcoal panel do not use this.
 */
final class ToolkitDialog {
    static final int MESSAGE = Color.rgb(200, 206, 214);
    private static final int MAX_WIDTH_DP = 480;
    private static final String[] DESTRUCTIVE =
            {"delete", "erase", "remove", "forget", "revoke", "discard", "clear"};

    private ToolkitDialog() {}

    static AlertDialog.Builder builder(Context context) {
        return new Builder(context);
    }

    /** Use instead of setOnShowListener on dialogs from {@link #builder}, so styling still runs. */
    static void onShow(AlertDialog dialog, DialogInterface.OnShowListener listener) {
        dialog.setOnShowListener(shown -> {
            style(dialog);
            if (listener != null) listener.onShow(shown);
        });
    }

    private static final class Builder extends AlertDialog.Builder {
        Builder(Context context) { super(context, R.style.ThemeOverlay_INAIROSToolkit_Dialog); }

        @Override public AlertDialog create() {
            AlertDialog dialog = super.create();
            Context context = dialog.getContext();
            Window window = dialog.getWindow();
            if (window != null) {
                // Same panel and width rule as ShizukuControlsView.sizeWindow's help dialogs.
                window.setBackgroundDrawable(PodUi.roundRect(PodUi.DIALOG_FILL,
                        PodUi.PAGE_CARD_BORDER, 20, context));
                window.setLayout(readingWidth(context), ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            onShow(dialog, null);
            return dialog;
        }
    }

    /** Reading-width cap: 480 units, or the window less a 16-unit margin each side. */
    private static int readingWidth(Context context) {
        int available = context.getResources().getDisplayMetrics().widthPixels;
        android.view.WindowManager manager =
                context.getSystemService(android.view.WindowManager.class);
        if (android.os.Build.VERSION.SDK_INT >= 30 && manager != null)
            available = manager.getCurrentWindowMetrics().getBounds().width();
        return Math.max(1, Math.min(PodUi.dp(context, MAX_WIDTH_DP),
                available - PodUi.dp(context, 32)));
    }

    static void style(AlertDialog dialog) {
        Context context = dialog.getContext();
        // Re-applied once shown: the width set before show() can be replaced by wrap-content.
        Window shownWindow = dialog.getWindow();
        if (shownWindow != null)
            shownWindow.setLayout(readingWidth(context), ViewGroup.LayoutParams.WRAP_CONTENT);
        float scale = PodUi.scale(context);
        int titleId = context.getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = titleId == 0 ? null : dialog.findViewById(titleId);
        if (title != null) {
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 19f * scale);
            title.setTextColor(PodUi.TEXT);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setSingleLine(false);
            title.setMaxLines(3);
            // Left-aligned like the page headers and the list or message below it.
            title.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        }
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale);
            message.setTextColor(MESSAGE);
            message.setLineSpacing(0, 1.12f);
        }
        // Buttons line up with the title's inset on the right, as the title does on the left.
        int side = title != null && title.getParent() instanceof View header
                && header.getPaddingStart() > 0 ? header.getPaddingStart()
                : PodUi.dp(context, 20);
        styleButton(dialog.getButton(DialogInterface.BUTTON_POSITIVE), true, true, scale, side);
        styleButton(dialog.getButton(DialogInterface.BUTTON_NEGATIVE), false, false, scale, side);
        // A destructive neutral button (Discard changes beside Save) is red too, at the far side of the row.
        styleButton(dialog.getButton(DialogInterface.BUTTON_NEUTRAL), false, true, scale, side);
        ListView list = dialog.getListView();
        if (list != null) {
            styleList(list, scale);
            // A plain choice list (no message) only needs to fit its words, not a reading width.
            if (message == null || message.getVisibility() != View.VISIBLE
                    || message.getText() == null || message.getText().length() == 0)
                fitChoiceWidth(dialog, list, title, side, scale);
        }
        if (shownWindow != null) stylePopupScrollbars(shownWindow.getDecorView());
    }

    /** Only this dialog's scroll containers; custom Toolkit rails already handle overflow. */
    private static void stylePopupScrollbars(View view) {
        // The button bar is a ScrollView whose platform layout always draws its track, a stray line beside
        // the buttons. The buttons never need to scroll, so it gets no scrollbar at all.
        if (isButtonPanel(view)) {
            view.setVerticalScrollBarEnabled(false);
            return;
        }
        if (!(view instanceof ToolkitScrollView)
                && (view instanceof ScrollView || view instanceof ListView))
            PodUi.showPopupScrollbars(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++)
                stylePopupScrollbars(group.getChildAt(i));
    }

    private static boolean isButtonPanel(View view) {
        int id = view.getId();
        if (id == View.NO_ID) return false;
        try { return "buttonPanel".equals(view.getResources().getResourceEntryName(id)); }
        catch (android.content.res.Resources.NotFoundException unnamed) { return false; }
    }

    /** Smallest comfortable list-dialog width; never wider than the reading-width cap. */
    static final int MIN_CHOICE_WIDTH_DP = 280;

    private static void fitChoiceWidth(AlertDialog dialog, ListView list, TextView title,
            int side, float scale) {
        Window window = dialog.getWindow();
        android.widget.ListAdapter adapter = list.getAdapter();
        if (window == null || adapter == null || adapter.getCount() == 0) return;
        Context context = dialog.getContext();
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setTextSize(15f * scale);
        float widest = 0;
        for (int i = 0; i < adapter.getCount(); i++) {
            Object item = adapter.getItem(i);
            if (item != null) widest = Math.max(widest, paint.measureText(item.toString()));
        }
        // Row: start padding, label, gap, radio/check mark and end padding.
        int row = Math.round(widest) + PodUi.dp(context, 24 + 16 + 32 + 24);
        int header = 0;
        if (title != null && title.getText() != null) {
            paint.setTextSize(19f * scale);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            header = Math.round(paint.measureText(title.getText().toString())) + side * 2;
        }
        int buttons = side * 2;
        for (int which : new int[]{DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE,
                DialogInterface.BUTTON_POSITIVE}) {
            Button button = dialog.getButton(which);
            if (button == null || button.getVisibility() != View.VISIBLE
                    || button.getText() == null || button.getText().length() == 0) continue;
            buttons += Math.round(button.getPaint().measureText(button.getText().toString()))
                    + PodUi.dp(context, 18 * 2 + 8);
        }
        int wanted = Math.max(PodUi.dp(context, MIN_CHOICE_WIDTH_DP), Math.max(row, Math.max(header, buttons)));
        window.setLayout(Math.min(readingWidth(context), wanted), ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static void styleButton(Button button, boolean primary, boolean mayBeDestructive, float scale, int side) {
        if (button == null || button.getText() == null || button.getText().length() == 0) return;
        Context context = button.getContext();
        boolean destructive = mayBeDestructive && isDestructive(button.getText().toString());
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * scale);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setStateListAnimator(null);
        button.setMinHeight(PodUi.dp(context, 44));
        button.setMinimumHeight(PodUi.dp(context, 44));
        button.setPadding(PodUi.dp(context, 18), 0, PodUi.dp(context, 18), 0);
        int disabled = PodUi.DISABLED_TEXT;
        int text = destructive ? PodUi.ERROR : primary ? Color.WHITE : PodUi.TEXT;
        button.setTextColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{disabled, text}));
        if (destructive) {
            button.setBackground(PodUi.interactiveRect(Color.rgb(58, 30, 34), PodUi.ERROR, 16,
                    context));
        } else if (primary) {
            button.setBackground(PodUi.interactiveRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 16, context));
        } else {
            button.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 16,
                    context));
        }
        if (button.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params) {
            // Vertical space comes from the bar's padding below; margins there are clipped.
            params.setMarginStart(PodUi.dp(context, 8));
            params.topMargin = 0;
            params.bottomMargin = 0;
            button.setLayoutParams(params);
        }
        if (button.getParent() instanceof ViewGroup bar) {
            bar.setPadding(side, PodUi.dp(context, 8), side, side * 3 / 4);
        }
    }

    static boolean isDestructive(String label) {
        String value = label.trim().toLowerCase(java.util.Locale.ROOT);
        for (String word : DESTRUCTIVE) if (value.startsWith(word)) return true;
        return false;
    }

    private static void styleList(ListView list, float scale) {
        list.setDivider(null);
        // List rows aren't clickable themselves, so Android
        // never marks them hovered; the list lights up the row under the cursor (styleRow gives rows the face).
        list.setOnHoverListener((view, event) -> {
            int action = event.getActionMasked();
            int under = action == android.view.MotionEvent.ACTION_HOVER_EXIT ? ListView.INVALID_POSITION
                    : list.pointToPosition(Math.round(event.getX()), Math.round(event.getY()));
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                boolean hovered = under != ListView.INVALID_POSITION && list.getFirstVisiblePosition() + i == under
                        && row.isEnabled();
                if (row.isHovered() != hovered) row.setHovered(hovered);
            }
            return false;
        });
        list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override public void onChildViewAdded(View parent, View child) {
                styleRow(child, scale);
            }
            @Override public void onChildViewRemoved(View parent, View child) {}
        });
        for (int i = 0; i < list.getChildCount(); i++) styleRow(list.getChildAt(i), scale);
    }

    /** Package-visible for the hover check. */
    static void styleRow(View row, float scale) {
        if (!(row instanceof TextView text)) return;
        Context context = row.getContext();
        // The hover face, inset so its edge keeps clear of the row's text and the list's sides.
        if (!PodUi.hasHoverState(row.getBackground())) {
            // An inset background sets the view's padding to its insets, so keep the row's own padding first.
            int start = text.getPaddingStart(), top = text.getPaddingTop(), end = text.getPaddingEnd(),
                    bottom = text.getPaddingBottom();
            int inset = PodUi.dp(context, 6), edge = PodUi.dp(context, 2);
            row.setBackground(new android.graphics.drawable.InsetDrawable(PodUi.hoverFace(context, 10),
                    inset, edge, inset, edge));
            int gap = PodUi.dp(context, PodUi.HOVER_GAP_DP) + inset;
            text.setPaddingRelative(Math.max(gap, start), top, Math.max(gap, end), bottom);
        }
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15f * scale);
        text.setTextColor(PodUi.TEXT);
        text.setMinHeight(PodUi.dp(context, 48));
        text.setSingleLine(false);
        if (text instanceof CheckedTextView checked) {
            checked.setCheckMarkTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{PodUi.BLUE, PodUi.SECONDARY}));
        }
    }
}
