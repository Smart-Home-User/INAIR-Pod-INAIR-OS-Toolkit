package app.inairos.toolkit;

/** Read-only display capture diagnostic. Run through app_process as shell, not in production. */
public final class DisplayCaptureDiagnostic {
    public static void main(String[] args) throws Exception {
        android.os.Looper.prepareMainLooper();
        if (args.length == 2 && args[0].equals("ai-state")) {
            Class<?> threadClass = Class.forName("android.app.ActivityThread");
            Object thread = threadClass.getMethod("systemMain").invoke(null);
            android.content.Context context = (android.content.Context) threadClass.getMethod("getSystemContext").invoke(thread);
            Class<?> dpClass = Class.forName("android.duoping.DpManager");
            Object dp = dpClass.getConstructor(android.content.Context.class).newInstance(context);
            System.out.println("AI3D running=" + dpClass.getMethod("isAi3dRunning", int.class).invoke(dp, Integer.parseInt(args[1])));
            System.exit(0);
        }
        if (args.length == 1 && args[0].equals("window-api")) {
            for (String name : new String[]{"android.hardware.display.DisplayManager", "android.duoping.DpManager", "android.duoping.IDpManager"})
                for (java.lang.reflect.Method method : Class.forName(name).getDeclaredMethods())
                    if (method.getName().matches("(?i).*(3d|alpha|opacity|bright|dim|focus|transparen|instance|getservice).*$"))
                        System.out.println(method);
            for (java.lang.reflect.Constructor<?> constructor : Class.forName("android.duoping.DpManager").getDeclaredConstructors())
                System.out.println(constructor);
            return;
        }
        if (args.length == 2) {
            Class<?> screen = Class.forName("android.window.ScreenCapture");
            Class<?> builder = Class.forName("android.window.ScreenCapture$CaptureArgs$Builder");
            Object captureArgs = builder.getMethod("build").invoke(builder.getConstructor().newInstance());
            Object listener = screen.getMethod("createSyncCaptureListener").invoke(null);
            Object wm = Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null);
            Class.forName("android.view.IWindowManager").getMethod("captureDisplay", int.class,
                    Class.forName("android.window.ScreenCapture$CaptureArgs"),
                    Class.forName("android.window.ScreenCapture$ScreenCaptureListener"))
                    .invoke(wm, Integer.parseInt(args[0]), captureArgs, listener);
            Object buffer = Class.forName("android.window.ScreenCapture$SynchronousScreenCaptureListener")
                    .getMethod("getBuffer").invoke(listener);
            if (buffer == null) throw new IllegalStateException("No captured frame");
            android.graphics.Bitmap bitmap = (android.graphics.Bitmap) buffer.getClass().getMethod("asBitmap").invoke(buffer);
            if (bitmap == null) throw new IllegalStateException("No bitmap");
            try (java.io.FileOutputStream stream = new java.io.FileOutputStream(args[1])) {
                if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
                    throw new IllegalStateException("Could not encode screenshot");
                System.out.println("Captured " + bitmap.getWidth() + "x" + bitmap.getHeight());
            } finally { bitmap.recycle(); }
            return;
        }
        for (String name : new String[]{"android.window.ScreenCapture", "android.window.ScreenCapture$CaptureArgs$Builder",
                "android.view.IWindowManager", "android.window.ScreenCapture$SynchronousScreenCaptureListener"}) {
            Class<?> type = Class.forName(name);
            for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                if (name.contains("ScreenCapture") || method.getName().contains("capture"))
                    System.out.println(method.toString());
            }
        }
    }
}
