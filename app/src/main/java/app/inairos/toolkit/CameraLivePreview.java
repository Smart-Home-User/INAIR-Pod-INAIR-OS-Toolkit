package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Live USB camera video on the external display: inside the Widget Deck preview (round, covering,
 * with the page artwork drawn on top) or on the USB Camera settings page (the whole picture,
 * fitted). The same {@link PodCameraController} as the Pod page streams into this view's own
 * surface (no helper video layer). It runs only while wanted and the view has a surface. Main
 * thread only, except the controller's {@link PodCameraController.Helper#open} call, which waits
 * for the main thread.
 */
final class CameraLivePreview {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    TextureView video;
    private final PodCameraController controller;
    private final Runnable publish;
    private boolean wanted, available, released;
    private int frameWidth, frameHeight;
    /** Fit the whole picture (settings page) instead of covering a round view (Widget Deck). */
    private final boolean fit;
    private Runnable resized = () -> {};
    private RectF viewport;
    private static final int MAX_AUTOMATIC_RECOVERIES = 2;
    private int automaticRecoveries;
    private boolean pendingRecovery;
    private volatile long surfaceEpoch;
    private volatile OpenedSurface opened;
    private static final class OpenedSurface {
        final long epoch; final Surface surface;
        OpenedSurface(long epoch, Surface surface) { this.epoch = epoch; this.surface = surface; }
    }

    CameraLivePreview(Context context, Runnable publish) { this(context, publish, false); }

    CameraLivePreview(Context context, Runnable publish, boolean fit) {
        this.fit = fit;
        this.context = context.getApplicationContext();
        this.publish = publish;
        video = createVideo(context);
        controller = new PodCameraController(context, new PodCameraController.Helper() {
            @Override public int grant(String deviceName) {
                return PrivilegeBridge.get(CameraLivePreview.this.context).grantPodCameraUsb(deviceName);
            }
            @Override public boolean grantCamera() {
                return PrivilegeBridge.get(CameraLivePreview.this.context).grantPodCameraPermission();
            }
            @Override public Surface open(int width, int height) { return openSurface(width, height); }
            @Override public void close() {}
            @Override public void firstFrameTimeout(Surface failedSurface) { recoverFirstFrame(failedSurface); }
        }, this::present);
    }

    private TextureView createVideo(Context context) {
        TextureView view = new TextureView(context);
        view.setTag("widget-preview-camera-video");
        view.setOpaque(false);
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                if (video != view || released) return;
                surfaceEpoch++;
                opened = null;
                available = true;
                cover();
                finishPendingRecovery();
                sync();
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { if (video == view) cover(); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                if (video != view) return true;
                surfaceEpoch++;
                opened = null;
                available = false;
                sync();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
        });
        return view;
    }

    PodCameraWidget.State state() { return controller.state; }

    /** {width, height, frames per second} while streaming; zeros otherwise. */
    float[] streamInfo() { return controller.streamInfo(); }

    /** The frame size the view shows now, {width, height}; zeros before the first stream. */
    int[] frameSize() { return new int[]{frameWidth, frameHeight}; }

    /** Runs after the view's picture size or transform changes (main thread). */
    void onResized(Runnable listener) { resized = listener == null ? () -> {} : listener; }
    /** Optional camera aperture in this view's coordinates; null restores the whole-picture fit. */
    void setViewport(RectF bounds) {
        viewport = bounds == null ? null : new RectF(bounds);
        cover();
    }

    /** Starts the camera again, e.g. after its video size changed. */
    void restart() {
        if (released || !wanted || !available) return;
        automaticRecoveries = 0;
        pendingRecovery = false;
        surfaceEpoch++;
        opened = null;
        controller.visible(false);
        controller.visible(true);
    }

    /** Streams while {@code shown} and the view has a surface; stops otherwise. */
    void show(boolean shown) {
        if (released) return;
        if (wanted != shown) {
            automaticRecoveries = 0;
            pendingRecovery = false;
            surfaceEpoch++;
            opened = null;
        }
        wanted = shown;
        sync();
    }

    /** A tap on the previewed page, in Pod screen coordinates (0–416). */
    void tap(float downX, float downY, float x, float y) {
        if (released || !wanted) return;
        if (PodCameraWidget.rail(controller.state.shape()) && CameraZoom.railHit(downX,downY)) {
            if (CameraZoom.railHit(x,y)) {
                CameraZoom zoom = new CameraZoom();
                zoom.adjust(128f + (controller.state.zoomLevel - 1f) * 160f / 3f, false);
                zoom.adjust(x, x < 118f || x > 298f);
                controller.zoom(zoom.view().zoom(),208f,208f);
                cover();
            }
            return;
        }
        int action = PodCameraWidget.tapAction(controller.state.shape(), downX, downY, x, y);
        if (PodCameraWidget.uvcPower(action)) {
            if (!available || !video.isShown() || !video.hasWindowFocus()) return;
            if (action != PodCameraWidget.STOP_UVC) {
                android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
                android.app.KeyguardManager lock = context.getSystemService(android.app.KeyguardManager.class);
                if (power == null || !power.isInteractive() || lock == null || lock.isKeyguardLocked()) return;
            }
            pendingRecovery = false;
            automaticRecoveries = 0;
            surfaceEpoch++;
            opened = null;
            controller.uvcPower(action);
            return;
        }
        if (action == PodCameraWidget.RETRY) {
            automaticRecoveries = 0;
            surfaceEpoch++;
            opened = null;
        }
        if (action != 0) controller.action(action);
        if (action == PodCameraWidget.ROTATE) cover();
    }

    void release() {
        if (released) return;
        released = true;
        wanted = false;
        pendingRecovery = false;
        surfaceEpoch++;
        opened = null;
        controller.close();
    }

    private void sync() {
        if (!released) controller.visible(wanted && available);
    }

    private void present() {
        finishPendingRecovery();
        publish.run();
    }

    /** A concurrent start may still be finishing when the replacement surface arrives. */
    private void finishPendingRecovery() {
        if (!pendingRecovery || released || !wanted || !available) return;
        int mode = controller.state.mode;
        if (mode == PodCameraWidget.ERROR) {
            if (controller.retryPreview()) pendingRecovery = false;
        } else if (mode != PodCameraWidget.STARTING) {
            pendingRecovery = false; // Live, unplugged or awaiting permission: no stale retry.
        }
    }

    /** Called only after the native stream and its producer Surface have been stopped/released. */
    boolean recoverFirstFrame(Surface failedSurface) {
        OpenedSurface failed = opened;
        if (released || !wanted || !available || !video.isAttachedToWindow() || !video.isAvailable()
                || controller.state.mode != PodCameraWidget.ERROR || failed == null
                || failed.epoch != surfaceEpoch || failed.surface != failedSurface
                || automaticRecoveries >= MAX_AUTOMATIC_RECOVERIES) return false;
        if (!(video.getParent() instanceof ViewGroup)) return false;
        ViewGroup parent = (ViewGroup) video.getParent();
        int index = parent.indexOfChild(video);
        if (index < 0) return false;
        automaticRecoveries++;
        TextureView previous = video;
        TextureView.SurfaceTextureListener previousListener = previous.getSurfaceTextureListener();
        ViewGroup.LayoutParams layout = previous.getLayoutParams();
        TextureView replacement = null;
        try {
            replacement = createVideo(previous.getContext());
            replacement.setTag(previous.getTag());
            replacement.setVisibility(previous.getVisibility());
            // A new view also recreates the hardware layer; swapping its texture left stale pixels.
            previous.setSurfaceTextureListener(null);
            video = replacement;
            surfaceEpoch++;
            opened = null;
            frameWidth = frameHeight = 0;
            available = false;
            pendingRecovery = true;
            parent.removeViewAt(index);
            parent.addView(replacement, index, layout);
            Log.i("INAIRPodCamera", "Preview view recovery " + automaticRecoveries + "/"
                    + MAX_AUTOMATIC_RECOVERIES + " epoch " + surfaceEpoch);
            return true; // Reopen only when this view's own new surface becomes available.
        } catch (RuntimeException | OutOfMemoryError failure) {
            pendingRecovery = false;
            // Keep manual Try again usable if a host rejects the replacement child.
            try {
                if (replacement != null) {
                    replacement.setSurfaceTextureListener(null);
                    if (replacement.getParent() == parent) parent.removeView(replacement);
                }
                video = previous;
                previous.setSurfaceTextureListener(previousListener);
                surfaceEpoch++;
                opened = null;
                if (previous.getParent() == null) parent.addView(previous, Math.min(index, parent.getChildCount()), layout);
                available = previous.isAvailable();
            } catch (RuntimeException | OutOfMemoryError rollbackFailure) {
                available = false;
                Log.w("INAIRPodCamera", "Preview recovery rollback unavailable: " + rollbackFailure.getClass().getSimpleName());
            }
            Log.w("INAIRPodCamera", "Preview surface recovery unavailable: " + failure.getClass().getSimpleName());
            return false;
        }
    }

    /** Transfers ownership once, or releases a Surface produced after a timed-out UI handoff. */
    static final class SurfaceRequest {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicReference<Surface> pending = new AtomicReference<>();
        Surface open(SurfaceTexture texture) {
            if (cancelled.get()) return null;
            Surface result = new Surface(texture);
            pending.set(result);
            if (cancelled.get()) { cancel(); return null; }
            return result;
        }
        Surface take(Surface result) { return result != null && pending.compareAndSet(result, null) ? result : null; }
        void cancel() {
            cancelled.set(true);
            Surface orphan = pending.getAndSet(null);
            if (orphan != null) orphan.release();
        }
    }

    /** Called on the controller's worker: a Surface for the view's texture, sized for the frames. */
    private Surface openSurface(int width, int height) {
        long epoch = surfaceEpoch;
        SurfaceRequest request = new SurfaceRequest();
        FutureTask<Surface> task = new FutureTask<>(() -> {
            SurfaceTexture texture = video.getSurfaceTexture();
            if (released || !wanted || !available || epoch != surfaceEpoch || texture == null) return null;
            texture.setDefaultBufferSize(width, height);
            frameWidth = width;
            frameHeight = height;
            cover();
            return request.open(texture);
        });
        main.post(task);
        try {
            Surface result = request.take(task.get(2, TimeUnit.SECONDS));
            if (result != null && epoch != surfaceEpoch) { result.release(); return null; }
            if (result != null) main.post(() -> {
                if (!released && epoch == surfaceEpoch) opened = new OpenedSurface(epoch, result);
            });
            return result;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            task.cancel(false);
            request.cancel();
            return null;
        } catch (Exception unavailable) {
            task.cancel(false);
            request.cancel();
            return null;
        }
    }

    /** Fills the round view with the frame, cropping the long side, like the Pod page does (or fits it). */
    private void cover() {
        int w = video.getWidth(), h = video.getHeight();
        if (w <= 0 || h <= 0 || frameWidth <= 0 || frameHeight <= 0) return;
        RectF target = viewport == null ? new RectF(0,0,w,h) : viewport;
        if (target.width() <= 0 || target.height() <= 0) return;
        float[] scale = viewport == null && fit ? fitScale(frameWidth, frameHeight, w, h)
                : coverScale(frameWidth,frameHeight,Math.max(1,Math.round(target.width())),Math.max(1,Math.round(target.height())));
        scale[0] *= target.width()/w; scale[1] *= target.height()/h;
        Matrix matrix = new Matrix();
        matrix.setScale(scale[0], scale[1], w / 2f, h / 2f);
        if (!fit) {
            matrix.postRotate(-90f * controller.state.turns, w/2f, h/2f);
            matrix.postScale(controller.state.zoomLevel, controller.state.zoomLevel, w/2f, h/2f);
        }
        matrix.postTranslate(target.centerX()-w/2f,target.centerY()-h/2f);
        video.setTransform(matrix);
        resized.run();
    }

    /** Like {@link #coverScale} but the whole picture shows, with bars on the short sides. */
    static float[] fitScale(int frameW, int frameH, int viewW, int viewH) {
        float frame = frameW / (float) Math.max(1, frameH), view = viewW / (float) Math.max(1, viewH);
        return frame >= view ? new float[]{1f, view / frame} : new float[]{frame / view, 1f};
    }

    /**
     * Extra x/y scale on top of TextureView's stretch-to-fit so a {@code frameW} x {@code frameH}
     * picture keeps its shape and covers a {@code viewW} x {@code viewH} view.
     */
    static float[] coverScale(int frameW, int frameH, int viewW, int viewH) {
        float frame = frameW / (float) Math.max(1, frameH), view = viewW / (float) Math.max(1, viewH);
        return frame >= view ? new float[]{frame / view, 1f} : new float[]{1f, view / frame};
    }
}
