package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;

@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "NewApi"})
final class PodWindowHost {
    private PodWindowHost() {}

    static void addToDisplayZero(Context context, View view,
            WindowManager.LayoutParams params) throws ReflectiveOperationException {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display pod = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        if (pod == null) throw new IllegalStateException("INAIR Pod display 0 is unavailable");

        HiddenApiBypass.setHiddenApiExemptions("Landroid/view/WindowManagerGlobal;");
        Class<?> globalType = Class.forName("android.view.WindowManagerGlobal");
        Object global = globalType.getMethod("getInstance").invoke(null);
        Method candidate = null;
        for (Executable executable : HiddenApiBypass.getDeclaredMethods(globalType)) {
            if (!(executable instanceof Method method) || !"addView".equals(method.getName())) continue;
            Class<?>[] types = method.getParameterTypes();
            if (types.length >= 5 && types.length <= 6
                    && View.class.isAssignableFrom(types[0])
                    && ViewGroup.LayoutParams.class.isAssignableFrom(types[1])
                    && Display.class.isAssignableFrom(types[2])) {
                candidate = method;
                break;
            }
        }
        if (candidate == null) throw new NoSuchMethodException("WindowManagerGlobal.addView");
        candidate.setAccessible(true);
        if (candidate.getParameterCount() == 5) {
            candidate.invoke(global, view, params, pod, null, 0);
        } else {
            candidate.invoke(global, view, params, pod, null, 0, 0);
        }
    }

    static Context windowContextForDisplayZero(Context context, int windowType) {
        Display pod = null;
        try {
            HiddenApiBypass.setHiddenApiExemptions(
                    "Landroid/hardware/display/DisplayManagerGlobal;",
                    "Landroid/view/Display;",
                    "Landroid/view/DisplayAdjustments;");
            Class<?> globalType = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object global = globalType.getMethod("getInstance").invoke(null);
            Object info = globalType.getMethod("getDisplayInfo", int.class)
                    .invoke(global, Display.DEFAULT_DISPLAY);
            Class<?> adjustmentsType = Class.forName("android.view.DisplayAdjustments");
            Object adjustments = adjustmentsType
                    .getField("DEFAULT_DISPLAY_ADJUSTMENTS").get(null);
            for (Executable executable : Display.class.getDeclaredConstructors()) {
                if (!(executable instanceof Constructor<?> constructor)) continue;
                Class<?>[] types = constructor.getParameterTypes();
                if (types.length == 4
                        && types[0].isAssignableFrom(globalType)
                        && types[1] == int.class
                        && types[2].isInstance(info)
                        && types[3].isAssignableFrom(adjustmentsType)) {
                    constructor.setAccessible(true);
                    pod = (Display) constructor.newInstance(
                            global, Display.DEFAULT_DISPLAY, info, adjustments);
                    break;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        if (displays != null) {
            if (pod == null) {
                for (Display candidate : displays.getDisplays()) {
                    if (candidate.getDisplayId() == Display.DEFAULT_DISPLAY) {
                        pod = candidate;
                        break;
                    }
                }
            }
        }
        if (pod == null) throw new IllegalStateException("INAIR Pod display 0 is unavailable");
        Context displayContext = context.createDisplayContext(pod);
        return displayContext.createWindowContext(windowType, null);
    }

    static Context windowContextForDisplay(Context context, int displayId, int windowType) {
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(displayId);
        if (display == null || displayId == Display.DEFAULT_DISPLAY || displayId == 2
                || display.getState() != Display.STATE_ON) {
            throw new IllegalStateException("Active external display is unavailable");
        }
        return context.createDisplayContext(display).createWindowContext(windowType, null);
    }

    static void addWithWindowContext(Context windowContext, View view,
            WindowManager.LayoutParams params) {
        WindowManager windows = windowContext.getSystemService(WindowManager.class);
        if (windows == null) throw new IllegalStateException("Window manager is unavailable");
        windows.addView(view, params);
    }

    static Context podVisualContext(Context context) {
        Configuration configuration = new Configuration(
                context.getResources().getConfiguration());
        configuration.densityDpi = DisplayMetrics.DENSITY_DEFAULT;
        configuration.screenWidthDp = 416;
        configuration.screenHeightDp = 416;
        configuration.smallestScreenWidthDp = 416;
        return context.createConfigurationContext(configuration);
    }

    static Object mirrorViewToLayerStack(View view, int layerStack,
            int outputWidth, int outputHeight, float outputX, float outputY) {
        if (view == null || view.getWindowToken() == null) return null;
        try {
            HiddenApiBypass.setHiddenApiExemptions(
                    "Landroid/view/View;",
                    "Landroid/view/ViewRootImpl;",
                    "Landroid/view/SurfaceControl;",
                    "Landroid/view/SurfaceControl$Transaction;");
            Method getRoot = View.class.getDeclaredMethod("getViewRootImpl");
            getRoot.setAccessible(true);
            Object root = getRoot.invoke(view);
            if (root == null) return null;
            Method getSurface = root.getClass().getMethod("getSurfaceControl");
            Object source = getSurface.invoke(root);
            if (source == null) return null;

            Class<?> surfaceType = Class.forName("android.view.SurfaceControl");
            Object mirror = surfaceType.getMethod("mirrorSurface", surfaceType)
                    .invoke(null, source);
            Class<?> builderType = Class.forName("android.view.SurfaceControl$Builder");
            Object builder = builderType.getConstructor().newInstance();
            builderType.getMethod("setName", String.class)
                    .invoke(builder, "INAIR OS Physical Display Host");
            builderType.getMethod("setContainerLayer").invoke(builder);
            Object host = builderType.getMethod("build").invoke(builder);
            Class<?> transactionType = Class.forName("android.view.SurfaceControl$Transaction");
            Object transaction = transactionType.getConstructor().newInstance();
            Method setLayerStack = transactionType.getDeclaredMethod(
                    "setLayerStack", surfaceType, int.class);
            setLayerStack.setAccessible(true);
            setLayerStack.invoke(transaction, host, layerStack);
            transactionType.getMethod("setLayer", surfaceType, int.class)
                    .invoke(transaction, host, Integer.MAX_VALUE - 100);
            transactionType.getMethod("reparent", surfaceType, surfaceType)
                    .invoke(transaction, mirror, host);
            transactionType.getMethod("setPosition", surfaceType, float.class, float.class)
                    .invoke(transaction, mirror, outputX, outputY);
            float scaleX = outputWidth / Math.max(1f, view.getWidth());
            float scaleY = outputHeight / Math.max(1f, view.getHeight());
            transactionType.getMethod("setMatrix", surfaceType, float.class, float.class,
                            float.class, float.class)
                    .invoke(transaction, mirror, scaleX, 0f, 0f, scaleY);
            transactionType.getMethod("setWindowCrop", surfaceType, int.class, int.class)
                    .invoke(transaction, host, 416, 416);
            transactionType.getMethod("show", surfaceType).invoke(transaction, mirror);
            transactionType.getMethod("show", surfaceType).invoke(transaction, host);
            transactionType.getMethod("apply").invoke(transaction);
            return new Object[]{host, mirror};
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new IllegalStateException("Could not mirror controller to display 0", exception);
        }
    }

    static void releaseMirror(Object mirror) {
        if (mirror == null) return;
        try {
            Class<?> surfaceType = Class.forName("android.view.SurfaceControl");
            Class<?> transactionType = Class.forName("android.view.SurfaceControl$Transaction");
            Object transaction = transactionType.getConstructor().newInstance();
            Object[] surfaces = mirror instanceof Object[] ? (Object[]) mirror : new Object[]{mirror};
            for (int index = surfaces.length - 1; index >= 0; index--) {
                transactionType.getMethod("remove", surfaceType)
                        .invoke(transaction, surfaces[index]);
            }
            transactionType.getMethod("apply").invoke(transaction);
            for (Object surface : surfaces) surfaceType.getMethod("release").invoke(surface);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
    }

    static Object showBitmapOnLayerStack(Object existing, Bitmap bitmap, int layerStack,
            int displayWidth, int displayHeight) {
        return showBitmapOnLayerStack(existing, bitmap, layerStack, displayWidth, displayHeight, false);
    }

    static Object showBitmapOnLayerStack(Object existing, Bitmap bitmap, int layerStack,
            int displayWidth, int displayHeight, boolean feedback) {
        return showBitmapOnLayerStack(existing,bitmap,layerStack,displayWidth,displayHeight,
                feedback,displayWidth,displayHeight);
    }
    static Object showBitmapOnLayerStack(Object existing,Bitmap bitmap,int layerStack,
            int displayWidth,int displayHeight,boolean feedback,int referenceWidth,int referenceHeight) {
        BitmapLayer layer = bitmapLayer(existing,bitmap,"INAIR OS Mode");
        try {
            layer.draw(bitmap);
            return positionBitmapLayer(layer,layerStack,displayWidth,displayHeight,feedback,referenceWidth,referenceHeight);
        } catch (RuntimeException | Error failure) {
            layer.release();
            throw failure;
        }
    }

    /** Full-screen Pod pixels and raw touch share the same unscaled 416px space. */
    static Object showPodWidgetBitmap(Object existing,Bitmap bitmap) {
        float[] placement=podWidgetPlacement(bitmap.getWidth(),bitmap.getHeight());
        BitmapLayer layer=bitmapLayer(existing,bitmap,"INAIR OS Pod Widgets");
        try {
            layer.draw(bitmap);
            return positionBitmapLayer(layer,Display.DEFAULT_DISPLAY,placement);
        } catch (RuntimeException | Error failure) {
            layer.release();throw failure;
        }
    }

    static float[] podWidgetPlacement(int width,int height) {
        if(width!=416||height!=416)throw new IllegalArgumentException("Pod widget frame must be 416x416");
        return new float[]{1f,0f,0f};
    }
    /**
     * The opaque black layer under the USB Camera video (MAX-41), itself under the Widget Deck layer (MAX-40): the
     * camera page is see-through in the middle, so INAIR Home never shows there while the video layer is missing.
     * Drawn once; a layer that is still up is kept as it is.
     */
    static Object showPodCameraBacking(Object existing) {
        if (existing instanceof BitmapLayer shown && !shown.released) return shown;
        releaseBitmapLayer(existing);
        BitmapLayer layer=new BitmapLayer(416,416,"INAIR OS USB Camera Backing");
        try {
            layer.fill(Color.BLACK);
            return positionBitmapLayer(layer,Display.DEFAULT_DISPLAY,podWidgetPlacement(416,416),CAMERA_BACKING_Z);
        } catch (RuntimeException | Error failure) {
            layer.release();
            throw failure;
        }
    }
    /** Under the camera video (MAX-41) and the Widget Deck (MAX-40). */
    static final int CAMERA_BACKING_Z=Integer.MAX_VALUE-42;

    static Object showPodWidgetNotice(Object existing,Bitmap bitmap){
        BitmapLayer layer=bitmapLayer(existing,bitmap,"INAIR OS Widget Notice");
        try{layer.draw(bitmap);return positionBitmapLayer(layer,Display.DEFAULT_DISPLAY,podWidgetPlacement(bitmap.getWidth(),bitmap.getHeight()),Integer.MAX_VALUE-30);}
        catch(RuntimeException|Error failure){layer.release();throw failure;}
    }

    /**
     * A card smaller than the Pod screen (a voice command card, 316 px wide) on the notice layer: the layer takes whole
     * 416 px frames, so the card goes in the middle of a clear one (scaled down only if it's larger). Keeps the card.
     */
    static Object showPodCard(Object existing,Bitmap card){
        Bitmap frame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        try{
            float scale=Math.min(1f,Math.min(416f/card.getWidth(),416f/card.getHeight()));
            float width=card.getWidth()*scale,height=card.getHeight()*scale,left=(416f-width)/2f,top=(416f-height)/2f;
            new Canvas(frame).drawBitmap(card,null,new android.graphics.RectF(left,top,left+width,top+height),
                    new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            return showPodWidgetNotice(existing,frame);
        }finally{frame.recycle();}
    }

    private static BitmapLayer bitmapLayer(Object existing,Bitmap bitmap,String name) {
        BitmapLayer layer=existing instanceof BitmapLayer ? (BitmapLayer)existing : null;
        if(layer==null||layer.released||layer.width!=bitmap.getWidth()||layer.height!=bitmap.getHeight()) {
            releaseBitmapLayer(existing);
            layer=new BitmapLayer(bitmap.getWidth(),bitmap.getHeight(),name);
        }
        return layer;
    }

    /** Uses verified physical-output geometry only; never creates an input window or owns a timer. */
    static Object showPhysicalFeedback(Object existing,Bitmap bitmap,int layerStack,
            int outputWidth,int outputHeight,PhysicalFeedbackPlacement.Layout layout) {
        return showPhysicalFeedback(existing,bitmap,layerStack,outputWidth,outputHeight,layout,false);
    }

    static Object showPhysicalFeedback(Object existing,Bitmap bitmap,int layerStack,
            int outputWidth,int outputHeight,PhysicalFeedbackPlacement.Layout layout,boolean drawPreview) {
        return showPhysicalFeedback(existing,bitmap,layerStack,outputWidth,outputHeight,layout,
                drawPreview?PhysicalFeedbackPlacement.Anchor.DRAW_PREVIEW:PhysicalFeedbackPlacement.Anchor.CENTER);
    }

    static Object showPhysicalFeedback(Object existing,Bitmap bitmap,int layerStack,
            int outputWidth,int outputHeight,PhysicalFeedbackPlacement.Layout layout,PhysicalFeedbackPlacement.Anchor anchor) {
        if (bitmap == null || bitmap.isRecycled() || layerStack < 0
                || PhysicalFeedbackPlacement.place(bitmap.getWidth(),bitmap.getHeight(),
                        outputWidth,outputHeight,layout).isEmpty()) {
            releaseBitmapLayer(existing);
            throw new IllegalArgumentException("Missing physical feedback bitmap or verified geometry");
        }
        PhysicalFeedbackLayer group=existing instanceof PhysicalFeedbackLayer
                ? (PhysicalFeedbackLayer)existing : null;
        if (group == null || group.released
                || group.width != bitmap.getWidth() || group.height != bitmap.getHeight()) {
            releaseBitmapLayer(existing);
            group=new PhysicalFeedbackLayer(bitmap.getWidth(),bitmap.getHeight());
        }
        try {
            // Both buffers receive the original pixels, including the eye hidden in 2D.
            // This permits geometry-only 2D/SBS changes without retaining a Java Bitmap.
            for (BitmapLayer eye : group.eyes) eye.draw(bitmap);
            return positionPhysicalFeedback(group,layerStack,outputWidth,outputHeight,layout,anchor);
        } catch (RuntimeException | Error failure) {
            group.release();
            throw failure;
        }
    }

    /** Repositions both eyes atomically; one eye is hidden for explicit 2D output. */
    static Object positionPhysicalFeedback(Object existing,int layerStack,
            int outputWidth,int outputHeight,PhysicalFeedbackPlacement.Layout layout) {
        return positionPhysicalFeedback(existing,layerStack,outputWidth,outputHeight,layout,PhysicalFeedbackPlacement.Anchor.CENTER);
    }

    private static Object positionPhysicalFeedback(Object existing,int layerStack,
            int outputWidth,int outputHeight,PhysicalFeedbackPlacement.Layout layout,PhysicalFeedbackPlacement.Anchor anchor) {
        if (!(existing instanceof PhysicalFeedbackLayer group) || group.released)
            throw new IllegalArgumentException("Missing physical feedback layer");
        java.util.List<PhysicalFeedbackPlacement.Placement> placements=PhysicalFeedbackPlacement.place(
                group.width,group.height,outputWidth,outputHeight,layout,anchor);
        if (layerStack < 0 || placements.isEmpty()) {
            group.release();
            throw new IllegalArgumentException("Physical feedback layout is not verified");
        }
        try (SurfaceControl.Transaction transaction=new SurfaceControl.Transaction()) {
            Method stack=SurfaceControl.Transaction.class.getDeclaredMethod(
                    "setLayerStack",SurfaceControl.class,int.class);
            Method trusted=SurfaceControl.Transaction.class.getDeclaredMethod(
                    "setTrustedOverlay",SurfaceControl.class,boolean.class);
            Method matrix=SurfaceControl.Transaction.class.getDeclaredMethod("setMatrix",
                    SurfaceControl.class,float.class,float.class,float.class,float.class);
            Method show=SurfaceControl.Transaction.class.getMethod("show",SurfaceControl.class);
            Method hide=SurfaceControl.Transaction.class.getMethod("hide",SurfaceControl.class);
            stack.setAccessible(true); trusted.setAccessible(true); matrix.setAccessible(true);
            for (int index=0;index<group.eyes.length;index++) {
                SurfaceControl control=group.eyes[index].control;
                stack.invoke(transaction,control,layerStack);
                trusted.invoke(transaction,control,true);
                transaction.setLayer(control,Integer.MAX_VALUE-40);
                if (index>=placements.size()) { hide.invoke(transaction,control); continue; }
                PhysicalFeedbackPlacement.Placement placement=placements.get(index);
                matrix.invoke(transaction,control,placement.scaleX(),0f,0f,placement.scaleY());
                transaction.setPosition(control,placement.x(),placement.y());
                show.invoke(transaction,control);
            }
            transaction.apply();
            return group;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            group.release();
            throw new IllegalStateException("Could not place physical feedback surfaces",failure);
        } catch (Error failure) {
            group.release();
            throw failure;
        }
    }

    /** Moves only our existing visual buffer; no new input window or bitmap allocation. */
    static Object positionBitmapLayer(Object existing, int layerStack,
            int displayWidth, int displayHeight, boolean feedback) {
        return positionBitmapLayer(existing,layerStack,displayWidth,displayHeight,feedback,displayWidth,displayHeight);
    }
    static Object positionBitmapLayer(Object existing,int layerStack,
            int displayWidth,int displayHeight,boolean feedback,int referenceWidth,int referenceHeight) {
        if (!(existing instanceof BitmapLayer)) throw new IllegalArgumentException("Missing bitmap layer");
        BitmapLayer layer = (BitmapLayer) existing;
        float[] placement = feedback
                ? FeedbackPopupPlacement.place(layer.width,layer.height,displayWidth,displayHeight,referenceWidth,referenceHeight)
                : modeChipPlacement(layer.width, layer.height, displayWidth, displayHeight);
        return positionBitmapLayer(layer,layerStack,placement);
    }

    private static Object positionBitmapLayer(BitmapLayer layer,int layerStack,float[] placement) {
        return positionBitmapLayer(layer,layerStack,placement,Integer.MAX_VALUE-40);
    }
    private static Object positionBitmapLayer(BitmapLayer layer,int layerStack,float[] placement,int z) {
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            Method setLayerStack = SurfaceControl.Transaction.class.getDeclaredMethod(
                    "setLayerStack", SurfaceControl.class, int.class);
            setLayerStack.setAccessible(true);
            setLayerStack.invoke(transaction, layer.control, layerStack);
            // This is our visual-only surface, not an unrelated application's overlay.
            // Without this flag Android can reject touches reaching our input window
            // underneath it as untrusted occlusion (including after display rebuilds).
            Method trusted = SurfaceControl.Transaction.class.getDeclaredMethod(
                    "setTrustedOverlay", SurfaceControl.class, boolean.class);
            trusted.setAccessible(true);
            trusted.invoke(transaction, layer.control, true);
            transaction.setLayer(layer.control,z);
            // Reset the transform on every update, including when reusing a layer.
            // The bitmap may have been rendered for a different display's density.
            Method matrix = SurfaceControl.Transaction.class.getDeclaredMethod("setMatrix",
                    SurfaceControl.class, float.class, float.class, float.class, float.class);
            matrix.setAccessible(true);
            matrix.invoke(transaction, layer.control, placement[0], 0f, 0f, placement[0]);
            transaction.setPosition(layer.control, placement[1], placement[2]);
            SurfaceControl.Transaction.class
                    .getMethod("show", SurfaceControl.class)
                    .invoke(transaction, layer.control);
            transaction.apply();
            return layer;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            layer.release();
            throw new IllegalStateException("Could not place mode chip surface", exception);
        }
    }

    static float[] modeChipPlacement(int width, int height, int displayWidth, int displayHeight) {
        float dw = Math.max(1, displayWidth), dh = Math.max(1, displayHeight);
        float margin = Math.min(dw, dh) * 0.04f;
        float scale = Math.min(1f, Math.min((dw - 2 * margin) / Math.max(1, width),
                (dh - 2 * margin) / Math.max(1, height)));
        return new float[] {scale, (dw - width * scale) / 2f, (dh - height * scale) / 2f};
    }

    /** Removes our bitmap layers in one compositor step (nothing shows between them), then frees them. */
    static void releaseBitmapLayers(Object... values) {
        java.util.List<BitmapLayer> layers=new java.util.ArrayList<>();
        for (Object value : values) {
            if (value instanceof BitmapLayer layer && !layer.released) layers.add(layer);
            else releaseBitmapLayer(value);
        }
        if (layers.isEmpty()) return;
        boolean removed=false;
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            Method remove=SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class);
            for (BitmapLayer layer : layers) remove.invoke(transaction, layer.control);
            transaction.apply();
            removed=true;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Then one at a time below, the later one (the black layer) first.
        }
        if (removed) for (BitmapLayer layer : layers) layer.releaseResources();
        else for (int index=layers.size()-1;index>=0;index--) layers.get(index).release();
    }

    static void releaseBitmapLayer(Object value) {
        if (value instanceof BitmapLayer) ((BitmapLayer) value).release();
        else if (value instanceof PhysicalFeedbackLayer) ((PhysicalFeedbackLayer)value).release();
    }

    private static final class PhysicalFeedbackLayer {
        final int width,height;
        final BitmapLayer[] eyes=new BitmapLayer[2];
        boolean released;

        PhysicalFeedbackLayer(int width,int height) {
            this(width,height,"INAIR OS Mode Physical");
        }
        PhysicalFeedbackLayer(int width,int height,String name) {
            this.width=width; this.height=height;
            try {
                eyes[0]=new BitmapLayer(width,height,name+" Left");
                eyes[1]=new BitmapLayer(width,height,name+" Right");
            } catch (RuntimeException | Error failure) {
                release();
                throw failure;
            }
        }

        void release() {
            if (released) return;
            released=true;
            boolean removed=false;
            try (SurfaceControl.Transaction transaction=new SurfaceControl.Transaction()) {
                Method remove=SurfaceControl.Transaction.class.getMethod("remove",SurfaceControl.class);
                for (BitmapLayer eye : eyes) if (eye!=null&&!eye.released)
                    remove.invoke(transaction,eye.control);
                transaction.apply();
                removed=true;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // If a group transaction fails, still try to remove every allocated eye.
            } finally {
                for (BitmapLayer eye : eyes) if (eye!=null) {
                    if (removed) eye.releaseResources(); else eye.release();
                }
            }
        }
    }

    private static final class BitmapLayer {
        final int width;
        final int height;
        final SurfaceControl control;
        final Surface surface;
        boolean released;

        BitmapLayer(int width, int height) {
            this(width,height,"INAIR OS Mode");
        }

        BitmapLayer(int width,int height,String name) {
            this.width = width;
            this.height = height;
            control = new SurfaceControl.Builder()
                    .setName(name)
                    .setBufferSize(width, height)
                    .setFormat(PixelFormat.RGBA_8888)
                    .build();
            try { surface = new Surface(control); }
            catch (RuntimeException | Error failure) {
                control.release();
                throw failure;
            }
        }

        void draw(Bitmap bitmap) {
            Canvas canvas = null;
            try {
                // INAIR's Surface implementation sometimes treats a null dirty region
                // as an incremental buffer update. That leaves transparent holes when
                // the modal is redrawn for D-pad focus or pointer hover. Always post a
                // complete frame so every buffer in the queue contains the whole panel.
                Rect fullFrame = new Rect(0, 0, width, height);
                canvas = surface.lockCanvas(fullFrame);
                canvas.clipRect(fullFrame);
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                canvas.drawBitmap(bitmap, 0f, 0f,
                        new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
            } finally {
                if (canvas != null) surface.unlockCanvasAndPost(canvas);
            }
        }

        /** One solid colour, as a complete frame. */
        void fill(int color) {
            Canvas canvas = null;
            try {
                Rect fullFrame = new Rect(0, 0, width, height);
                canvas = surface.lockCanvas(fullFrame);
                canvas.clipRect(fullFrame);
                canvas.drawColor(color, PorterDuff.Mode.SRC);
            } finally {
                if (canvas != null) surface.unlockCanvasAndPost(canvas);
            }
        }

        void release() {
            if (released) return;
            try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
                SurfaceControl.Transaction.class
                        .getMethod("remove", SurfaceControl.class)
                        .invoke(transaction, control);
                transaction.apply();
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
            finally { releaseResources(); }
        }

        void releaseResources() {
            if (released) return;
            released=true;
            try { surface.release(); } catch (RuntimeException ignored) {}
            try { control.release(); } catch (RuntimeException ignored) {}
        }
    }

    static void remove(View view) {
        if (view == null) return;
        try {
            WindowManager windows = view.getContext().getSystemService(WindowManager.class);
            if (windows != null) {
                windows.removeViewImmediate(view);
                return;
            }
        } catch (RuntimeException ignored) {
            // Fall through to the process-global removal used by mirrored Pod windows.
        }
        try {
            HiddenApiBypass.setHiddenApiExemptions("Landroid/view/WindowManagerGlobal;");
            Class<?> globalType = Class.forName("android.view.WindowManagerGlobal");
            Object global = globalType.getMethod("getInstance").invoke(null);
            Method remove = globalType.getMethod("removeView", View.class, boolean.class);
            remove.invoke(global, view, true);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A dead privileged process also removes every window it owns.
        }
    }
}
