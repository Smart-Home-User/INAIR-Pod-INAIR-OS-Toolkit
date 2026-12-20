package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Presentation only. Parent owns state, settings, permission and lifetime.
 *
 * <p>Geometry is in the 416x416 logical Pod bitmap (the caller supplies a 1x context). The card is a 300x300
 * rounded square with 32px corners centred at 208,208: its farthest corner point is about 199px from the centre,
 * inside the 204px visible circle. The header holds a 32px Done button (was 44), so there is no full-width
 * footer.
 * The permission text and grant button start hidden; the parent sets their visibility, text and busy state.
 */
final class PodBluetoothSettingsLayout {
    private static final int FRAME = 416, CARD = 300, CARD_INSET = (FRAME - CARD) / 2, CARD_RADIUS = 32;

    final FrameLayout root;
    final Button reset;
    final ToolkitScrollView scroll;
    final TextView permission;
    final Button grant;
    /** The title (the guide's mode dropdown) and, in the guide, the area that shows the guide or its mode list. */
    final TextView title;
    private final LinearLayout guideHost;
    private final Context context;

    PodBluetoothSettingsLayout(Context context, boolean guide, View settingsPanel,
            String guideText, String settingsNote, Runnable done, Runnable grantAction) {
        this(context, guide, settingsPanel, guideText, settingsNote, done, grantAction,
                guide ? "Gesture guide" : "Mouse settings");
    }

    /** With the title given ("Trackpad gestures", "Air mouse settings"). */
    PodBluetoothSettingsLayout(Context context, boolean guide, View settingsPanel,
            String guideText, String settingsNote, Runnable done, Runnable grantAction, String titleText) {
        this(context, guide, settingsPanel, guideText, settingsNote, done, grantAction, titleText, null);
    }

    /**
     * {@code tabs} (Trackpad · Air mouse · Reader) sit fixed under the header, above the scrolling
     * settings. In the guide, the mode pill sits there instead.
     */
    PodBluetoothSettingsLayout(Context context, boolean guide, View settingsPanel,
            String guideText, String settingsNote, Runnable done, Runnable grantAction, String titleText, View tabs) {
        this.context = context;
        root = new FrameLayout(context);
        root.setBackgroundColor(PodUi.BG);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, CARD_RADIUS, context, 1));
        card.setPadding(0, 0, 0, dp(context, guide ? 14 : 10));
        FrameLayout.LayoutParams cardBounds = new FrameLayout.LayoutParams(CARD, CARD);
        cardBounds.setMargins(CARD_INSET, CARD_INSET, CARD_INSET, CARD_INSET);
        root.addView(card, cardBounds);

        // Header: title at the start, a 44px Done target at the end. Inset clear of the rounded corners.
        // In the guide, the mode pill is centred on the card instead (see GuideHeader).
        LinearLayout header = guide && tabs != null ? new GuideHeader(context, tabs) : new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(context, 22), dp(context, guide ? 12 : 8), dp(context, 20), 0);  // Compact header (Done 32 px)
        title = PodUi.readingText(context, titleText, 16f, PodUi.TEXT);
        title.setTag("bluetooth-settings-title");
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        if (guide && tabs != null) {
            // The guide's mode pill takes the title's place, centred on the card, with Done at the right;
            // the title stays for screen readers only (GONE).
            title.setVisibility(View.GONE);
            header.addView(title, new LinearLayout.LayoutParams(0, dp(context, 32), 0f));
            if (tabs.getParent() instanceof ViewGroup parent) parent.removeView(tabs);
            header.addView(tabs, new LinearLayout.LayoutParams(-2, dp(context, 34)));
            header.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1f));
        } else {
            header.addView(title, new LinearLayout.LayoutParams(0, dp(context, 32), 1f));
        }
        Button close = PodUi.button(context, "Done", true);
        close.setTag("bluetooth-settings-done");
        close.setContentDescription("Done");
        close.setMinWidth(dp(context, 64));
        close.setMinimumWidth(dp(context, 64));
        close.setOnClickListener(view -> { if (done != null) done.run(); });
        LinearLayout.LayoutParams closeBounds = new LinearLayout.LayoutParams(-2, dp(context, 32));
        closeBounds.setMarginStart(dp(context, 8));
        boolean footer = !guide && tabs != null;
        if (!footer) header.addView(close, closeBounds);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        if (tabs != null && !guide) {
            if (tabs.getParent() instanceof ViewGroup parent) parent.removeView(tabs);
            // A slimmer track with a clear gap under Done.
            LinearLayout.LayoutParams tabBounds = new LinearLayout.LayoutParams(-1, dp(context, 34));
            tabBounds.setMargins(dp(context, 18), dp(context, 5), dp(context, 18), dp(context, 2));
            card.addView(tabs, tabBounds);
        }

        scroll = PodUi.popupScrollView(context);
        scroll.setTag("bluetooth-settings-scroll");
        scroll.setFillViewport(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);

        if (!guide && settingsNote != null && !settingsNote.isEmpty()) {
            TextView note = PodUi.readingText(context, settingsNote, 12f, PodUi.SECONDARY);
            note.setTag("bluetooth-input-paused-note");
            note.setPadding(dp(context, 12), dp(context, 4), dp(context, 12), dp(context, 6));
            content.addView(note, new LinearLayout.LayoutParams(-1, -2));
        }

        permission = PodUi.readingText(context, "", 12f, PodUi.SECONDARY);
        permission.setTag("bluetooth-settings-permission");
        permission.setLineSpacing(0, 1.12f);
        permission.setPadding(dp(context, 12), dp(context, 4), dp(context, 12), dp(context, 6));
        permission.setVisibility(View.GONE);
        content.addView(permission, new LinearLayout.LayoutParams(-1, -2));
        grant = PodUi.button(context, "Allow Nearby devices", true);
        grant.setTag("bluetooth-settings-grant");
        grant.setMinHeight(dp(context, 32));  // Compact
        grant.setMinimumHeight(dp(context, 32));
        grant.setVisibility(View.GONE);
        grant.setOnClickListener(view -> { if (grantAction != null) grantAction.run(); });
        LinearLayout.LayoutParams grantBounds = new LinearLayout.LayoutParams(-1, dp(context, 34));
        grantBounds.setMargins(dp(context, 12), 0, dp(context, 12), dp(context, 6));
        content.addView(grant, grantBounds);

        guideHost = new LinearLayout(context);
        guideHost.setOrientation(LinearLayout.VERTICAL);
        guideHost.setTag("bluetooth-guide-host");
        if (guide) {
            guideHost.addView(guideRows(context, guideText), new LinearLayout.LayoutParams(-1, -2));
            content.addView(guideHost, new LinearLayout.LayoutParams(-1, -2));
        } else if (settingsPanel != null) {
            if (settingsPanel.getParent() instanceof ViewGroup parent) parent.removeView(settingsPanel);
            content.addView(settingsPanel, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(content, new ViewGroup.LayoutParams(-1, -2));

        // Scroll sits inside the card with a small side margin; its rail stays well inside the circle.
        LinearLayout.LayoutParams scrollBounds = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollBounds.setMargins(dp(context, 8), dp(context, 2), dp(context, 8), 0);
        card.addView(scroll, scrollBounds);
        if (footer) {
            View divider = new View(context);
            divider.setBackgroundColor(PodUi.PAGE_CARD_BORDER);
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1)));
            line.setMargins(dp(context, 18), dp(context, 4), dp(context, 18), 0);
            card.addView(divider, line);
            LinearLayout buttons = new LinearLayout(context);
            buttons.setGravity(Gravity.CENTER);
            reset = PodUi.button(context, "Reset", false);
            reset.setTag("bluetooth-settings-reset");
            reset.setMinimumWidth(dp(context, 64));
            buttons.addView(reset, new LinearLayout.LayoutParams(-2, dp(context, 34)));
            buttons.addView(close, closeBounds);
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
            bounds.topMargin = dp(context, 4);
            card.addView(buttons, bounds);
        } else reset = null;

    }

    /** The least room kept between the guide's mode pill and Done. */
    static final int PILL_DONE_GAP = 8;

    /**
     * The guide's header lays out as the others (pill, spacer, Done), then
     * moves the pill so it is centred on the card; a long mode name moves only as far as keeps PILL_DONE_GAP from Done.
     */
    @android.annotation.SuppressLint("ViewConstructor")  // built in code only
    static final class GuideHeader extends LinearLayout {
        private final View pill;
        GuideHeader(Context context, View pill) { super(context); this.pill = pill; }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            View done = findViewWithTag("bluetooth-settings-done");
            if (pill.getParent() != this || done == null) return;
            int width = pill.getWidth();
            int left = Math.round(getWidth() / 2f - width / 2f);
            int limit = done.getLeft() - dp(getContext(), PILL_DONE_GAP);
            if (left + width > limit) left = limit - width;
            left = Math.max(getPaddingLeft(), left);
            pill.layout(left, pill.getTop(), left + width, pill.getBottom());
        }
    }

    /** The guide shows this text (a mode's gestures). */
    void showGuide(String text) {
        guideHost.removeAllViews();
        guideHost.addView(guideRows(context, text), new LinearLayout.LayoutParams(-1, -2));
        scroll.scrollTo(0, 0);
    }

    /** The guide area shows this view instead (the mode list). */
    void showInGuide(View view) {
        guideHost.removeAllViews();
        if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
        guideHost.addView(view, new LinearLayout.LayoutParams(-1, -2));
        scroll.scrollTo(0, 0);
    }

    /**
     * Short gesture rows. "Name: action" lines get an emphasised name; any other line is plain text. A
     * "Requires: ..." line sits directly under the row above it, amber, its label bold.
     */
    private static View guideRows(Context context, String text) {
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setTag("bluetooth-guide-text");
        rows.setPadding(dp(context, 12), dp(context, 4), dp(context, 12), dp(context, 4));
        String safe = text == null ? "" : text;
        boolean any = false;
        for (String raw : safe.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            any = true;
            // A requirement line belongs to the gesture above it: amber, no extra gap or minimum height.
            boolean requirement = line.startsWith(BluetoothMouseHelp.REQUIRES_PREFIX) && rows.getChildCount() > 0;
            TextView row = PodUi.readingText(context, "", 13f, requirement ? PodUi.WARNING : PodUi.SECONDARY);
            row.setLineSpacing(0, 1.12f);
            if (requirement) row.setTag("bluetooth-guide-requirement");
            else row.setMinHeight(dp(context, 24));
            SpannableStringBuilder styled = new SpannableStringBuilder();
            appendGuideLine(styled, line);
            row.setText(styled);
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
            if (rows.getChildCount() > 0 && !requirement) bounds.topMargin = dp(context, 2);
            rows.addView(row, bounds);
        }
        if (!any) rows.setVisibility(View.GONE); // Empty text shows nothing rather than a blank gap.
        return rows;
    }

    static void appendGuideLine(SpannableStringBuilder text, String line) {
        int start = text.length();
        text.append(line);
        int colon = line.indexOf(':');
        if (colon <= 0 || colon == line.length() - 1) return;
        int labelEnd = start + colon + 1;
        boolean requirement = line.startsWith(BluetoothMouseHelp.REQUIRES_PREFIX);
        text.setSpan(new StyleSpan(Typeface.BOLD), start, labelEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ForegroundColorSpan(requirement ? PodUi.WARNING : PodUi.TEXT),
                start, requirement ? text.length() : labelEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static int dp(Context context, float value) { return PodUi.dp(context, value); }
}
