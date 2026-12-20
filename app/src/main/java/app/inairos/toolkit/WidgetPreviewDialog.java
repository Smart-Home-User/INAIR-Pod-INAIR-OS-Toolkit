package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Floating, read-only preview of one Pod widget page, opened from the Widget Deck list. Previous and
 * Next walk the pages listed under the current filter, hidden ones included. It renders with the Pod
 * renderer only: no media actions, sensor capture, Pod page changes or saved-setting writes. The one
 * exception is the USB Camera page, which shows live video from a camera plugged into the Pod and
 * takes taps (shutter, Try again, Allow) like the Pod page does.
 */
final class WidgetPreviewDialog {
    private static final int MAX_WIDTH_DP = 520, MARGIN_DP = 16, CIRCLE_MAX_DP = 420, CIRCLE_MIN_DP = 160;
    static final int PANEL = Color.rgb(0x10, 0x12, 0x16);
    private static final int CLOCK = AppPreferences.WidgetPage.CLOCK.id, QR = AppPreferences.WidgetPage.QR.id,
            SKETCHPAD = AppPreferences.WidgetPage.SKETCHPAD.id, ANDROID = AppPreferences.WidgetPage.ANDROID.id;

    private final Activity owner;
    private final List<AppPreferences.WidgetPage> pages;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PodWifiStatus.Monitor wifiStatusMonitor;
    private final Card card;
    private final PreviewCircle circle;
    private final ImageView image;
    private final PodWidgetDeckWindowView sketch;
    private final CameraLivePreview camera;
    private final TextView title, position, note;
    private final Button previous, next;
    private AlertDialog dialog;
    private Runnable onDismiss;
    private Bitmap frame;
    private final CredentialDisplay qrCapture = new CredentialDisplay();
    private int selected;
    private boolean active, released;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!active) return;
            render();
            if (live(page().id)) main.postDelayed(this, 1000);
        }
    };

    WidgetPreviewDialog(Activity owner, List<AppPreferences.WidgetPage> pages, int index) {
        this.owner = owner;
        this.pages = new ArrayList<>(pages);
        selected = Math.max(0, Math.min(this.pages.size() - 1, index));
        Context c = owner;
        wifiStatusMonitor = new PodWifiStatus.Monitor(c, () -> { if (active) render(); });
        card = new Card(c);
        card.setTag("widget-preview-card");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 14));
        // Near-black stage so the Pod screen reads like the device display; buttons keep the shared style.
        card.setBackground(PodUi.roundRect(PANEL, PodUi.PAGE_CARD_BORDER, 20, c));

        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = PodUi.readingText(c, "", 19, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setTag("widget-preview-title");
        ViewCompat.setAccessibilityHeading(title, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        position = PodUi.readingText(c, "", 13, PodUi.SECONDARY);
        position.setTag("widget-preview-position");
        LinearLayout.LayoutParams positionParams = new LinearLayout.LayoutParams(-2, -2);
        positionParams.setMarginStart(dp(c, 12));
        header.addView(position, positionParams);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));

        circle = new PreviewCircle(c);
        circle.setTag("widget-preview-circle");
        circle.setContentDescription("Read-only Pod screen preview");
        camera = new CameraLivePreview(c, () -> { if (active && page().id == WidgetPages.CAMERA) render(); });
        camera.video.setVisibility(View.GONE);
        circle.addView(camera.video, new FrameLayout.LayoutParams(-1, -1));
        circle.taps = (downX, downY, x, y) -> { if (page().id == WidgetPages.CAMERA) camera.tap(downX, downY, x, y); };
        image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        circle.addView(image, new FrameLayout.LayoutParams(-1, -1));
        sketch = new PodWidgetDeckWindowView(c, new PodWidgetDeckWindowView.Host() {
            public void onExit() {} public void onMediaAction(String token,int a) {} public void onVolume(int d) {}
            public void onWidgetAction(int a) {} public void onHaptic() {} public void onPageChanged() {}
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int k, int bg, int m, boolean eraser) {}
        });
        int[] s = AppPreferences.getSketchSettings(c);
        sketch.setSketchSettings(s[0], s[1], s[2], s[3], s[4], s[5] != 0);
        sketch.setSketchDocument(SketchDocumentStore.load(c));
        sketch.setEnabledPages(new int[]{SKETCHPAD});
        sketch.showPage(SKETCHPAD);
        circle.addView(sketch, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams circleParams = new LinearLayout.LayoutParams(-2, -2);
        circleParams.gravity = Gravity.CENTER_HORIZONTAL;
        circleParams.topMargin = dp(c, 14);
        card.addView(circle, circleParams);

        note = PodUi.readingText(c, "", 13, PodUi.SECONDARY);
        note.setTag("widget-preview-note");
        note.setLineSpacing(0, 1.08f);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-1, -2);
        noteParams.topMargin = dp(c, 12);
        card.addView(note, noteParams);

        LinearLayout arrows = new LinearLayout(c);
        previous = PodUi.button(c, "‹ Previous", false);
        next = PodUi.button(c, "Next ›", false);
        previous.setTag("widget-preview-previous");
        next.setTag("widget-preview-next");
        previous.setOnClickListener(v -> select((selected + this.pages.size() - 1) % this.pages.size()));
        next.setOnClickListener(v -> select((selected + 1) % this.pages.size()));
        LinearLayout.LayoutParams previousParams = new LinearLayout.LayoutParams(0, dp(c, 48), 1);
        previousParams.setMarginEnd(dp(c, 10));
        arrows.addView(previous, previousParams);
        arrows.addView(next, new LinearLayout.LayoutParams(0, dp(c, 48), 1));
        LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(-1, -2);
        arrowParams.topMargin = dp(c, 14);
        card.addView(arrows, arrowParams);

        View divider = new View(c);
        divider.setBackgroundColor(PodUi.BORDER);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(c, 1));
        dividerParams.topMargin = dp(c, 14);
        card.addView(divider, dividerParams);
        Button close = PodUi.button(c, "Close", false);
        close.setTag("widget-preview-close");
        close.setOnClickListener(v -> dismiss());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(-1, dp(c, 48));
        closeParams.topMargin = dp(c, 12);
        card.addView(close, closeParams);
        boolean several = this.pages.size() > 1;
        previous.setEnabled(several);
        next.setEnabled(several);
        render();
    }

    /** Opens the preview over the owner. It renders live only while {@link #resume()} is in effect. */
    static WidgetPreviewDialog show(Activity owner, List<AppPreferences.WidgetPage> pages, int index,
            boolean resumed, Runnable onDismiss) {
        WidgetPreviewDialog preview = new WidgetPreviewDialog(owner, pages, index);
        AlertDialog dialog = new AlertDialog.Builder(owner).create();
        preview.dialog = dialog;
        preview.render();
        dialog.setView(preview.card);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        preview.onDismiss = onDismiss;
        // Back and outside taps end here; Close and the owner end through dismiss() right away.
        dialog.setOnDismissListener(ignored -> preview.finish());
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setTitle("Widget preview");
            dialog.getWindow().setLayout(dialogWidth(owner), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        if (resumed) preview.resume();
        return preview;
    }

    View content() { return card; }
    boolean isShowing() { return dialog != null && dialog.isShowing(); }
    AppPreferences.WidgetPage page() { return pages.get(selected); }
    int circleSize() { return circle.size; }

    /** Closes now: rendering stops and the owner is told before the dialog's own dismiss message runs. */
    void dismiss() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        finish();
    }

    private void finish() {
        release();
        Runnable done = onDismiss;
        onDismiss = null;
        if (done != null) done.run();
    }

    void resume() {
        if (released || active) return;
        active = true;
        wifiStatusMonitor.start();
        main.removeCallbacks(refresh);
        main.post(refresh);
        camera.show(page().id == WidgetPages.CAMERA);
    }

    void pause() {
        active = false;
        wifiStatusMonitor.stop();
        main.removeCallbacks(refresh);
        AndroidWidgetStore.get(owner).visible("overview", false);
        camera.show(false);
    }

    private void release() {
        if (released) return;
        pause();
        released = true;
        camera.release();
        sketch.release();
        image.setImageDrawable(null);
        if (frame != null) frame.recycle();
        frame = null;
        qrCapture.release();
    }

    void select(int index) {
        if (released || pages.isEmpty()) return;
        selected = Math.max(0, Math.min(pages.size() - 1, index));
        render();
        main.removeCallbacks(refresh);
        if (active && live(page().id)) main.postDelayed(refresh, 1000);
        camera.show(active && page().id == WidgetPages.CAMERA);
        card.announceForAccessibility(page().label);
    }

    private void render() {
        if (released || pages.isEmpty()) return;
        AppPreferences.WidgetPage page = page();
        boolean shown = AppPreferences.isWidgetPageEnabled(owner, page);
        title.setText(page.label);
        position.setText((selected + 1) + " of " + pages.size());
        note.setText(pageNote(page.id, shown));
        AndroidWidgetStore.get(owner).visible("overview", active && page.id == ANDROID);
        boolean drawing = page.id == SKETCHPAD, video = page.id == WidgetPages.CAMERA;
        sketch.setVisibility(drawing ? View.VISIBLE : View.GONE);
        image.setVisibility(drawing ? View.GONE : View.VISIBLE);
        camera.video.setVisibility(video ? View.VISIBLE : View.GONE);
        circle.setContentDescription(video ? "USB camera preview" : "Read-only Pod screen preview");
        boolean protectFrame = false;
        if (!drawing) {
            Bitmap nextFrame;
            synchronized (AppPreferences.class) {
                boolean sensitive = page.id == QR && QrCard.savedContainsWifiPassword(owner);
                protectFrame = sensitive && qrCapture.protect(dialog == null ? null : dialog.getWindow());
                if (sensitive && !protectFrame) {
                    note.setText(R.string.scan_wifi_qr_on_pod);
                    nextFrame = null;
                } else {
                    nextFrame = video
                            ? PodWidgetDeckActivity.renderPageBitmap(owner, null, "",
                                    PodWidgetDeckActivity.DeckState.empty().withCamera(camera.state()), page.id)
                            : previewFrame(owner, page.id);
                }
            }
            image.setImageBitmap(nextFrame);
            if (frame != null) frame.recycle();
            frame = nextFrame;
        }
        if (!protectFrame) qrCapture.release();
    }

    /** Clock and Android widget pages change on their own, so they redraw once a second. */
    private static boolean live(int id) { return id == CLOCK || id == ANDROID; }

    static String pageNote(int id, boolean shown) {
        if (id == WidgetPages.BLUETOOTH_MOUSE) return "Example Bluetooth Input controls. This preview never pairs, connects or sends input. "
                + (shown ? "Shown in the deck." : "Hidden in the deck; previewing does not show it.");
        if (id == WidgetPages.CAMERA)
            return "Live video from a camera plugged into the Pod's USB port. Tap the picture for the shutter button. "
                    + (shown ? "Shown in the deck." : "Hidden in the deck; previewing doesn't show it.");
        return (id == WidgetPages.CONTROLS ? "Shows your saved mode; the connection isn't checked. "
                : id == QR || id == SKETCHPAD || id == ANDROID ? "Shows your saved content. "
                : "Example content. Live media and sensor readings appear only on the Pod. ")
                + "Buttons in this preview don't do anything. "
                + (shown ? "Shown in the deck." : "Hidden in the deck; previewing doesn't show it.");
    }

    /** Tallest page note at this width, so the circle keeps one size while paging. */
    static int tallestPageNote(Context context, int width) {
        // A detached probe needs LayoutParams: TextView.setText re-checks them after the first measure.
        TextView probe = PodUi.readingText(context, "", 13, PodUi.SECONDARY);
        probe.setLineSpacing(0, 1.08f);
        probe.setLayoutParams(new ViewGroup.LayoutParams(-1, -2));
        int tallest = 0;
        for (int id : new int[]{WidgetPages.CONTROLS, WidgetPages.CAMERA, QR, CLOCK})
            for (boolean shown : new boolean[]{true, false}) {
                probe.setText(pageNote(id, shown));
                probe.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                tallest = Math.max(tallest, probe.getMeasuredHeight());
            }
        return tallest;
    }

    /** The Wallpaper page's overlay over its photo, as the Pod shows it (the overlay alone is transparent). */
    /**
     * The Wallpaper page as the Pod shows it after a tap: the photo, then the same composer the Pod uses (scrims,
     * status row / close X / page indicator following the photo's brightness, the Always / On touch / Off choices).
     */
    static Bitmap withWallpaperPhoto(Context context, Bitmap overlay) {
        WallpaperStore store = WallpaperStore.get(context);
        Bitmap photo = store.hasPhoto() ? store.decodePhoto() : null;
        if (photo == null) return overlay;
        Bitmap out = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(out);
        PodWallpaperRenderer renderer = new PodWallpaperRenderer();
        renderer.setPhoto(photo);
        renderer.draw(canvas, store.fit(), store.surround(), store.dim(), store.zoom(), store.panX(), store.panY());
        renderer.release();
        photo.recycle();
        boolean status = StatusRowMode.get(context) != StatusRowMode.OFF;
        boolean footer = PageIndicator.get(context) != PageIndicator.OFF
                && AppPreferences.getEnabledWidgetPageIds(context).length >= 2;
        android.graphics.Rect full = new android.graphics.Rect(0, 0, overlay.getWidth(), overlay.getHeight());
        WallpaperChromeComposer composer = new WallpaperChromeComposer();
        composer.compose(out, canvas, overlay, full, new android.graphics.Rect(0, 0, 416, 416), false, true, status, footer);
        composer.release();
        overlay.recycle();
        return out;
    }

    static Bitmap previewFrame(Context context, int page) {
        if (page != WidgetPages.CONTROLS) {
            PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();
            if(page==WidgetPages.POD_SETTINGS)state.withPodSettings(new PodSettingsState(
                    PodBrightnessPolicy.UNAVAILABLE,-1,false,WidgetScreenAwakeSettings.enabled(context),
                    WidgetScreenAwakeSettings.utilitiesEnabled(context),WidgetScreenAwakeSettings.remoteControlsEnabled(context)));
            Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(context, null, "", state, page);
            if(page==WidgetPages.WALLPAPER&&frame!=null)frame=withWallpaperPhoto(context,frame);
            return frame;
        }
        PodAccessView view = accessPreview(context);
        int spec = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, 416, 416);
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    static PodAccessView accessPreview(Context context) {
        // A detached, raster-only copy: never create a connection/controller or
        // inspect credentials merely to display a preview.
        PodAccessState state = new PodAccessState();
        state.preview = true;
        state.inline = true;
        state.root = AppPreferences.getPrivilegeMode(context) == AppPreferences.PrivilegeMode.ROOT;
        state.status = "Connection not checked";
        state.detail = "Read-only preview";
        PodAccessView view = new PodAccessView(context, ignored -> {});
        view.setState(state);
        return view;
    }

    private static int dp(Context context, int value) { return PodUi.dp(context, value); }

    private static int[] windowSize(Context context) {
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (manager != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                Rect bounds = manager.getCurrentWindowMetrics().getBounds();
                return new int[]{bounds.width(), bounds.height()};
            }
            Point point = new Point();
            manager.getDefaultDisplay().getSize(point);
            return new int[]{point.x, point.y};
        }
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return new int[]{metrics.widthPixels, metrics.heightPixels};
    }

    private static int dialogWidth(Context context) {
        return Math.max(1, Math.min(dp(context, MAX_WIDTH_DP), windowSize(context)[0] - 2 * dp(context, MARGIN_DP)));
    }

    private static int dialogMaxHeight(Context context) {
        return Math.max(dp(context, 200), windowSize(context)[1] - 2 * dp(context, MARGIN_DP));
    }

    /**
     * Width and height capped to the window. The circle takes the room the other parts leave, so the
     * note, Previous/Next and Close always stay in view; the note keeps the tallest page note's height.
     */
    private final class Card extends LinearLayout {
        private int noteWidth = -1;
        Card(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int width = dialogWidth(context), height = dialogMaxHeight(context);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) width = Math.min(width, MeasureSpec.getSize(widthSpec));
            if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) height = Math.min(height, MeasureSpec.getSize(heightSpec));
            int inner = Math.max(0, width - getPaddingLeft() - getPaddingRight());
            if (inner != noteWidth) { noteWidth = inner; note.setMinHeight(tallestPageNote(context, inner)); }
            int exact = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
            circle.size = Math.min(inner, dp(context, CIRCLE_MAX_DP));
            super.onMeasure(exact, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int overflow = getMeasuredHeight() - height;
            if (overflow > 0) circle.size = Math.max(dp(context, CIRCLE_MIN_DP), circle.size - overflow);
            super.onMeasure(exact, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        }
    }

    /** A completed one-finger contact on the circle, in Pod screen coordinates (0–416). */
    interface Taps { void tap(float downX, float downY, float x, float y); }

    /**
     * Circular Pod screen: clipped and bordered. Its children never get touches; a set
     * {@link #taps} listener hears completed one-finger contacts (the camera page uses them).
     */
    private static final class PreviewCircle extends FrameLayout {
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        int size;
        Taps taps;
        private float downX, downY;
        private boolean tracking;

        PreviewCircle(Context context) {
            super(context);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(2);
            border.setColor(PodUi.BORDER);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int s = Math.max(0, MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? size : Math.min(size, MeasureSpec.getSize(widthSpec)));
            int exact = MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY);
            super.onMeasure(exact, exact);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            float r = getWidth() / 2f - 2;
            clip.reset();
            clip.addCircle(getWidth() / 2f, getHeight() / 2f, r, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, r, border);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (taps == null || getWidth() <= 0) return true;
            float scale = 416f / getWidth();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> { tracking = true; downX = event.getX() * scale; downY = event.getY() * scale; }
                case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> tracking = false;
                case MotionEvent.ACTION_UP -> {
                    if (tracking) taps.tap(downX, downY, event.getX() * scale, event.getY() * scale);
                    tracking = false;
                }
                default -> {}
            }
            return true;
        }
    }
}
