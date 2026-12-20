package app.inairos.toolkit;

import android.app.Instrumentation;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Set;

/** Synthetic fixture stores only; explicitly refuses a physical Pod. */
public final class ResetControlsInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check(Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic"), "isolated emulator required");
            Context base = getTargetContext();
            Context fixture = new ContextWrapper(base) {
                @Override public Context getApplicationContext() { return this; }
                @Override public Context createDeviceProtectedStorageContext() { return this; }
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return base.getSharedPreferences("reset587_fixture_" + name, mode);
                }
            };
            for (String store : new String[]{"inair_os_toolkit", "widget_navigation", "inair_qr_secure", "android_widget_slot"})
                check(fixture.getSharedPreferences(store, 0).edit().clear().commit(), "fixture clear");
            verifyDeck(fixture);
            verifyQr(fixture);
            verifyInterruptedDelete(fixture);
            verifyInterruptedSave(fixture);
            verifyHideFailure(fixture);
            verifyWidgetLayout(fixture);
            result.putString("result", "PASS: " + checks + " checks; scoped deck resets, QR delete/retry/save/backup exclusion, widget layout preserves binding");
            finish(-1, result);
        } catch (Throwable failed) {
            result.putString("result", "FAIL: " + android.util.Log.getStackTraceString(failed));
            finish(0, result);
        }
    }
    private void verifyDeck(Context c) {
        var app = c.getSharedPreferences("inair_os_toolkit", 0);
        var nav = c.getSharedPreferences("widget_navigation", 0);
        app.edit().putString("widget_page_order", "5,4,3,2,1,0,8,7,6,9,10")
                .putStringSet("hidden_widget_pages", Set.of("2", "6", "7", "11"))
                .putBoolean("android_widget_page_enabled", false).putBoolean("time_tools_enabled", false)
                .putBoolean(AppPreferences.CAMERA_PAGE_ENABLED, false)
                .putInt("home_widget_page", 5).putBoolean("widget_deck_enabled", true)
                .putString("qr_label", "KEEP-CARD").commit();
        nav.edit().putBoolean("independent", true).putString("order", "4,3,2,1,0,5,6,7,8,9,10")
                .putStringSet("hidden", Set.of("1", "2")).commit();
        check(WidgetNavigationSettings.resetPageOrder(c), "reset pages saved");
        check(Arrays.equals(WidgetNavigationSettings.snapshot(c).full, WidgetPages.defaultOrder()), "page order default");
        check(!AppPreferences.isWidgetPageEnabled(c, AppPreferences.WidgetPage.fromId(2)), "page reset keeps visibility");
        check(app.getInt("home_widget_page", -1) == 5 && app.getString("qr_label", "").equals("KEEP-CARD"), "page reset preserves preferred/content");
        check(WidgetNavigationSettings.showAllShortcuts(c), "show shortcut save");
        check(!nav.getStringSet("hidden", Set.of()).contains("1") && nav.getStringSet("hidden", Set.of()).contains("2"), "only enabled shortcuts revealed");
        check(!AppPreferences.isWidgetPageEnabled(c, AppPreferences.WidgetPage.fromId(2)), "shortcut reveal cannot enable page");
        check(WidgetNavigationSettings.resetShortcutOrder(c), "reset shortcut save");
        check(Arrays.equals(WidgetNavigationSettings.snapshot(c).shortcuts, WidgetPages.defaultOrder()), "shortcut order default");
        check(nav.getStringSet("hidden", Set.of()).contains("2"), "shortcut reset keeps visibility");
        check(WidgetNavigationSettings.showAllPages(c), "show page save");
        check(AppPreferences.isWidgetPageEnabled(c, AppPreferences.WidgetPage.CAMERA)
                && app.getBoolean(AppPreferences.CAMERA_PAGE_ENABLED, false), "Show all pages re-enables previously hidden USB Camera");
        check(AppPreferences.getEnabledWidgetPageIds(c).length == WidgetPages.COUNT, "all content pages including optional pages shown");
        check(nav.getBoolean("independent", false) && nav.getStringSet("hidden", Set.of()).contains("2"), "page reveal preserves shortcut settings");
    }
    private void verifyQr(Context c) throws Exception {
        check(AppPreferences.setQrCard(c, AppPreferences.QrType.WIFI, "SYNTHETIC", "TestNetwork", "fake-password", "WPA"), "synthetic QR saved");
        check(QrCard.payload(c).contains("fake-password"), "synthetic QR decodes before delete");
        SettingsBackup.Snapshot backup = SettingsBackup.capture(c);
        check(AppPreferences.deleteQrCard(c), "QR delete confirmed");
        check(!AppPreferences.hasQrCard(c) && !AppPreferences.qrDeletionNeedsCleanup(c), "QR empty persistent state");
        check(QrCard.payload(c).isEmpty() && QrCard.displayTarget(c).isEmpty(), "no payload regenerated");
        check(AppPreferences.getQrSecondary(c).isEmpty() && !c.getSharedPreferences("inair_qr_secure", 0).contains("value"), "encrypted value removed");
        for (String key : new String[]{"qr_type", "qr_label", "qr_primary", "qr_extra"})
            check(!c.getSharedPreferences("inair_os_toolkit", 0).contains(key), "QR metadata removed");
        check(!c.getSharedPreferences("inair_os_toolkit", 0).contains("qr_secondary_ciphertext"), "atomic ciphertext removed");
        SettingsBackup.restore(c, backup);
        check(!AppPreferences.hasQrCard(c), "preference restore cannot resurrect deleted QR");
        check(AppPreferences.setQrCard(c, AppPreferences.QrType.TEXT, "Again", "SYNTHETIC-NEW", "", ""), "new QR after delete");
        check(QrCard.payload(c).equals("SYNTHETIC-NEW"), "new save replaces tombstone");
    }
    private void verifyInterruptedDelete(Context c) {
        check(AppPreferences.setQrCard(c, AppPreferences.QrType.TEXT, "Retry", "SYNTHETIC", "fake-secret", ""), "retry fixture");
        Context failing = new ContextWrapper(c) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                SharedPreferences real = c.getSharedPreferences(name, mode);
                if (!name.equals("inair_qr_secure")) return real;
                return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(), new Class[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("edit")) return method.invoke(real, args);
                    SharedPreferences.Editor editor = real.edit();
                    return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(), new Class[]{SharedPreferences.Editor.class}, (ep, em, ea) -> {
                        if (em.getName().equals("commit")) return false;
                        Object value = em.invoke(editor, ea);
                        return value == editor ? ep : value;
                    });
                });
            }
        };
        check(!AppPreferences.deleteQrCard(failing), "failed cleanup is not success");
        check(!AppPreferences.hasQrCard(c) && AppPreferences.qrDeletionNeedsCleanup(c) && QrCard.payload(c).isEmpty(), "interrupted delete stays hidden/retryable");
        check(AppPreferences.recoverQrDeletion(c) && !AppPreferences.qrDeletionNeedsCleanup(c), "startup cleanup completes");
    }
    private void verifyInterruptedSave(Context c) {
        Context failing = new ContextWrapper(c) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                SharedPreferences real = c.getSharedPreferences(name, mode);
                if (!name.equals("inair_os_toolkit")) return real;
                return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(), new Class[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("edit")) return method.invoke(real, args);
                    SharedPreferences.Editor editor = real.edit();
                    boolean[] finalSave = {false};
                    return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(), new Class[]{SharedPreferences.Editor.class}, (ep, em, ea) -> {
                        if (em.getName().equals("remove") && "qr_card_deleted".equals(ea[0])) finalSave[0] = true;
                        if (em.getName().equals("commit") && finalSave[0]) return false;
                        Object value = em.invoke(editor, ea); return value == editor ? ep : value;
                    });
                });
            }
        };
        check(!AppPreferences.setQrCard(failing, AppPreferences.QrType.WIFI, "Fault", "Synthetic", "fake-new-secret", "WPA"), "metadata save failure reported");
        check(!AppPreferences.hasQrCard(c) && !AppPreferences.qrDeletionNeedsCleanup(c), "failed save preserves previous deleted state");
        check(!c.getSharedPreferences("inair_os_toolkit", 0).contains("qr_secondary_ciphertext"), "failed save persists no new ciphertext");
        check(AppPreferences.setQrCard(c, AppPreferences.QrType.TEXT, "Old", "OLD-SYNTHETIC", "old-fake-secret", ""), "old card save");
        check(!AppPreferences.setQrCard(failing, AppPreferences.QrType.TEXT, "New", "NEW-SYNTHETIC", "new-fake-secret", ""), "replacement metadata failure reported");
        check(QrCard.payload(c).equals("OLD-SYNTHETIC") && AppPreferences.getQrSecondary(c).equals("old-fake-secret"), "failed replacement keeps previous card and secret together");
        check(AppPreferences.recoverQrDeletion(c) && QrCard.payload(c).equals("OLD-SYNTHETIC"), "startup cleanup preserves previous card");
    }
    private void verifyWidgetLayout(Context c) throws Exception {
        var ctor = AndroidWidgetStore.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        AndroidWidgetStore slot = ctor.newInstance(c);
        var prefs = c.getSharedPreferences("android_widget_slot", 0);
        prefs.edit().putInt("id", 12345).putInt("width", 800).putInt("height", 700)
                .putInt("scale", 40).putInt("trim0", 20).putInt("trim1", 10).commit();
        check(!slot.resetLayout(), "unavailable provider cannot reset binding");
        AppWidgetProviderInfo provider = new AppWidgetProviderInfo();
        provider.minWidth = 300; provider.minHeight = 120; provider.resizeMode = 3;
        check(slot.resetLayout(provider), "widget layout save");
        check(slot.id() == 12345 && slot.width() == 300 && slot.height() == 120, "provider default size and binding retained");
        check(slot.scalePercent() == 100 && !slot.hasTrim(), "scale and margins reset");
    }
    private void verifyHideFailure(Context c) {
        boolean[] once = {false};
        Context failing = new ContextWrapper(c) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                SharedPreferences real = c.getSharedPreferences(name, mode);
                if (!name.equals("inair_os_toolkit")) return real;
                return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(), new Class[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("edit")) return method.invoke(real, args);
                    SharedPreferences.Editor editor = real.edit(); boolean[] hide = {false};
                    return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(), new Class[]{SharedPreferences.Editor.class}, (ep, em, ea) -> {
                        if (em.getName().equals("putBoolean") && "qr_card_deleted".equals(ea[0]) && Boolean.TRUE.equals(ea[1])) hide[0] = true;
                        Object value = em.invoke(editor, ea);
                        if (em.getName().equals("commit") && hide[0] && !once[0]) { once[0] = true; return false; }
                        return value == editor ? ep : value;
                    });
                });
            }
        };
        check(!AppPreferences.deleteQrCard(failing), "failed initial hide is not deletion success");
        check(AppPreferences.hasQrCard(c) && !AppPreferences.qrDeletionNeedsCleanup(c) && QrCard.payload(c).equals("OLD-SYNTHETIC"), "failed hide restores previous card in memory");
    }
    private void check(boolean okay, String reason) { if (!okay) throw new AssertionError(reason); checks++; }
}
