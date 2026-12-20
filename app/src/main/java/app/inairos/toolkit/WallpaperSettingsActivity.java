package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Wallpaper page settings on the external display: choose a photo with Android's photo picker (no permission;
 * only the chosen photo is shared), remove it, and set how it fills the Pod's round screen. Also the target of the
 * Pod's + / Change photo handoff (same validated route as Android Widget setup), which opens the picker at once.
 */
public final class WallpaperSettingsActivity extends ToolkitActivity {
    static final String EXTRA_PICK = "app.inairos.toolkit.extra.WALLPAPER_PICK";
    private static final int REQUEST_PICK = 4831;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WallpaperStore store;
    private PrivilegeBridge bridge;
    private long automaticRequest;
    private boolean pickOnResume, busy;
    private Preview preview;
    private TextView status;
    private Button choose, remove, reset, preferred;
    private PodUi.Selector fit, surround, dim;
    private Switch timeDate, shown;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = WallpaperStore.get(this);
        bridge = PrivilegeBridge.get(this);
        automaticRequest = getIntent().getLongExtra(WidgetSetupPolicy.EXTRA, 0);
        android.view.Display destination = getWindowManager().getDefaultDisplay();
        if (automaticRequest != 0 && (WidgetSetupHandoff.token(this) != automaticRequest || !WidgetSetupHandoff.attempted(this)
                || WidgetSetupHandoff.confirmWait(this) <= 0 || destination == null
                || !WidgetSetupPolicy.destination(destination.getDisplayId(), destination.getName()))) { finish(); return; }
        pickOnResume = state == null && getIntent().getBooleanExtra(EXTRA_PICK, false);
        setContentView(build());
        PodUi.immersive(getWindow().getDecorView());
        refresh();
        loadPreview();
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        resumed = new java.lang.ref.WeakReference<>(this);
        if (automaticRequest != 0) {
            if (WidgetSetupHandoff.token(this) != automaticRequest || WidgetSetupHandoff.confirmWait(this) <= 0
                    || !ExternalDisplayMonitor.isExternalOrMiracastActive(this)) { finish(); return; }
            WidgetSetupHandoff.clear(this);
            getIntent().removeExtra(WidgetSetupPolicy.EXTRA);
            android.util.Log.i(WallpaperStore.TAG, "Wallpaper photo picker opened automatically on validated XR app window");
            automaticRequest = 0;
            pickOnResume = true;
        } else if (takeWaitingRequest()) {
            // This screen was already open (it comes back when the glasses reconnect), so the setup handoff
            // had nothing to open; a photo request from the Pod still opens the picker here.
            android.util.Log.i(WallpaperStore.TAG, "Wallpaper photo picker opened for a waiting request (screen already open)");
            pickOnResume = true;
        }
        if (pickOnResume) {
            pickOnResume = false;
            getIntent().removeExtra(EXTRA_PICK);
            main.post(this::pickPhoto);
        }
        refresh();
    }

    @Override protected void onPause() {
        if (resumed != null && resumed.get() == this) resumed = null;
        super.onPause();
    }

    /** The resumed instance (main thread), for a waiting request the setup handoff found already open. */
    private static java.lang.ref.WeakReference<WallpaperSettingsActivity> resumed;
    private static boolean pickWhenResumed;

    /**
     * The setup handoff found this screen already open for a wallpaper request: open the picker here (now if it
     * is resumed, else the next time it resumes). Main thread.
     */
    static void requestPick() {
        WallpaperSettingsActivity activity = resumed == null ? null : resumed.get();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            android.util.Log.i(WallpaperStore.TAG, "Wallpaper photo picker opened for a waiting request (screen already open)");
            activity.main.post(activity::pickPhoto);
        } else pickWhenResumed = true;
    }

    /** A Pod photo request is waiting (or was handed over) and this window is on a valid XR app window. */
    private boolean takeWaitingRequest() {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        boolean destination = display != null && WidgetSetupPolicy.destination(display.getDisplayId(), display.getName())
                && ExternalDisplayMonitor.isExternalOrMiracastActive(this);
        boolean handed = pickWhenResumed;
        pickWhenResumed = false;
        if (!destination) return false;
        if (WidgetSetupHandoff.wallpaper(this) && WidgetSetupHandoff.token(this) != 0) {
            WidgetSetupHandoff.clear(this);
            return true;
        }
        return handed;
    }

    // ---- layout ---------------------------------------------------------------------------------------------
    private View build() {
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;
        LinearLayout root = column();
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, WidgetPages.WALLPAPER_TITLE, 21, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(46), 1));
        root.addView(PodUi.pageHeader(this, header, back, title, "A photo on the Pod's round screen"),
                new LinearLayout.LayoutParams(-1, -2));
        // The Clear top bar draws its own line once the page scrolls.
        PodUi.addFixedSectionGap(root);
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setAdaptiveRailGutter(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new CenteredColumn(this, dp(1080) + 2 * dp(inset));
        content.setPadding(dp(inset), 0, dp(inset), dp(24));
        LinearLayout cards = column();

        // Photo: preview and choose/remove.
        LinearLayout photo = card("Photo");
        preview = new Preview(this);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(dp(200), dp(200));
        previewParams.gravity = Gravity.CENTER_HORIZONTAL;
        previewParams.topMargin = dp(10);
        photo.addView(preview, previewParams);
        status = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        status.setGravity(Gravity.CENTER_HORIZONTAL);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        photo.addView(status, gap(8));
        choose = PodUi.button(this, "Choose photo", true);
        choose.setBackground(PodUi.interactiveRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 18, this));
        choose.setOnClickListener(v -> pickPhoto());
        photo.addView(choose, buttonGap(10));
        remove = PodUi.pageButton(this, "Remove photo", false);
        remove.setTextColor(PodUi.ERROR);
        remove.setOnClickListener(v -> confirmRemove());
        photo.addView(remove, buttonGap(8));
        photo.addView(PodUi.readingText(this, "Uses Android's photo picker: Toolkit gets only the photo you choose and "
                + "keeps its own copy, so no photo permission is needed.", 12, PodUi.SECONDARY), gap(8));
        cards.addView(photo);

        // Look: fit, surround, dim, time & date, framing.
        LinearLayout look = card("How it fills the circle");
        fit = selector(look, "Fit", new String[]{"Fill circle (cropped round)", "Whole photo"}, index -> {
            store.setFit(index);
            changed(false, true);
        });
        surround = selector(look, "Around a whole photo", new String[]{"Black", "Blurred photo"}, index -> {
            store.setSurround(index);
            changed(false, false);
        });
        dim = selector(look, "Dim", new String[]{"Off", "30%", "60%"}, index -> {
            store.setDim(PodWallpaperLayout.DIM_LEVELS[index]);
            changed(false, false);
        });
        timeDate = new Switch(this);
        timeDate.setText("Time & date on the photo");
        timeDate.setTextColor(PodUi.TEXT);
        PodUi.switchColors(timeDate);
        PodUi.hoverSelf(timeDate);  // Hover
        timeDate.setOnCheckedChangeListener((button, checked) -> {
            if (store.timeDate() == checked) return;
            store.setTimeDate(checked);
            changed(false, false);
        });
        look.addView(timeDate, gap(12));
        reset = PodUi.pageButton(this, "Reset zoom & position", false);
        reset.setOnClickListener(v -> { store.resetFraming(); changed(false, true); });
        look.addView(reset, buttonGap(10));
        look.addView(PodUi.readingText(this, "On the Pod: pinch to zoom, drag to move, double-tap to reset. Tap to show "
                + "the status row and page indicator. Long-press for options.", 12, PodUi.SECONDARY), gap(8));
        cards.addView(look);

        // On the Pod: page shown, preferred widget.
        LinearLayout pod = card("On the Pod");
        shown = new Switch(this);
        shown.setText("Show the Wallpaper page");
        shown.setTextColor(PodUi.TEXT);
        PodUi.switchColors(shown);
        PodUi.hoverSelf(shown);  // Hover
        shown.setOnCheckedChangeListener((button, checked) -> {
            if (AppPreferences.isWidgetPageEnabled(this, AppPreferences.WidgetPage.WALLPAPER) == checked) return;
            if (!AppPreferences.setWidgetPageEnabled(this, AppPreferences.WidgetPage.WALLPAPER, checked))
                Toast.makeText(this, "At least one other widget page must stay shown.", Toast.LENGTH_SHORT).show();
            ControlOverlayService.refreshWidgetDeckPolicy(this);
            refresh();
        });
        pod.addView(shown, gap(8));
        preferred = PodUi.pageButton(this, "Make preferred widget", false);
        preferred.setOnClickListener(v -> {
            AppPreferences.setPreferredHomeWidget(this, AppPreferences.WidgetPage.WALLPAPER);
            ControlOverlayService.refreshHomeButtonPolicy(this);
            refresh();
        });
        pod.addView(preferred, buttonGap(10));
        pod.addView(PodUi.readingText(this, "Turn on Show widgets on wake to open your preferred widget. Long Home can open it too.", 12,
                PodUi.SECONDARY), gap(8));
        cards.addView(pod);

        content.addView(new SettingsCardsLayout(this, cards), gap(12));
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return root;
    }

    private PodUi.Selector selector(LinearLayout card, String label, String[] options, PodUi.Selector.Listener listener) {
        TextView name = PodUi.readingText(this, label, 14, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        card.addView(name, gap(12));
        PodUi.Selector selector = new PodUi.Selector(this, label, listener);
        selector.setOptions(options);
        selector.setTriggerHeight(ScreenshotStyleRow.HEIGHT_DP);
        card.addView(selector, gap(6));
        return selector;
    }

    private void refresh() {
        if (choose == null) return;
        boolean has = store.hasPhoto();
        choose.setText(has ? "Change photo" : "Choose photo");
        choose.setEnabled(!busy);
        remove.setVisibility(has ? View.VISIBLE : View.GONE);
        remove.setEnabled(!busy);
        if (!busy) status.setText(has ? store.photoWidth() + " x " + store.photoHeight() + " · shown on the Pod's Wallpaper page"
                : "No photo yet. Choose one, or tap + on the Pod's Wallpaper page.");
        fit.setSelectedIndex(store.fit());
        surround.setSelectedIndex(store.surround());
        surround.setEnabled(store.fit() == PodWallpaperLayout.FIT_WHOLE);
        int level = store.dim();
        dim.setSelectedIndex(level == 60 ? 2 : level == 30 ? 1 : 0);
        timeDate.setChecked(store.timeDate());
        reset.setEnabled(has && (store.zoom() > 1.01f || store.panX() != 0f || store.panY() != 0f));
        shown.setChecked(AppPreferences.isWidgetPageEnabled(this, AppPreferences.WidgetPage.WALLPAPER));
        boolean isPreferred = AppPreferences.getPreferredHomeWidget(this) == AppPreferences.WidgetPage.WALLPAPER;
        preferred.setText(isPreferred ? "Preferred widget ✓" : "Make preferred widget");
        preferred.setEnabled(!isPreferred && shown.isChecked());
        preview.refreshFrame();
    }

    /** A setting changed: tell the helper (and redraw the Pod page) and the preview. */
    private void changed(boolean photo, boolean framing) {
        store.push(bridge, photo, framing);
        ControlOverlayService.refreshWallpaper(this);
        refresh();
    }

    // ---- photo ----------------------------------------------------------------------------------------------
    private void pickPhoto() {
        if (busy || isFinishing()) return;
        Intent intent = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        if (intent.resolveActivity(getPackageManager()) == null)
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try {
            startActivityForResult(intent, REQUEST_PICK);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, "No photo picker is available.", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_PICK) return;
        if (result != RESULT_OK || data == null || data.getData() == null) {
            // Picker closed without a photo: a Change photo on the Pod goes back to the current photo.
            if (store.changeUntil != 0L) {
                store.endChange("picker closed");
                changed(false, false);
            }
            return;
        }
        Uri uri = data.getData();
        busy = true;
        status.setText("Saving photo…");
        refresh();
        Thread worker = new Thread(() -> {
            boolean saved = store.importPhoto(uri);
            main.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (!saved) {
                    Toast.makeText(this, "Couldn't read that photo. Try another.", Toast.LENGTH_LONG).show();
                    // The Pod goes back to the current photo rather than waiting with the choose-photo page.
                    if (store.changeUntil != 0L) { store.endChange("photo unreadable"); changed(false, false); }
                    else refresh();
                    return;
                }
                ControlOverlayService.refreshWidgetDeckPolicy(this);
                changed(true, true);
                loadPreview();
                Toast.makeText(this, "Wallpaper set", Toast.LENGTH_SHORT).show();
            });
        }, "wallpaper-import");
        worker.setDaemon(true);
        worker.start();
    }

    private void confirmRemove() {
        AlertDialog dialog = ToolkitDialog.builder(this).setTitle("Remove wallpaper photo?")
                .setMessage("The Wallpaper page shows + again so you can choose another photo.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> {
                    store.removePhoto();
                    changed(true, true);
                    loadPreview();
                }).create();
        dialog.show();
    }

    private void loadPreview() {
        Thread worker = new Thread(() -> {
            Bitmap photo = store.decodePhoto();
            main.post(() -> {
                if (isDestroyed()) { if (photo != null) photo.recycle(); return; }
                preview.setPhoto(photo);
                preview.refreshFrame();
            });
        }, "wallpaper-preview");
        worker.setDaemon(true);
        worker.start();
    }

    @Override protected void onDestroy() {
        if (preview != null) preview.release();
        super.onDestroy();
    }

    /**
     * The Pod's circle with the photo as the Pod draws it (fit, surround, zoom, dim). With a photo it shows the
     * Pod's whole frame after a tap (status row, close X, page indicator, time & date, the light/dark chrome that
     * follows the photo), from the same composer the Pod uses. Without a photo it shows the Pod's empty page.
     */
    private final class Preview extends View {
        private final PodWallpaperRenderer renderer = new PodWallpaperRenderer();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        // The canvas scales this fixed Pod square to the current preview size.
        private final Rect frameBounds = new Rect(0, 0, 416, 416);
        private Bitmap photo, frame;

        Preview(Context context) {
            super(context);
            setContentDescription("Wallpaper preview");
        }

        void setPhoto(Bitmap value) {
            renderer.setPhoto(value);
            if (photo != null && photo != value && !photo.isRecycled()) photo.recycle();
            photo = value;
            invalidate();
        }

        /** Drops the photo and the composed frame (the page is closing). */
        void release() { setPhoto(null); setFrame(null); }

        /**
         * Rebuilds the Pod frame after a setting or the photo changed. Without a photo it is the Pod's own empty page
         * (icon, "No photo yet", "+ Choose photo" and its note), drawn by the Pod's page code.
         */
        void refreshFrame() {
            Bitmap next = null;
            try {
                next = WidgetPreviewDialog.previewFrame(getContext(), WidgetPages.WALLPAPER);
            } catch (RuntimeException unavailable) {
                next = null; // the plain photo (or circle) below still shows
            }
            setFrame(next);
        }

        private void setFrame(Bitmap next) {
            if (frame != null && frame != next && !frame.isRecycled()) frame.recycle();
            frame = next;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = Math.min(getWidth(), getHeight());
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 416f, size / 416f);
            if (frame != null && !frame.isRecycled()) {
                canvas.drawBitmap(frame, null, frameBounds, paint);
            } else if (renderer.hasPhoto()) {
                renderer.draw(canvas, store.fit(), store.surround(), store.dim(), store.zoom(), store.panX(), store.panY());
            } else {
                paint.setShader(PodWidgetBackground.shader());
                canvas.drawCircle(208f, 208f, 208f, paint);
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(4f);
                paint.setColor(PodUi.SECONDARY);
                canvas.drawCircle(208f, 190f, 44f, paint);
                canvas.drawLine(208f, 168f, 208f, 212f, paint);
                canvas.drawLine(186f, 190f, 230f, 190f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            paint.setColor(Color.rgb(47, 52, 60));
            canvas.drawCircle(208f, 208f, 206f, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
        }
    }

    private static final class CenteredColumn extends LinearLayout {
        private final int maxWidth;
        CenteredColumn(Context context, int maxWidth) { super(context); setOrientation(VERTICAL); this.maxWidth = maxWidth; }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(widthSpec), size = MeasureSpec.getSize(widthSpec);
            if (mode != MeasureSpec.UNSPECIFIED && size > maxWidth) widthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY);
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private int dp(int value) { return PodUi.dp(this, value); }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout.LayoutParams gap(int n) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(n); return p; }
    private LinearLayout.LayoutParams buttonGap(int n) { LinearLayout.LayoutParams p = gap(n); p.height = dp(48); return p; }
    private LinearLayout card(String title) {
        LinearLayout v = column();
        v.setPadding(dp(16), dp(14), dp(16), dp(14));
        v.setBackground(PodUi.pageCard(18, this));
        TextView heading = PodUi.readingText(this, title, 15, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        v.addView(heading);
        return v;
    }
}
