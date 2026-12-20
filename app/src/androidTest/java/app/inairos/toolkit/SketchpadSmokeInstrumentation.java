package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Exercises drawing on an isolated view; never loads or changes the user's sketch. */
public final class SketchpadSmokeInstrumentation extends Instrumentation {
    private boolean displayOnly;
    public static void main(String[] args) throws Exception {
        if (args.length == 4 && "hover".equals(args[0])) {
            int display = Integer.parseInt(args[1]);
            float x = Float.parseFloat(args[2]), y = Float.parseFloat(args[3]);
            if (display <= 0 || x < 0 || y < 0) throw new IllegalArgumentException();
            Class<?> managerClass = Class.forName("android.hardware.input.InputManagerGlobal");
            Object manager = managerClass.getMethod("getInstance").invoke(null);
            Method inject = managerClass.getMethod("injectInputEvent",
                    android.view.InputEvent.class, int.class);
            MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
            pointer.id = 0;
            pointer.toolType = MotionEvent.TOOL_TYPE_MOUSE;
            MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
            coords.x = x; coords.y = y;
            for (int action : new int[]{MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE}) {
                long now = android.os.SystemClock.uptimeMillis();
                MotionEvent event = MotionEvent.obtain(now, now, action, 1,
                        new MotionEvent.PointerProperties[]{pointer},
                        new MotionEvent.PointerCoords[]{coords}, 0, 0, 1f, 1f, -1, 0,
                        android.view.InputDevice.SOURCE_MOUSE, 0);
                try {
                    MotionEvent.class.getMethod("setDisplayId", int.class).invoke(event, display);
                    System.out.println("Hover action=" + action + " display=" + display
                            + " xy=" + x + "," + y + " accepted=" + inject.invoke(manager, event, 1));
                } finally { event.recycle(); }
            }
            return;
        }
        if (args.length > 0 && "pointer-api".equals(args[0])) {
            for (String name : new String[]{"android.hardware.input.InputManager",
                    "android.hardware.input.IInputManager", "android.duoping.IDpManager"}) {
                for (Method method : Class.forName(name).getDeclaredMethods()) {
                    if (method.getName().toLowerCase(java.util.Locale.ROOT).matches(".*(display|pointer|cursor|ray).*"))
                        System.out.println(name + ": " + method.toString());
                }
            }
            return;
        }
        String resolution = PrivilegedUserService.readNative3dResolution();
        if (!resolution.matches("[0-9]+x[0-9]+x[0-9.]+"))
            throw new AssertionError("Invalid native display resolution");
        System.out.println("PASS: privileged native display read");
    }
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        displayOnly = arguments != null && "true".equals(arguments.getString("displayOnly"));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check(WidgetSetupHandoff.isFresh(2000,1000), "Fresh widget setup request rejected");
            check(!WidgetSetupHandoff.isFresh(1000,2000), "Expired widget setup request accepted");
            check(!WidgetSetupHandoff.isFresh(500000,1000), "Clock rollback revived widget setup request");
            check(AndroidWidgetPodPreview.clamp(500,60,260)==260, "Resize exceeded safe width");
            check(AndroidWidgetPodPreview.clamp(1,60,220)==60, "Resize below minimum");
            check(PrivilegedUserService.livePopupForToggle(true,
                    new int[]{14, 1920, 1080}, new int[]{14, 1920, 1080}), "Live popup rejected");
            check(!PrivilegedUserService.livePopupForToggle(false,
                    new int[]{14, 1920, 1080}, new int[]{14, 1920, 1080}), "Detached popup closes instead of reopens");
            check(!PrivilegedUserService.livePopupForToggle(true,
                    new int[]{14, 1920, 1080}, new int[]{20, 1920, 1080}), "Old display treated as live");
            check(!PrivilegedUserService.livePopupForToggle(true,
                    new int[]{14, 1920, 1080}, new int[]{14, 3840, 2160}), "Old size treated as live");
            check(!PrivilegedUserService.livePopupForToggle(true, null, new int[]{-1, 1, 1}),
                    "Missing surface treated as live");
            check(PrivilegedUserService.passiveNativePopupClose(false, false),
                    "Native close performs unnecessary restore");
            check(!PrivilegedUserService.passiveNativePopupClose(true, false),
                    "D-pad Cancel skips restore");
            check(!PrivilegedUserService.passiveNativePopupClose(false, true),
                    "Custom Cancel skips restore");
            check(!PrivilegedUserService.passiveNativePopupClose(true, true),
                    "Custom D-pad close skips restore");
            check(!PrivilegedUserService.isPointerRelease(MotionEvent.ACTION_DOWN)
                    && !PrivilegedUserService.isPointerRelease(MotionEvent.ACTION_BUTTON_PRESS)
                    && !PrivilegedUserService.isPointerRelease(MotionEvent.ACTION_CANCEL),
                    "Press/cancel treated as activation");
            check(PrivilegedUserService.isPointerRelease(MotionEvent.ACTION_UP)
                    && PrivilegedUserService.isPointerRelease(MotionEvent.ACTION_BUTTON_RELEASE),
                    "Pointer release not accepted");
            check(PrivilegedUserService.validPointerSurface(14, 1, "vitual_display_launcher", 14),
                    "Focused INAIR launcher OFF override rejected");
            check(!PrivilegedUserService.validPointerSurface(14, 1, "vitual_display_launcher", 20),
                    "Unfocused inactive launcher accepted");
            check(!PrivilegedUserService.validPointerSurface(14, 0, "vitual_display_launcher", 14),
                    "Unknown launcher state accepted");
            check(!PrivilegedUserService.validPointerSurface(18, 2, "vitual_display_aiagent", 18),
                    "Focused assistant accepted as popup host");
            check(PrivilegedUserService.validPointerSurface(20, 2, "vitual_display_main", 20),
                    "Toolkit app surface rejected");
            check(!PrivilegedUserService.validPointerSurface(20, 1, "vitual_display_main", 20),
                    "Inactive app surface accepted");
            for (String slot : new String[]{"fourth","fifth","sixth"}) {
                check(PrivilegedUserService.validPointerSurface(32,2,"vitual_display_"+slot,32),
                        "Additional app slot rejected: " + slot);
                check(!PrivilegedUserService.validPointerSurface(32,1,"vitual_display_"+slot,32),
                        "OFF app slot accepted: " + slot);
            }
            check(!PrivilegedUserService.validNativePointerTarget(-1, 2, true),
                    "Invalid target accepted");
            check(!PrivilegedUserService.validNativePointerTarget(10, 0, true),
                    "Absent default display accepted");
            check(!PrivilegedUserService.validNativePointerTarget(10, 1, true),
                    "Inactive display accepted");
            check(!PrivilegedUserService.validNativePointerTarget(10, 2, false),
                    "Assistant/auxiliary surface accepted");
            check(PrivilegedUserService.validNativePointerTarget(14, 2, true),
                    "Live app display rejected");
            java.util.List<String> cycle = new java.util.ArrayList<>();
            DisplayModePanel.runDisplayConnectionCycle(
                    connected -> cycle.add(connected ? "connect" : "disconnect"),
                    () -> cycle.add("restart"));
            check(cycle.equals(java.util.Arrays.asList("disconnect", "restart", "connect")),
                    "Native reconnect sequence out of order");
            cycle.clear();
            try {
                DisplayModePanel.runDisplayConnectionCycle(
                        connected -> cycle.add(connected ? "connect" : "disconnect"),
                        () -> { throw new IllegalStateException("test failure"); });
                throw new AssertionError("Restart failure was swallowed");
            } catch (IllegalStateException expected) {
                check(cycle.equals(java.util.Arrays.asList("disconnect", "connect")),
                        "Failed transition did not reconnect");
            }
            check(PrivilegedUserService.shouldStopFocusedAssistant(true, "com.duoping.dpchatgpt"),
                    "Focused assistant takeover is not suppressed");
            check(!PrivilegedUserService.shouldStopFocusedAssistant(false, "com.duoping.dpchatgpt"),
                    "Stopped controller may suppress native assistant");
            check(!PrivilegedUserService.shouldStopFocusedAssistant(true, "app.inairos.toolkit"),
                    "Popup focus still triggers assistant force-stop");
            check(!PrivilegedUserService.shouldStopFocusedAssistant(true, ""),
                    "Unknown focus triggers assistant force-stop");
            runOnMainSync(() -> {
                try {
                    RawPodInputController.Listener listener = (RawPodInputController.Listener)
                            java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                                    new Class<?>[]{RawPodInputController.Listener.class},
                                    (proxy, method, arguments) ->
                                            method.getReturnType() == boolean.class ? false : null);
                    CircularGestureView.Input input = (CircularGestureView.Input)
                            java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                                    new Class<?>[]{CircularGestureView.Input.class},
                                    (proxy, method, arguments) ->
                                            method.getReturnType() == boolean.class ? false : null);
                    RawPodInputController raw = new RawPodInputController(
                            getTargetContext(), listener, input, (code, value) -> {});
                    // Isolated state only: no physical input descriptors are opened.
                    set(raw, "running", true);
                    InputSessionEpoch readerSession = (InputSessionEpoch) field(raw, "streamSession");
                    int readerGeneration = readerSession.advance();
                    set(raw, "suppressTriggeredHomeUntilRelease", true);
                    check(raw.prepareNativeMonitor(), "Native preparation failed");
                    check((boolean) field(raw, "suppressTriggeredHomeUntilRelease"),
                            "Popup preparation lost held-Home quarantine");
                    check(readerSession.current() == readerGeneration,
                            "Popup preparation replaced physical input streams");
                    check(raw.setDisplayMenuPointerMode(true), "Native popup preparation failed");
                    check(raw.setDisplayMenuPointerMode(true), "Native popup settle failed");
                    check((boolean) field(raw, "displayMenuPointerMode"),
                            "Native settle lost popup pointer mode");
                    check((boolean) field(raw, "suppressTriggeredHomeUntilRelease"),
                            "Native popup settle lost held Home quarantine");
                    check(readerSession.current() == readerGeneration,
                            "Native popup settle reopened input streams");
                    set(raw, "running", false);
                    DisplayModePanel panel = new DisplayModePanel(null, null);
                    set(panel, "panelWidth", 3840);
                    set(panel, "panelHeight", 2160);
                    android.view.View nativeWindow = new android.view.View(getTargetContext());
                    nativeWindow.layout(0, 0, 1732, 1504);
                    panel.setNativePointerView(nativeWindow);
                    check(java.util.Arrays.equals(panel.pointerLayoutSize(), new int[]{1732, 1504}),
                            "SBS hit testing used display dimensions instead of native window");
                    nativeWindow.layout(0, 0, 3840, 2160);
                    check(java.util.Arrays.equals(panel.pointerLayoutSize(), new int[]{3840, 2160}),
                            "Native popup geometry stayed stale after resize");
                    panel.setNativePointerView(null);
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            check(DisplayModePanel.requiresNative3dGuide(true, true, false, true),
                    "Entering 3D requires native setup");
            check(!DisplayModePanel.requiresNative3dGuide(true, true, true, true),
                    "Already-3D resolution change reopened guide");
            check(!DisplayModePanel.requiresNative3dGuide(true, true, true, false),
                    "Leaving 3D opened guide");
            check(!DisplayModePanel.requiresNative3dGuide(false, true, false, true),
                    "Hidden mode incorrectly uses regular 3D guide");
            check(!DisplayModePanel.requiresNative3dGuide(true, false, false, true),
                    "XR mode incorrectly uses non-XR guide");
            check(!DisplayModePanel.requiresNative3dGuide(true, true, false, false),
                    "2D selection incorrectly opens 3D guide");
            check(PrivilegedUserService.popupTouchWasDelivered(1100L, 1000L),
                    "Delayed delivered popup touch was rejected");
            check(PrivilegedUserService.popupTouchWasDelivered(800L, 1000L),
                    "Raw-reader ordering tolerance rejected a delivered touch");
            check(!PrivilegedUserService.popupTouchWasDelivered(500L, 1000L),
                    "Old popup touch masked missing input");
            check(!PrivilegedUserService.popupTouchWasDelivered(0L, 100L),
                    "No popup touch was treated as delivered");
            int pointerFlags = PrivilegedUserService.displayModePointerWindowFlags();
            check((pointerFlags & android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0,
                    "Popup input cannot take focus");
            check((pointerFlags & android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM) != 0,
                    "Popup input may request the keyboard");
            Method normalizeMode = DisplayModePanel.class.getDeclaredMethod("normalizeResolution", String.class);
            normalizeMode.setAccessible(true);
            check("3840x2160x30".equals(normalizeMode.invoke(null, "3840x2160x30")),
                    "Regular 4K was collapsed to 1080p");
            check("3840x1080x60".equals(normalizeMode.invoke(null, "3840x1080x60")),
                    "Hidden wide profile was changed to regular 4K");
            check("1920x1080x60".equals(normalizeMode.invoke(null, "1920x1080x60")),
                    "1080p profile changed");
            if (displayOnly) {
                result.putString("result", "PASS: six app-display slots, inactive/auxiliary exclusion, popup rebind, native input quarantine, SBS hit testing and resolution profiles");
                finish(-1,result);
                return;
            }
            check(WifiQrSecurity.fromStored("WPA") == WifiQrSecurity.WPA, "WPA migration failed");
            check(WifiQrSecurity.fromStored("nopass") == WifiQrSecurity.OPEN, "Open migration failed");
            check(WifiQrSecurity.fromStored("WPA3") == null, "Unsupported security silently converted");
            String dummySsid = " Test;Network ";
            String dummyPassword = " pass:word;123 ";
            String wifiPayload = QrCard.payload(AppPreferences.QrType.WIFI, dummySsid, dummyPassword, "WPA");
            com.google.zxing.client.result.WifiParsedResult parsedWifi =
                    (com.google.zxing.client.result.WifiParsedResult) com.google.zxing.client.result.ResultParser.parseResult(
                            new com.google.zxing.Result(wifiPayload, null, null, com.google.zxing.BarcodeFormat.QR_CODE));
            check(dummySsid.equals(parsedWifi.getSsid()), "Wi-Fi name changed");
            check(dummyPassword.equals(parsedWifi.getPassword()), "Wi-Fi password changed");
            check(!QrCard.payload(AppPreferences.QrType.WIFI, "Guest", "must-not-appear", "nopass")
                    .contains("must-not-appear"), "Open QR included password");
            check(ShizukuStartFallback.eligible(true, true, false, false, true), "Missing startup fallback");
            check(!ShizukuStartFallback.eligible(false, true, false, false, true), "Stopped Toolkit starts Shizuku");
            check(!ShizukuStartFallback.eligible(true, false, false, false, true), "Root starts Shizuku");
            check(!ShizukuStartFallback.eligible(true, true, true, false, true), "Running Shizuku restarted");
            check(!ShizukuStartFallback.eligible(true, true, false, true, true), "Repeated automation allowed");
            check(!ShizukuStartFallback.eligible(true, true, false, false, false), "Missing key accepted");
            android.content.SharedPreferences authTest = getTargetContext().getSharedPreferences(
                    "automation_security_regression_only", 0);
            authTest.edit().clear().commit();
            try {
                String dummy = "dummy-automation-key-test-only";
                authTest.edit().putString(AutomationKeyStorage.LEGACY, dummy).commit();
                check(dummy.equals(AutomationKeyStorage.read(authTest)), "Key migration failed");
                check(!authTest.contains(AutomationKeyStorage.LEGACY), "Plaintext survived migration");
                String encrypted = authTest.getString(AutomationKeyStorage.ENCRYPTED, "");
                check(!encrypted.contains(dummy) && !encrypted.isEmpty(), "Key not encrypted");
                check(AutomationKeyStorage.write(authTest, dummy), "Encrypted key write failed");
                check(!encrypted.equals(authTest.getString(AutomationKeyStorage.ENCRYPTED, "")),
                        "Encryption reused ciphertext/IV");
                authTest.edit().putString(AutomationKeyStorage.ENCRYPTED, "invalid.data").commit();
                check(AutomationKeyStorage.read(authTest).isEmpty(), "Corrupt key was accepted");
                check(AutomationKeyStorage.write(authTest, ""), "Key clear failed");
                check(!authTest.contains(AutomationKeyStorage.ENCRYPTED), "Key clear left ciphertext");
            } finally {
                authTest.edit().clear().commit();
            }
            check(PrivilegedUserService.isToolkitNotificationComponent(
                    "app.inairos.toolkit/.RemoteCastNotificationService"), "Toolkit listener rejected");
            check(!PrivilegedUserService.isToolkitNotificationComponent(
                    "other.app/.RemoteCastNotificationService"), "Other app listener accepted");
            check(!PrivilegedUserService.isToolkitNotificationComponent(null), "Null listener accepted");
            CompassReadings compass = new CompassReadings();
            check(Float.isNaN(compass.snapshot(1L, true, true).heading()),
                    "Missing compass reading became north");
            check(compass.snapshot(1L, false, true).status().contains("unavailable"),
                    "Missing hardware not identified");
            compass.heading(359f, 1_000_000_000L);
            compass.field(20f, 30f, 5f, 3, 1_000_000_000L);
            compass.heading(1f, 1_020_000_000L);
            float wrapped = compass.snapshot(1_020_000_000L, true, true).heading();
            check(wrapped > 350f || wrapped < 10f, "Heading crossed south at north wrap");
            check(compass.snapshot(1_020_000_000L, true, true).accuracy() == 3,
                    "Magnetic accuracy report lost");
            compass.heading(Float.NaN, 1_030_000_000L);
            check(compass.snapshot(1_030_000_000L, true, true).heading() == wrapped,
                    "Invalid heading replaced valid sample");
            check(compass.snapshot(4_000_000_000L, true, true).status().contains("stale"),
                    "Stale samples displayed as live");
            compass.heading(90f, 4_100_000_000L);
            compass.field(20f, 30f, 5f, 1, 4_100_000_000L);
            check(compass.snapshot(4_100_000_000L, true, true).heading() == 90f,
                    "New session blended stale heading");
            compass.reset();
            compass.heading(0f, 5_000_000_000L);
            compass.field(20f, 30f, 5f, 3, 5_000_000_000L);
            check(compass.snapshot(5_000_000_000L, true, true).heading() == 0f,
                    "Real north rejected");
            check(Float.isNaN(compass.snapshot(4_000_000_000L, true, true).heading()),
                    "Future timestamps accepted");
            compass.reset();
            check(Float.isNaN(compass.snapshot(5_000_000_000L, true, true).heading()),
                    "Sensor stop retained heading");
            check(!BootRecoveryJob.eligible(false, false, true), "Stopped service allowed boot retry");
            check(!BootRecoveryJob.eligible(true, true, false), "Disabled boot setting allowed boot retry");
            check(BootRecoveryJob.eligible(true, false, false), "Active package update recovery denied");
            check(BootRecoveryJob.delayMs(0) == 15000L, "Initial retry delay wrong");
            check(BootRecoveryJob.delayMs(5) == 300000L, "Retry delay not bounded");
            android.content.Context isolated = new android.content.ContextWrapper(getTargetContext()) {
                @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                    return super.getSharedPreferences("recovery_policy_regression_only", mode);
                }
            };
            isolated.getSharedPreferences("", 0).edit().clear().commit();
            try {
                AppPreferences.setControllerState(isolated, AppPreferences.ControllerState.NATIVE);
                check(AppPreferences.isWidgetPageEnabled(isolated, AppPreferences.WidgetPage.ANDROID),
                        "Android widget not visible by default");
                // Clock, then Widget Navigation (344) and Timer, the original pages, Android, then
                // Wireless debugging (352) and Shizuku & Root last; every page shown by default.
                check(java.util.Arrays.equals(AppPreferences.getEnabledWidgetPageIds(isolated),
                        new int[]{0, WidgetPages.SHORTCUTS, 7, 1, 2, 3, 4, 5, 6, WidgetPages.DEBUGGING,
                                WidgetPages.CONTROLS}), "Default Android page or Timer order incorrect");
                AppPreferences.setWidgetPageEnabled(isolated, AppPreferences.WidgetPage.ANDROID, false);
                check(!AppPreferences.isWidgetPageEnabled(isolated, AppPreferences.WidgetPage.ANDROID),
                        "Explicit Android page hiding not preserved");
                check(AppPreferences.setWidgetPageEnabled(isolated, AppPreferences.WidgetPage.ANDROID, true),
                        "Android widget could not be enabled");
                check(java.util.Arrays.equals(AppPreferences.getEnabledWidgetPageIds(isolated),
                        new int[]{0, WidgetPages.SHORTCUTS, 7, 1, 2, 3, 4, 5, 6, WidgetPages.DEBUGGING,
                                WidgetPages.CONTROLS}), "Android page not returned to its saved slot");
                for (AppPreferences.WidgetPage page : AppPreferences.WidgetPage.values()) {
                    if (page != AppPreferences.WidgetPage.ANDROID)
                        AppPreferences.setWidgetPageEnabled(isolated, page, false);
                }
                check(!AppPreferences.setWidgetPageEnabled(isolated, AppPreferences.WidgetPage.ANDROID, false),
                        "Last enabled page could be disabled");
                AppPreferences.setWidgetPageEnabled(isolated, AppPreferences.WidgetPage.CLOCK, true);
                check(AppPreferences.setWidgetPageEnabled(isolated, AppPreferences.WidgetPage.ANDROID, false),
                        "Android page could not be disabled");
                android.appwidget.AppWidgetProviderInfo provider = new android.appwidget.AppWidgetProviderInfo();
                provider.minWidth = 400; provider.minHeight = 200;
                // Since 555, widgets lay out up to MAX_LAYOUT and are scaled into the safe area.
                check(AndroidWidgetStore.fits(provider), "Large fixed widget refused instead of scaled");
                provider.resizeMode = android.appwidget.AppWidgetProviderInfo.RESIZE_HORIZONTAL;
                provider.minResizeWidth = 100;
                check(AndroidWidgetStore.fits(provider), "Resizable widget rejected");
                int widest = AndroidWidgetStore.maximumWidth(provider);
                check(widest <= AndroidWidgetStore.MAX_LAYOUT, "Widget exceeds layout cap");
                check(widest * AndroidWidgetStore.fitScale(widest, 200, 100) <= 260.01f, "Scaled widget exceeds safe width");
                check(AndroidWidgetStore.maximumHeight(provider) == 200, "Fixed widget height changed");
                check(Math.hypot(130, 112) < 188, "Widget corner too close to circular edge");
                check(AppPreferences.isControllerRequested(isolated), "Legacy enabled intent lost");
                AppPreferences.setControllerRequested(isolated, true);
                AppPreferences.setControllerState(isolated, AppPreferences.ControllerState.STOPPED);
                check(AppPreferences.isControllerRequested(isolated), "Failure overwrote enabled intent");
                AppPreferences.setControllerRequested(isolated, false);
                AppPreferences.setControllerState(isolated, AppPreferences.ControllerState.NATIVE);
                check(!AppPreferences.isControllerRequested(isolated), "Runtime state undid explicit Stop");
            } finally {
                isolated.getSharedPreferences("", 0).edit().clear().commit();
            }
            check(LevelReadoutOrientation.horizontal(-83.85f, false), "Smooth edge did not rotate");
            check(!LevelReadoutOrientation.horizontal(83.85f, false), "Volume edge rotated");
            check(LevelReadoutOrientation.horizontal(-50f, true), "Orientation lost hysteresis");
            check(!LevelReadoutOrientation.horizontal(-30f, true), "Upright did not reset");
            check(!LevelReadoutOrientation.horizontal(Float.NaN, true), "Invalid roll rotated");
            runOnMainSync(() -> {
                try {
                    check(AppPreferences.setQrCard(isolated, AppPreferences.QrType.WEBSITE,
                            "Scan to open this very long example website label", "https://example.com", "", ""),
                            "Dummy QR save failed");
                    Bitmap qrPage = PodWidgetDeckActivity.renderPageBitmap(isolated, null, "Test",
                            PodWidgetDeckActivity.DeckState.empty(), 4);
                    int[] qrPixels = new int[220 * 220];
                    qrPage.getPixels(qrPixels, 0, 220, 98, 108, 220, 220);
                    com.google.zxing.BinaryBitmap source = new com.google.zxing.BinaryBitmap(
                            new com.google.zxing.common.HybridBinarizer(new com.google.zxing.RGBLuminanceSource(220, 220, qrPixels)));
                    check("https://example.com".equals(new com.google.zxing.qrcode.QRCodeReader().decode(source).getText()),
                            "Rendered QR does not decode");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                            new java.io.File(getTargetContext().getExternalFilesDir(null), "qr-layout-test.png"))) {
                        qrPage.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                    qrPage.recycle();
                } catch (Exception e) { throw new RuntimeException(e); }
                finally { isolated.getSharedPreferences("", 0).edit().clear().commit(); }
                android.widget.Button back = PodUi.backButton(getTargetContext());
                check(back.getBackground() == null, "Back button has background");
                check("Back".contentEquals(back.getContentDescription()), "Back label missing");
                android.widget.LinearLayout.LayoutParams backParams = PodUi.backLayout(getTargetContext());
                check(backParams.getMarginEnd() > 0, "Back/title gap missing");
                back.layout(0, 0, backParams.width, backParams.height);
                Bitmap backImage = Bitmap.createBitmap(backParams.width, backParams.height,
                        Bitmap.Config.ARGB_8888);
                back.draw(new android.graphics.Canvas(backImage));
                check(Color.alpha(backImage.getPixel(0, 0)) == 0, "Back corner not transparent");
                backImage.recycle();
                final int[] lastAction = {-1};
                PodWidgetDeckWindowView view = new PodWidgetDeckWindowView(getTargetContext(),
                        new PodWidgetDeckWindowView.Host() {
                            public void onExit() { }
                            public void onMediaAction(String token,int action) { }
                            public void onVolume(int direction) { }
                            public void onWidgetAction(int action) { lastAction[0] = action; }
                            public void onHaptic() { }
                            public void onPageChanged() { }
                            public void onVisualChanged() { }
                            public void onSketchSettingsChanged(int b, int e, int c, int bg,
                                    int menu, boolean eraser) { }
                        });
                try {
                    view.setEnabledPages(new int[]{6});
                    tap(view, 208, 208);
                    check(lastAction[0] == PodWidgetDeckWindowView.ACTION_ANDROID_WIDGET_HELP,
                            "Android preview tap did not show help");
                    tap(view, 96, 54);
                    check(lastAction[0] == 27, "Widget edit did not open");
                    view.setEnabledPages(new int[]{6});
                    tap(view, 140, 150);
                    check(lastAction[0] == 29, "Editor reset on page policy refresh");
                    tap(view, 208, 290);
                    check(lastAction[0] == 33, "Removal confirmation missing");
                    tap(view, 140, 265);
                    check(lastAction[0] == 27, "Cancel did not return to editor");
                    tap(view, 208, 290);
                    tap(view, 278, 265);
                    check(lastAction[0] == 34, "Confirmed removal not dispatched");
                    view.setEnabledPages(new int[]{0, 7});
                    view.showPage(0); lastAction[0] = -1;
                    tap(view, 208, 170);
                    check(lastAction[0] == -1, "Clock tap still opens Timer");
                    view.showPage(7);
                    check(lastAction[0] == 1, "Timer page did not select Timer");
                    // Timer and Stopwatch are separate tabs (TimeToolLayout), not one toggling title.
                    tap(view, 264, 96);
                    check(lastAction[0] == 2, "Stopwatch tab did not select Stopwatch");
                    tap(view, 152, 96);
                    check(lastAction[0] == 1, "Timer tab did not return to Timer");
                    byte[] sheet = PodWidgetDeckActivity.renderDeck(getTargetContext(), null, "Test");
                    Bitmap decoded = android.graphics.BitmapFactory.decodeByteArray(sheet, 0, sheet.length);
                    check(decoded != null && decoded.getWidth() == 416 && decoded.getHeight() == WidgetPages.SHEET_HEIGHT,
                            "Widget sheet dimensions wrong");
                    decoded.recycle();
                    Bitmap androidPage = PodWidgetDeckActivity.renderPageBitmap(getTargetContext(), null,
                            "Test", PodWidgetDeckActivity.DeckState.empty(), 6);
                    try (java.io.FileOutputStream output = new java.io.FileOutputStream(
                            new java.io.File(getTargetContext().getExternalFilesDir(null), "android-widget-test.png"))) {
                        androidPage.compress(Bitmap.CompressFormat.PNG, 100, output);
                    }
                    androidPage.recycle();
                    AndroidWidgetStore widgetStore = AndroidWidgetStore.get(getTargetContext());
                    int oldEdit = widgetStore.editMode;
                    try {
                        for (int mode = 1; mode <= 3; mode++) {
                            widgetStore.editMode = mode == 3 ? 0 : mode;
                            Bitmap screenshot = PodWidgetDeckActivity.renderPageBitmap(getTargetContext(), null,
                                    "Test", PodWidgetDeckActivity.DeckState.empty(), mode == 3 ? 7 : 6);
                            try (java.io.FileOutputStream output = new java.io.FileOutputStream(
                                    new java.io.File(getTargetContext().getExternalFilesDir(null), "widget-edit-" + mode + ".png"))) {
                                screenshot.compress(Bitmap.CompressFormat.PNG, 100, output);
                            }
                            screenshot.recycle();
                        }
                    } finally { widgetStore.editMode = oldEdit; }
                    view.setEnabledPages(new int[]{3});
                    view.setToolModes(0, 1);
                    tap(view, 208, 208);
                    check(lastAction[0] == PodWidgetDeckWindowView.ACTION_COMPASS_GUIDE,
                            "Compass guide did not open");
                    view.setToolModes(0, PodWidgetDeckWindowView.MODE_COMPASS_GUIDE);
                    tap(view, 208, 182);
                    check((int) field(view, "sensorToolMode") == 9,
                            "Empty guide tap dismissed guide");
                    tap(view, 208, 328);
                    check(lastAction[0] == PodWidgetDeckWindowView.ACTION_SENSOR_OPEN_COMPASS,
                            "Done did not return to compass");
                    view.setToolModes(0, 9);
                    tap(view, 96, 54);
                    check((int) field(view, "sensorToolMode") == 1,
                            "Guide back did not return to compass");
                    check(PodWidgetDeckWindowView.isLiveUtility(9)
                            && !PodWidgetDeckWindowView.isLiveUtility(5),
                            "Guide/hub sensor policy incorrect");
                    PodWidgetDeckActivity.DeckState guide = PodWidgetDeckActivity.DeckState.empty();
                    set(guide, "sensorMode", 9);
                    Bitmap guideBitmap = PodWidgetDeckActivity.renderPageBitmap(
                            getTargetContext(), null, "Test", guide, 3);
                    try (java.io.FileOutputStream output = new java.io.FileOutputStream(
                            new java.io.File(getTargetContext().getExternalFilesDir(null),
                                    "compass-guide-test.png"))) {
                        guideBitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
                    }
                    guideBitmap.recycle();
                    view.setEnabledPages(new int[]{5});
                    int[] backgrounds = (int[]) field(view, "SKETCH_BACKGROUNDS");
                    check(backgrounds[0] == Color.WHITE && backgrounds[3] == Color.BLACK,
                            "Background presets are not pure white/black");
                    check(((int[]) field(view, "SKETCH_COLORS"))[0] == Color.BLACK,
                            "Brush black preset is not pure black");
                    Method submenu = view.getClass().getDeclaredMethod("openSketchSubmenu", int.class, String.class);
                    submenu.setAccessible(true);
                    submenu.invoke(view, field(view, "SKETCH_MENU_EDIT"), "EDIT TOOLS");
                    check((boolean) field(view, "sketchEraser"), "Edit group did not select Eraser");
                    submenu.invoke(view, field(view, "SKETCH_MENU_DRAW"), "DRAW TOOLS");
                    check(!(boolean) field(view, "sketchEraser"), "Draw group did not select Brush");
                    set(view, "sketchRingVisible", false);
                    set(view, "sketchOverlay", 0);
                    // Home closes the widgets on every page (the Sketchpad's Home hint is gone).
                    boolean homeHint = false;
                    for (Method method : view.getClass().getDeclaredMethods())
                        if (method.getName().equals("showSketchHintFromHome")) homeHint = true;
                    check(!homeHint, "Sketchpad still shows a hint for Home");
                    view.setSketchSettings(8, 20, Color.RED, Color.WHITE, 1, true);
                    view.setShakeClearEnabled(true);
                    check(!(boolean) field(view, "shakeListening"), "Preview registered shake sensor");
                    tap(view, 398, 208);
                    tap(view, 398, 208);
                    check(!(boolean) field(view, "sketchEraser"), "Shortcut did not select Brush");
                    check(!(boolean) field(view, "sketchRingVisible"), "Shortcut left menu open");
                    check((int) field(view, "sketchColor") == Color.RED, "Brush color changed");
                    tap(view, 208, 208);
                    Bitmap drawing = (Bitmap) field(view, "sketchBitmap");
                    check(Color.alpha(drawing.getPixel(208, 208)) > 0, "Brush did not draw");
                    set(view, "sketchOverlay", 3);
                    tap(view, 140, 245);
                    check(Color.alpha(drawing.getPixel(208, 208)) > 0, "Cancel erased drawing");
                    set(view, "sketchOverlay", 3);
                    tap(view, 276, 245);
                    check(Color.alpha(drawing.getPixel(208, 208)) == 0, "Clear failed");
                    Method undo = view.getClass().getDeclaredMethod("undoSketch");
                    undo.setAccessible(true);
                    undo.invoke(view);
                    drawing = (Bitmap) field(view, "sketchBitmap");
                    check(Color.alpha(drawing.getPixel(208, 208)) > 0, "Undo did not restore drawing");
                    Method category = view.getClass().getDeclaredMethod(
                            "openSketchSubmenu", int.class, String.class);
                    category.setAccessible(true);
                    set(view, "sketchRingVisible", true);
                    category.invoke(view, 1, "EDIT TOOLS");
                    check((boolean) field(view, "sketchEraser"), "Eraser category did not activate eraser");
                    tap(view, 208, 208);
                    check(Color.alpha(drawing.getPixel(208, 208)) == 0,
                            "Eraser required opening its size control");
                    set(view, "sketchRingVisible", true);
                    category.invoke(view, 4, "DRAW TOOLS");
                    tap(view, 208, 60);
                    check((boolean) field(view, "sketchRingVisible"), "Protected icon band started drawing");
                    set(view, "sketchPendingTool", 0);
                    tap(view, 208, 208);
                    check(Color.alpha(drawing.getPixel(208, 208)) > 0,
                            "Brush required opening its size control");
                    // An open submenu must also leave a reachable empty ring shortcut.
                    set(view, "sketchRingVisible", true);
                    set(view, "sketchEraser", true);
                    Method hit = view.getClass().getDeclaredMethod("sketchToolAt", float.class, float.class);
                    hit.setAccessible(true);
                    boolean found = false;
                    for (int angle = 0; angle < 360; angle += 5) {
                        float x = 208 + 194 * (float) Math.cos(Math.toRadians(angle));
                        float y = 208 + 194 * (float) Math.sin(Math.toRadians(angle));
                        if ((int) hit.invoke(view, x, y) != 0) continue;
                        tap(view, x, y);
                        tap(view, x, y);
                        found = true;
                        break;
                    }
                    check(found && !(boolean) field(view, "sketchEraser")
                            && !(boolean) field(view, "sketchRingVisible"), "Open-menu shortcut failed");
                } catch (Exception error) {
                    throw new RuntimeException(error);
                } finally {
                    view.release();
                }
            });
            android.app.Activity screen = startActivitySync(new android.content.Intent(
                    getTargetContext(), MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
            runOnMainSync(() -> {
                android.app.AlertDialog rootDialog = null;
                try {
                    AndroidWidgetStore roundStore = AndroidWidgetStore.get(screen);
                    roundStore.visible("round-test", true);
                    try {
                        AndroidWidgetPodPreview round = new AndroidWidgetPodPreview(screen, roundStore, true,
                                () -> { throw new AssertionError("Center tap unexpectedly resized widget"); });
                        round.measure(android.view.View.MeasureSpec.makeMeasureSpec(416, android.view.View.MeasureSpec.EXACTLY),
                                android.view.View.MeasureSpec.makeMeasureSpec(416, android.view.View.MeasureSpec.EXACTLY));
                        round.layout(0,0,416,416);
                        check(round.getMeasuredWidth()==round.getMeasuredHeight(), "Pod preview is not square");
                        long now = android.os.SystemClock.uptimeMillis();
                        for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                            MotionEvent event = MotionEvent.obtain(now,now,action,208,210,0);
                            try { check(round.dispatchTouchEvent(event), "Resize mode passed a widget tap through"); }
                            finally { event.recycle(); }
                        }
                        Bitmap roundImage = Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                        round.draw(new android.graphics.Canvas(roundImage));
                        check(Color.alpha(roundImage.getPixel(0,0))==0, "Round preview paints beyond circle");
                        try (java.io.FileOutputStream output = new java.io.FileOutputStream(
                                new java.io.File(getTargetContext().getExternalFilesDir(null), "round-widget-test.png"))) {
                            roundImage.compress(Bitmap.CompressFormat.PNG,100,output);
                        } finally { roundImage.recycle(); }
                    } finally { roundStore.releaseSetupView(); roundStore.visible("round-test",false); }
                    AppPreferences.PrivilegeMode before = AppPreferences.getPrivilegeMode(getTargetContext());
                    boolean requested = AppPreferences.isControllerRequested(getTargetContext());
                    PrivilegeBridge bridge = PrivilegeBridge.get(getTargetContext());
                    boolean checking = bridge.isRootCheckInProgress();
                    // The live helper and its backend are one connection snapshot (RemoteConnection).
                    Object originalConnection = bridge.getConnectionIdentity();
                    set(bridge, "shizukuPermissionPending", true);
                    rikka.shizuku.Shizuku.OnRequestPermissionResultListener permission =
                            (rikka.shizuku.Shizuku.OnRequestPermissionResultListener)
                                    field(bridge, "permissionListener");
                    int request = (int) field(bridge, "SHIZUKU_REQUEST");
                    permission.onRequestPermissionResult(request,
                            android.content.pm.PackageManager.PERMISSION_DENIED);
                    check(bridge.getConnectionIdentity() == originalConnection,
                            "Denied Shizuku authorization replaced working backend");
                    check(AppPreferences.getPrivilegeMode(getTargetContext()) == before,
                            "Denied Shizuku authorization changed selected mode");
                    check(!(boolean) field(bridge, "shizukuPermissionPending"),
                            "Denied authorization left selection pending");
                    Method cancelSelection = bridge.getClass().getDeclaredMethod(
                            "cancelShizukuPermissionSelection");
                    cancelSelection.setAccessible(true);
                    set(bridge, "shizukuPermissionPending", true);
                    cancelSelection.invoke(bridge);
                    permission.onRequestPermissionResult(request,
                            android.content.pm.PackageManager.PERMISSION_GRANTED);
                    check(bridge.getConnectionIdentity() == originalConnection
                                    && AppPreferences.getPrivilegeMode(getTargetContext()) == before,
                            "Late permission result switched a canceled selection");
                    Method openRoot = MainActivity.class.getDeclaredMethod("showRootControls");
                    openRoot.setAccessible(true);
                    rootDialog = (android.app.AlertDialog) openRoot.invoke(screen);
                    check(rootDialog.isShowing(), "Root controls did not open");
                    check(AppPreferences.getPrivilegeMode(getTargetContext()) == before,
                            "Opening Root controls changed selected mode");
                    check(AppPreferences.isControllerRequested(getTargetContext()) == requested,
                            "Opening Root controls changed service intent");
                    check(bridge.isRootCheckInProgress() == checking,
                            "Opening Root controls requested root");
                } catch (Exception e) { throw new RuntimeException(e); }
                finally {
                    // Instrumentation termination kills the app process. Never let it
                    // strand a modal dim layer in INAIR's cached app-window surface.
                    if (rootDialog != null) {
                        rootDialog.dismiss();
                        check(!rootDialog.isShowing(), "Root controls did not dismiss");
                    }
                }
            });
            } finally {
                waitForIdleSync();
                runOnMainSync(screen::finishAndRemoveTask);
                waitForIdleSync();
                java.util.concurrent.atomic.AtomicBoolean destroyed = new java.util.concurrent.atomic.AtomicBoolean();
                long deadline = android.os.SystemClock.uptimeMillis() + 5000L;
                do {
                    runOnMainSync(() -> destroyed.set(screen.isDestroyed()));
                    if (destroyed.get()) break;
                    android.os.SystemClock.sleep(50L);
                } while (android.os.SystemClock.uptimeMillis() < deadline);
                check(destroyed.get(), "Test activity teardown timed out");
                android.util.Log.i("INAIRTestCleanup", "Root dialog dismissed; test activity destroyed before instrumentation finish");
            }
            result.putString("result", "PASS: passive Root controls, widget navigation/editor, key storage, compass, recovery and sketchpad");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("error", error.toString());
            finish(0, result);
        }
    }
    private static void tap(PodWidgetDeckWindowView view, float x, float y) {
        if (view.getPage() != 5) {
            view.layout(0, 0, 416, 416);
            view.handleRawGesture(x, y, x, y, 80L);
            return;
        }
        view.handleRawPointer(MotionEvent.ACTION_DOWN, x, y);
        view.handleRawPointer(MotionEvent.ACTION_UP, x, y);
    }
    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
