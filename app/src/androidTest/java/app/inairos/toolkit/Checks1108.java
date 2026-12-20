package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Binder;
import android.view.MotionEvent;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 1108: Cancel on the Pod's setup pages carries the request that was on screen (R8), the glasses card's hold while a
 * root reading is on its way, and where a voice card goes when its screen stops showing it.
 */
final class Checks1108 {
    private Checks1108() {}

    static String run(Instrumentation test) throws Exception {
        Context target = test.getTargetContext();
        // First, so exact 1107 fails here (its view sends a plain Cancel action). The view isn't attached to a window.
        viewCarriesShownRequest(target);
        cancelDecisions();
        drawnTokens(target);
        bridgeSendsWaitBeforeFrame(target);
        helperAppliesWaitWithFrame();
        rootHold();
        voiceRecovery();
        return "Cancel carries the shown request (view, app, bridge order, helper frames), root hold, voice card recovery";
    }

    // ----- R8: the view -----

    private static void viewCarriesShownRequest(Context target) throws Exception {
        Context fixture = new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getBaseContext().getSharedPreferences("checks1108_fixture", mode);
            }
        };
        fixture.getSharedPreferences("", 0).edit().clear().commit();
        List<long[]> cancels = new ArrayList<>();
        List<Integer> actions = new ArrayList<>();
        PodWidgetDeckWindowView deck = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token, int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) { actions.add(a); }
            public void onSetupCancel(int page, long shown) { cancels.add(new long[]{page, shown}); }
            public void onHaptic() {}
            public void onPageChanged() {}
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        Method setWait;
        try {
            setWait = PodWidgetDeckWindowView.class.getDeclaredMethod("setSetupWait", long.class, long.class);
            setWait.setAccessible(true);
        } catch (NoSuchMethodException older) {
            throw new AssertionError("Cancel didn't carry the request it showed (no setup wait on the view)");
        }
        float x = 208f, y = (PodWallpaperLayout.KEEP_TOP + PodWallpaperLayout.KEEP_BOTTOM) / 2f;
        deck.layout(0, 0, 416, 416);
        deck.setShakeClearEnabled(false);
        deck.setEnabledPages(new int[]{AndroidWidgetStore.PAGE, WidgetPages.WALLPAPER, 0});

        // Android Widget page, no widget: the frame shows request 41 waiting; a newer frame (request 42) arrives
        // while the finger is down. The tap is from the picture with 41.
        deck.showPage(AndroidWidgetStore.PAGE);
        setWait.invoke(deck, 41L, 0L);
        raw(deck, MotionEvent.ACTION_DOWN, x, y);
        setWait.invoke(deck, 42L, 0L);
        raw(deck, MotionEvent.ACTION_UP, x, y);
        deck.handleRawGesture(x, y, x, y, 80);
        require(cancels.size() == 1 && cancels.get(0)[0] == AndroidWidgetStore.PAGE && cancels.get(0)[1] == 41L,
                "Cancel didn't carry the request it showed");
        require(!actions.contains(AndroidWidgetControls.SETUP_CANCEL), "No plain Cancel action besides it");

        // No wait on the picture: the place is the page's note (0 goes back, the app starts setup).
        setWait.invoke(deck, 0L, 0L);
        tap(deck, x, y);
        require(cancels.size() == 2 && cancels.get(1)[1] == 0L, "A picture without a wait sends 0");

        // Wallpaper page, no photo: the same pill, with the wallpaper request.
        deck.showPage(WidgetPages.WALLPAPER);
        setWait.invoke(deck, 0L, 77L);
        tap(deck, x, y);
        require(cancels.size() == 3 && cancels.get(2)[0] == WidgetPages.WALLPAPER && cancels.get(2)[1] == 77L,
                "Wallpaper's Cancel carries its own request");
        require(!actions.contains(PodWallpaperLayout.ACTION_CANCEL_SETUP), "No plain Wallpaper Cancel action");

        // A finger that landed on the Android Widget page and lifts after the page changed sends nothing.
        deck.showPage(AndroidWidgetStore.PAGE);
        setWait.invoke(deck, 50L, 51L);
        raw(deck, MotionEvent.ACTION_DOWN, x, y);
        deck.showPage(WidgetPages.WALLPAPER);
        raw(deck, MotionEvent.ACTION_UP, x, y);
        deck.handleRawGesture(x, y, x, y, 80);
        require(cancels.size() == 3, "A tap that landed on another page cancels nothing");

        // Ordinary touch events (not the Pod's raw path) also keep what was shown at touch-down.
        deck.showPage(AndroidWidgetStore.PAGE);
        setWait.invoke(deck, 60L, 0L);
        touch(deck, MotionEvent.ACTION_DOWN, x, y);
        setWait.invoke(deck, 61L, 0L);
        touch(deck, MotionEvent.ACTION_UP, x, y);
        require(cancels.size() == 4 && cancels.get(3)[1] == 60L, "Touch events: the request shown at touch-down");

        // A host without the new call still gets the plain actions (an older host).
        List<Integer> plain = new ArrayList<>();
        PodWidgetDeckWindowView old = new PodWidgetDeckWindowView(fixture, new PodWidgetDeckWindowView.Host() {
            public void onExit() {}
            public void onMediaAction(String token, int a) {}
            public void onVolume(int d) {}
            public void onWidgetAction(int a) { plain.add(a); }
            public void onHaptic() {}
            public void onPageChanged() {}
            public void onVisualChanged() {}
            public void onSketchSettingsChanged(int b, int e, int c, int bg, int m, boolean eraser) {}
        });
        old.layout(0, 0, 416, 416);
        old.setShakeClearEnabled(false);
        old.setEnabledPages(new int[]{AndroidWidgetStore.PAGE, 0});
        old.showPage(AndroidWidgetStore.PAGE);
        tap(old, x, y);
        require(plain.contains(AndroidWidgetControls.SETUP_CANCEL), "Default host gets the plain Cancel action");
    }

    // ----- R8: the decision and the drawn requests -----

    private static void cancelDecisions() {
        require(SetupCancelPolicy.decide(5L, 5L) == SetupCancelPolicy.CANCEL, "Cancel ends the request it showed");
        require(SetupCancelPolicy.decide(5L, 6L) == SetupCancelPolicy.IGNORE, "Never a newer request");
        require(SetupCancelPolicy.decide(5L, 0L) == SetupCancelPolicy.IGNORE,
                "An ended request: nothing cancelled, nothing started (however late)");
        require(SetupCancelPolicy.decide(0L, 0L) == SetupCancelPolicy.START, "The page's note starts setup");
        require(SetupCancelPolicy.decide(0L, 9L) == SetupCancelPolicy.IGNORE, "A wait that began after the picture");
    }

    private static void drawnTokens(Context context) {
        WidgetSetupHandoff.clear(context);
        WidgetSetupHandoff.waiting(context, WidgetSetupHandoff.TARGET_WIDGET);
        require(WidgetSetupHandoff.drawnTokens()[0] == 0L, "Drawn without a wait: 0");
        WidgetSetupHandoff.request(context, WidgetSetupHandoff.TARGET_WIDGET);
        try {
            long token = WidgetSetupHandoff.token(context);
            require(token > 0L, "A request is armed");
            if (WidgetSetupHandoff.waitingUntil(context, WidgetSetupHandoff.TARGET_WIDGET) != 0L) {
                require(!WidgetSetupHandoff.waiting(context, WidgetSetupHandoff.TARGET_WIDGET).isEmpty(), "Its countdown");
                require(WidgetSetupHandoff.drawnTokens()[0] == token, "The page drew that request");
                require(WidgetSetupHandoff.waitingToken(context, WidgetSetupHandoff.TARGET_WIDGET) == token,
                        "It is the one waiting");
                require(WidgetSetupHandoff.waitingToken(context, WidgetSetupHandoff.TARGET_WALLPAPER) == 0L,
                        "Not the wallpaper's");
            }
        } finally {
            WidgetSetupHandoff.clear(context);
        }
        WidgetSetupHandoff.waiting(context, WidgetSetupHandoff.TARGET_WIDGET);
        require(WidgetSetupHandoff.drawnTokens()[0] == 0L, "Ended: drawn without a wait again");
    }

    private static void bridgeSendsWaitBeforeFrame(Context target) throws Exception {
        PrivilegeBridge bridge = PrivilegeBridge.get(target);
        Field connectionField = PrivilegeBridge.class.getDeclaredField("connection");
        connectionField.setAccessible(true);
        @SuppressWarnings("unchecked")
        RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend> connection =
                (RemoteConnection<IPrivilegedService, PrivilegeBridge.Backend>) connectionField.get(bridge);
        List<String> calls = new ArrayList<>();
        List<long[]> waits = new ArrayList<>();
        CountDownLatch frames = new CountDownLatch(2);
        Binder binder = new Binder();
        IPrivilegedService helper = (IPrivilegedService) Proxy.newProxyInstance(
                IPrivilegedService.class.getClassLoader(), new Class<?>[]{IPrivilegedService.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("asBinder")) return binder;
                    synchronized (calls) { calls.add(name); }
                    if (name.equals("setPodSetupWaitShown")) waits.add(new long[]{(Long) args[0], (Long) args[1]});
                    if (name.equals("updatePodWidgetDeck") || name.equals("updatePodWidgetDeckPage")) frames.countDown();
                    Class<?> type = method.getReturnType();
                    return type == boolean.class ? Boolean.TRUE : type == int.class ? 0 : type == long.class ? 0L : null;
                });
        // A page drew request 0 (no wait) for both; the frames follow.
        WidgetSetupHandoff.clear(target);
        WidgetSetupHandoff.waiting(target, WidgetSetupHandoff.TARGET_WIDGET);
        WidgetSetupHandoff.waiting(target, WidgetSetupHandoff.TARGET_WALLPAPER);
        try {
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            CountDownLatch attached = new CountDownLatch(1);
            main.post(() -> { connection.attach(helper, PrivilegeBridge.Backend.NONE); attached.countDown(); });
            require(attached.await(3, TimeUnit.SECONDS), "Stand-in helper attached");
            bridge.updatePodWidgetDeck(new byte[]{1});
            bridge.updatePodWidgetDeckPage(WidgetPages.WALLPAPER, new byte[]{1});
            require(frames.await(3, TimeUnit.SECONDS), "Both frames reached the stand-in helper");
            synchronized (calls) {
                int first = calls.indexOf("updatePodWidgetDeck"), page = calls.indexOf("updatePodWidgetDeckPage");
                require(first > 0 && "setPodSetupWaitShown".equals(calls.get(first - 1)),
                        "The shown requests go just before the sheet");
                require(page > 0 && "setPodSetupWaitShown".equals(calls.get(page - 1)),
                        "The shown requests go just before the page frame");
            }
            require(waits.size() >= 2 && waits.get(0)[0] == 0L && waits.get(0)[1] == 0L, "The drawn requests (none)");
        } finally {
            onMain(() -> connection.detach());
        }
    }

    private static void onMain(Runnable onMain) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { try { onMain.run(); } finally { done.countDown(); } });
        done.await(3, TimeUnit.SECONDS);
    }

    // ----- R8: the helper applies the requests with the frame -----

    private static void helperAppliesWaitWithFrame() throws Exception {
        PrivilegedUserService helper = new PrivilegedUserService(null);
        Field pending = PrivilegedUserService.class.getDeclaredField("podSetupWaitPending");
        Field shown = PrivilegedUserService.class.getDeclaredField("podSetupWaitShown");
        pending.setAccessible(true);
        shown.setAccessible(true);
        Method sheet = PrivilegedUserService.class.getDeclaredMethod("updatePodWidgetDeckInternal", byte[].class);
        Method page = PrivilegedUserService.class.getDeclaredMethod("updatePodWidgetDeckPageInternal", int.class, byte[].class);
        sheet.setAccessible(true);
        page.setAccessible(true);

        pending.set(helper, new long[]{11L, 0L});
        require(((long[]) shown.get(helper))[0] == 0L, "Not shown before its frame");
        require((Boolean) sheet.invoke(helper, png(416, WidgetPages.SHEET_HEIGHT)), "Sheet accepted");
        require(((long[]) shown.get(helper))[0] == 11L, "The sheet's requests are shown with it");

        pending.set(helper, new long[]{12L, 13L});
        require(!(Boolean) sheet.invoke(helper, png(10, 10)), "A rejected sheet");
        require(((long[]) shown.get(helper))[0] == 11L, "A rejected frame changes nothing");
        require((Boolean) page.invoke(helper, 0, png(416, 416)), "Another page's frame");
        require(((long[]) shown.get(helper))[0] == 11L, "Only the setup pages take requests from a page frame");
        require((Boolean) page.invoke(helper, WidgetPages.WALLPAPER, png(416, 416)), "The Wallpaper page's frame");
        long[] now = (long[]) shown.get(helper);
        require(now[0] == 11L && now[1] == 13L,
                "A Wallpaper page picture changes only the Wallpaper's request (the Android Widget page still shows the sheet's)");
        pending.set(helper, new long[]{14L, 99L});
        require((Boolean) page.invoke(helper, AndroidWidgetStore.PAGE, png(416, 416)), "The Android Widget page's frame");
        now = (long[]) shown.get(helper);
        require(now[0] == 14L && now[1] == 13L, "Each page keeps the request its own picture was drawn with");
        // Widgets closed: the page pictures go, and each page shows the sheet's request again.
        Method drop = PrivilegedUserService.class.getDeclaredMethod("clearPodWidgetDeckPageOverrides");
        drop.setAccessible(true);
        drop.invoke(helper);
        now = (long[]) shown.get(helper);
        require(now[0] == 11L && now[1] == 0L, "Without its page pictures, the sheet's requests again");
    }

    private static byte[] png(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    // ----- Glasses card hold while a root reading is on its way -----

    private static void rootHold() {
        int half = RootFormatHold.packing(true, 1920, 1080, 2, 2, 1920, 1080, 2);
        int two = RootFormatHold.packing(false, 1920, 1080, 2, 2, 1920, 1080, 2);
        require(half == RootFormatHold.HALF_SBS && two == RootFormatHold.TWO_D, "Packing as a fresh reading maps it");
        require(RootFormatHold.packing(true, 3840, 1080, 2, 2, 3840, 1080, 2) == RootFormatHold.FULL_SBS, "Full SBS");
        require(RootFormatHold.packing(false, 1920, 1080, 2, 2, 3840, 2160, 2) == RootFormatHold.NONE,
                "A reading for another output size describes nothing");
        require(RootFormatHold.packing(false, 1920, 1080, 3, 2, 1920, 1080, 3) == RootFormatHold.NONE,
                "Wireless displays: not verified for this reader");
        long t = 100_000L;
        require(RootFormatHold.keep(true, two, two, t, t + 1_300L), "Kept a second after the 1.2 s a new card needs");
        require(RootFormatHold.keep(true, two, two, t, t + RootFormatHold.HOLD_MS), "Kept up to the hold");
        require(!RootFormatHold.keep(true, two, two, t, t + RootFormatHold.HOLD_MS + 1), "Not past the hold");
        require(!RootFormatHold.keep(false, two, two, t, t + 1_300L), "Not on another output");
        require(!RootFormatHold.keep(true, two, half, t, t + 1_300L), "Not when the packing differs");
        require(!RootFormatHold.keep(true, RootFormatHold.NONE, RootFormatHold.NONE, t, t + 1_300L),
                "Not without a known packing");
        require(!RootFormatHold.keep(true, two, two, t, t - 5L) && !RootFormatHold.keep(true, two, two, -1L, t),
                "Not with a reading from the future or none");
    }

    // ----- Voice card recovery -----

    private static void voiceRecovery() {
        require(VoiceCardRecovery.current(true, true, true, false, 5_000L), "A live card");
        require(!VoiceCardRecovery.current(false, true, true, false, 5_000L), "Press ended");
        require(!VoiceCardRecovery.current(true, false, true, false, 5_000L), "A newer card");
        require(!VoiceCardRecovery.current(true, true, false, false, 5_000L), "Toolkit gone");
        require(!VoiceCardRecovery.current(true, true, true, true, 5_000L), "The user closed it");
        require(!VoiceCardRecovery.current(true, true, true, false, 300L), "Hardly any time left");

        require(VoiceCardRecovery.afterGlassesLoss(true, true, true, false, true) == VoiceCardRecovery.BANNER,
                "Glasses lost: the banner next");
        require(VoiceCardRecovery.afterGlassesLoss(true, true, true, true, true) == VoiceCardRecovery.POD,
                "Banner already failed this press: the Pod card");
        require(VoiceCardRecovery.afterGlassesLoss(true, false, true, false, true) == VoiceCardRecovery.POD,
                "No external display: the Pod card");
        require(VoiceCardRecovery.afterGlassesLoss(true, true, false, false, false) == VoiceCardRecovery.NONE,
                "Nothing else to show");
        require(VoiceCardRecovery.afterGlassesLoss(false, true, true, false, true) == VoiceCardRecovery.NONE,
                "Not for a card that isn't current");

        for (NativeGestureNoticeHost.CloseReason reason : NativeGestureNoticeHost.CloseReason.values()) {
            boolean lost = reason == NativeGestureNoticeHost.CloseReason.METADATA_UNAVAILABLE_OR_UNSTABLE
                    || reason == NativeGestureNoticeHost.CloseReason.METADATA_STALE
                    || reason == NativeGestureNoticeHost.CloseReason.HOST_OR_OWNERSHIP_CHANGED
                    || reason == NativeGestureNoticeHost.CloseReason.HEALTH_TIMEOUT
                    || reason == NativeGestureNoticeHost.CloseReason.READER_UNAVAILABLE;
            require(VoiceCardRecovery.lostPlace(reason) == lost, "Only a lost place counts: " + reason);
            int route = VoiceCardRecovery.afterBannerLoss(reason, true, true, 0, true);
            require(route == (lost ? VoiceCardRecovery.BANNER : VoiceCardRecovery.NONE), "First banner loss: " + reason);
        }
        NativeGestureNoticeHost.CloseReason unstable = NativeGestureNoticeHost.CloseReason.METADATA_UNAVAILABLE_OR_UNSTABLE;
        require(VoiceCardRecovery.afterBannerLoss(unstable, true, true, VoiceCardRecovery.BANNER_LOSS_RETRIES, true)
                == VoiceCardRecovery.POD, "Lost again: the Pod card");
        require(VoiceCardRecovery.afterBannerLoss(unstable, true, false, 0, true) == VoiceCardRecovery.POD,
                "No display for the banner: the Pod card");
        require(VoiceCardRecovery.afterBannerLoss(unstable, false, true, 0, true) == VoiceCardRecovery.NONE,
                "Not current: nothing");
        require(VoiceCardRecovery.afterBannerLoss(null, true, true, 0, true) == VoiceCardRecovery.NONE, "No closure");
        // The glasses unplugged: the banner's permission ends with that session, but the card moves on.
        NativeGestureNoticeHost.CloseReason authority = NativeGestureNoticeHost.CloseReason.AUTHORITY_LOST;
        require(VoiceCardRecovery.afterBannerLoss(authority, true, true, true, 0, true) == VoiceCardRecovery.BANNER,
                "A display went (another one still connected): the banner again");
        require(VoiceCardRecovery.afterBannerLoss(authority, true, true, false, 0, true) == VoiceCardRecovery.POD,
                "The glasses unplugged: the Pod card");
        require(VoiceCardRecovery.afterBannerLoss(authority, false, true, false, 0, true) == VoiceCardRecovery.NONE,
                "Authority lost for any other reason: nothing");
        require(VoiceCardRecovery.afterBannerLoss(NativeGestureNoticeHost.CloseReason.VISIBLE_TIMEOUT, true, true, false,
                0, true) == VoiceCardRecovery.NONE, "Its own time ended: nothing, display or not");

        for (int used = 0; used < VoiceCardRecovery.BUSY_RETRIES; used++)
            require(VoiceCardRecovery.busyRetryDelay(used, true, true) == VoiceCardRecovery.BUSY_RETRY_MS, "Busy retry " + used);
        require(VoiceCardRecovery.busyRetryDelay(VoiceCardRecovery.BUSY_RETRIES, true, true) < 0L, "Bounded busy retries");
        require(VoiceCardRecovery.busyRetryDelay(0, false, true) < 0L && VoiceCardRecovery.busyRetryDelay(0, true, false) < 0L,
                "No retry for a card that isn't current or without a display");
    }

    // ----- helpers -----

    private static void raw(PodWidgetDeckWindowView deck, int action, float x, float y) { deck.handleRawPointer(action, x, y); }

    private static void touch(PodWidgetDeckWindowView deck, int action, float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try { deck.onTouchEvent(event); } finally { event.recycle(); }
    }

    private static void tap(PodWidgetDeckWindowView deck, float x, float y) {
        raw(deck, MotionEvent.ACTION_DOWN, x, y);
        raw(deck, MotionEvent.ACTION_UP, x, y);
        deck.handleRawGesture(x, y, x, y, 80);
    }

    private static void require(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
