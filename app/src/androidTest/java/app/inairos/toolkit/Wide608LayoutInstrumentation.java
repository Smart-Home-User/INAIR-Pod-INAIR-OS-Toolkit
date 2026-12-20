package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Build 608 widescreen layouts on the owned emulator: the shared app-row grid, App updates
 * columns and the Custom gestures popup preview. Drafts only; nothing is applied or saved.
 */
public final class Wide608LayoutInstrumentation extends Instrumentation {
    private int checks;

    private void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity[] page = {null};
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "Isolated emulator required");
            Throwable[] failure = {null};
            runOnMainSync(() -> { try { verifyGrid(); verifyUpdates(); verifyPinned(); } catch (Throwable t) { failure[0] = t; } });
            if (failure[0] != null) throw failure[0];
            Context c = getTargetContext();
            AppPreferences.GesturePopupStyle savedStyle = AppPreferences.getGesturePopupStyle(c);
            AppPreferences.PopupDuration savedDuration = AppPreferences.getPopupDuration(c);
            page[0] = startActivitySync(new Intent(c, CustomGesturesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            for (int[] size : new int[][]{{540, 720}, {960, 720}, {1280, 720}, {1920, 1080}}) {
                runOnMainSync(() -> { try { verifyGestures(page[0], size[0], size[1]); } catch (Throwable t) { failure[0] = t; } });
                if (failure[0] != null) throw failure[0];
            }
            runOnMainSync(() -> { try { verifyGestureDrafts(page[0]); } catch (Throwable t) { failure[0] = t; } });
            if (failure[0] != null) throw failure[0];
            check(AppPreferences.getGesturePopupStyle(c) == savedStyle && AppPreferences.getPopupDuration(c) == savedDuration,
                    "preview drafts never save popup settings");
            verifyPreview(c);
            result.putString("result", "PASS: " + checks
                    + " build-608/609 checks (app-row grid, App updates columns, Custom gestures preview, pinned lists, floating widget preview)");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(0, result);
        } finally {
            if (page[0] != null) runOnMainSync(page[0]::finish);
        }
    }

    /**
     * The USB Camera page's preview has its own video view under the page artwork, shown
     * only on that page, says how to use it, and its taps go to the camera (none act with no camera).
     */
    private void cameraPreview(WidgetDeckSettingsActivity deck) {
        java.util.List<AppPreferences.WidgetPage> pages = java.util.Arrays.asList(
                AppPreferences.WidgetPage.CAMERA, AppPreferences.WidgetPage.CLOCK);
        WidgetPreviewDialog probe = new WidgetPreviewDialog(deck, pages, 0);
        View card = probe.content();
        android.view.ViewGroup circle = card.findViewWithTag("widget-preview-circle");
        View video = card.findViewWithTag("widget-preview-camera-video");
        TextView note = card.findViewWithTag("widget-preview-note");
        check(video instanceof android.view.TextureView && video.getParent() == circle && circle.indexOfChild(video) == 0,
                "camera video sits under the page artwork");
        check(video.getVisibility() == View.VISIBLE, "camera video shown on the camera page");
        check(note.getText().toString().startsWith("Live video") && !note.getText().toString().contains("don't do anything"),
                "camera note says it's live");
        long t = android.os.SystemClock.uptimeMillis();
        for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
            android.view.MotionEvent e = android.view.MotionEvent.obtain(t, t, action, 10, 10, 0);
            check(circle.dispatchTouchEvent(e), "circle keeps its touches");
            e.recycle();
        }
        probe.select(1);
        check(video.getVisibility() == View.GONE, "camera video hidden on other pages");
        check(note.getText().toString().contains("don't do anything"), "other pages stay read-only");
        probe.dismiss();
    }

    /**
     * A Widget Deck row name opens a floating, read-only preview. The circle takes the room
     * the other parts leave, Previous/Next walk the listed pages and nothing is saved.
     */
    private void verifyPreview(Context c) throws Throwable {
        java.util.Map<String, ?> before = new java.util.HashMap<>(c.getSharedPreferences("inair_os_toolkit", 0).getAll());
        java.util.Map<String, ?> navBefore = new java.util.HashMap<>(c.getSharedPreferences("widget_navigation", 0).getAll());
        WidgetDeckSettingsActivity deck = (WidgetDeckSettingsActivity) startActivitySync(
                new Intent(c, WidgetDeckSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        Throwable[] failure = {null};
        java.util.List<AppPreferences.WidgetPage> listed = new java.util.ArrayList<>();
        try {
            runOnMainSync(() -> { try {
                View root = deck.getWindow().getDecorView();
                for (AppPreferences.WidgetPage p : AppPreferences.getWidgetPageOrder(deck))
                    if (root.findViewWithTag("widget-page-" + p.id) != null) listed.add(p);
                check(listed.size() > 1, "deck lists several pages");
                for (AppPreferences.WidgetPage p : listed) {
                    WidgetPageRow row = root.findViewWithTag("widget-page-" + p.id);
                    check(row.preview.isClickable() && row.preview.getVisibility() == View.VISIBLE
                            && "Preview".contentEquals(row.preview.getText()), "row has a Preview link: " + p.label);
                }
                WidgetPreviewDialog probe = new WidgetPreviewDialog(deck, listed, 0);
                View card = probe.content(), circle = card.findViewWithTag("widget-preview-circle");
                TextView note = card.findViewWithTag("widget-preview-note");
                for (int width : new int[]{300, 420, 640}) {
                    card.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    int inner = card.getMeasuredWidth() - card.getPaddingLeft() - card.getPaddingRight();
                    check(card.getMeasuredWidth() <= dp(width) && card.getMeasuredWidth() <= dp(520), "preview width capped: " + width);
                    for (int height : new int[]{360, 480, 600, 760, 1000}) {
                        int sizeAtFirst = -1;
                        for (int i = 0; i < listed.size(); i++) {
                            probe.select(i);
                            card.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(dp(height), View.MeasureSpec.AT_MOST));
                            int size = probe.circleSize();
                            if (sizeAtFirst < 0) sizeAtFirst = size;
                            check(size == sizeAtFirst, "circle keeps one size while paging: " + width + "x" + height + " " + listed.get(i).label);
                            check(circle.getMeasuredWidth() == size && circle.getMeasuredHeight() == size, "circle stays round");
                            check(size >= dp(160) && size <= inner, "circle within limits: " + width + "x" + height);
                            check(card.getMeasuredHeight() <= dp(height) || size == dp(160),
                                    "note, arrows and Close fit: " + width + "x" + height + " h=" + card.getMeasuredHeight());
                            check(note.getMinHeight() == WidgetPreviewDialog.tallestPageNote(deck, inner), "note reserves the tallest page note");
                        }
                    }
                }
                probe.dismiss();
                cameraPreview(deck);
                root.findViewWithTag("widget-preview-" + listed.get(0).id).performClick();
            } catch (Throwable t) { failure[0] = t; } });
            if (failure[0] != null) throw failure[0];
            waitForIdleSync();
            runOnMainSync(() -> { try {
                WidgetPreviewDialog open = deck.previewDialog();
                check(open != null && open.isShowing() && open.page() == listed.get(0), "row name opens the preview at that page");
                View card = open.content();
                TextView title = card.findViewWithTag("widget-preview-title"), position = card.findViewWithTag("widget-preview-position");
                check(listed.get(0).label.contentEquals(title.getText()) && ("1 of " + listed.size()).contentEquals(position.getText()),
                        "preview title and position");
                View close = card.findViewWithTag("widget-preview-close"), decor = deck.getWindow().getDecorView();
                int[] at = new int[2], win = new int[2];
                close.getLocationOnScreen(at);
                decor.getLocationOnScreen(win);
                check(close.getHeight() >= dp(48) && at[1] + close.getHeight() <= win[1] + decor.getHeight(), "Close stays inside the window");
                View next = card.findViewWithTag("widget-preview-next"), previous = card.findViewWithTag("widget-preview-previous");
                for (int i = 1; i <= listed.size(); i++) {
                    next.performClick();
                    AppPreferences.WidgetPage expect = listed.get(i % listed.size());
                    check(open.page() == expect && expect.label.contentEquals(title.getText()), "Next walks the listed pages: " + i);
                }
                previous.performClick();
                check(open.page() == listed.get(listed.size() - 1), "Previous wraps to the last page");
                close.performClick();
                check(deck.previewDialog() == null && !open.isShowing(), "Close dismisses the preview");
            } catch (Throwable t) { failure[0] = t; } });
            if (failure[0] != null) throw failure[0];
            check(before.equals(c.getSharedPreferences("inair_os_toolkit", 0).getAll())
                    && navBefore.equals(c.getSharedPreferences("widget_navigation", 0).getAll()), "previewing saves nothing");
        } finally {
            runOnMainSync(deck::finish);
        }
    }

    private int dp(int value) { return PodUi.dp(getTargetContext(), value); }

    private void layout(View view, int widthDp, int heightDp) {
        int w = dp(widthDp), h = dp(heightDp);
        for (int pass = 0; pass < 2; pass++) {
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, w, h);
        }
    }

    private void verifyGrid() {
        Context c = getTargetContext();
        AppRowGrid grid = new AppRowGrid(c);
        View[] rows = new View[5];
        int[] heights = {60, 90, 60, 70, 60};
        for (int i = 0; i < rows.length; i++) {
            View row = new View(c);
            row.setMinimumHeight(dp(heights[i]));
            rows[i] = row;
            grid.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        for (int width : new int[]{720, 1099, 1100, 1232, 800}) {
            rows[2].setVisibility(View.VISIBLE);
            grid.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            grid.layout(0, 0, grid.getMeasuredWidth(), grid.getMeasuredHeight());
            boolean two = width >= AppRowGrid.TWO_COLUMN_DP;
            check(grid.twoColumns(grid.getWidth()) == two, "grid breakpoint " + width);
            if (two) {
                check(rows[0].getTop() == rows[1].getTop() && rows[1].getLeft() - rows[0].getRight() == dp(12),
                        "pair side by side with a 12-unit gap " + width);
                check(rows[0].getHeight() == rows[1].getHeight() && rows[0].getHeight() == dp(90), "pair shares the taller height " + width);
                check(rows[2].getTop() - rows[0].getBottom() == dp(8) && rows[2].getLeft() == 0, "next pair starts left after 8 units " + width);
                check(Math.abs(rows[0].getWidth() - rows[1].getWidth()) <= 1, "equal columns " + width);
                rows[2].setVisibility(View.GONE);
                grid.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                grid.layout(0, 0, grid.getMeasuredWidth(), grid.getMeasuredHeight());
                check(rows[3].getLeft() == 0 && rows[4].getTop() == rows[3].getTop(), "hidden rows are skipped " + width);
            } else {
                for (int i = 1; i < rows.length; i++)
                    check(rows[i].getTop() - rows[i - 1].getBottom() == dp(8) && rows[i].getWidth() == dp(width),
                            "single column with 8-unit gaps " + width);
            }
        }
    }

    private void verifyUpdates() {
        Context c = getTargetContext();
        LinearLayout status = card(c, 220), release = card(c, 1400), actions = card(c, 150);
        UpdateActivity.UpdateColumns columns = new UpdateActivity.UpdateColumns(c, status, release, actions, dp(34));
        for (int[] size : new int[][]{{540, 720}, {960, 620}, {1280, 620}, {1920, 1000}, {800, 620}}) {
            layout(columns, size[0], size[1]);
            boolean split = dp(size[0]) - 2 * dp(34) >= dp(UpdateActivity.UpdateColumns.SPLIT_DP);
            check(columns.split() == split, "App updates breakpoint " + size[0]);
            if (split) {
                check(status.getParent() == actions.getParent() && release.getParent() != status.getParent(),
                        "status and actions left, release right " + size[0]);
                View left = columns.getChildAt(0), right = columns.getChildAt(1);
                check(right.getLeft() > left.getRight() && left.getTop() == right.getTop(), "two columns " + size[0]);
                check(columns.getWidth() - columns.getPaddingLeft() - columns.getPaddingRight() <= dp(PodSetupLayout.MAX_WIDTH_DP),
                        "canvas capped at 1224 " + size[0]);
                ToolkitScrollView leftScroll = (ToolkitScrollView) left, rightScroll = (ToolkitScrollView) right;
                check(rightScroll.getPaddingRight() == dp(ScrollRailMetrics.GUTTER), "long notes scroll on their own " + size[0]);
                check(leftScroll.getPaddingRight() == 0, "status column has no rail when it fits " + size[0]);
                check(actions.getTop() - status.getBottom() == dp(12), "actions follow status " + size[0]);
            } else {
                check(status.getParent() == release.getParent() && release.getParent() == actions.getParent(),
                        "narrow keeps one column " + size[0]);
                check(release.getTop() > status.getBottom() && actions.getTop() > release.getBottom(), "narrow order unchanged " + size[0]);
                check(status.getWidth() <= dp(800), "narrow column capped at 800 " + size[0]);
            }
        }
    }

    /** Since 609: controls above a list stay put when the list keeps enough room. */
    private void verifyPinned() {
        Context c = getTargetContext();
        LinearLayout header = card(c, 160), list = card(c, 2000);
        header.setPadding(dp(24), 0, dp(24), 0);
        View control = card(c, 40);
        header.addView(control, new LinearLayout.LayoutParams(-1, -2));
        ToolkitScrollView scroll = new ToolkitScrollView(c);
        scroll.setAdaptiveRailGutter(true);
        PinnedHeaderScroll pinned = new PinnedHeaderScroll(c, header, list, scroll);
        int gap = dp(PinnedHeaderScroll.DIVIDER_GAP_DP);
        for (int height : new int[]{720, 380, 1000, 420, 720}) {
            layout(pinned, 900, height);
            boolean expect = PinnedHeaderScroll.shouldPin(dp(160) + gap, dp(height), c);
            check(pinned.pinned() == expect, "pin decision at height " + height);
            if (expect) {
                check(header.getParent() == pinned && scroll.getTop() == header.getBottom(),
                        "header pinned above the scrolling list at " + height);
                check(header.getPaddingBottom() == gap && pinned.divided() && scroll.topEdgeDividerShown()
                        && scroll.getPaddingTop() == dp(ToolkitScrollView.EDGE_GAP_DP),
                        "pinned header ends with a gap and the list starts under a divider at " + height);
                verifyDividerPixels(scroll, dp(24), dp(24), "pinned list at " + height);
                check(scroll.getPaddingRight() == dp(ScrollRailMetrics.GUTTER), "rail beside the list at " + height);
                check(header.getPaddingRight() == dp(24) + scroll.getPaddingRight(), "header lines up with the list at " + height);
                int top = header.getTop();
                scroll.scrollTo(0, dp(300));
                check(header.getTop() == top && scroll.getScrollY() > 0, "only the list scrolls at " + height);
                scroll.scrollTo(0, 0);
            } else {
                check(header.getParent() != pinned && ((View) header.getParent()).getParent() == scroll,
                        "short window scrolls header with the list at " + height);
                check(header.getPaddingRight() == dp(24), "unpinned header keeps its own padding at " + height);
                check(header.getPaddingBottom() == 0 && !pinned.divided() && !scroll.topEdgeDividerShown()
                        && scroll.getPaddingTop() == 0, "unpinned header adds no divider at " + height);
            }
            check(list.getParent() != null && ((View) list.getParent()).getParent() == scroll, "list stays in the scroll at " + height);
        }
        check(PinnedHeaderScroll.shouldPin(dp(200), dp(600), c) && !PinnedHeaderScroll.shouldPin(dp(300), dp(600), c)
                && !PinnedHeaderScroll.shouldPin(dp(150), dp(380), c), "45% share and 240-unit list rules");
        // A hidden header (search collapses it) leaves no gap or divider.
        control.setVisibility(View.GONE);
        layout(pinned, 900, 720);
        check(pinned.pinned() && !pinned.divided() && header.getPaddingBottom() == 0 && scroll.getPaddingTop() == 0,
                "hidden header leaves no divider");
        control.setVisibility(View.VISIBLE);
        // A list that fits shows neither the divider nor its gap.
        list.setMinimumHeight(dp(100));
        layout(pinned, 900, 720);
        check(pinned.pinned() && pinned.divided() && !scroll.topEdgeDividerShown() && scroll.getPaddingTop() == 0,
                "list that fits shows no divider");
        // Dialog lists: the divider and gap appear only while their content overflows.
        LinearLayout rows = card(c, 2000);
        ToolkitScrollView dialog = new ToolkitScrollView(c);
        dialog.setAdaptiveRailGutter(true);
        dialog.setTopEdgeDivider(true, 0, 0, PodUi.BORDER);
        dialog.addView(rows);
        layout(dialog, 400, 300);
        check(dialog.topEdgeDividerShown() && dialog.getPaddingTop() == dp(ToolkitScrollView.EDGE_GAP_DP),
                "overflowing dialog list shows its divider");
        verifyDividerPixels(dialog, 0, 0, "dialog list");
        rows.setMinimumHeight(dp(80));
        layout(dialog, 400, 300);
        check(!dialog.topEdgeDividerShown() && dialog.getPaddingTop() == 0, "compact dialog keeps its layout");
        dialog.setTopEdgeDivider(false, 0, 0, PodUi.BORDER);
        rows.setMinimumHeight(dp(2000));
        layout(dialog, 400, 300);
        check(!dialog.topEdgeDividerShown() && dialog.getPaddingTop() == 0, "divider can be turned off");
    }

    /** The divider is a 1-unit line across the content, clear of the rail, with an empty gap below. */
    private void verifyDividerPixels(ToolkitScrollView scroll, int start, int end, String where) {
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(scroll.getWidth(), scroll.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        scroll.draw(new android.graphics.Canvas(bitmap));
        int left = start + dp(4), right = scroll.getWidth() - scroll.getPaddingRight() - end - dp(4);
        check(android.graphics.Color.alpha(bitmap.getPixel(left, 0)) > 0
                && android.graphics.Color.alpha(bitmap.getPixel(right, 0)) > 0, "divider spans the list " + where);
        check(android.graphics.Color.alpha(bitmap.getPixel(Math.max(0, start - dp(2)), 0)) == 0 || start == 0,
                "divider starts at the content edge " + where);
        check(android.graphics.Color.alpha(bitmap.getPixel(left, dp(1) + dp(3))) == 0, "gap below the divider " + where);
        bitmap.recycle();
    }

    private static LinearLayout card(Context c, int heightDp) {
        LinearLayout card = new LinearLayout(c);
        card.setMinimumHeight(PodUi.dp(c, heightDp));
        return card;
    }

    private void verifyGestures(Activity page, int widthDp, int heightDp) throws Exception {
        View root = ((ViewGroup) page.findViewById(android.R.id.content)).getChildAt(0);
        layout(root, widthDp, heightDp);
        LinearLayout setup = root.findViewWithTag("custom-gesture-setup");
        View preview = root.findViewWithTag("gesture-popup-preview");
        View panel = root.findViewWithTag("custom-gesture-settings");
        check(setup != null && preview != null && panel != null, "setup layout, preview and settings present " + widthDp);
        boolean stacked = setup.getWidth() < dp(720);
        check(setup.getOrientation() == (stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL), "setup reflows " + widthDp);
        if (stacked) {
            View slot = root.findViewWithTag("custom-gesture-preview-slot");
            check(preview.getParent() == slot && slot.getVisibility() == View.VISIBLE,
                    "narrow shows the preview under the Style choice " + widthDp);
        } else {
            // The settings may sit in their own scroller beside the fixed preview.
            View column = panel.getParent() == setup ? panel : (View) panel.getParent();
            check(column.getParent() == setup, "settings column is a direct part of the setup " + widthDp);
            check(preview.getRight() < column.getLeft() && preview.getTop() == column.getTop(), "preview beside settings " + widthDp);
            check(preview.getWidth() == dp(setup.getWidth() >= dp(1100) ? PodSetupLayout.WIDE_PREVIEW_DP : 360),
                    "preview column width " + widthDp);
            if (((GesturePopupPreview) preview).showsBoth()) {
                // Both screens are visible without scrolling the side column.
                View second = root.findViewWithTag("gesture-popup-preview-compact");
                int[] at = new int[2], base = new int[2];
                second.getLocationInWindow(at); root.getLocationInWindow(base);
                check(at[1] - base[1] + second.getHeight() <= root.getHeight(),
                        "both previews fit the page height " + widthDp + "x" + heightDp + " secondBottom="
                                + (at[1] - base[1] + second.getHeight()) + " root=" + root.getHeight()
                                + " screen=" + second.getWidth() + "x" + second.getHeight()
                                + " preview=" + preview.getHeight() + " scale=" + PodUi.scale(page));
            }
        }
        for (String tag : new String[]{"gesture-popup-preview-full", "gesture-popup-preview-compact"}) {
            View screen = root.findViewWithTag(tag);
            if (screen.getVisibility() != View.VISIBLE) continue;
            // Side columns show a 16:9 display frame; the stacked form shows the artwork alone.
            // A Compact-only preview hugs its notice (never taller than 16:9).
            java.lang.reflect.Field fit = screen.getClass().getDeclaredField("fitContent");
            fit.setAccessible(true);
            if (!stacked && fit.getBoolean(screen))
                check(screen.getHeight() > 0 && screen.getHeight() < screen.getWidth() * 9 / 16,
                        "compact preview hugs its notice " + tag + " " + widthDp);
            else if (!stacked)
                check(Math.abs(screen.getHeight() - screen.getWidth() * 9 / 16) <= 1, "preview keeps a 16:9 display " + tag + " " + widthDp);
            else
                check(screen.getHeight() < screen.getWidth() * 9 / 16, "stacked preview drops the display frame " + tag + " " + widthDp);
            check(screen.getWidth() <= preview.getWidth(), "preview screen inside its column " + tag + " " + widthDp);
        }
        View reset = find(root, "Reset settings"), save = root.findViewWithTag("toolkit-header-save");
        check(reset != null && reset.getHeight() >= dp(48), "48-unit target Reset settings " + widthDp);
        check(save != null && save.getHeight() >= dp(44), "header Save present " + widthDp);
        check(find(root, "Apply") == null && find(root, "Discard changes") == null, "no Apply or Discard in the form " + widthDp);
        TextView caption = root.findViewWithTag("gesture-popup-preview-caption");
        check(caption.getVisibility() == View.GONE || caption.getLayout() != null && caption.getLayout().getEllipsisCount(caption.getLayout().getLineCount() - 1) == 0
                && caption.getLayout().getHeight() <= caption.getHeight(), "preview caption fully visible " + widthDp);
        save(root, "custom-gestures-" + widthDp + "x" + heightDp + ".png");
    }

    private void verifyGestureDrafts(Activity page) throws Exception {
        Object panel = field(page, "settingsPanel");
        GesturePopupPreview preview = ((View) panel).getRootView().findViewWithTag("gesture-popup-preview");
        Method refresh = GesturePopupSettingsPanel.class.getDeclaredMethod("refreshSelection");
        refresh.setAccessible(true);
        Object[] seen = new Object[3];
        AppPreferences.GesturePopupStyle[] styles = AppPreferences.GesturePopupStyle.values();
        for (AppPreferences.GesturePopupStyle style : styles) {
            set(panel, "selectedStyle", style.ordinal());
            set(panel, "selectedDuration", AppPreferences.PopupDuration.BRIEF.ordinal());
            refresh.invoke(panel);
            View screen = preview.findViewWithTag("gesture-popup-preview-full");
            Method image = screen.getClass().getDeclaredMethod("image");
            image.setAccessible(true);
            seen[style.ordinal()] = image.invoke(screen);
            check(seen[style.ordinal()] != null, "draft style shows popup artwork " + style);
            boolean automatic = style == AppPreferences.GesturePopupStyle.AUTOMATIC;
            check(preview.showsBoth() == automatic, "only Automatic shows both popups " + style);
            TextView reason = preview.findViewWithTag("gesture-popup-preview-compact-reason");
            check((reason.getVisibility() == View.VISIBLE) == automatic, "format reason shown with the compact preview " + style);
        }
        check(seen[AppPreferences.GesturePopupStyle.COMPACT.ordinal()] != seen[AppPreferences.GesturePopupStyle.FULL_GUIDE.ordinal()],
                "compact and full guide previews differ");
        check(seen[AppPreferences.GesturePopupStyle.AUTOMATIC.ordinal()] == seen[AppPreferences.GesturePopupStyle.FULL_GUIDE.ordinal()],
                "Automatic previews the full guide");
        set(panel, "selectedDuration", AppPreferences.PopupDuration.OFF.ordinal());
        refresh.invoke(panel);
        check(!preview.showsImage() && !preview.showsBoth(), "Off duration shows no popup");
        View root = ((View) panel).getRootView();
        View save = root.findViewWithTag("toolkit-header-save");
        check(save.isEnabled(), "header Save available while the draft differs");
        // No Discard button any more: restore the saved values directly, as Back would discard them.
        set(panel, "selectedStyle", ((Enum<?>) field(panel, "savedStyle")).ordinal());
        set(panel, "selectedDuration", ((Enum<?>) field(panel, "savedDuration")).ordinal());
        set(panel, "selectedCursor", field(panel, "savedCursor"));
        refresh.invoke(panel);
        check(!((GesturePopupSettingsPanel) panel).hasUnsavedChanges() && !save.isEnabled(), "header Save greys out with no draft");
    }

    private static View find(View view, String text) {
        if (view instanceof TextView t && view.getVisibility() == View.VISIBLE && text.contentEquals(t.getText())) return view;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) { View found = find(group.getChildAt(i), text); if (found != null) return found; }
        return null;
    }

    private void save(View root, String name) throws Exception {
        Bitmap image = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            root.draw(new Canvas(image));
            try (FileOutputStream out = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), name))) {
                image.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } finally { image.recycle(); }
    }

    private static Object field(Object owner, String name) throws Exception {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try { Field f = type.getDeclaredField(name); f.setAccessible(true); return f.get(owner); }
            catch (NoSuchFieldException missing) { /* keep looking */ }
        }
        throw new NoSuchFieldException(name);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try { Field f = type.getDeclaredField(name); f.setAccessible(true); f.set(owner, value); return; }
            catch (NoSuchFieldException missing) { /* keep looking */ }
        }
        throw new NoSuchFieldException(name);
    }
}
