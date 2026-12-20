package app.inairos.toolkit;

import static android.app.Activity.RESULT_CANCELED;
import static android.app.Activity.RESULT_OK;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiEnterpriseConfig;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Bundle;
import android.os.Parcel;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.Result;
import com.google.zxing.client.result.ParsedResultType;
import com.google.zxing.client.result.ResultParser;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import javax.security.auth.x500.X500Principal;
import org.json.JSONObject;

/** Runs only on the task's disposable emulator. All credentials are synthetic.
 * Checks native builders and QR/manual data, never suggests/adds/joins a network.
 * Ephemeral EC keys and certificates remain in this guest process's memory.
 */
public final class EnterpriseWifiQrInstrumentation extends Instrumentation {
    private int checks;
    private int symbols;
    private boolean preview;
    private final StringBuilder nativeObservations = new StringBuilder();

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        preview = arguments != null && "true".equals(arguments.getString("preview"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            check(android.os.Build.VERSION.SDK_INT >= 31, "Native WPA3 mode API available");
            check(android.os.Build.FINGERPRINT.contains("generic")
                    || android.os.Build.MODEL.contains("sdk_gphone"), "Disposable emulator only");
            verifyProductionQr();
            verifySelectorListeners();
            verifyActivitySaveAndReopen();
            verifyUnsavedRecreation();
            verifyNativeBuilders();
            if (preview) capturePreview();
            result.putString("stream", "PASS: " + checks + " assertions; " + symbols
                    + " QR symbols decoded at 220px; native WPA3 standard and 192-bit builders"
                    + " validated with ephemeral certificates. No Wi-Fi authentication tested.\n"
                    + nativeObservations);
            finish(RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("stream", "FAIL after " + checks + " assertions: "
                    + android.util.Log.getStackTraceString(failure));
            finish(RESULT_CANCELED, result);
        }
    }

    private void verifyProductionQr() throws Exception {
        for (WifiQrSecurity mode : new WifiQrSecurity[]{
                WifiQrSecurity.ENTERPRISE_MANUAL, WifiQrSecurity.ENTERPRISE_192_MANUAL}) {
            boolean suiteB = mode == WifiQrSecurity.ENTERPRISE_192_MANUAL;
            String eap = suiteB ? "TLS" : "PEAP";
            String phase = suiteB ? "" : "MSCHAPV2";
            JSONObject input = new JSONObject().put("security", mode.token)
                    .put("eap", eap).put("phase", phase).put("identity", "test-user")
                    .put("anonymous", "test-anon").put("domain", "example.invalid")
                    .put("hidden", true);
            String saved = input.toString();
            check(WifiQrSecurity.fromStored(saved) == mode, "Android JSON restores manual mode");
            JSONObject parsed = WifiQrSecurity.options(saved);
            for (String key : new String[]{"security", "eap", "phase", "identity",
                    "anonymous", "domain", "hidden"}) {
                check(input.get(key).equals(parsed.get(key)), "Android JSON preserves " + key);
            }
            String payload = QrCard.payload(AppPreferences.QrType.WIFI, "Lab Network",
                    "never-encode-this-dummy-password", saved);
            check(!payload.isEmpty(), "Manual payload is generated");
            check(!payload.startsWith("WIFI:"), "Manual details do not advertise auto provisioning");
            check(payload.contains("Lab Network"), "Manual details retain SSID");
            check(payload.contains(eap), "Manual details retain EAP method");
            check(payload.contains("test-user"), "Manual details retain identity");
            check(payload.contains("example.invalid"), "Manual details retain trusted domain");
            check(!payload.contains("never-encode-this-dummy-password"), "Manual QR omits password");
            check(ResultParser.parseResult(roundTrip(payload)).getType() == ParsedResultType.TEXT,
                    "Manual QR scans as plain text");
        }
        for (WifiQrSecurity mode : new WifiQrSecurity[]{
                WifiQrSecurity.ENTERPRISE_LINK, WifiQrSecurity.ENTERPRISE_192_LINK}) {
            String options = new JSONObject().put("security", mode.token)
                    .put("identity", "must-not-appear").toString();
            String url = "https://setup.example.invalid/enterprise";
            String payload = QrCard.payload(AppPreferences.QrType.WIFI,
                    "  " + url + "  ", "must-not-appear", options);
            check(payload.equals(url), "Setup option encodes only the HTTPS URL");
            check(ResultParser.parseResult(roundTrip(payload)).getType() == ParsedResultType.URI,
                    "Setup QR scans as a URL");
        }
        check(WifiQrSecurity.fromStored("{broken") == null, "Malformed stored JSON fails closed");
    }

    private void verifyNativeBuilders() throws Exception {
        Certificates strong = certificates("secp384r1", "SHA384withECDSA", true);
        Certificates weak = certificates("secp256r1", "SHA256withECDSA", false);
        strong.ca.verify(strong.caKey.getPublic());
        strong.client.verify(strong.caKey.getPublic());
        check(strong.ca.getBasicConstraints() >= 0, "Disposable root has real CA constraints");
        check(strong.client.getBasicConstraints() == -1, "Disposable client is a leaf certificate");
        check("1.2.840.10045.4.3.3".equals(strong.ca.getSigAlgOID()), "Root uses SHA384 ECDSA");

        WifiEnterpriseConfig peap = enterprise(strong, WifiEnterpriseConfig.Eap.PEAP, false);
        peap.setPhase2Method(WifiEnterpriseConfig.Phase2.MSCHAPV2);
        peap.setPassword("synthetic-test-password");
        WifiNetworkSuggestion standardPeap = standard(peap);
        check(standardPeap.getEnterpriseConfig().getEapMethod() == WifiEnterpriseConfig.Eap.PEAP,
                "Standard WPA3 accepts PEAP with CA and trusted domain");
        check(standardPeap.getEnterpriseConfig().isServerCertValidationEnabled(),
                "Standard WPA3 retains server validation");
        rejects(() -> suiteB(peap), "192-bit rejects PEAP");

        // API 35 copies mIsAppInstalledCaCert, and setCaCertificate(null) clears only
        // mCaCerts. Preserve the observed builder limitation; use a fresh negative fixture.
        WifiEnterpriseConfig clearedCa = new WifiEnterpriseConfig(peap);
        clearedCa.setCaCertificate(null);
        check(clearedCa.getCaCertificate() == null, "Copied CA certificate material was cleared");
        boolean clearedBuilderAccepted;
        try { standard(clearedCa); clearedBuilderAccepted = true; }
        catch (IllegalArgumentException expected) { clearedBuilderAccepted = false; }
        nativeObservations.append("Observed Android API ").append(android.os.Build.VERSION.SDK_INT)
                .append(": copied configuration after setCaCertificate(null): certificate=null,")
                .append(" serverValidationFlag=").append(clearedCa.isServerCertValidationEnabled())
                .append(", standardBuilderAccepted=").append(clearedBuilderAccepted)
                .append(". Builder acceptance does not establish usable trust or authentication.\n");
        WifiEnterpriseConfig missingCa = new WifiEnterpriseConfig();
        missingCa.setEapMethod(WifiEnterpriseConfig.Eap.PEAP);
        missingCa.setPhase2Method(WifiEnterpriseConfig.Phase2.MSCHAPV2);
        missingCa.setIdentity("disposable-test-user");
        missingCa.setPassword("synthetic-test-password");
        missingCa.setDomainSuffixMatch("example.invalid");
        check(!missingCa.isServerCertValidationEnabled(), "Fresh CA-less configuration has no validation");
        rejects(() -> standard(missingCa), "Standard rejects fresh configuration without CA validation");
        WifiEnterpriseConfig missingDomain = new WifiEnterpriseConfig(peap);
        missingDomain.setDomainSuffixMatch("");
        rejects(() -> standard(missingDomain), "Standard rejects missing trusted domain");

        WifiEnterpriseConfig tls = enterprise(strong, WifiEnterpriseConfig.Eap.TLS, true);
        WifiNetworkSuggestion standardTls = standard(tls);
        WifiNetworkSuggestion suiteBTls = suiteB(tls);
        nativeObservations.append("Observed Android suggestion equality across standard/192-bit TLS: ")
                .append(standardTls.equals(suiteBTls))
                .append(". Equality is not used to distinguish security modes.\n");
        check(!isSuiteB(standardTls), "Standard TLS does not use Suite-B-192 key management");
        check(isSuiteB(suiteBTls), "192-bit TLS uses Suite-B-192 key management");
        WifiNetworkSuggestion standardCopy = parcelRoundTrip(standardTls);
        WifiNetworkSuggestion suiteBCopy = parcelRoundTrip(suiteBTls);
        check(standardCopy.equals(standardTls), "Standard suggestion identity survives parcel round trip");
        check(suiteBCopy.equals(suiteBTls), "192-bit suggestion identity survives parcel round trip");
        check(!isSuiteB(standardCopy), "Standard parcel retains non-Suite-B key management");
        check(isSuiteB(suiteBCopy), "192-bit parcel retains Suite-B-192 key management");
        check(suiteBCopy.getEnterpriseConfig().getEapMethod() == WifiEnterpriseConfig.Eap.TLS,
                "192-bit parcel retains TLS");
        check("example.invalid".equals(suiteBCopy.getEnterpriseConfig().getDomainSuffixMatch()),
                "192-bit parcel retains trusted domain");
        check(Arrays.equals(strong.client.getEncoded(),
                suiteBCopy.getEnterpriseConfig().getClientCertificate().getEncoded()),
                "192-bit parcel retains the disposable client certificate");

        WifiEnterpriseConfig noClient = enterprise(strong, WifiEnterpriseConfig.Eap.TLS, false);
        rejects(() -> suiteB(noClient), "192-bit rejects missing client material");
        WifiEnterpriseConfig noRoot = new WifiEnterpriseConfig(tls);
        noRoot.setCaCertificate(null);
        rejects(() -> suiteB(noRoot), "192-bit rejects missing root");
        WifiEnterpriseConfig weakClient = enterprise(strong, WifiEnterpriseConfig.Eap.TLS, false);
        weakClient.setClientKeyEntry(weak.clientKey.getPrivate(), weak.client);
        rejects(() -> suiteB(weakClient), "192-bit rejects weak client certificate");
        WifiEnterpriseConfig weakRoot = new WifiEnterpriseConfig(tls);
        weakRoot.setCaCertificate(weak.ca);
        rejects(() -> suiteB(weakRoot), "192-bit rejects weak root certificate");
    }

    private void verifySelectorListeners() throws Exception {
        check(AppPreferences.setQrCard(getTargetContext(), AppPreferences.QrType.WEBSITE,
                "Synthetic selector card", "https://example.invalid", "", ""),
                "Selector fixture initialized");
        Activity editor = openEditor();
        try {
            onMain(() -> {
                choose(editor, "typeSelector", AppPreferences.QrType.WIFI.ordinal());
                check(field(editor, "selectedType") == AppPreferences.QrType.WIFI,
                        "QR type selector changes the form");
                choose(editor, "securityButton", 6);
                check(field(editor, "wifiSecurity") == WifiQrSecurity.ENTERPRISE_MANUAL,
                        "Security selector chooses manual Enterprise");
                choose(editor, "enterpriseContentButton", 1);
                check(field(editor, "wifiSecurity") == WifiQrSecurity.ENTERPRISE_LINK
                        && ((View) field(editor, "setupUrlField")).getVisibility() == View.VISIBLE,
                        "QR content selector chooses HTTPS setup link");
                choose(editor, "enterpriseContentButton", 0);
                check(field(editor, "wifiSecurity") == WifiQrSecurity.ENTERPRISE_MANUAL
                        && ((View) field(editor, "primaryField")).getVisibility() == View.VISIBLE,
                        "QR content selector returns to manual setup");
                choose(editor, "eapButton", 1);
                check("TTLS".equals(field(editor, "eapMethod")),
                        "EAP selector changes authentication method");
                choose(editor, "phaseButton", 1);
                check("PAP".equals(field(editor, "phaseMethod")),
                        "Phase 2 selector changes authentication method");
                choose(editor, "securityButton", 7);
                check(field(editor, "wifiSecurity") == WifiQrSecurity.ENTERPRISE_192_MANUAL
                        && "TLS".equals(field(editor, "eapMethod"))
                        && !((View) field(editor, "eapButton")).isEnabled(),
                        "192-bit selector enforces fixed TLS");
            });
        } finally { onMain(editor::finish); }
    }

    private static WifiEnterpriseConfig enterprise(Certificates certs, int eap, boolean client) {
        WifiEnterpriseConfig value = new WifiEnterpriseConfig();
        value.setEapMethod(eap);
        value.setIdentity("disposable-test-user");
        value.setDomainSuffixMatch("example.invalid");
        value.setCaCertificate(certs.ca);
        if (client) value.setClientKeyEntry(certs.clientKey.getPrivate(), certs.client);
        return value;
    }

    private void verifyActivitySaveAndReopen() throws Exception {
        for (WifiQrSecurity mode : new WifiQrSecurity[]{WifiQrSecurity.ENTERPRISE_MANUAL,
                WifiQrSecurity.ENTERPRISE_192_MANUAL}) {
            check(AppPreferences.setQrCard(getTargetContext(), AppPreferences.QrType.WIFI,
                    "Synthetic initial card", "Synthetic initial network", "", "WPA"),
                    "Disposable app state initialized");
            Activity editor = openEditor();
            try {
                onMain(() -> {
                    invoke(editor, "selectSecurity", new Class<?>[]{WifiQrSecurity.class}, mode);
                    text(editor, "primaryField", "Lab");
                    text(editor, "identityField", "test");
                    text(editor, "anonymousField", "anon");
                    text(editor, "domainField", "example.invalid");
                    ((CheckBox) field(editor, "hiddenNetwork")).setChecked(true);
                    check(((View) field(editor, "secondaryContainer")).getVisibility() == View.GONE,
                            "Manual editor hides password entry");
                    check(((View) field(editor, "setupUrlField")).getVisibility() == View.GONE,
                            "Manual editor hides setup URL entry");
                    if (mode == WifiQrSecurity.ENTERPRISE_192_MANUAL) {
                        check("TLS".equals(field(editor, "eapMethod")), "192-bit editor fixes EAP TLS");
                        check(!((View) field(editor, "eapButton")).isEnabled(), "192-bit EAP is fixed");
                        check(((View) field(editor, "phaseButton")).getVisibility() == View.GONE,
                                "192-bit editor hides phase 2");
                    }
                    invoke(editor, "save", new Class<?>[0]);
                });
                check(WifiQrSecurity.fromStored(AppPreferences.getQrExtra(getTargetContext())) == mode,
                        "Activity saves selected manual security mode");
                check(AppPreferences.getQrPrimary(getTargetContext()).equals("Lab"), "Activity saves SSID");
                check(AppPreferences.getQrSecondary(getTargetContext()).isEmpty(), "Activity stores no manual password");
                JSONObject saved = WifiQrSecurity.options(AppPreferences.getQrExtra(getTargetContext()));
                check(saved.optString("identity").equals("test"), "Activity saves identity");
                check(saved.optString("domain").equals("example.invalid"), "Activity saves domain");
                check(saved.optBoolean("hidden"), "Activity saves hidden flag");
                check(saved.optString("eap").equals(mode.enterprise192() ? "TLS" : "PEAP"), "Activity saves EAP");
                check(saved.optString("phase").equals(mode.enterprise192() ? "" : "MSCHAPV2"), "Activity saves phase 2");
                check(saved.optString("anonymous").equals(mode.enterprise192() ? "" : "anon"),
                        "TLS save clears unused anonymous identity");
            } finally { onMain(editor::finish); }
            Activity reopened = openEditor();
            try {
                onMain(() -> {
                    check(field(reopened, "wifiSecurity") == mode, "Reopen retains manual mode");
                    check(((EditText) field(reopened, "primaryField")).getText().toString().equals("Lab"), "Reopen retains SSID");
                    check(((EditText) field(reopened, "identityField")).getText().toString().equals("test"), "Reopen retains identity");
                    check(((EditText) field(reopened, "domainField")).getText().toString().equals("example.invalid"), "Reopen retains domain");
                    check(((CheckBox) field(reopened, "hiddenNetwork")).isChecked(), "Reopen retains hidden flag");
                    View root = reopened.getWindow().getDecorView();
                    check(root.getWidth() > 0 && root.getHeight() > 0, "Editor window is laid out");
                    for (String name : new String[]{"securityButton", "enterpriseContentButton", "primaryField"}) {
                        View control = (View) field(reopened, name);
                        int[] position = new int[2];
                        control.getLocationInWindow(position);
                        check(control.getWidth() > 0 && position[0] >= 0
                                && position[0] + control.getWidth() <= root.getWidth(), "Control fits window: " + name);
                    }
                });
            } finally { onMain(reopened::finish); }
        }
        String legacyUrl = "https://setup.example.invalid/legacy";
        check(AppPreferences.setQrCard(getTargetContext(), AppPreferences.QrType.WIFI,
                "Synthetic legacy card", legacyUrl, "", WifiQrSecurity.ENTERPRISE_192_LINK.token), "Legacy fixture saved");
        Activity legacy = openEditor();
        try {
            onMain(() -> {
                check(field(legacy, "wifiSecurity") == WifiQrSecurity.ENTERPRISE_192_LINK, "Legacy link mode retained");
                check(((EditText) field(legacy, "setupUrlField")).getText().toString().equals(legacyUrl), "Legacy URL restored in link field");
                check(((EditText) field(legacy, "primaryField")).getText().toString().isEmpty(), "Legacy URL is not an SSID");
                invoke(legacy, "save", new Class<?>[0]);
            });
            check(QrCard.payload(getTargetContext()).equals(legacyUrl), "Legacy link survives save");
            onMain(() -> {
                invoke(legacy, "selectSecurity", new Class<?>[]{WifiQrSecurity.class}, WifiQrSecurity.ENTERPRISE_192_MANUAL);
                check(((EditText) field(legacy, "primaryField")).getText().toString().isEmpty(), "Manual switch requires separate SSID");
                check(((View) field(legacy, "setupUrlField")).getVisibility() == View.GONE, "Manual switch hides link input");
            });
        } finally { onMain(legacy::finish); }
    }

    private void verifyUnsavedRecreation() throws Exception {
        JSONObject options = new JSONObject().put("security", WifiQrSecurity.ENTERPRISE_192_MANUAL.token)
                .put("eap", "TLS").put("phase", "").put("identity", "saved-user")
                .put("domain", "example.invalid").put("hidden", true);
        check(AppPreferences.setQrCard(getTargetContext(), AppPreferences.QrType.WIFI,
                "Saved label", "Saved Lab", "", options.toString()), "Recreation fixture saved");
        Activity editor = openEditor();
        ActivityMonitor monitor = addMonitor(QrCardSettingsActivity.class.getName(), null, false);
        Activity[] active = {editor};
        try {
            onMain(() -> {
                text(editor, "primaryField", "Unsaved Lab");
                text(editor, "identityField", "unsaved-user");
                text(editor, "domainField", "unsaved.example.invalid");
                text(editor, "labelField", "Unsaved label");
                ((CheckBox) field(editor, "hiddenNetwork")).setChecked(false);
                editor.recreate();
            });
            Activity recreated = waitForMonitorWithTimeout(monitor, 5000);
            check(recreated != null && recreated != editor, "Activity recreates within five seconds");
            active[0] = recreated;
            waitForIdleSync();
            onMain(() -> {
                check(field(recreated, "wifiSecurity") == WifiQrSecurity.ENTERPRISE_192_MANUAL,
                        "Recreation retains unsaved 192-bit manual mode");
                check("TLS".equals(field(recreated, "eapMethod")), "Recreation retains TLS");
                check(((EditText) field(recreated, "primaryField")).getText().toString().equals("Unsaved Lab"),
                        "Recreation retains unsaved SSID");
                check(((EditText) field(recreated, "identityField")).getText().toString().equals("unsaved-user"),
                        "Recreation retains unsaved identity");
                check(((EditText) field(recreated, "domainField")).getText().toString().equals("unsaved.example.invalid"),
                        "Recreation retains unsaved domain");
                check(((EditText) field(recreated, "labelField")).getText().toString().equals("Unsaved label"),
                        "Recreation retains unsaved label");
                check(!((CheckBox) field(recreated, "hiddenNetwork")).isChecked(),
                        "Recreation retains unsaved hidden flag");
                check(((View) field(recreated, "secondaryContainer")).getVisibility() == View.GONE,
                        "Recreation keeps manual password field hidden");
            });
            check(AppPreferences.getQrPrimary(getTargetContext()).equals("Saved Lab"),
                    "Recreation does not persist unsaved draft");
        } finally {
            removeMonitor(monitor);
            if (active[0] != null) onMain(active[0]::finish);
        }
    }

    private void capturePreview() throws Exception {
        JSONObject options = new JSONObject().put("security", WifiQrSecurity.ENTERPRISE_192_MANUAL.token)
                .put("eap", "TLS").put("phase", "").put("identity", "test")
                .put("domain", "example.invalid").put("hidden", true);
        check(AppPreferences.setQrCard(getTargetContext(), AppPreferences.QrType.WIFI,
                "Scan for manual Wi-Fi setup", "Lab", "", options.toString()), "Preview fixture saved");
        Activity editor = openEditor();
        android.graphics.Bitmap screenshot = getUiAutomation().takeScreenshot();
        check(screenshot != null, "Emulator preview captured");
        java.io.File image = new java.io.File(getTargetContext().getExternalFilesDir(null),
                "enterprise-192-test-preview.png");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(image)) {
            check(screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out),
                    "Emulator preview saved");
        } finally { screenshot.recycle(); }
        Bundle status = new Bundle();
        status.putString("stream", "Preview: " + image.getAbsolutePath() + "\n");
        sendStatus(0, status);
    }

    private Activity openEditor() {
        Activity editor = startActivitySync(new Intent(getTargetContext(), QrCardSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        return editor;
    }

    private static Object field(Activity editor, String name) throws Exception {
        java.lang.reflect.Field field = QrCardSettingsActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(editor);
    }

    private static void text(Activity editor, String name, String value) throws Exception {
        ((EditText) field(editor, name)).setText(value);
    }

    private static void invoke(Activity editor, String name, Class<?>[] types, Object... values) throws Exception {
        java.lang.reflect.Method method = QrCardSettingsActivity.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(editor, values);
    }

    private static void choose(Activity editor, String name, int index) throws Exception {
        java.lang.reflect.Method method = PodUi.Selector.class.getDeclaredMethod("choose", int.class);
        method.setAccessible(true);
        method.invoke(field(editor, name), index);
    }

    private interface MainOperation { void run() throws Exception; }

    private void onMain(MainOperation operation) throws Exception {
        Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> { try { operation.run(); } catch (Throwable problem) { failure[0] = problem; } });
        if (failure[0] instanceof Exception exception) throw exception;
        if (failure[0] instanceof Error error) throw error;
        waitForIdleSync();
    }

    private static WifiNetworkSuggestion standard(WifiEnterpriseConfig value) {
        return new WifiNetworkSuggestion.Builder().setSsid("INAIR-Disposable-Enterprise-Test")
                .setWpa3EnterpriseStandardModeConfig(value).build();
    }

    private static WifiNetworkSuggestion suiteB(WifiEnterpriseConfig value) {
        return new WifiNetworkSuggestion.Builder().setSsid("INAIR-Disposable-Enterprise-Test")
                .setWpa3Enterprise192BitModeConfig(value).build();
    }

    private static boolean isSuiteB(WifiNetworkSuggestion value) throws Exception {
        // Inspection of test-created objects only: this System API accessor performs no
        // network operation. Never use suggestion equality as a security-type assertion.
        WifiConfiguration config = (WifiConfiguration) org.lsposed.hiddenapibypass.HiddenApiBypass
                .invoke(WifiNetworkSuggestion.class, value, "getWifiConfiguration");
        return config.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.SUITE_B_192);
    }

    private static WifiNetworkSuggestion parcelRoundTrip(WifiNetworkSuggestion value) {
        Parcel parcel = Parcel.obtain();
        try {
            value.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return WifiNetworkSuggestion.CREATOR.createFromParcel(parcel);
        } finally { parcel.recycle(); }
    }

    private Result roundTrip(String payload) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.Q);
        hints.put(EncodeHintType.MARGIN, 4);
        BitMatrix pixels = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 220, 220, hints);
        check(pixels.getWidth() == 220 && pixels.getHeight() == 220, "QR is exactly 220px");
        int[] colors = new int[220 * 220];
        for (int y = 0; y < 220; y++) for (int x = 0; x < 220; x++)
            colors[y * 220 + x] = pixels.get(x, y) ? 0xff000000 : 0xffffffff;
        Result decoded = new com.google.zxing.qrcode.QRCodeReader().decode(
                new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(
                        new com.google.zxing.RGBLuminanceSource(220, 220, colors))));
        check(payload.equals(decoded.getText()), "QR decoder retains exact payload");
        symbols++;
        return decoded;
    }

    private void rejects(Runnable operation, String description) {
        boolean rejected = false;
        try { operation.run(); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, description);
    }

    private void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }

    private static final class Certificates {
        KeyPair caKey, clientKey;
        X509Certificate ca, client;
    }

    private static Certificates certificates(String curve, String signature, boolean strong)
            throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        Certificates certs = new Certificates();
        certs.caKey = generator.generateKeyPair();
        certs.clientKey = generator.generateKeyPair();
        X500Principal root = new X500Principal("CN=INAIR Disposable Test Root");
        certs.ca = certificate(root, root, certs.caKey, certs.caKey.getPrivate(),
                signature, strong, true, 1);
        certs.client = certificate(root, new X500Principal("CN=INAIR Disposable Test Client"),
                certs.clientKey, certs.caKey.getPrivate(), signature, strong, false, 2);
        return certs;
    }

    /** Minimal DER fixture generator: produces real signed certificates with explicit CA role. */
    private static X509Certificate certificate(X500Principal issuer, X500Principal subject,
            KeyPair pair, PrivateKey signingKey, String signature, boolean strong,
            boolean ca, int serial) throws Exception {
        byte[] algorithm = der(0x30, der(0x06, new byte[]{0x2a, (byte) 0x86, 0x48,
                (byte) 0xce, 0x3d, 0x04, 0x03, (byte) (strong ? 3 : 2)}));
        byte[] validity = der(0x30,
                der(0x18, "20200101000000Z".getBytes(StandardCharsets.US_ASCII)),
                der(0x18, "20500101000000Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] constraints = der(0x30, ca ? der(0x01, new byte[]{(byte) 0xff}) : new byte[0]);
        byte[] extension = der(0xa3, der(0x30, der(0x30,
                der(0x06, new byte[]{0x55, 0x1d, 0x13}),
                der(0x01, new byte[]{(byte) 0xff}), der(0x04, constraints))));
        byte[] body = der(0x30, der(0xa0, der(0x02, new byte[]{2})),
                der(0x02, BigInteger.valueOf(serial).toByteArray()), algorithm,
                issuer.getEncoded(), validity, subject.getEncoded(), pair.getPublic().getEncoded(),
                extension);
        Signature signer = Signature.getInstance(signature);
        signer.initSign(signingKey);
        signer.update(body);
        byte[] signed = der(0x30, body, algorithm, der(0x03, new byte[]{0}, signer.sign()));
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(signed));
    }

    private static byte[] der(int tag, byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) length += part.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        if (length < 128) out.write(length);
        else if (length < 256) { out.write(0x81); out.write(length); }
        else { out.write(0x82); out.write(length >> 8); out.write(length); }
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
