package app.inairos.toolkit;

import android.content.Context;
import android.view.ViewGroup;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Isolated mock platform: never writes display settings, restarts INAIR or reserves input. */
public final class DisplayApplyInstrumentation extends Instrumentation {
    private Fixture fixture;

    private String scenario;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        scenario = args == null ? "" : args.getString("fixture", "");
        step = args == null ? null : args.getString("step");
        start();
    }
    /** One part of a check that the test script continues after changing something on the device. */
    String step;
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String qemu = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.kernel.qemu");
            check("1".equals(qemu) && (Build.MODEL.toLowerCase(java.util.Locale.ROOT).contains("sdk")
                    || Build.FINGERPRINT.contains("generic")), "An isolated emulator is mandatory");
            if ("xrSelection1215".equals(scenario)) {
                xrSelectionChecks();
                result.putString("result","PASS XR D-pad and pointer, live merge, verified isolated write, rejected write, topology, HDMI, disconnect and pairing gates");
                finish(-1,result);
                return;
            }
            if ("tabs1025".equals(scenario)) {
                main(this::checkWindowTabs);
                result.putString("result", "PASS: selection, pointer hover, D-pad focus, and disabled Window tab");
                finish(-1, result);
                return;
            }
            if ("xrAxes1026".equals(scenario)) {
                main(this::checkXrAxes);
                result.putString("result", "PASS: all eight XR states, three independent rows, Hidden profiles and write commands");
                finish(-1,result);
                return;
            }
            if ("protectedBackup1065".equals(scenario)) {
                ProtectedBackupChecks.run(this);
                result.putString("result","PASS: portable AES-256-GCM vector, file limits, tamper rejection, protected export and restore review");
                finish(-1,result);return;
            }
            if ("writeLegacyBackup1066".equals(scenario) || "backupPasswordForm1066".equals(scenario)) {
                if ("writeLegacyBackup1066".equals(scenario)) ProtectedBackupChecks.writeLegacyFile(this);
                else ProtectedBackupChecks.passwordForm(this);
                result.putString("result", "PASS: " + scenario);
                finish(-1, result);return;
            }
            if ("licenseNotices1065".equals(scenario)) {
                result.putString("result","PASS: "+Fixes984Fixture.checkLicenses(this));
                finish(-1,result);return;
            }
            if ("resourcesLinkTaps1063".equals(scenario)) {
                SecurityGuideChecks.checkLinkTaps(this);
                result.putString("result","PASS: both cyan links and both card descriptions open the correct pages");
                finish(-1,result);return;
            }
            if ("resourcesDetails1062".equals(scenario)) {
                SecurityGuideChecks.checkDisclosureAndTcp(this);
                result.putString("result","PASS: search reveals the note and TCP help opens its warning section");
                finish(-1,result);return;
            }
            if ("resourcesSearch1062".equals(scenario)) {
                SecurityGuideChecks.checkResourceSearch();
                result.putString("result", "PASS: AI authorship, licenses and TCP risk wording in both searches");
                finish(-1,result);return;
            }
            if ("securitySearch1061".equals(scenario)) {
                String storage = getTargetContext().getString(R.string.security_storage_answer);
                check(storage.contains("256-bit") && storage.contains("Android Keystore")
                        && storage.contains("LG, Samsung, Fire TV, Apple TV and Vizio pairing credentials") && !storage.contains("Earlier installations"),
                        "Storage disclosure missing current credential wording");
                for(String query:List.of("security privacy","revoke access","stored keys","readable JSON","legacy adb","pairing credentials","Wi-Fi QR passwords")){
                    var entries=SettingsSearch.search(query);
                    check(entries.stream().anyMatch(e->"Security & privacy".equals(e.title())), "Guide missing from main search");
                    check(AllSettingsCatalog.rows().stream().anyMatch(r->"Security & privacy".equals(r.name()) && r.foundIn(entries)),
                            "Guide missing from All settings");
                }
                result.putString("result","PASS: both searches open the Security & privacy guide");
                finish(-1,result);return;
            }
            if ("dpadCard1080".equals(scenario)) {
                result.putString("result", "PASS: " + DpadCard1080Checks.run(this));
                finish(-1, result); return;
            }
            if ("voice1087".equals(scenario)) { result.putString("result", "PASS: " + Voice1087Checks.run(this)); finish(-1, result); return; }
            if ("previousVoice1087".equals(scenario)) { result.putString("result", "PASS: " + Voice1087Checks.runPreviousOnly(this)); finish(-1, result); return; }
            if ("checks1095".equals(scenario)) { result.putString("result", "PASS: " + Checks1095.run(this)); finish(-1, result); return; }
        if ("previousChecks1095".equals(scenario)) { result.putString("result", "PASS: " + Checks1095.previous(this)); finish(-1, result); return; }
        if ("checks1106".equals(scenario)) { result.putString("result", "PASS: " + Checks1106.run(this)); finish(-1, result); return; }
        if ("checks1107".equals(scenario)) { result.putString("result", "PASS: " + Checks1107.run(this)); finish(-1, result); return; }
        if ("checks1108".equals(scenario)) { result.putString("result", "PASS: " + Checks1108.run(this)); finish(-1, result); return; }
        if ("checks1109".equals(scenario)) { result.putString("result", "PASS: " + Checks1109.run(this)); finish(-1, result); return; }
        if ("checks1112".equals(scenario)) { result.putString("result", "PASS: " + Checks1112.run(this)); finish(-1, result); return; }
        if ("checks1113".equals(scenario)) { result.putString("result", "PASS: " + Checks1113.run(this)); finish(-1, result); return; }
        if ("checks1114".equals(scenario)) { result.putString("result", "PASS: " + Checks1114.run(this)); finish(-1, result); return; }
        if ("checks1115".equals(scenario)) { result.putString("result", "PASS: " + Checks1115.run(this)); finish(-1, result); return; }
        if ("checks1116".equals(scenario)) { result.putString("result", "PASS: " + Checks1116.run(this)); finish(-1, result); return; }
        if ("checks1117".equals(scenario)) { result.putString("result", "PASS: " + Checks1117.run(this)); finish(-1, result); return; }
        if ("checks1118".equals(scenario)) { result.putString("result", "PASS: " + Checks1118.run(this)); finish(-1, result); return; }
        if ("checks1119".equals(scenario)) { result.putString("result", "PASS: " + Checks1119.run(this)); finish(-1, result); return; }
        if ("checks1120".equals(scenario)) { result.putString("result", "PASS: " + Checks1120.run(this)); finish(-1, result); return; }
        if ("checks1121".equals(scenario)) { result.putString("result", "PASS: " + Checks1121.run(this)); finish(-1, result); return; }
        if ("checks1125".equals(scenario)) { result.putString("result", "PASS: " + Checks1125.run(this)); finish(-1, result); return; }
        if ("checks1126".equals(scenario)) { result.putString("result", "PASS: " + Checks1126.run(this)); finish(-1, result); return; }
        if ("steps1134".equals(scenario)) {
            result.putString("result", "PASS: " + Checks1134.steps(this));
            finish(-1, result);
            return;
        }
        if ("checks1134".equals(scenario) || "profile1134".equals(scenario)) {
            result.putString("result", "PASS: " + Checks1134.run(this, "profile1134".equals(scenario)));
            finish(-1, result);
            return;
        }
        if (scenario.startsWith("lists1137-") || scenario.startsWith("measure1137-")) {
            result.putString("result", "PASS: " + Checks1137.run(this,scenario));
            finish(-1,result);
            return;
        }
        if ("checks1133".equals(scenario) || "profile1133".equals(scenario)) {
            result.putString("result", "PASS: " + Checks1133.run(this, "profile1133".equals(scenario)));
            finish(-1, result);
            return;
        }
        if ("widgets1140".equals(scenario) || "home1140".equals(scenario)) {
            String note = "widgets1140".equals(scenario) ? Checks1140.widgets(this) : Checks1140.home();
            result.putString("result", "PASS: " + note);
            finish(-1,result);
            return;
        }
        if ("ir1139".equals(scenario) || "progress1139".equals(scenario)) {
            String note = "ir1139".equals(scenario) ? Checks1139.ir(this) : Checks1139.progress(this);
            result.putString("result", "PASS: " + note);
            finish(-1,result);
            return;
        }
        if ("irMatch1138".equals(scenario)) {
            result.putString("result","PASS: "+Checks1138.matches(this));
            finish(-1,result);return;
        }
        if ("irProgress1138".equals(scenario) || "irNetwork1138".equals(scenario)) {
            result.putString("result","PASS: "+Checks1138.run(this,"irNetwork1138".equals(scenario)));
            finish(-1,result);return;
        }
        if ("irMenu1136".equals(scenario)) { result.putString("result", "PASS: " + Checks1136.menu(this)); finish(-1, result); return; }
        if ("irLive1136".equals(scenario)) { result.putString("result", "PASS: " + Checks1136.live(this)); finish(-1, result); return; }
        if ("irData1136".equals(scenario)) { result.putString("result", "PASS: " + Checks1136.catalog(this)); finish(-1, result); return; }
        if ("draw1135".equals(scenario)) { result.putString("result", "PASS: " + Checks1135.draw(this)); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1234")) { result.putString("result", "PASS: " + Checks1234.run(this, scenario.substring(10))); finish(-1, result); return; }
        if ("checks1235resolutions".equals(scenario)) {
            main(this::checkNameBandAndNote);
            captureResolutionScreens(xrealOnePro(), "res-xr");
            captureResolutionScreens(glkvm("Living room TV"), "res-hdmi");
            result.putString("result", "PASS: name band, XR note only while no extra-wide size is listed, one line, touch areas");
            finish(-1, result); return;
        }
        if (scenario != null && scenario.startsWith("checks1235")) { result.putString("result", "PASS: " + Checks1235.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1238")) { result.putString("result", "PASS: " + Checks1238.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1246")) { result.putString("result", "PASS: " + Checks1246.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1245")) { result.putString("result", "PASS: " + Checks1245.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1244")) { result.putString("result", "PASS: " + Checks1244.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1243")) { result.putString("result", "PASS: " + Checks1243.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1241")) { result.putString("result", "PASS: " + Checks1241.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1240")) { result.putString("result", "PASS: " + Checks1240.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1239")) { result.putString("result", "PASS: " + Checks1239.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1237")) { result.putString("result", "PASS: " + Checks1237.run(this, scenario.substring(10))); finish(-1, result); return; }
        if (scenario != null && scenario.startsWith("checks1236")) { result.putString("result", "PASS: " + Checks1236.run(this, scenario.substring(10))); finish(-1, result); return; }
        if ("checks1233".equals(scenario)) { result.putString("result", "PASS: " + Checks1233.run(this)); finish(-1, result); return; }
        if ("checks1135".equals(scenario)) { result.putString("result", "PASS: " + Checks1135.run(this)); finish(-1, result); return; }
        if ("checks1132".equals(scenario)) { result.putString("result", "PASS: " + Checks1132.run(this)); finish(-1, result); return; }
        if ("checks1131".equals(scenario)) { result.putString("result", "PASS: " + Checks1131.run(this)); finish(-1, result); return; }
        if ("checks1130".equals(scenario)) { result.putString("result", "PASS: " + Checks1130.run(this)); finish(-1, result); return; }
        if ("checks1129".equals(scenario)) { result.putString("result", "PASS: " + Checks1129.run(this)); finish(-1, result); return; }
        if ("checks1128".equals(scenario)) { result.putString("result", "PASS: " + Checks1128.run(this)); finish(-1, result); return; }
        if ("checks1127".equals(scenario)) { result.putString("result", "PASS: " + Checks1127.run(this)); finish(-1, result); return; }
        if ("checks1124".equals(scenario)) { result.putString("result", "PASS: " + Checks1124.run(this)); finish(-1, result); return; }
        if ("checks1123".equals(scenario)) { result.putString("result", "PASS: " + Checks1123.run(this)); finish(-1, result); return; }
        if ("checks1122".equals(scenario)) { result.putString("result", "PASS: " + Checks1122.run(this)); finish(-1, result); return; }
        if ("checks1111".equals(scenario)) { result.putString("result", "PASS: " + Checks1111.run(this)); finish(-1, result); return; }
        if ("checks1110".equals(scenario)) { result.putString("result", "PASS: " + Checks1110.run(this)); finish(-1, result); return; }
        if ("checks1105".equals(scenario)) { result.putString("result", "PASS: " + Checks1105.run(this)); finish(-1, result); return; }
        if ("checks1104".equals(scenario)) { result.putString("result", "PASS: " + Checks1104.run(this)); finish(-1, result); return; }
        if ("checks1103".equals(scenario)) { result.putString("result", "PASS: " + Checks1103.run(this)); finish(-1, result); return; }
        if ("checks1102".equals(scenario)) { result.putString("result", "PASS: " + Checks1102.run(this)); finish(-1, result); return; }
        if ("checks1101".equals(scenario)) { result.putString("result", "PASS: " + Checks1101.run(this)); finish(-1, result); return; }
        if ("checks1100".equals(scenario)) { result.putString("result", "PASS: " + Checks1100.run(this)); finish(-1, result); return; }
        if ("checks1099".equals(scenario)) { result.putString("result", "PASS: " + Checks1099.run(this)); finish(-1, result); return; }
        if ("renders1098".equals(scenario)) { result.putString("result", "PASS: " + Checks1098.renders(this)); finish(-1, result); return; }
        if ("previousChecks1098".equals(scenario)) { result.putString("result", "PASS: " + Checks1098.previous(this)); finish(-1, result); return; }
        if ("checks1097".equals(scenario)) { result.putString("result", "PASS: " + Checks1097.run(this)); finish(-1, result); return; }
        if ("previousChecks1097".equals(scenario)) { result.putString("result", "PASS: " + Checks1097.previous(this)); finish(-1, result); return; }
        if ("checks1096".equals(scenario)) { result.putString("result", "PASS: " + Checks1096.run(this)); finish(-1, result); return; }
        if ("previousChecks1096".equals(scenario)) { result.putString("result", "PASS: " + Checks1096.previous(this)); finish(-1, result); return; }
        if ("checks1094".equals(scenario)) { result.putString("result", "PASS: " + Checks1094.run(this)); finish(-1, result); return; }
        if ("previousChecks1094".equals(scenario)) { result.putString("result", "PASS: " + Checks1094.previous(this)); finish(-1, result); return; }
        if ("checks1093".equals(scenario)) { result.putString("result", "PASS: " + Checks1093.run(this)); finish(-1, result); return; }
            if ("previousChecks1093".equals(scenario)) { result.putString("result", "PASS: " + Checks1093.previous(this)); finish(-1, result); return; }
            if ("checks1092".equals(scenario)) { result.putString("result", "PASS: " + Checks1092.run(this)); finish(-1, result); return; }
            if ("previousChecks1092".equals(scenario)) { result.putString("result", "PASS: " + Checks1092.previous(this)); finish(-1, result); return; }
            if ("checks1091".equals(scenario)) { result.putString("result", "PASS: " + Checks1091.run(this)); finish(-1, result); return; }
            if ("previousChecks1091".equals(scenario)) { result.putString("result", "PASS: " + Checks1091.previous(this)); finish(-1, result); return; }
            if ("checks1090".equals(scenario)) { result.putString("result", "PASS: " + Checks1090.run(this)); finish(-1, result); return; }
            if ("previousChecks1090".equals(scenario)) { result.putString("result", "PASS: " + Checks1090.previous(this)); finish(-1, result); return; }
            if ("checks1089".equals(scenario)) { result.putString("result", "PASS: " + Checks1089.run(this)); finish(-1, result); return; }
            if ("previousChecks1089".equals(scenario)) { result.putString("result", "PASS: " + Checks1089.previous(this)); finish(-1, result); return; }
        if ("voice1088".equals(scenario)) { result.putString("result", "PASS: " + Voice1088Checks.run(this)); finish(-1, result); return; }
        if ("previousVoice1088".equals(scenario)) { result.putString("result", "PASS: " + Voice1088Checks.runPreviousOnly(this)); finish(-1, result); return; }
            if ("movedDraft1086".equals(scenario)) { result.putString("result", "PASS: " + MovedDraft1086Checks.run(this)); finish(-1, result); return; }
            if ("previousMovedDraft1086".equals(scenario)) { result.putString("result", "PASS: " + MovedDraft1086Checks.runMoveOnly(this)); finish(-1, result); return; }
            if ("cameraBacking1086".equals(scenario)) { result.putString("result", "PASS: " + CameraBacking1086Checks.run()); finish(-1, result); return; }
            if ("appDrafts1085".equals(scenario)) { result.putString("result", "PASS: " + AppDrafts1085Checks.run(this)); finish(-1, result); return; }
            if ("previousAppDrafts1085".equals(scenario)) { result.putString("result", "PASS: " + AppDrafts1085Checks.runRecreatedOnly(this)); finish(-1, result); return; }
            if ("previousDrafts1084".equals(scenario)) { result.putString("result", "PASS: " + Drafts1084Checks.runRecreatedOnly(this)); finish(-1, result); return; }
        if ("drafts1084".equals(scenario)) { result.putString("result", "PASS: " + Drafts1084Checks.run(this)); finish(-1, result); return; }
        if ("editors1083".equals(scenario)) {
                result.putString("result", "PASS: " + Editors1083Checks.run(this));
                finish(-1, result); return;
            }
            if ("closes1082".equals(scenario)) {
                result.putString("result", "PASS: " + Closes1082Checks.run(this));
                finish(-1, result); return;
            }
            if ("restrictedSections1080".equals(scenario)) {
                result.putString("result", "PASS: " + RestrictedSections1080Checks.run(this));
                finish(-1, result); return;
            }
            if ("emptyPreviews1080".equals(scenario)) {
                result.putString("result", "PASS: " + EmptyPreviews1080Checks.run(this));
                finish(-1, result); return;
            }
            if ("securityGuide1061".equals(scenario)) {
                SecurityGuideChecks.run(this);
                result.putString("result","PASS: Resources and Permissions entries, guide contents, bounds, focus, D-pad, Back and search destination");
                finish(-1,result);return;
            }
            if ("adbWire1060".equals(scenario)) {
                AdbMediaInstrumentation.run(this);
                return;
            }
            if ("tvMedia1060".equals(scenario)) {
                PodTv1045Checks.checkPairedMedia();
                result.putString("result","PASS: code-paired emulator TV, pinned media key and changed-key rejection");
                finish(-1,result);
                return;
            }
            if ("adbConsent1060".equals(scenario)) {
                for(String query:List.of("trust this network","legacy adb","debugging port","reset saved ADB devices")){
                    var matches=SettingsSearch.search(query);
                    check(matches.stream().anyMatch(e->"ADB devices".equals(e.title())), "ADB network consent search");
                    check(AllSettingsCatalog.rows().stream().anyMatch(r->"ADB devices".equals(r.name()) && r.foundIn(matches)), "All settings ADB trust search");
                }
                result.putString("result","PASS: ADB Devices found in both searches for network trust, legacy ADB and debugging port");
                finish(-1,result);
                return;
            }
            if ("privacySearch1059".equals(scenario)) {
                for (String query : List.of("Read addresses from LG TV", "Request TV approval", "Wake via Ethernet", "Power state")) {
                    var results = SettingsSearch.search(query);
                    check(results.stream().anyMatch(e -> "Remotes".equals(e.title())), "Missing TV wake search");
                    check(AllSettingsCatalog.rows().stream().anyMatch(r -> "Remotes".equals(r.name()) && r.foundIn(results)), "TV wake in All settings");
                }
                check(AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals("Reset preferred distance")
                        && AllSettingsCatalog.isReset(r.name())), "Distance reset in the Resets filter");
                check(SettingsSearch.search("Shizuku notification pairing").stream().anyMatch(
                        e -> "Notification access".equals(e.title())), "Notification access covers pairing");
                result.putString("result", "PASS: both TV wake searches, distance reset and notification permission");
                finish(-1, result);
                return;
            }
            if ("credential1059".equals(scenario)) {
                CredentialPrivacyChecks.run(this);
                result.putString("result", "PASS: saved token stays out of editor, replacement, masked pairing and capture ownership");
                finish(-1, result);
                return;
            }
            if ("cleanupSearch1026".equals(scenario)) {
                String title = "Close other app windows";
                var found = SettingsSearch.search(title);
                check(found.stream().anyMatch(e -> title.equals(e.title())), "Find Close other app windows");
                check(AllSettingsCatalog.rows().stream().anyMatch(r -> title.equals(r.name()) && r.foundIn(found)),
                        "Both settings searches include cleanup");
                result.putString("result", "PASS: cleanup is discoverable in both searches");
                finish(-1,result);
                return;
            }
            if ("cleanup1026".equals(scenario)) {
                checkCleanup();
                result.putString("result", "PASS: exclusive options, eight stacked tasks, stale focus, task replacement and partial closure");
                finish(-1,result);
                return;
            }
            if ("focus1024".equals(scenario)) {
                checkFocus1024();
                result.putString("result", "PASS: covered app focus, scoped preservation, search, restore and reset");
                finish(-1,result);
                return;
            }
            if ("drawerOrder1020".equals(scenario)) {
                checkDrawerOrder1020();
                result.putString("result", "PASS: app and shortcut notes across three display triggers, both tabs, skip, and both settings searches");
                finish(-1, result);
                return;
            }
            if ("stackedWindows1017".equals(scenario)) {
                Fixes991Fixture.verifyStack(this);
                result.putString("result","PASS: stacked windows threshold, D-pad and close");
                finish(-1,result);
                return;
            }
            if ("captureShortcuts1016".equals(scenario)) {
                checkCaptureShortcuts1016();
                result.putString("result", "PASS: shared styles, Pod child navigation, shortcut dispatch and legacy app selections");
                finish(-1, result);
                return;
            }
            if ("gestureDialogs1015".equals(scenario)) {
                checkGestureDialogs1015();
                result.putString("result", "PASS: fixed Scroll and Reader actions, staged edits, depth help and live window count");
                finish(-1, result);
                return;
            }
            if ("displayActions1014".equals(scenario)) {
                check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("Window controls")
                        && row.foundIn(SettingsSearch.search("detected resolutions"))),
                        "Detected resolutions is discoverable in both settings searches");
                checkDisplayActions1014();
                result.putString("result", "PASS: current timing, 3D-start editor, fresh window, scoped backup and reset");
                finish(-1, result);
                return;
            }
            if ("bootReadiness1013".equals(scenario)) {
                checkBootReadiness1013();
                result.putString("result", "PASS: opted-in startup rule arms on controller readiness, in either order, once per boot");
                finish(-1, result);
                return;
            }
            if ("input1012".equals(scenario)) {
                check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("Trackpad fast swipe acceleration")
                        && row.foundIn(SettingsSearch.search("extra acceleration"))),
                        "Renamed trackpad settings are discoverable in both searches");
                checkInputDialogs1012();
                result.putString("result", "PASS: fixed trackpad footers, cancel, scoped Reset, staged edits and Done");
                finish(-1, result);
                return;
            }
            if ("companions1011".equals(scenario)) {
                var found = SettingsSearch.search("companion apps");
                check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("Open companion apps")
                        && row.foundIn(found)), "Companion launches are discoverable in both settings searches");
                checkCompanions();
                result.putString("result", "PASS: per-app companion rules, origin suppression, skips and confirmed 2D");
                finish(-1, result);
                return;
            }
            if ("ordered1010".equals(scenario)) {
                var search = SettingsSearch.search("multiple apps");
                check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("When an external display connects")
                        && row.foundIn(search)), "Ordered display apps are discoverable in both settings searches");
                checkOrderedApps();
                result.putString("result", "PASS: six ordered apps, live windows, 2D only, capacity, uncertain send and legacy helpers");
                finish(-1, result);
                return;
            }
            if ("home1009".equals(scenario)) {
                checkHome1009();
                result.putString("result", "PASS: Home focus beats custom gestures, held input settles, genuine Trackpad exit waits for a physical tap");
                finish(-1, result);
                return;
            }
            if ("skip1008".equals(scenario)) {
                checkSkip1008();
                result.putString("result", "PASS: selected app and drawer decisions, old helper semantics, both searches and Pod media subtitle fit");
                finish(-1,result);
                return;
            }
            if ("closeAll1007".equals(scenario)) {
                checkBulkClose();
                result.putString("result","PASS: confirmed targets only, guarded X dispatch, shield handoff, source last, stale and uncertain outcomes, cancellation");
                finish(-1,result);
                return;
            }
            if ("capacity1006".equals(scenario)) {
                checkCapacity1006();
                result.putString("result", "PASS: app window behavior settings, searches, portable preference, picker and capacity branches");
                finish(-1,result);
                return;
            }
            if ("shortcutIcons1019".equals(scenario)) {
                Pickers960Fixture.checkShortcutIcons(this);
                result.putString("result","PASS: shared picker app icons, search ownership, focus, selection and cancel");
                finish(-1, result);
                return;
            }
            if ("detectedXr1022".equals(scenario)) {
                main(this::checkDetectedXr);
                captureResolutionScreens(xrealOnePro(), "xr-resolutions-1022");
                result.putString("result", "PASS: wired XR link, single mode, real XREAL timings, stereo mode change, read-only navigation");
                finish(-1, result);
                return;
            }
            if ("detected1018".equals(scenario)) {
                main(this::checkDetected1018);
                captureResolutionScreens(glkvm("GLKVM"), "glkvm-1018");
                captureResolutionScreens(glkvm("Conference room HDMI matrix and distribution monitor with a long name"), "long-name-1018");
                result.putString("result", "PASS: external status strip, exact signal, GLKVM five-rate row, wrapped sizes, icon-only X");
                finish(-1, result);
                return;
            }
            if ("supported1005".equals(scenario)) {
                main(this::checkSupportedResolutions);
                captureResolutionScreens(exampleHdmiModes(), "hdmi-supported");
                result.putString("result", "PASS: HDMI link, fractional and duplicate timings, active fallback, focus, scrolling, hot-plug and Android screen captures");
                finish(-1, result);
                return;
            }
            if ("hdmiNote1004".equals(scenario)) {
                main(this::checkHdmiResolutionNote);
                result.putString("result", "PASS: HDMI note renders only for a confirmed missing resolution and clears on retry");
                finish(-1, result);
                return;
            }
            if ("heldTile1002".equals(scenario)) {
                main(() -> Bundle1002Checks.heldTile(getTargetContext()));
                result.putString("result", "PASS: held tile opens its own menu and Back restores the grid");
                finish(-1, result);
                return;
            }
            if ("bundle1002".equals(scenario)) {
                Bundle1002Checks.run(getTargetContext());
                result.putString("result", "PASS: Home handoff, six tile holds, saved order and visibility, and automation searches");
                finish(-1, result);
                return;
            }
            if ("transfer1000".equals(scenario)) {
                PopupTransferChecks.run();
                result.putString("result", "PASS: successive app and Home handoffs, foreign focus, task reuse, lock, detached host, stale connect and manual gestures");
                finish(-1, result);
                return;
            }
            if ("panel998".equals(scenario)) {
                checkCapabilityPolling();
                result.putString("result", "PASS: stable reads, live window polling, output changes, recovery, reopen and unknown output");
                finish(-1, result);
                return;
            }
            if ("close998".equals(scenario)) {
                Close998Checks.run();
                result.putString("result", "PASS: delayed Home arrival, scoped display close, task fallback and uncertain delivery");
                finish(-1, result);
                return;
            }
            main(this::settingsAndOutput);
            main(this::xrResolutionDrafts);

            create();
            main(() -> {
                fixture.current = new DisplayModePanel.ModeState(0, false, true,
                        "1920x1080x60", true);
                fixture.output = xrCaps(1920, 1080, true);
                fixture.target = new int[]{10, 1920, 1080};
                reopen();
                ((DisplayModePanel.ModeState) field(fixture.panel, "draft")).dof = 3;
                invoke(fixture.panel, "applyDraft", new Class<?>[0]);
            });
            waitFor(() -> fixture.writes == 1 && fixture.dismisses == 1,
                    "DoF-only preference written and controls released");
            main(() -> {
                Object request = field(fixture.panel, "pendingModeApply");
                expire(request);
                complete(request, fixture.current, fixture.output, fixture.target);
                check(fixture.transitions == 0 && fixture.results == 1 && fixture.confirmed,
                        "DoF-only apply does not restart the launcher or cycle the display");
                check("3DoF requested".equals(fixture.resultTitle)
                                && fixture.resultDetail.contains("not verified")
                                && fixture.resultDetail.contains("reconnect"),
                        "Saved 3DoF never claims active head tracking");
            });

            create();
            main(() -> {
                fixture.current = new DisplayModePanel.ModeState(0, false, true,
                        "1920x1080x60", true);
                fixture.output = xrCaps(1920, 1080, true);
                fixture.target = new int[]{10, 1920, 1080};
                reopen();
                ((DisplayModePanel.ModeState) field(fixture.panel, "draft")).dof = 3;
                invoke(fixture.panel, "applyDraft", new Class<?>[0]);
            });
            waitFor(() -> fixture.writes == 1 && fixture.dismisses == 1,
                    "Disconnected DoF request written and controls released");
            main(() -> {
                Object request = field(fixture.panel, "pendingModeApply");
                expire(request);
                complete(request, fixture.current, fixture.output,
                        new int[]{Display.INVALID_DISPLAY, 1, 1});
                check(fixture.transitions == 0 && fixture.results == 1 && !fixture.confirmed
                                && "3DoF not confirmed".equals(fixture.resultTitle)
                                && fixture.resultDetail.contains("Reconnect"),
                        "Lost XR output gets actionable 3DoF warning, not success");
            });

            for (int tracking : new int[]{0,3}) for (boolean single : new boolean[]{false,true}) {
                create();
                main(() -> {
                    fixture.current=new DisplayModePanel.ModeState(tracking,false,single,"3840x2160x30",true);
                    fixture.output=xrCaps(3840,1080,true);
                    reopen();
                    check(changeSystem(1),"Explicit XR 3D selection accepted");
                    invoke(fixture.panel,"applyDraft",new Class<?>[0]);
                });
                waitFor(() -> fixture.results==1,"Repaired XR request completes");
                main(() -> check(fixture.confirmed && fixture.writes==1 && fixture.transitions==1
                        && fixture.current.is3d && fixture.current.single==single
                        && fixture.current.resolution.equals("3840x1080x60")
                        && fixture.current.dof==tracking,
                        "Single and Multi write only the chosen XR profile"));
            }

            create();
            main(() -> {
                fixture.current=new DisplayModePanel.ModeState(0,false,true,"3840x2160x30",true);
                fixture.output=xrCaps(3840,1080,true);fixture.prepareOutputChange=true;
                reopen();check(changeSystem(1),"Select before worker preflight changes output");
                invoke(fixture.panel,"applyDraft",new Class<?>[0]);
            });
            waitFor(() -> field(fixture.panel,"pendingModeApply")==null,"Late topology change refused");
            main(() -> check(fixture.writes==0 && fixture.transitions==0 && fixture.panel.isVisible(),
                    "Worker checks the original snapshot immediately before write"));

            create();
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.results == 1, "3D-to-2D confirmation");
            main(() -> {
                check(fixture.confirmed && fixture.transitions == 1 && fixture.dismisses == 1,
                        "One accepted apply, one release and one confirmed result");
                check(!fixture.panel.isVisible() && !fixture.panel.retarget(),
                        "Success cannot reattach controls to a new display");
                check(fixture.resultTitle.equals("Display mode applied")
                        && fixture.current.advanced3dSupported == false,
                        "Capability flip does not block requested-setting confirmation");
            });

            create(); fixture.reject = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> field(fixture.panel, "pendingModeApply") == null, "Rejected write ends");
            main(() -> check(fixture.panel.isVisible() && fixture.dismisses == 0
                    && fixture.transitions == 0 && fixture.results == 0,
                    "Rejected settings keep an actionable error in the current popup"));

            create(); fixture.prepareFailure = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> field(fixture.panel, "pendingModeApply") == null, "Preflight failure ends");
            main(() -> check(fixture.writes == 0 && fixture.transitions == 0
                    && fixture.panel.isVisible(), "Unsupported transition does not write preferences"));

            create(); fixture.transitionFailure = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.results == 1, "Transition failure reported");
            main(() -> check(!fixture.confirmed && !fixture.panel.isVisible()
                    && !fixture.panel.retarget(), "Detached failure never reopens controls"));

            create(); fixture.outputMismatch = true;
            main(() -> apply(false, "1920x1080x60", true));
            waitFor(() -> fixture.transitions == 1, "Wrong output transition finishes");
            main(() -> {
                Object request = field(fixture.panel, "pendingModeApply");
                complete(request, fixture.current, fixture.output, fixture.target);
                check(fixture.results == 0, "Saved settings alone are not applied-output proof");
                expire(request);
                complete(request, fixture.current, fixture.output, fixture.target);
                check(fixture.results == 1 && !fixture.confirmed && !fixture.panel.isVisible(),
                        "Hidden-mode wrong physical output times out once with controls closed");
                complete(request, fixture.current, fixture.output, fixture.target);
                check(fixture.results == 1, "Late callback cannot deliver a duplicate result");
            });

            create(); fixture.blockTransition = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.transitions == 1, "Disconnect fixture is released");
            main(() -> {
                Object request = field(fixture.panel, "pendingModeApply");
                expire(request);
                complete(request, fixture.current, DisplayModePanel.DisplayCapabilities.unavailable(),
                        new int[]{-1, 1, 1});
                check(fixture.results == 1 && !fixture.confirmed && !fixture.panel.retarget(),
                        "Disconnected output is not confirmed and cannot resurrect controls");
            });
            fixture.transitionGate.countDown();

            create(); fixture.blockTransition = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.transitions == 1, "Unreadable settings fixture released");
            main(() -> {
                Object request = field(fixture.panel,"pendingModeApply");
                DisplayModePanel.ModeState unreadable=fixture.current.copy(); unreadable.readConfirmed=false;
                check(!unreadable.copy().readConfirmed,"Snapshot retains failed-read status");
                expire(request);
                complete(request,unreadable,caps(1920,1080,60),new int[]{20,1920,1080});
                check(fixture.results==1&&!fixture.confirmed,"Fallback settings never prove a successful apply");
            });
            fixture.transitionGate.countDown();

            create(); fixture.blockTransition = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.transitions == 1, "Reopen fixture released");
            main(() -> {
                Object stale = field(fixture.panel, "pendingModeApply");
                reopen();
                complete(stale, fixture.current, fixture.output, fixture.target);
                check(fixture.panel.isVisible() && fixture.results == 0 && fixture.dismisses == 1,
                        "Explicit reopen gets fresh state, not a stale result or dismissal");
            });
            fixture.transitionGate.countDown();
            SystemClock.sleep(800);
            main(() -> check(fixture.panel.isVisible() && fixture.results == 0,
                    "Worker completion cannot change the newly opened popup"));

            create(); fixture.blockTransition = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.transitions == 1, "Stop fixture released");
            main(() -> fixture.panel.hide());
            fixture.transitionGate.countDown();
            SystemClock.sleep(800);
            main(() -> check(fixture.results == 0 && !fixture.panel.isVisible()
                    && field(fixture.panel, "pendingModeApply") == null,
                    "Stop/cancellation invalidates detached verification and feedback"));

            create();
            main(() -> {
                fixture.current = new DisplayModePanel.ModeState(0, false, true,
                        "1920x1080x60", false);
                reopen();
                apply(true, "3840x2160x30", false);
                check(fixture.guides == 1 && fixture.writes == 0 && fixture.transitions == 0,
                        "2D-to-3D regular mode still hands off exclusively to the native guide");
            });

            create(); fixture.blockTransition = true;
            main(() -> apply(false, "1920x1080x60", false));
            waitFor(() -> fixture.transitions == 1, "Destroy fixture released");
            main(() -> fixture.panel.destroy());
            fixture.transitionGate.countDown();
            SystemClock.sleep(800);
            main(() -> check(fixture.results == 0 && !fixture.panel.isVisible()
                    && field(fixture.panel, "pendingModeApply") == null,
                    "Destroy cancels worker, verification and all resurrection paths"));
            result.putString("result", "PASS: narrow 0DoF/3DoF writes, no launcher transition for DoF-only, honest tracking feedback, stale HDMI-to-XR draft repair, both 3D window modes, live output gates, failures, stale callbacks and native 3D guide; mock platform only");
            finish(-1, result);
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + failure); finish(0, result);
        } finally {
            if (fixture != null) main(() -> fixture.panel.destroy());
        }
    }

    private void checkCapabilityPolling() {
        create();
        int initial = fixture.capReads;
        int initialWindows = fixture.windowReads;
        waitFor(() -> fixture.windowReads >= initialWindows + 3, "Window polling must stay live");
        check(fixture.capReads == initial, "Stable Display polls must reuse capabilities");

        main(this::checkSearchIconColors);
        int beforeMode = fixture.capReads;
        fixture.current = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", true);
        waitFor(() -> fixture.capReads > beforeMode, "A changed mode forces a new capability read");
        int beforeEvent = fixture.capReads;
        main(() -> fixture.panel.displayTopologyChanged());
        waitFor(() -> fixture.capReads > beforeEvent, "A topology event invalidates the cache");
        waitFor(() -> field(fixture.panel, "lastCapabilityMode") != null
                && !(boolean)field(fixture.panel, "pollInFlight"), "Complete observations settle");
        int beforeRecovery = fixture.capReads;
        main(() -> set(fixture.panel, "capabilityCheckDue", 0L));
        waitFor(() -> fixture.capReads > beforeRecovery, "Missed notifications have a recovery probe");
        int beforeReopen = fixture.capReads;
        main(() -> { fixture.panel.hide(); reopen(); });
        check(fixture.capReads > beforeReopen, "Reopening needs fresh capabilities");
        int beforeUnknown = fixture.capReads;
        main(() -> {
            fixture.output = DisplayModePanel.DisplayCapabilities.unavailable();
            fixture.panel.displayTopologyChanged();
        });
        waitFor(() -> fixture.capReads >= beforeUnknown + 3, "Disconnected outputs must keep probing");
        int beforeObserverLoss = fixture.capReads;
        main(() -> {
            fixture.observing = false;
            fixture.output = caps(1920, 1080, 60);
            fixture.panel.hide();
            reopen();
        });
        waitFor(() -> fixture.capReads >= beforeObserverLoss + 3, "Missing observer must keep polling");
    }

    private void checkSearchIconColors() {
        var glass = PodUi.settingsSearchIcon(getTargetContext());
        var mic = new VoiceSearch.Icon(getTargetContext());
        int glassPixel = strongestPixel(glass), micPixel = strongestPixel(mic);
        check(Math.abs(android.graphics.Color.alpha(glassPixel) - android.graphics.Color.alpha(micPixel)) <= 8,
                "Idle mic and magnifier opacity: " + android.graphics.Color.alpha(micPixel)
                        + " vs " + android.graphics.Color.alpha(glassPixel));
        check(Math.abs(android.graphics.Color.red(glassPixel) - android.graphics.Color.red(micPixel)) <= 2
                && Math.abs(android.graphics.Color.blue(glassPixel) - android.graphics.Color.blue(micPixel)) <= 2,
                "Idle mic and magnifier must have the same gray");
        mic.setHover(true);
        check(strongestPixel(mic) == PodUi.CYAN, "Mic hover stays cyan");
        mic.setHover(false);
        mic.setListening(true);
        check(strongestPixel(mic) == PodUi.CYAN, "Active listening stays cyan");
    }

    private static int strongestPixel(android.graphics.drawable.Drawable drawable) {
        android.graphics.Rect bounds = drawable.getBounds();
        var bitmap = android.graphics.Bitmap.createBitmap(bounds.width(), bounds.height(),
                android.graphics.Bitmap.Config.ARGB_8888);
        drawable.draw(new android.graphics.Canvas(bitmap));
        int strongest = 0;
        for (int y = 0; y < bitmap.getHeight(); y++)
            for (int x = 0; x < bitmap.getWidth(); x++) {
                int pixel = bitmap.getPixel(x, y);
                if (android.graphics.Color.alpha(pixel) > android.graphics.Color.alpha(strongest)) strongest = pixel;
            }
        bitmap.recycle();
        return strongest;
    }

    private void settingsAndOutput() {
        DisplayModePanel.ModeState zero = new DisplayModePanel.ModeState(0, false,
                true, "1920x1080x60", true);
        DisplayModePanel.ModeState three = zero.copy(); three.dof = 3;
        check(DisplayModePanel.isDofOnlyChange(zero, three)
                        && DisplayModePanel.isDofOnlyChange(three, zero),
                "Both DoF-only directions use the narrow path");
        check("settings put global dp_dof_mode 3".equals(
                        DisplayModePanel.displaySettingsCommand(three, true))
                        && "settings put global dp_dof_mode 0".equals(
                        DisplayModePanel.displaySettingsCommand(zero, true)),
                "DoF-only commands never rewrite layout or resolution");
        three.single = false;
        check(!DisplayModePanel.isDofOnlyChange(zero, three)
                        && DisplayModePanel.displaySettingsCommand(three, false)
                        .contains("dp_preferred_resolution"),
                "Combined display changes retain the established transition");
        for (String resolution : new String[]{"1920x1080x60", "3840x1080x60", "3840x2160x30"}) {
            for (int dof : new int[]{0,3}) for (boolean threeD : new boolean[]{false,true})
                for (boolean single : new boolean[]{false,true}) {
                    DisplayModePanel.ModeState a = new DisplayModePanel.ModeState(dof,threeD,single,resolution,true);
                    DisplayModePanel.ModeState b = new DisplayModePanel.ModeState(dof,threeD,single,resolution,false);
                    check(a.sameSettings(b) && !a.equals(b), "Capability is observed but not applied");
                    b.is3d = !threeD; check(!a.sameSettings(b), "3D must match"); b.is3d = threeD;
                    b.single = !single; check(!a.sameSettings(b), "Window policy must match"); b.single = single;
                    b.dof = dof == 0 ? 3 : 0; check(!a.sameSettings(b), "DoF must match");
                    check(!a.sameSettings(null), "Missing settings cannot confirm");
                }
            DisplayModePanel.ModeState state = new DisplayModePanel.ModeState(0,false,true,resolution,false);
            int width = resolution.startsWith("3840") ? 3840 : 1920;
            int height = resolution.contains("2160") ? 2160 : 1080;
            int hz = height == 2160 ? 30 : 60;
            check(DisplayModePanel.confirmsOutput(state,caps(width,height,hz)), "Correct physical profile confirms");
            check(!DisplayModePanel.confirmsOutput(state,caps(width,height,hz/2)), "Wrong Hz cannot confirm");
            check(!DisplayModePanel.confirmsOutput(state,caps(width,720,hz)), "Wrong height cannot confirm");
            check(!DisplayModePanel.confirmsOutput(state,null), "Absent output cannot confirm");
        }
        check(DisplayModePanel.requiresNative3dGuide(true,true,false,true), "Native guide on 2D-to-3D");
        check(!DisplayModePanel.requiresNative3dGuide(true,true,true,true), "No guide on 3D resolution change");
    }

    private void xrResolutionDrafts() {
        for(int width:new int[]{1920,3840}) for(boolean threeD:new boolean[]{false,true})
                for(boolean single:new boolean[]{false,true}) for(int row=0;row<3;row++) {
            freshXr(width,threeD,single,"3840x2160x30");
            check(draft().resolution.equals("3840x2160x30") && !fixture.panel.hasUnappliedChanges()
                    && fixture.writes==0,"Opening observes stale state without edits or writes");
            check(!(boolean)invoke(fixture.panel,"draftSupported",new Class<?>[0]),
                    "Saved 4K cannot bypass identified XR validation");
            check(changeSystem(row),"Explicit XR row selection accepted");
            check(draft().resolution.equals(width+"x1080x60") && fixture.panel.hasUnappliedChanges()
                    && fixture.current.resolution.equals("3840x2160x30") && fixture.writes==0,
                    "Repair affects only user's draft, not saved state");
            check((boolean)invoke(fixture.panel,"draftSupported",new Class<?>[0]),
                    "Repaired XR single/multi/DoF choice is supported");
            if(row==1)check(draft().is3d!=threeD && draft().single==single,
                    "Resolution never supplies the 2D/3D bit or changes window policy");
        }
        for(int width:new int[]{1920,3840}) for(String saved:new String[]{"1920x1080x60","3840x1080x60"}) {
            freshXr(width,false,true,saved);
            check(changeSystem(1) && draft().resolution.equals(saved),
                    "Existing valid half/full XR choice is preserved independently of live width");
        }
        for(int failure=0;failure<5;failure++) {
            freshXr(3840,false,true,"3840x2160x30");
            if(failure==0)set(fixture.panel,"pendingCapabilities",fixture.output);
            if(failure==1)set(fixture.panel,"capabilities",DisplayModePanel.DisplayCapabilities.unavailable());
            if(failure==2)set(fixture.panel,"capabilities",xrCaps(3840,1080,false));
            if(failure==3)set(fixture.panel,"capabilities",xrCaps(3840,2160,true));
            if(failure==4)((DisplayModePanel.ModeState)field(fixture.panel,"actual")).readConfirmed=false;
            check(!changeSystem(1) && !draft().is3d && draft().resolution.equals("3840x2160x30")
                    && fixture.writes==0,"Incomplete display evidence cannot invent a repair");
        }
        for(boolean disconnect:new boolean[]{false,true}) {
            freshXr(3840,false,true,"3840x2160x30");check(changeSystem(1),"Select before hot-plug");
            fixture.output=disconnect?DisplayModePanel.DisplayCapabilities.unavailable():caps(3840,2160,30);
            invoke(fixture.panel,"applyDraft",new Class<?>[0]);
            check(fixture.writes==0 && fixture.transitions==0 && fixture.panel.isVisible()
                    && field(fixture.panel,"pendingModeApply")==null,
                    "A newly changed/disconnected output cannot receive the previous XR repair");
        }
        for(int change=0;change<3;change++) {
            freshXr(1920,false,true,"3840x2160x30");check(changeSystem(1),"Select before refresh");
            fixture.output=change==0?xrCaps(3840,1080,true):change==1?caps(1920,1080,60)
                    :DisplayModePanel.DisplayCapabilities.unavailable();
            invoke(fixture.panel,"refreshCapabilities",new Class<?>[]{DisplayModePanel.DisplayCapabilities.class},fixture.output);
            set(fixture.panel,"pendingCapabilitiesSince",SystemClock.uptimeMillis()-901);
            invoke(fixture.panel,"refreshCapabilities",new Class<?>[]{DisplayModePanel.DisplayCapabilities.class},fixture.output);
            check(draft().sameSettings(fixture.current) && field(fixture.panel,"draftResolutionSource")==null,
                    "Promoted topology change discards repair, even if the new sink supports that mode");
            invoke(fixture.panel,"applyDraft",new Class<?>[0]);
            check(fixture.writes==0 && fixture.transitions==0,"Discarded draft is not replayed on Apply");
        }
        freshXr(3840,false,true,"3840x2160x30");check(changeSystem(1),"Select before vendor rewrite");
        var updated=new DisplayModePanel.ModeState(0,false,true,"1920x1080x60",true);
        invoke(fixture.panel,"refreshFromSystem",new Class<?>[]{DisplayModePanel.ModeState.class},updated);
        check(field(fixture.panel,"draftResolutionSource")!=null,"Vendor rewrite cannot erase repair provenance");
        fixture.output=xrCaps(1920,1080,true);
        invoke(fixture.panel,"applyDraft",new Class<?>[0]);
        check(fixture.writes==0 && draft().sameSettings(updated),"Changed output still refuses after vendor rewrites saved resolution");
        freshXr(3840,false,true,"3840x2160x30");check(changeSystem(1),"Select before tab change");
        set(fixture.panel,"page",2);fixture.output=DisplayModePanel.DisplayCapabilities.unavailable();
        invoke(fixture.panel,"applyDraft",new Class<?>[0]);
        check(fixture.writes==0,"Changing tabs cannot bypass the repair source check");
        freshXr(3840,false,true,"3840x2160x30");check(changeSystem(1),"Select before close");
        fixture.panel.hide();check(field(fixture.panel,"draftResolutionSource")==null,"Hide releases repair snapshot");
        reopen();check(!fixture.panel.hasUnappliedChanges(),"Reopen never resurrects the old repair");
        for(boolean single:new boolean[]{false,true}) {
            freshXr(3840,true,single,"3840x2160x30");
            fixture.output=caps(3840,2160,30);reopen();
            check(changeSystem(2) && draft().resolution.equals("3840x2160x30")
                    && draft().single!=single,"HDMI 4K single/multi choices remain untouched");
            fixture.current=new DisplayModePanel.ModeState(0,false,single,"3840x2160x30",false);
            reopen();apply(true,"3840x2160x30",false);
            check(fixture.guides==1 && fixture.writes==0,"HDMI enable keeps native guide for either window mode");
        }
        freshXr(3840,false,true,"3840x1080x60");
        set(fixture.panel,"regular3dSetupRequested",true);
        check((boolean)invoke(fixture.panel,"isDirty",new Class<?>[0]),
                "No-op guard still honors explicit pending native setup flag");
        Display.Mode live=mode(1,3840,1080,60);
        Display.Mode[] input={live};
        var immutable=new DisplayModePanel.DisplayCapabilities(5,"Synthetic XR",live,input,true,true);
        input[0]=mode(2,3840,2160,30);
        check(immutable.supports(3840,1080,60) && !immutable.supports(3840,2160,30),
                "Capabilities copy source arrays; repair snapshots cannot mutate in place");
    }
    private void freshXr(int width,boolean threeD,boolean single,String resolution) {
        if(fixture!=null)fixture.panel.destroy();
        fixture=new Fixture();fixture.current=new DisplayModePanel.ModeState(0,threeD,single,resolution,true);
        fixture.output=xrCaps(width,1080,true);reopen();
    }

    private DisplayModePanel.DisplayCapabilities exampleHdmiModes() {
        Display.Mode hd = mode(1, 1920, 1080, 60);
        return noteOutput(true, hd, mode(2, 3840, 2160, 30), mode(3, 1920, 1080, 59.94f),
                mode(4, 1920, 1080, 59.94f), mode(5, 1280, 720, 60), mode(6, 1280, 720, 50));
    }

    private void checkCaptureShortcuts1016() throws Exception {
        check(SettingsSearch.search("Capture styles").stream().anyMatch(row -> row.title().equals(PodWidgetSetupLayout.CAPTURE_TITLE))
                && SettingsSearch.search("camera styles").stream().anyMatch(row -> row.title().equals(PodWidgetSetupLayout.CAPTURE_TITLE)),
                "Both capture settings share a searchable entry, found by its old name too");
        var activity = startActivitySync(new android.content.Intent(getTargetContext(), OpenSourceLicensesActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        Context scratch = new android.content.ContextWrapper(activity) {
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("fixture1016_" + name, mode);
            }
        };
        android.app.AlertDialog[] modal = {null};
        try {
            CameraStyle.set(scratch, CameraStyle.FULL);
            WidgetScreenshotSettings.saveStyle(scratch, WidgetScreenshotSettings.STYLE_ROUNDED);
            WidgetScreenshotSettings.save(scratch, false);
            main(() -> modal[0] = CaptureStylesDialog.show(scratch, false, null));
            waitForIdleSync();
            captureGestureDialog("capture-styles-1016", modal[0]);
            main(() -> {
                View root = modal[0].getWindow().getDecorView();
                ViewGroup shots = root.findViewWithTag("capture-styles-screenshot");
                ViewGroup camera = root.findViewWithTag("capture-styles-camera");
                check(shots.getChildCount() == 2 && camera.getChildCount() == 3, "Two independent sets of style choices");
                shots.getChildAt(1).performClick();
                camera.getChildAt(1).performClick();
                modal[0].onBackPressed();
                check(CameraStyle.get(scratch) == CameraStyle.FULL && WidgetScreenshotSettings.style(scratch) == 0,
                        "Back discards both style edits");
                modal[0] = CaptureStylesDialog.show(scratch, true, null);
                root = modal[0].getWindow().getDecorView();
                ((ViewGroup) root.findViewWithTag("capture-styles-camera")).getChildAt(2).performClick();
                WidgetScreenshotSettings.saveStyle(scratch, 1);
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            main(() -> {
                check(CameraStyle.get(scratch) == CameraStyle.POD && WidgetScreenshotSettings.style(scratch) == 1
                        && !WidgetScreenshotSettings.enabled(scratch), "Camera Done preserves current screenshot settings");
                modal[0] = CaptureStylesDialog.show(scratch, false, null);
                modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                check(CameraStyle.get(scratch) == CameraStyle.POD, "Reset is staged");
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            main(() -> {
                check(CameraStyle.get(scratch) == CameraStyle.FULL && WidgetScreenshotSettings.style(scratch) == 0,
                        "Reset and Done restore style defaults");
            });
            check(SettingsSearch.search("photo video style").stream().anyMatch(row ->
                    row.title().equals(CaptureStylesDialog.CAMERA_STYLE_TITLE))
                    && SettingsSearch.search("forget borescope").stream().anyMatch(row -> row.title().equals("USB Camera"))
                    && SettingsSearch.search("release usb").stream().anyMatch(row -> row.title().equals("USB Camera")),
                    "USB Camera style, access and diagnostics searchable");
            main(() -> {
                WidgetScreenshotSettings.saveStyle(scratch, WidgetScreenshotSettings.STYLE_ROUNDED);
                modal[0] = CaptureStylesDialog.showCamera(scratch, null);
            });
            waitForIdleSync();
            captureGestureDialog("camera-style-1207", modal[0]);
            main(() -> {
                View root = modal[0].getWindow().getDecorView();
                ViewGroup choices = root.findViewWithTag("capture-styles-camera");
                check(root.findViewWithTag("capture-styles-screenshot") == null && choices.getChildCount() == 3,
                        "Camera-only choices");
                choices.getChildAt(2).performClick();
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            main(() -> {
                check(CameraStyle.get(scratch) == CameraStyle.POD, "Camera-only saves shared style");
                modal[0] = CaptureStylesDialog.showCamera(scratch, null);
                modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                modal[0].onBackPressed();
                check(CameraStyle.get(scratch) == CameraStyle.POD
                        && WidgetScreenshotSettings.style(scratch) == WidgetScreenshotSettings.STYLE_ROUNDED,
                        "Cancel discards reset, screenshot choice unchanged");
                CameraStyle.set(scratch, CameraStyle.FULL);
                WidgetScreenshotSettings.saveStyle(scratch, 0);
            });
            PodSettingsPress press = new PodSettingsPress();
            float[] link = PodSettingsLayout.bounds(PodSettingsLayout.OPEN_CAPTURE);
            int linkAction = PodSettingsLayout.actionAt((link[0] + link[2]) / 2, (link[1] + link[3]) / 2);
            press.openCapture();
            check(linkAction == PodSettingsLayout.OPEN_CAPTURE && press.captureOpen(), "Pod Settings opens the styles page");
            for (int first : new int[]{PodWidgetSetupLayout.SHOTS_OFF, PodWidgetSetupLayout.CAMERA_FULL}) {
                for (int i = 0; i < 3; i++) {
                    float[] bounds = PodWidgetSetupLayout.bounds(first + i);
                    String label=(first==PodWidgetSetupLayout.SHOTS_OFF ? PodWidgetSetupLayout.SHOTS_LABELS : PodWidgetSetupLayout.CAMERA_LABELS)[i];
                    check(SafeBitmapText.get(activity).width(label,PodWidgetSetupLayout.CHOICE_TEXT_MIN,true)<=bounds[2]-bounds[0]-16f,
                            "Full label fits the selected Pod segment with edge padding");
                    check(PodWidgetSetupLayout.captureActionAt((bounds[0]+bounds[2])/2,(bounds[1]+bounds[3])/2) == first+i,
                            "Each painted Pod option has its own touch target");
                }
            }
            main(() -> {
                try {
                    var create = PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",Context.class,
                            String[].class,String.class,PodWidgetDeckActivity.DeckState.class);
                    create.setAccessible(true);
                    View deck = (View) create.invoke(null, activity, new String[0], "", PodWidgetDeckActivity.DeckState.empty());
                    var page = deck.getClass().getDeclaredMethod("setPage",int.class);
                    page.setAccessible(true);
                    page.invoke(deck,WidgetPages.POD_SETTINGS);
                    for(float[] hit : new float[][]{link}){
                        float x=(hit[0]+hit[2])/2, y=(hit[1]+hit[3])/2;
                        long at=android.os.SystemClock.uptimeMillis();
                        for(int action : new int[]{android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP}){
                            var touch=android.view.MotionEvent.obtain(at,at,action,x,y,0);
                            try{deck.dispatchTouchEvent(touch);}finally{touch.recycle();}
                        }
                    }
                    var state = deck.getClass().getDeclaredField("podSettingsPress");
                    state.setAccessible(true);
                    check(((PodSettingsPress)state.get(deck)).captureOpen(),"Pod taps open the actual styles page");
                    Bitmap frame = Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                    try (var out = new java.io.FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir(null),"pod-capture-styles-1016.png"))) {
                        deck.draw(new android.graphics.Canvas(frame));
                        check(frame.compress(Bitmap.CompressFormat.PNG,100,out), "Pod child preview");
                    } finally { frame.recycle(); }
                } catch (Exception e) { throw new AssertionError(e); }
            });
            press.leaveSetup();
            check(!press.captureOpen(), "Back returns to Pod Settings");
            check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.foundIn(SettingsSearch.search("capture styles")))
                    && !SettingsSearch.search("run a shortcut").isEmpty(), "Both settings searches find the new actions");
            check(java.util.Arrays.equals(WidgetScreenshotSettings.STYLE_LABELS, new String[]{"Round","With Pod frame"})
                    && java.util.Arrays.equals(CameraStyle.LABELS, new String[]{"Full camera view","Round","With Pod frame"})
                    && PodWidgetSetupLayout.SHOTS_LABELS[2].equals(PodWidgetSetupLayout.CAMERA_LABELS[2]),
                    "The same round and framed outputs use the same labels");
            String shortcut = LaunchTarget.shortcut("app.inairos.toolkit.test", "message1016", "Show test message").encode();
            check(ConnectAutomation.validTarget(shortcut)
                    && !ConnectAutomation.validTarget("activity:app.inairos.toolkit.test/HiddenActivity")
                    && !ConnectAutomation.validTarget(LaunchTarget.shortcut(BuildConfig.APPLICATION_ID,"id","self").encode())
                    && !ConnectAutomation.validLaunchList(List.of(shortcut, shortcut)), "Only distinct supported targets");
            var rule = ConnectAutomation.DEFAULT.withApp(shortcut).withAi3d(true);
            check(!rule.enableAi3d() && ConnectAutomation.save(scratch, ConnectAutomation.Trigger.MODE3D_START,rule)
                    && ConnectAutomation.load(scratch,ConnectAutomation.Trigger.MODE3D_START).app().equals(shortcut),
                    "Selected shortcut round-trips and has no window-only AI 3D action");
            CameraStyle.set(scratch,CameraStyle.POD);
            WidgetScreenshotSettings.saveStyle(scratch,1);
            var saved=SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(scratch)));
            check(saved.shortcutReview().contains("message1016"),"Restore review identifies the selected shortcut");
            SettingsBackup.resetPortable(scratch);
            check(ConnectAutomation.load(scratch,ConnectAutomation.Trigger.MODE3D_START).app().isEmpty(),
                    "Reset clears the selected automation target");
            SettingsBackup.restore(scratch,saved);
            check(ConnectAutomation.load(scratch,ConnectAutomation.Trigger.MODE3D_START).app().equals(shortcut)
                    && CameraStyle.get(scratch)==CameraStyle.POD && WidgetScreenshotSettings.style(scratch)==1,
                    "Restore preserves the shortcut identity and independent styles");
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            var host = new ConnectAppSequence.Host() {
                public boolean current() { return true; }
                public boolean extraAllowed() { return false; }
                public List<WindowCapacity.Slot> windows() { throw new AssertionError("Shortcut queried app windows"); }
                public String open(String pkg, boolean extra) { throw new AssertionError("Shortcut opened publisher"); }
                public boolean awaitWindow(String pkg) { throw new AssertionError("Shortcut waited for a window"); }
                public String runShortcut(LaunchTarget target) { calls.incrementAndGet(); return "accepted"; }
            };
            var outcome = ConnectAppSequence.run(List.of(shortcut), true, host);
            check(outcome.outcome() == AutomationResults.APPLIED && calls.get() == 1, "Submit a shortcut exactly once");
        } finally { main(() -> { if (modal[0] != null) modal[0].dismiss(); activity.finish(); }); }
    }

    private void checkGestureDialogs1015() throws Exception {
        var activity = startActivitySync(new android.content.Intent(getTargetContext(), OpenSourceLicensesActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        android.app.AlertDialog[] modal = {null};
        try {
            main(() -> {
                modal[0] = ReaderSettingsPanel.show(activity);
                var reset = modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
                check(reset != null && reset.isShown() && "Reset".contentEquals(reset.getText()),
                        "Reader offers a fixed Reset button");
                modal[0].dismiss();
            });
            var test = new InputSettingsDraft(new InputSettingsDraft(activity, ReaderSettings.STORE), ScrollSettings.STORE);
            ReaderSettings.setTurnMethod(test, ReaderGesture.PAGE_KEYS);
            ReaderSettings.setZoomStyle(test, ReaderGesture.ZOOM_ONE_STEP);
            ScrollSettings.save(test, 1.37f, false);
            main(() -> {
                modal[0] = ReaderSettingsPanel.show(test);
                modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                check(modal[0].getWindow().getDecorView()
                        .findViewWithTag("reader-turn-0").isSelected()
                        && ReaderSettings.turnMethod(test) == ReaderGesture.PAGE_KEYS, "Reader reset is a draft");
                modal[0].onBackPressed();
                check(!modal[0].isShowing() && ReaderSettings.zoomStyle(test) == ReaderGesture.ZOOM_ONE_STEP,
                        "Back discards Reader reset");
                modal[0] = ReaderSettingsPanel.show(test);
                modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            check(ReaderSettings.turnMethod(test) == ReaderGesture.DEFAULT_METHOD
                    && ReaderSettings.zoomStyle(test) == ReaderGesture.DEFAULT_ZOOM_STYLE, "Reader Done saves both defaults");
            main(() -> {
                modal[0] = ReaderSettingsPanel.show(test);
                modal[0].getWindow().getDecorView().findViewWithTag("reader-zoom-1").performClick();
                check(ReaderSettings.zoomStyle(test) == ReaderGesture.DEFAULT_ZOOM_STYLE, "Zoom change remains staged");
            });
            captureGestureDialog("reader-settings-1015", modal[0]);
            main(() -> {
                modal[0].dismiss();
                modal[0] = ScrollSettingsPanel.show(test);
                modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                check(modal[0].isShowing() && !ScrollSettings.natural(test)
                        && ScrollSettings.speed(test) == 1.37f, "Scroll reset is staged");
                long at = SystemClock.uptimeMillis();
                var outside = android.view.MotionEvent.obtain(at,at,android.view.MotionEvent.ACTION_OUTSIDE,-30,-30,0);
                try { modal[0].onTouchEvent(outside); } finally { outside.recycle(); }
                check(!modal[0].isShowing() && ScrollSettings.speed(test) == 1.37f, "Outside discards Scroll reset");
                modal[0] = ScrollSettingsPanel.show(test);
                modal[0].getWindow().getDecorView().findViewWithTag("scroll-natural").performClick();
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            check(ScrollSettings.speed(test) == 1.37f && ScrollSettings.natural(test),
                    "Saving direction preserves an earlier non-step speed");
            main(() -> {
                modal[0] = ScrollSettingsPanel.show(test);
                ((android.widget.SeekBar) modal[0].getWindow().getDecorView().findViewWithTag("scroll-speed")).setProgress(8);
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            check(ScrollSettings.speed(test) == ScrollSettingsPanel.valueFor(8), "Scroll Done saves the slider");
            main(() -> modal[0] = ScrollSettingsPanel.show(test));
            captureGestureDialog("scroll-settings-1015", modal[0]);
            main(() -> {
                modal[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                modal[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                BulkFixture list = new BulkFixture();
                list.rows().clear();
                list.rows().add(testWindow(4,41,"test.first"));
                list.rows().add(testWindow(5,42,"test.second"));
                check("App windows (2)".equals(invoke(list.panel,"appWindowsLinkLabel",new Class<?>[0])),
                        "Count includes the selected window");
                list.rows().add(testWindow(6,43,"test.third"));
                check("App windows (3)".equals(invoke(list.panel,"appWindowsLinkLabel",new Class<?>[0])),
                        "Count follows current windows");
            });
            waitForIdleSync();
            check(ScrollSettings.isDefault(test) && ReaderSettings.zoomStyle(test) == ReaderGesture.DEFAULT_ZOOM_STYLE,
                    "Scroll resets only its own store");
            for (String title : List.of("Reader settings","Scroll settings")) {
                check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals(title)
                        && row.foundIn(SettingsSearch.search(title + " reset"))), "Reset discoverable for " + title);
            }
            check(ShortcutActionChoices.detail(AppPreferences.ShortcutAction.TOGGLE_AI3D,0).contains("window's top edge"),
                    "Button assignment explains the native depth control");
        } finally { main(() -> { if (modal[0] != null) modal[0].dismiss(); activity.finish(); }); }
    }

    private void captureGestureDialog(String name, android.app.AlertDialog modal) throws Exception {
        captureWindow(name, modal.getWindow());
    }

    private void captureWindow(String name, android.view.Window window) throws Exception {
        View decor = window.getDecorView();
        waitFor(() -> decor.isShown() && decor.hasWindowFocus() && decor.getWidth() > 0, "Dialog is visible");
        CountDownLatch frame = new CountDownLatch(1);
        main(() -> {
            decor.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);
            decor.invalidate();
        });
        check(frame.await(4,TimeUnit.SECONDS), "Dialog frame submitted");
        Bitmap image = Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);
        try {
            CountDownLatch copied = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicInteger status = new java.util.concurrent.atomic.AtomicInteger(-1);
            main(() -> android.view.PixelCopy.request(window,image,result -> {
                status.set(result);
                copied.countDown();
            },decor.getHandler()));
            check(copied.await(4,TimeUnit.SECONDS) && status.get() == android.view.PixelCopy.SUCCESS,
                    "Read the dialog window itself");
            try (var out = new java.io.FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir(null),
                    name + ".png"))) {
                check(image.compress(Bitmap.CompressFormat.PNG,100,out), "Save the dialog preview");
            }
        } finally { image.recycle(); }
    }

    private void checkDrawerOrder1020() throws Exception {
        var context = getTargetContext();
        var drawer = ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.APP_DRAWER);
        var app = drawer.withApp("com.android.settings");
        var shortcut = drawer.withApp(LaunchTarget.shortcut("com.android.settings", "example", "Example").encode());
        String tag = "automation-connect-drawer-note";
        for (var trigger : ConnectAutomation.Trigger.values()) {
            var page = startActivitySync(new android.content.Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                var root = page.getWindow().getDecorView();
                main(() -> {
                    invoke(page, "openTriggerEditor", new Class<?>[]{ConnectAutomation.Trigger.class}, trigger);
                    root.findViewWithTag("automation-edit-single").performClick();
                    java.util.function.Consumer<ConnectAutomation.Rule> edit = rule ->
                            invoke(page, "editConnect", new Class<?>[]{ConnectAutomation.Rule.class}, rule);
                    edit.accept(app);
                    android.widget.TextView note = root.findViewWithTag(tag);
                    check(note != null && note.getText().toString().replace('\u00a0', ' ').contains("in front of the app"),
                            "Single-window explains that App Drawer appears in front");
                    android.widget.CheckBox skip = root.findViewWithTag("automation-connect-skip");
                    boolean previous = skip.isChecked();
                    skip.performClick();
                    var draft = (ConnectAutomation.Rule) invoke(page, "currentConnect", new Class<?>[0]);
                    check(draft.skipDrawerWhenOpen() != previous && root.findViewWithTag(tag) != null,
                            "The independent Drawer skip still edits the draft");
                    edit.accept(shortcut);
                    note = root.findViewWithTag(tag);
                    check(note != null && note.getText().toString().startsWith("If the shortcut opens a window"),
                            "Background shortcuts get conditional wording");
                    edit.accept(app.withOpen(ConnectAutomation.WINDOW_CONTROLS));
                    check(root.findViewWithTag(tag) == null, "Window Controls has no drawer note");
                    edit.accept(app.withOpen(ConnectAutomation.NOTHING));
                    check(root.findViewWithTag(tag) == null, "Leave unchanged has no drawer note");
                    edit.accept(drawer);
                    check(root.findViewWithTag(tag) == null, "A standalone drawer needs no launch-order note");
                    root.findViewWithTag("automation-edit-multi").performClick();
                    edit.accept(app);
                    check(root.findViewWithTag(tag) == null, "Multi-window has no Single-window note");
                    root.findViewWithTag("automation-edit-single").performClick();
                    edit.accept(app);
                });
                if (trigger == ConnectAutomation.Trigger.CONNECT) {
                    waitFor(() -> root.findViewWithTag(tag).getHeight() > 0, "Explanatory note laid out");
                    main(() -> {
                        View note = root.findViewWithTag(tag);
                        note.requestRectangleOnScreen(new android.graphics.Rect(0, 0, note.getWidth(),
                                note.getHeight() + PodUi.dp(page, 48)), true);
                    });
                    captureWindow("drawer-order-1020-" + context.getResources().getDisplayMetrics().widthPixels,
                            page.getWindow());
                }
            } finally { main(page::finish); }
            var matches = SettingsSearch.search("then show app drawer");
            check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals(trigger.title)
                    && row.foundIn(matches)), "Both settings searches find this trigger by the drawer action");
        }
    }

    private void checkDisplayActions1014() throws Exception {
        check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("Window controls")
                && row.foundIn(SettingsSearch.search("supported resolutions"))), "Keep the previous search phrase");
        check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("When 3D display mode starts")
                && row.foundIn(SettingsSearch.search("enable AI 3D after the app opens"))), "Find the 3D-start option");
        check(HdmiModes.liveTiming(mode(1,1920,1080,59.94f)).equals("1920 x 1080 @ 59.94 Hz")
                && HdmiModes.liveTiming(null).equals("No active signal"), "Read actual timing or unknown");
        String app = "com.google.android.deskclock";
        var chosen = ConnectAutomation.DEFAULT.withApp(app);
        var enabled = chosen.withAi3d(true);
        check(!chosen.enableAi3d() && enabled.withWait(2).enableAi3d()
                && !enabled.withApp("test.other").enableAi3d() && !enabled.withApp("").enableAi3d()
                && !chosen.withApp("com.android.settings").withAi3d(true).enableAi3d(), "Scope AI 3D to the chosen app");
        var old = new WindowCapacity.Slot(5, 9, "test.other");
        var fresh = new WindowCapacity.Slot(5, 10, app);
        var before = List.of(old);
        check(AutomationAi3d.openedWindow(before, List.of(fresh), app).equals(fresh)
                && AutomationAi3d.openedWindow(List.of(fresh), List.of(fresh), app) == null
                && AutomationAi3d.openedWindow(before, List.of(new WindowCapacity.Slot(5,9,app)), app) == null
                && AutomationAi3d.openedWindow(before, List.of(fresh,new WindowCapacity.Slot(7,11,app)), app) == null
                && AutomationAi3d.openedWindow(null, List.of(fresh), app) == null
                && !AutomationAi3d.fullscreenAllows(fresh, 7) && !AutomationAi3d.fullscreenAllows(fresh,-2),
                "Only a new unambiguous task can receive AI 3D");
        var c = getTargetContext();
        var start = ConnectAutomation.Trigger.MODE3D_START;
        var activity = startActivitySync(new android.content.Intent(c, PerAppAutomationsActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            main(() -> {
                invoke(activity, "openTriggerEditor", new Class<?>[]{ConnectAutomation.Trigger.class}, start);
                invoke(activity,"editConnect",new Class<?>[]{ConnectAutomation.Rule.class}, chosen);
                var root = activity.getWindow().getDecorView();
                android.widget.CheckBox box = root.findViewWithTag("automation-3d-start-enable-ai3d");
                check(box != null, "3D-start app has the checkbox");
                check(!box.isChecked(), "AI 3D starts unchecked");
                box.performClick();
                check(((ConnectAutomation.Rule) invoke(activity,"currentConnect",new Class<?>[0])).enableAi3d()
                        == box.isChecked(), "The checkbox updates the selected tab draft");
            });
            View decor = activity.getWindow().getDecorView();
            waitFor(() -> decor.hasWindowFocus() && decor.isShown() && decor.getWidth() == 810,
                    "3D-start editor visible on the portrait display");
            CountDownLatch frame = new CountDownLatch(1);
            main(() -> {
                decor.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);
                decor.invalidate();
            });
            check(frame.await(4, TimeUnit.SECONDS), "3D-start editor frame submitted");
            Bitmap preview = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
            CountDownLatch copied = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicInteger status = new java.util.concurrent.atomic.AtomicInteger(-1);
            main(() -> android.view.PixelCopy.request(activity.getWindow(), preview, result -> {
                status.set(result);
                copied.countDown();
            }, decor.getHandler()));
            check(copied.await(4,TimeUnit.SECONDS) && status.get() == android.view.PixelCopy.SUCCESS,
                    "Capture the submitted app-window frame");
            try (var out = new java.io.FileOutputStream(new java.io.File(c.getExternalFilesDir(null),
                    "ai3d-start-1014.png"))) {
                check(preview.compress(Bitmap.CompressFormat.PNG,100,out), "Save the 3D-start editor");
            } finally { preview.recycle(); }
        } finally { main(activity::finish); }
        var endEditor = startActivitySync(new android.content.Intent(c, PerAppAutomationsActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            main(() -> {
                invoke(endEditor,"openTriggerEditor",new Class<?>[]{ConnectAutomation.Trigger.class}, ConnectAutomation.Trigger.MODE3D_END);
                invoke(endEditor,"editConnect",new Class<?>[]{ConnectAutomation.Rule.class}, chosen);
                check(endEditor.getWindow().getDecorView().findViewWithTag("automation-3d-start-enable-ai3d") == null,
                        "3D-end has no AI 3D checkbox");
            });
        } finally { main(endEditor::finish); }
    }

    static void checkAi3dBackup1014(android.content.Context c) throws Exception {
        String app = "test.reader";
        var chosen = ConnectAutomation.DEFAULT.withApp(app);
        var enabled = chosen.withAi3d(true);
        var original = SettingsBackup.capture(c);
        var start = ConnectAutomation.Trigger.MODE3D_START;
        var end = ConnectAutomation.Trigger.MODE3D_END;
        try {
            var both = new ConnectAutomation.Modes(enabled, chosen);
            check(ConnectAutomation.save(c,start,both) && !ConnectAutomation.save(c,end,both),
                    "Only a 3D-start rule can save the option");
            var captured = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(c)));
            SettingsBackup.resetPortable(c);
            var older = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(c)));
            check(!ConnectAutomation.modes(c,start).single().enableAi3d(), "Portable reset clears AI 3D");
            SettingsBackup.restore(c,captured);
            check(ConnectAutomation.modes(c,start).single().enableAi3d()
                    && !ConnectAutomation.modes(c,start).multi().enableAi3d(), "Restore the two tabs independently");
            check(ConnectAutomation.save(c,end,new ConnectAutomation.Modes(chosen,chosen)), "Seed the end rule");
            SettingsBackup.restore(c,older);
            check(!ConnectAutomation.modes(c,start).single().enableAi3d()
                    && !ConnectAutomation.modes(c,start).multi().enableAi3d(), "Missing old keys restore to off");
        } finally { SettingsBackup.restore(c,original); }
    }

    private static DisplayModePanel.DisplayCapabilities glkvm(String name) {
        var hd = mode(1,1920,1080,60);
        return new DisplayModePanel.DisplayCapabilities(5, name, hd, new Display.Mode[]{
                mode(2,1920,1080,24), mode(3,1920,1080,25), mode(4,1920,1080,30), mode(5,1920,1080,50),
                hd, mode(6,1280,720,60), mode(7,640,480,60)}, false,true,false,true);
    }

    @SuppressWarnings("unchecked")
    private List<HdmiModes.Line> visibleTimings() {
        return (List<HdmiModes.Line>)invoke(fixture.panel, "resolutionLines", new Class<?>[0]);
    }

    private static DisplayModePanel.DisplayCapabilities wiredGlasses(Display.Mode active, Display.Mode... modes) {
        return new DisplayModePanel.DisplayCapabilities(5, "XREAL One Pro", active, modes, true, true, true, true);
    }

    private static DisplayModePanel.DisplayCapabilities xrealOnePro() {
        var active = mode(292, 1920, 1080, 90);
        return wiredGlasses(active, active, mode(293, 1920, 1080, 120.00001f), mode(294, 1920, 1080, 60.000004f));
    }

    private void checkWindowTabs() {
        fixture = new Fixture() {
            @Override public List<DisplayModePanel.WindowTarget> getAppWindows() {
                return List.of(testWindow(6, 42, "example.reader"));
            }
        };
        fixture.output = xrealOnePro();
        fixture.target = new int[]{10, 810, 1080};
        reopen();
        tabPointer(0, true);
        tabPointer(2, false);
        checkTabFrame(0, 2, "display-hover");
        tabPointer(1, true);
        checkTabFrame(1, 1, null);
        fixture.panel.navigate(RawPodInputController.MENU_RIGHT);
        checkTabFrame(2, 2, "hidden-focus");
        fixture.panel.navigate(RawPodInputController.MENU_LEFT);
        checkTabFrame(1, 1, "window-focus");
        fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        checkTabFrame(1, -1, null);
        fixture.panel.hide();
        fixture = new Fixture();
        fixture.target = new int[]{10, 810, 1080};
        reopen();
        tabPointer(0, true);
        tabPointer(1, true);
        checkTabFrame(0, -1, "disabled-window");
        fixture.panel.hide();
    }

    private void tabPointer(int index, boolean click) {
        float scale = PopupSizing.controls(810, 1080);
        float x = 405 + (index - 1) * 230 * scale;
        float y = (1080 - PopupControlLayout.MAX_CARD_HEIGHT * scale) / 2
                + (PopupControlLayout.TABS_TOP + PopupControlLayout.TABS_BOTTOM) * scale / 2;
        fixture.panel.handlePointer(x, y, click);
    }

    private void checkTabFrame(int selected, int outlined, String preview) {
        Bitmap frame = Bitmap.createBitmap(810, 1080, Bitmap.Config.ARGB_8888);
        try {
            android.graphics.Canvas canvas = new android.graphics.Canvas(frame);
            ToolkitStarfield backdrop = new ToolkitStarfield(getTargetContext());
            backdrop.setBounds(0, 0, 810, 1080);
            backdrop.draw(canvas);
            fixture.panel.drawNativePointerPanel(canvas, 810, 1080);
            float scale = PopupSizing.controls(810, 1080);
            float top = (1080 - PopupControlLayout.MAX_CARD_HEIGHT * scale) / 2;
            for (int index = 0; index < 3; index++) {
                int x = Math.round(405 + (index - 1) * 230 * scale);
                int underlineY = Math.round(top + (PopupControlLayout.TABS_BOTTOM - 14) * scale);
                boolean underlined = tabInk(frame, x, underlineY, Color.rgb(101,230,255));
                check(underlined == (index == selected), "Cyan underline identifies only the open tab");
                check(!tabInk(frame, x + Math.round(54 * scale), underlineY, Color.rgb(101,230,255)),
                        "Underline stays short and centered");
                int fill = frame.getPixel(x + Math.round(76 * scale), Math.round(top + 244 * scale));
                if (index == selected) check(Color.blue(fill) > Color.red(fill) + 24,
                        "Active tab has a muted blue fill");
                boolean ring = tabInk(frame, x, Math.round(top + (PopupControlLayout.TABS_TOP + 6) * scale),
                        Color.rgb(145,196,242));
                check(ring == (index == outlined), "Outline identifies only the pointed or D-pad focused tab: "
                        + index + " expected " + outlined);
            }
            if (preview != null) {
                var file = new java.io.File(getTargetContext().getExternalFilesDir(null), "tabs-1025-" + preview + ".png");
                try (var out = new java.io.FileOutputStream(file)) {
                    check(frame.compress(Bitmap.CompressFormat.PNG, 100, out), "Write tab preview");
                } catch (java.io.IOException failed) { throw new AssertionError(failed); }
            }
        } finally { frame.recycle(); }
    }

    private boolean tabInk(Bitmap frame, int x, int y, int color) {
        for (int row = y - 2; row <= y + 2; row++) {
            int pixel = frame.getPixel(x, row);
            if (Math.abs(Color.red(pixel) - Color.red(color)) < 12
                    && Math.abs(Color.green(pixel) - Color.green(color)) < 12
                    && Math.abs(Color.blue(pixel) - Color.blue(color)) < 12) return true;
        }
        return false;
    }

    private void checkDetectedXr() {
        fixture = new Fixture();
        fixture.current = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", true);
        var active = mode(1, 1920, 1080, 60);
        fixture.output = wiredGlasses(active, active);
        fixture.target = new int[]{10, 810, 1080};
        reopen();
        float scale = PopupSizing.controls(810, 1080);
        float left = (810 - 760 * scale) / 2, top = (1080 - PopupControlLayout.MAX_CARD_HEIGHT * scale) / 2;
        fixture.panel.handlePointer(left + 100 * scale, top + PopupControlLayout.STATUS_CENTER * scale, true);
        check(!fixture.panel.resolutionPopupVisible(), "Display name stays informational");
        fixture.panel.handlePointer(left + 650 * scale, top + PopupControlLayout.STATUS_CENTER * scale, true);
        check(fixture.panel.resolutionPopupVisible(), "Strip link opens for wired XR glasses");
        check(visibleTimings().equals(List.of(new HdmiModes.Line("1920 x 1080", "60 Hz"))),
                "Only the single reported XR mode is listed");
        fixture.panel.closeResolutionPopup();
        fixture.panel.navigate(RawPodInputController.MENU_UP);
        check((boolean)field(fixture.panel, "closeFocused"), "Up from the strip reaches the title");
        fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        check((int)field(fixture.panel, "focus") == 6, "Down from the title returns to the strip");
        fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        check((boolean)field(fixture.panel, "inputToggleFocused"), "Input control follows the strip");
        fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        check((int)field(fixture.panel, "focus") == 1
                && !(boolean)invoke(fixture.panel, "usesHdmiOutputControls", new Class<?>[0]),
                "Tracking mode remains the first XR control");

        fixture.output = xrealOnePro();
        reopen();
        fixture.panel.handlePointer(left + 650 * scale, top + 308 * scale, true);
        check(!fixture.panel.resolutionPopupVisible(), "Former heading is inert");
        fixture.panel.handlePointer(left + 650 * scale, top + PopupControlLayout.STATUS_CENTER * scale, true);
        check(fixture.panel.resolutionPopupVisible() && fixture.output.liveModeLabel().equals("1920 x 1080 @ 90 Hz")
                && visibleTimings().equals(List.of(new HdmiModes.Line("1920 x 1080", "60 Hz / 90 Hz / 120 Hz"))),
                "Pointer opens real XREAL timings with the measured active rate");
        fixture.panel.displayTopologyChanged();
        check(visibleTimings().isEmpty(), "Hide old XR timings during renegotiation");
        var wide = mode(2, 3840, 1080, 60);
        var stereo = wiredGlasses(wide, wide, active);
        refreshNoteOutput(stereo);
        set(fixture.panel, "pendingCapabilitiesSince", SystemClock.uptimeMillis() - 1000);
        refreshNoteOutput(stereo);
        check(fixture.panel.resolutionPopupVisible() && visibleTimings().size() == 2
                && visibleTimings().get(0).equals(new HdmiModes.Line("3840 x 1080", "60 Hz")),
                "List updates when glasses actually report a stereo timing");
        var replacementMode = mode(1, 2560, 1440, 72);
        var replacement = new DisplayModePanel.DisplayCapabilities(7, "Another headset", replacementMode,
                new Display.Mode[]{replacementMode}, true, true, true, true);
        fixture.panel.displayTopologyChanged();
        refreshNoteOutput(replacement);
        check(visibleTimings().isEmpty(), "Hide the old list when swapping glasses");
        set(fixture.panel, "pendingCapabilitiesSince", SystemClock.uptimeMillis() - 1000);
        refreshNoteOutput(replacement);
        check(visibleTimings().equals(List.of(new HdmiModes.Line("2560 x 1440", "72 Hz"))),
                "A different pair shows only its own reported modes");
        check(fixture.writes == 0 && fixture.transitions == 0, "Reading XR timings never changes display settings");
    }

    /** Detected resolutions: the name on its band, and the 3840 x 1080 note for XR glasses that don't list it. */
    private void checkNameBandAndNote() {
        fixture = new Fixture();
        fixture.current = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", true);
        fixture.target = new int[]{10, 810, 1080};
        var hd = mode(1, 1920, 1080, 60);
        var tall = mode(3, 1920, 1200, 60);
        resolutions(xrealOnePro(), 1, true, "Glasses that list only 1920 x 1080");
        resolutions(wiredGlasses(hd, hd, tall), 2, true, "Glasses without any extra-wide size");
        resolutions(wiredGlasses(hd, hd, mode(2, 3840, 1080, 60)), 2, false, "Glasses that list 3840 x 1080");
        resolutions(wiredGlasses(hd, hd, mode(2, 3840, 1200, 60)), 2, false, "Glasses with a taller Full SBS size");
        resolutions(glkvm("Living room TV"), 3, false, "An HDMI display");
        resolutions(glkvm("Conference room HDMI matrix and distribution monitor with a long name"), 3, false, "A long HDMI name");
        check(fixture.panel.measureTextWidth("Try turning on Full SBS 3D or 32:9 ultrawide in your glasses.", 16.5f, false) <= 606f,
                "The note fits on one line at its full size");
        check(fixture.writes == 0 && fixture.transitions == 0, "Looking at the list changes no display setting");
    }

    private void resolutions(DisplayModePanel.DisplayCapabilities output, int rows, boolean note, String what) {
        fixture.output = output;
        reopen();
        float scale = PopupSizing.controls(810, 1080);
        float left = (810 - 760 * scale) / 2, top = (1080 - PopupControlLayout.MAX_CARD_HEIGHT * scale) / 2;
        fixture.panel.handlePointer(left + 650 * scale, top + PopupControlLayout.STATUS_CENTER * scale, true);
        check(fixture.panel.resolutionPopupVisible() && visibleTimings().size() == rows, what + ": the list opens with " + visibleTimings().size() + " rows");
        float height = 158 + rows * 58 + (note ? 76 : 0) + 20, panelTop = Math.round((PopupControlLayout.SYSTEM_CARD_HEIGHT - height) / 2f);
        Bitmap frame = Bitmap.createBitmap(810, 1080, Bitmap.Config.ARGB_8888);
        fixture.panel.drawNativePointerPanel(new android.graphics.Canvas(frame), 810, 1080);
        // Near the panel's left border there is no text: the band is clearly lighter there than the panel above and below it.
        int x = Math.round(left + 42 * scale), band = light(frame, x, top + (panelTop + 90) * scale),
                above = light(frame, x, top + (panelTop + 60) * scale), below = light(frame, x, top + (panelTop + 122) * scale);
        check(band >= above + 24 && band >= below + 24, what + ": the name sits on its colored band, " + above + " " + band + " " + below);
        int strip = frame.getPixel(Math.round(left + 59.5f * scale), Math.round(top + (panelTop + height - 20 - 35) * scale));
        boolean blue = Color.blue(strip) > 190 && Color.red(strip) < 150;
        check(blue == note, what + (note ? " get the note under the list" : " gets no note") + ": " + Integer.toHexString(strip));
        int bright = 0, end = Math.round(top + (PopupControlLayout.SYSTEM_CARD_HEIGHT
                + (float) invoke(fixture.panel, "systemOffset", new Class<?>[0]) - 4) * scale);
        for (int y = Math.round(top + (panelTop + height + 30) * scale); y < end; y++)
            for (int px = Math.round(left + 20 * scale); px < left + 740 * scale; px += 2) if (Color.blue(frame.getPixel(px, y)) > 130) bright++;
        check(bright == 0, what + ": everything behind the list is dimmed, " + bright + " bright points");
        frame.recycle();
        fixture.panel.handlePointer(left + 380 * scale, top + (panelTop + height - 6) * scale, true);
        check(fixture.panel.resolutionPopupVisible(), what + ": a tap on the popup's last part stays in it");
        fixture.panel.handlePointer(left + 380 * scale, top + (panelTop + height + 12) * scale, true);
        check(!fixture.panel.resolutionPopupVisible(), what + ": a tap under it closes it");
        fixture.panel.handlePointer(left + 650 * scale, top + PopupControlLayout.STATUS_CENTER * scale, true);
        fixture.panel.handlePointer(left + 677 * scale, top + (panelTop + 40) * scale, true);
        check(!fixture.panel.resolutionPopupVisible(), what + ": so does its X");
    }

    private static int light(Bitmap frame, int x, float y) {
        int pixel = frame.getPixel(x, Math.round(y));
        return Color.red(pixel) + Color.green(pixel) + Color.blue(pixel);
    }

    private void checkDetected1018() {
        fixture = new Fixture();
        fixture.output = glkvm("GLKVM");
        fixture.current = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", false);
        fixture.target = new int[]{10, 810, 1080};
        reopen();
        var lines = visibleTimings();
        check(lines.size() == 3, "Five GLKVM refresh rates fit on one 1080p row");
        check(lines.get(0).resolution().equals("1920 x 1080")
                && lines.get(0).rates().equals("24 Hz / 25 Hz / 30 Hz / 50 Hz / 60 Hz")
                && lines.get(2).resolution().equals("640 x 480"), "External modes match the GLKVM");
        check(fixture.output.liveModeLabel().equals("1920 x 1080 @ 60 Hz"), "Shared GLKVM strip");
        Display.Mode[] many = new Display.Mode[16];
        for (int i = 0; i < many.length; i++) many[i] = mode(i + 1,1920,1080,24 + i);
        var wrapped = HdmiModes.lines(many, many[0], fixture.panel);
        check(wrapped.size() > 1, "Long refresh lists wrap");
        for (var row : wrapped)
            check(row.resolution().equals("1920 x 1080") && fixture.panel.measureTextWidth(row.rates(),
                    HdmiResolutionPopup.RATES_SIZE,false) <= HdmiResolutionPopup.ratesWidth(false), "Wrapped rows retain their label and fit");
        int cy = Math.round((PopupControlLayout.SYSTEM_CARD_HEIGHT - (158 + 3 * 58 + 20)) / 2f) + 40;
        check(HdmiResolutionPopup.hit(677,cy,3,false) == HdmiResolutionPopup.CLOSE
                && HdmiResolutionPopup.hit(620,cy,3,false) == HdmiResolutionPopup.NONE, "Only the icon area activates Close");
    }

    private void checkSupportedResolutions() {
        fixture = new Fixture();
        fixture.output = exampleHdmiModes();
        fixture.current = new DisplayModePanel.ModeState(0, false, true, "1920x1080x60", false);
        fixture.target = new int[]{10, 810, 1080};
        reopen();
        float scale = PopupSizing.controls(810, 1080);
        float left = (810 - 760 * scale) / 2, top = (1080 - PopupControlLayout.MAX_CARD_HEIGHT * scale) / 2;
        fixture.panel.handlePointer(left + 650 * scale, top + PopupControlLayout.STATUS_CENTER * scale, true);
        check((int)field(fixture.panel, "focus") == 6, "HDMI strip link accepts a pointer click");
        check(fixture.panel.resolutionPopupVisible(), "Pointer opens the list");
        var lines = visibleTimings();
        check(lines.size() == 3 && lines.get(1).resolution().equals("1920 x 1080")
                && lines.get(1).rates().equals("59.94 Hz / 60 Hz"),
                "Group duplicate and fractional rates and include the omitted active timing");
        boolean[] valid = {false};
        NativePopupSurface surface = new NativePopupSurface(getTargetContext(), NativePopupHost.guardContent(
                new NativePopupSurface.Content() {
                    public void draw(android.graphics.Canvas c, int w, int h) {}
                    public boolean handlesBack() { return fixture.panel.resolutionPopupVisible(); }
                    public void back() { fixture.panel.closeResolutionPopup(); }
                }, () -> true, () -> valid[0]), () -> {});
        try {
            var back = new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK);
            check(surface.dispatchKeyEvent(back) && fixture.panel.resolutionPopupVisible(), "Unverified Back consumed");
            valid[0] = true;
            check(surface.dispatchKeyEvent(back), "Verified Android Back consumed");
        } finally { surface.closeSurface(); }
        check(!fixture.panel.resolutionPopupVisible() && (int)field(fixture.panel, "focus") == 6, "Restore link focus");
        fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        check((boolean)field(fixture.panel, "inputToggleFocused"), "Down from the link reaches the D-pad setting");
        fixture.panel.navigate(RawPodInputController.MENU_UP);
        fixture.panel.select();
        check(fixture.panel.resolutionPopupVisible(), "D-pad returns to and opens the link");
        fixture.panel.handlePointer(left + 55 * scale, top + 44 * scale, true);
        check(!fixture.panel.resolutionPopupVisible() && fixture.panel.isVisible(), "Outside closes only the list");
        fixture.panel.select();
        fixture.panel.displayTopologyChanged();
        check((boolean)invoke(fixture.panel, "resolutionListChecking", new Class<?>[0])
                && ((List<?>)invoke(fixture.panel, "resolutionLines", new Class<?>[0])).isEmpty(),
                "Hide stale modes throughout a connection change");
        Display.Mode[] many = new Display.Mode[12];
        for (int i = 0; i < many.length; i++) many[i] = mode(i + 1, 1920 + 16 * i, 1080, 60);
        var expanded = noteOutput(true, many[0], many);
        refreshNoteOutput(expanded);
        set(fixture.panel, "pendingCapabilitiesSince", SystemClock.uptimeMillis() - 1000);
        refreshNoteOutput(expanded);
        for (int i = 0; i < 20; i++) fixture.panel.navigate(RawPodInputController.MENU_DOWN);
        check((int)field(fixture.panel, "resolutionOffset") == many.length - HdmiResolutionPopup.VISIBLE_ROWS,
                "Long list reaches its final item and stops");
        fixture.panel.navigate(RawPodInputController.MENU_UP);
        check((int)field(fixture.panel, "resolutionOffset") == many.length - HdmiResolutionPopup.VISIBLE_ROWS - 1,
                "List scrolls back");
        var wireless = noteOutput(false, many[0], many);
        refreshNoteOutput(wireless);
        set(fixture.panel, "pendingCapabilitiesSince", SystemClock.uptimeMillis() - 1000);
        refreshNoteOutput(wireless);
        check(!fixture.panel.resolutionPopupVisible() && !(boolean)invoke(fixture.panel, "hasResolutionLink",
                new Class<?>[0]), "Leave the wired mode list when a wireless display replaces it");
        check(fixture.writes == 0 && fixture.transitions == 0, "List navigation is read-only");
    }

    private void checkCompanions() throws Exception {
        String owner = "test.trigger";
        List<String> apps = List.of("test.alpha", "test.beta", "test.gamma", "test.delta", "test.epsilon");
        var rule = PerAppAutomationSettings.DEFAULT.withCompanions(apps);
        check(rule.configuredIn(PerAppAutomationSettings.MULTI) && !rule.configuredIn(PerAppAutomationSettings.SINGLE)
                && rule.withFan(0).withoutUnusedWaits().companions().equals(apps), "Companion-only Multi-window rule");
        check(PerAppAutomationSettings.adaptForApp(rule, apps.get(0), BuildConfig.APPLICATION_ID)
                .companions().equals(apps.subList(1,5)), "Copying a rule removes the new trigger from its list");
        check(!CompanionApps.valid(owner, List.of(owner)) && !CompanionApps.valid(owner, List.of("test.a","test.a"))
                && !CompanionApps.valid(owner, List.of(BuildConfig.APPLICATION_ID))
                && !CompanionApps.valid(owner, List.of("bad/name")) && !CompanionApps.valid(owner,
                List.of("test.a","test.b","test.c","test.d","test.e","test.f")), "Validate self, format, duplicates and limit");
        var rows = CompanionApps.encode(java.util.Map.of(owner, apps));
        check(CompanionApps.decode(rows).get(owner).equals(apps), "Helper and portable format preserve order");
        var encoded = rows.iterator().next();
        try { CompanionApps.decode(List.of(encoded, encoded)); throw new AssertionError("Duplicate owner accepted"); }
        catch (IllegalArgumentException expected) { }
        var origins = new CompanionApps.Origins();
        var slot = new WindowCapacity.Slot(9, 101, apps.get(0));
        check(origins.reserve(slot.pkg(), 0) && !origins.reserve(slot.pkg(), 1), "No duplicate pending send");
        origins.observe(List.of(slot), 100);
        origins.observe(List.of(), 101);
        check(origins.generated(new WindowCapacity.Slot(10, slot.task(), slot.pkg()), 102),
                "A temporary absence or moved generated task cannot chain");
        check(!origins.generated(new WindowCapacity.Slot(10, 102, slot.pkg()), 103), "An independently reopened window can trigger");
        origins.clear();
        origins.reserve(slot.pkg(), 104);
        check(origins.generated(slot, 105), "A fast task callback before worker readback suppresses the chain");
        origins.clear();
        origins.reserve(slot.pkg(), 106);
        check(!origins.generated(slot, 20_000), "An unconfirmed send expires before a later independent launch");
        var seen = new java.util.ArrayList<String>();
        boolean[] stereo = {true};
        var host = new ConnectAppSequence.Host() {
            public boolean current() { return true; }
            public boolean extraAllowed() { return !stereo[0]; }
            public List<WindowCapacity.Slot> windows() { return List.of(slot); }
            public String open(String pkg, boolean extra) {
                check(extra, "Even the first companion needs confirmed 2D");
                seen.add(pkg); return "accepted";
            }
            public boolean awaitWindow(String pkg) { stereo[0] = true; return true; }
        };
        check(ConnectAppSequence.run(apps,true,true,host).opened() == 0 && seen.isEmpty(), "3D starts no companion");
        stereo[0] = false;
        check(ConnectAppSequence.run(apps,true,true,host).opened() == 1 && seen.equals(List.of(apps.get(1))),
                "Skip open apps and stop immediately when the scene changes");
    }

    private void checkXrAxes() {
        for (int dof : new int[]{0, 3}) for (boolean stereo : new boolean[]{false, true})
            for (boolean single : new boolean[]{false, true}) {
                freshXr(1920, stereo, single, "1920x1080x60");
                for (int row = 0; row < 3; row++) {
                    var before = fixture.current.copy();
                    before.dof = dof;
                    set(fixture.panel, "actual", before);
                    set(fixture.panel, "draft", before.copy());
                    check(changeSystem(row), "XR choice accepted");
                    var after = draft();
                    check(after.dof == (row == 0 ? 3 - dof : dof) && after.is3d == (row == 1 ? !stereo : stereo)
                            && after.single == (row == 2 ? !single : single), "XR row preserves the other two choices");
                    boolean trackingOnly = DisplayModePanel.isDofOnlyChange(before, after);
                    String cmd = DisplayModePanel.displaySettingsCommand(after, trackingOnly);
                    check(trackingOnly == (row == 0) && cmd.contains(InairSettings.DOF + " " + after.dof)
                            && (trackingOnly ? !cmd.contains("dp_preferred_3d_mode")
                            : cmd.contains("dp_preferred_3d_mode " + (after.is3d ? 1 : 0))
                            && cmd.contains("dp_single_window_mode " + (after.single ? 1 : 0))), "Independent Apply payload");
                    check(fixture.writes == 0, "Editing leaves the live output alone");
                }
                set(fixture.panel, "draft", fixture.current.copy());
                draft().dof = dof;
                check((boolean)invoke(fixture.panel, "setSecretChoice", new Class<?>[]{boolean.class,int.class}, true, 0)
                        && draft().dof == dof && draft().single == single, "Hidden XR profile preserves tracking and layout");
            }
    }

    private void checkCleanup() {
        var start = ConnectAutomation.DEFAULT.withApp("test.selected");
        var close = start.withExistingApp(ConnectAutomation.ExistingApp.CLOSE_OTHERS);
        check(!close.bringForward() && close.existingApp() == ConnectAutomation.ExistingApp.CLOSE_OTHERS
                && close.withBringForward(true).bringForward() && close.withWait(3).existingApp() == close.existingApp()
                && close.forMode(PerAppAutomationSettings.MULTI).existingApp() == ConnectAutomation.ExistingApp.LEAVE
                && close.withSkipAppWhenOpen(false).existingApp() == ConnectAutomation.ExistingApp.LEAVE
                && close.withApp("test.other").existingApp() == ConnectAutomation.ExistingApp.LEAVE,
                "The explicit choice is scoped to one selected app in Single-window");
        var target = new PreviousWindowHistory.Window(1, 40, "test.selected");
        var initial = new java.util.LinkedHashSet<PreviousWindowHistory.Window>();
        initial.add(target);
        for (int i = 2; i <= 8; i++) initial.add(new PreviousWindowHistory.Window(i, 40 + i, "test.app" + i));
        class Stack implements PreviousWindowController.CleanupHost {
            final java.util.Set<PreviousWindowHistory.Window> live = new java.util.LinkedHashSet<>(initial);
            boolean focused = true, accept = true, remove = true, interrupt;
            int calls;
            public boolean current() { return focused; }
            public java.util.Set<PreviousWindowHistory.Window> stack() { return java.util.Set.copyOf(live); }
            public boolean remove(int id) {
                check(id != target.id(), "Never close the selected app");
                calls++;
                if (accept && remove) live.removeIf(w -> w.id() == id);
                if (interrupt) focused = false;
                return accept;
            }
            PreviousWindowController.CleanupResult run() { return PreviousWindowController.closeOthers(initial,target,this); }
        }
        Stack ok = new Stack();
        check(ok.run().complete() && ok.calls == 7 && ok.live.equals(java.util.Set.of(target)), "All seven other tasks closed");
        Stack changed = new Stack();
        changed.live.add(new PreviousWindowHistory.Window(20,70,"test.new"));
        check(!changed.run().complete() && changed.calls == 0, "New windows cancel cleanup");
        Stack moved = new Stack();
        moved.live.remove(target); moved.live.add(new PreviousWindowHistory.Window(target.id(),71,target.pkg()));
        check(!moved.run().complete() && moved.calls == 0, "Replaced or moved target cancels cleanup");
        Stack refused = new Stack(); refused.accept = false;
        check(!refused.run().complete() && refused.calls == 1, "Refused close is never retried");
        Stack lagged = new Stack() {
            int lastId;
            public boolean remove(int id) { calls++; lastId = id; return true; }
            public void waitForRemoval() { live.removeIf(w -> w.id() == lastId); }
        };
        check(lagged.run().complete() && lagged.calls == 7, "Wait for a delayed close without sending it twice");
        Stack pending = new Stack(); pending.remove = false;
        check(!pending.run().complete() && pending.calls == 1, "Unconfirmed close stops the sequence");
        Stack stopped = new Stack(); stopped.interrupt = true;
        check(stopped.run().closed() == 1 && stopped.calls == 1, "Focus loss stops after one confirmed close");
    }

    private void checkFocus1024() throws Exception {
        var found = SettingsSearch.search("bring it to the front");
        String title = "Bring it to the front if another app covers it";
        check(found.stream().anyMatch(e -> title.equals(e.title())), "Find the covered app option");
        check(AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals(title) && r.foundIn(found)),
                "Both searches find the covered app option");
        var a = new PreviousWindowHistory.Window(20,45,"test.alpha");
        var b = new PreviousWindowHistory.Window(21,46,"test.beta");
        var c = new PreviousWindowHistory.Window(22,47,"test.gamma");
        var replacement = new PreviousWindowHistory.Window(23,48,"test.beta");
        var keep = new PreviousWindowController.KeepSwitch(new PreviousWindowController.FocusPair(a,b),500);
        check(keep.protects(a,b,499) && keep.protects(a,replacement,499) && !keep.protects(a,c,499)
                && !keep.protects(c,b,499) && !keep.protects(a,b,501), "Only this source and target app before expiry");
        var original = ConnectAutomation.DEFAULT.withApp("test.beta").withSkipAppWhenOpen(true);
        var enabled = original.withBringForward(true);
        check(!original.bringForward() && enabled.forMode(PerAppAutomationSettings.SINGLE).bringForward()
                && !enabled.forMode(PerAppAutomationSettings.MULTI).bringForward()
                && !enabled.withSkipAppWhenOpen(false).bringForward() && !enabled.withApp("test.other").bringForward(),
                "Skip, mode and target changes constrain the choice");
    }

    static void checkFocusBackup(android.content.Context ctx) throws Exception {
        var original = ConnectAutomation.DEFAULT.withApp("test.beta").withSkipAppWhenOpen(true);
        var enabled = original.withBringForward(true);
        var before = SettingsBackup.capture(ctx);
        try {
            for (var trigger : ConnectAutomation.Trigger.values())
                check(ConnectAutomation.save(ctx, trigger, new ConnectAutomation.Modes(enabled, original)),
                        "Save the per-trigger choice");
            var saved = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(ctx)));
            SettingsBackup.resetPortable(ctx);
            for (var trigger : ConnectAutomation.Trigger.values())
                check(!ConnectAutomation.modes(ctx,trigger).single().bringForward(), "Reset defaults to skip");
            SettingsBackup.restore(ctx,saved);
            var older = new org.json.JSONObject(new String(SettingsBackup.encode(saved),
                    java.nio.charset.StandardCharsets.UTF_8));
            for (var trigger : ConnectAutomation.Trigger.values()) {
                check(ConnectAutomation.modes(ctx,trigger).single().bringForward()
                        && !ConnectAutomation.modes(ctx,trigger).multi().bringForward(), "Restore to Single-window only");
                older.getJSONObject("settings").remove(PerAppAutomationSettings.STORE + "/"
                        + trigger.key(ConnectAutomation.K_BRING_FORWARD,PerAppAutomationSettings.SINGLE));
            }
            SettingsBackup.restore(ctx, SettingsBackup.decode(older.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            for (var trigger : ConnectAutomation.Trigger.values())
                check(!ConnectAutomation.modes(ctx,trigger).single().bringForward(), "Older backup uses skip");
            var cleanup = original.withExistingApp(ConnectAutomation.ExistingApp.CLOSE_OTHERS);
            for (var trigger : ConnectAutomation.Trigger.values())
                check(ConnectAutomation.save(ctx,trigger,new ConnectAutomation.Modes(cleanup,original)), "Save cleanup");
            var backup = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(ctx)));
            SettingsBackup.resetPortable(ctx);
            for (var trigger : ConnectAutomation.Trigger.values())
                check(ConnectAutomation.modes(ctx,trigger).single().existingApp() == ConnectAutomation.ExistingApp.LEAVE, "Reset clears cleanup");
            SettingsBackup.restore(ctx,backup);
            for (var trigger : ConnectAutomation.Trigger.values())
                check(ConnectAutomation.modes(ctx,trigger).single().existingApp() == ConnectAutomation.ExistingApp.CLOSE_OTHERS,
                        "Restore explicit cleanup");
            SettingsBackup.restore(ctx, SettingsBackup.decode(older.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            for (var trigger : ConnectAutomation.Trigger.values())
                check(ConnectAutomation.modes(ctx,trigger).single().existingApp() == ConnectAutomation.ExistingApp.LEAVE,
                        "Restoring an older backup cannot leave cleanup armed");
        } finally { SettingsBackup.restore(ctx,before); }
    }

    private void checkOrderedApps() throws Exception {
        var six = List.of("test.first", "test.second", "test.third", "test.fourth", "test.fifth", "test.sixth");
        var base = ConnectAutomation.DEFAULT;
        var rule = base.withApps(six);
        check(rule.apps().equals(six) && rule.withWaitAfterApp(2).withRecenter(true).withOn(false).apps().equals(six),
                "Keep order through unrelated draft edits");
        check(rule.forMode(PerAppAutomationSettings.SINGLE).apps().equals(List.of("test.first"))
                && rule.withApp("").apps().equals(six.subList(1, 6)), "Single-window limit and primary promotion");
        check(!ConnectAutomation.validSelection(List.of("test.one", "test.one"))
                && !ConnectAutomation.validSelection(List.of("bad/name"))
                && !ConnectAutomation.validSelection(List.of(BuildConfig.APPLICATION_ID))
                && !ConnectAutomation.validSelection(List.of("test.a","test.b","test.c","test.d","test.e","test.f","test.g")),
                "Reject duplicates, self, invalid packages and seven selections");
        String[] wire = {"", "test.first", "", "", "", "", "test.second"};
        check(PrivilegedUserService.TriggerActions.extraApps(6, true, wire).equals(List.of("test.second"))
                && PrivilegedUserService.TriggerActions.extraApps(6, false, wire) == null
                && PrivilegedUserService.TriggerActions.extraApps(6, false, java.util.Arrays.copyOf(wire, 6)).isEmpty(),
                "Versioned helper list preserves old payloads");
        wire[6] = wire[1];
        check(PrivilegedUserService.TriggerActions.extraApps(6, true, wire) == null, "Invalid list rejected atomically");

        class Scene implements ConnectAppSequence.Host {
            final java.util.ArrayList<String> launched = new java.util.ArrayList<>();
            final java.util.ArrayList<WindowCapacity.Slot> live = new java.util.ArrayList<>();
            boolean valid = true, twoD = true, flipAfterFirst, acknowledge = true;
            String result = "accepted";
            String missing, throwing;
            int samples;
            public boolean current() { return valid; }
            public boolean extraAllowed() { return twoD; }
            public List<WindowCapacity.Slot> windows() { samples++; return List.copyOf(live); }
            public String open(String pkg, boolean additional) {
                if (pkg.equals(throwing)) throw new IllegalStateException("Lost window service");
                if (pkg.equals(missing)) return "unavailable";
                launched.add(pkg);
                if (flipAfterFirst) twoD = false;
                return result;
            }
            public boolean awaitWindow(String pkg) {
                if (acknowledge) live.add(new WindowCapacity.Slot(50, 20, pkg));
                return acknowledge;
            }
        }
        var scene = new Scene(); scene.live.add(new WindowCapacity.Slot(21, 4, "test.second"));
        check(ConnectAppSequence.run(six, true, scene).opened() == 5 && scene.samples == 6
                && scene.launched.equals(List.of("test.first","test.third","test.fourth","test.fifth","test.sixth")),
                "Live skip is per package and remaining apps open once in order");
        scene = new Scene(); scene.twoD = false;
        check(ConnectAppSequence.run(six, true, scene).opened() == 1 && scene.launched.equals(six.subList(0, 1)),
                "3D connection launches only the primary");
        scene = new Scene(); scene.flipAfterFirst = true;
        check(ConnectAppSequence.run(six, true, scene).opened() == 1 && scene.launched.size() == 1,
                "Transition to fullscreen or 3D stops extra launches");
        scene = new Scene(); scene.acknowledge = false;
        check(ConnectAppSequence.run(six, true, scene).reason() == AutomationResults.NOT_CONFIRMED
                && scene.launched.size() == 1, "Unconfirmed launch never triggers a replay or another window");
        scene = new Scene(); scene.result = WindowCapacity.SKIPPED;
        check(ConnectAppSequence.run(six,true,scene).reason() == AutomationResults.WINDOW_CAPACITY,
                "Capacity choice respected");
        scene = new Scene(); scene.missing = "test.second";
        check(ConnectAppSequence.run(six,true,scene).opened() == 5 && scene.launched.contains("test.sixth"),
                "An unavailable selection leaves later apps eligible");
        scene = new Scene(); scene.throwing = "test.second";
        check(ConnectAppSequence.run(six,true,scene).opened() == 1 && scene.launched.size() == 1,
                "An unexpected failure preserves the confirmed count");
    }

    static void checkOrderedBackup(android.content.Context c) throws Exception {
        var six = List.of("test.first", "test.second", "test.third", "test.fourth", "test.fifth", "test.sixth");
        var base = ConnectAutomation.DEFAULT;
        var rule = base.withApps(six);
        var trigger = ConnectAutomation.Trigger.CONNECT;
        var before = SettingsBackup.capture(c);
        try {
            String companionOwner = "test.companionowner";
            var companionPrefs = c.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
            companionPrefs.edit().putStringSet(CompanionApps.KEY,
                    CompanionApps.encode(java.util.Map.of(companionOwner,six.subList(0,5)))).commit();
            check(ConnectAutomation.save(c, trigger, new ConnectAutomation.Modes(base.withApp("test.single"), rule)),
                    "Save ordered connection");
            var snapshot = SettingsBackup.decode(SettingsBackup.encode(SettingsBackup.capture(c)));
            SettingsBackup.resetPortable(c);
            check(ConnectAutomation.modes(c, trigger).multi().apps().isEmpty(), "Reset removes all saved apps");
            check(!companionPrefs.contains(CompanionApps.KEY), "Reset removes companion choices");
            SettingsBackup.restore(c, snapshot);
            check(PerAppAutomationSettings.load(c).get(companionOwner).companions().equals(six.subList(0,5)),
                    "Portable restore keeps five companions in order");
            check(ConnectAutomation.modes(c, trigger).multi().apps().equals(six)
                    && ConnectAutomation.modes(c, trigger).single().apps().equals(List.of("test.single")),
                    "Portable backup restores order and keeps modes independent");
            check(ConnectAutomation.save(c,trigger,base.withApp("test.previous")), "Save a primary-only rule");
            var legacy = new org.json.JSONObject(new String(SettingsBackup.encode(SettingsBackup.capture(c)),
                    java.nio.charset.StandardCharsets.UTF_8));
            for (int i = 1; i < ConnectAutomation.MAX_APPS; i++)
                legacy.getJSONObject("settings").remove(PerAppAutomationSettings.STORE + "/" + ConnectAutomation.extraAppKey(i));
            legacy.getJSONObject("settings").remove(PerAppAutomationSettings.STORE + "/" + CompanionApps.KEY);
            var one = SettingsBackup.decode(legacy.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            check(ConnectAutomation.save(c,trigger,new ConnectAutomation.Modes(base, rule)), "Reseed six apps");
            SettingsBackup.restore(c,one);
            check(!companionPrefs.contains(CompanionApps.KEY), "A pre-1011 per-app restore clears companion choices");
            check(ConnectAutomation.modes(c,trigger).multi().apps().equals(List.of("test.previous")), "Restore clears omitted extra apps");
        } finally { SettingsBackup.restore(c, before); }
    }

    private void checkHome1009() {
        int trackpad = GestureModeOrder.ordinalOf("TRACKPAD");
        boolean suppressed;
        try {
            suppressed = HomeArrival.skipsGesture(true, trackpad);
        } catch (NoSuchMethodError previousBuild) {
            // 1008 only protected a connection armed before the most recent app closure.
            try {
                var previous = HomeArrival.class.getDeclaredMethod("olderConnectGesture", long.class, long.class, int.class);
                suppressed = (boolean) previous.invoke(null, 50L, -1L, trackpad);
            } catch (ReflectiveOperationException unavailable) {
                throw new AssertionError("Read the prior Home decision", unavailable);
            }
        }
        check(suppressed, "Cancel on Home must suppress the queued Trackpad step without an earlier app closure");
        check("INAIR Home uses Native Air Mouse".equals(AutomationResults.reason(AutomationResults.HOME_NATIVE)),
                "Recent runs explains why Home kept Native Air Mouse");
        var search = SettingsSearch.search("connect native air mouse");
        check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals("When an external display connects")
                && row.foundIn(search)), "Both settings searches find the Home gesture rule");
        check(HomeArrival.skipsGesture(true, trackpad) && !HomeArrival.skipsGesture(false, trackpad)
                && !HomeArrival.skipsGesture(true, GestureModeOrder.NATIVE), "Home priority at gesture dispatch");
        HomeArrival arrival = new HomeArrival();
        arrival.observe(2);
        arrival.focusedHome();
        for (int i = 0; i < HomeArrival.MAX_WAITS; i++) {
            arrival.observe(2);
            arrival.focusedHome();
            check(arrival.ready(true, true, true) && arrival.waitAgain(), "Foreground Home with background windows");
        }
        check(!arrival.waitAgain() && !arrival.pending(), "Busy input exhausts the bounded wait");
        arrival.focusedHome();
        check(!arrival.ready(true, false, true) && !arrival.pending(), "Already-native Home has no transition");
        NativeTapReminder reminder = new NativeTapReminder();
        reminder.start();
        check(reminder.waiting() && reminder.touched() && !reminder.touched(), "Only the first real touch clears the reminder");
    }

    private void checkSkip1008() {
        var found = SettingsSearch.search("dock six");
        check(found.stream().anyMatch(entry -> entry.title().contains("all 6 windows")),
                "Six-window setting is searchable by Dock");
        check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().contains("all 6 windows")
                && row.foundIn(found) && row.description().contains("the Dock")), "All settings names the Dock exclusion");
        for (String query : List.of("Open app access", "Allow restricted settings")) {
            var accessResults = SettingsSearch.search(query);
            check(accessResults.stream().anyMatch(entry -> entry.title().equals(RestrictedSettingsActivity.TITLE)),
                    "Settings search finds app access by " + query);
            check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals(RestrictedSettingsActivity.TITLE)
                    && row.foundIn(accessResults) && row.description().contains("in Toolkit")),
                    "All settings finds Toolkit app access by " + query);
        }
        var skipResults = SettingsSearch.search("skip selected app");
        for (String title : List.of("When an external display connects","When 3D display mode starts","When 3D display mode ends")) {
            check(AllSettingsCatalog.rows().stream().anyMatch(row -> row.name().equals(title) && row.foundIn(skipResults)),
                    "Both searches find skip controls for "+title);
        }
        for (boolean app : new boolean[]{true,false}) for (boolean drawer : new boolean[]{true,false}) {
            var actions = new PrivilegedUserService.TriggerActions(ConnectAutomation.APP_DRAWER,-2,"example.target",
                    app,0,0,false,false,-1,0,0,0,drawer,true);
            var other = java.util.Set.of("example.other");
            var selected = java.util.Set.of("example.target");
            check(!actions.skipApp(other) && actions.skipApp(selected)==app && actions.skipDrawer(other)==drawer,
                    "Independent skip choices use the window inventory at the start");
            check(!actions.skipDrawer(java.util.Set.of()), "An empty desktop can open the drawer");
        }
        var older = PrivilegedUserService.TriggerActions.NONE.withActions(ConnectAutomation.APP_DRAWER,-2,"example.target",true);
        check(older.skipApp(java.util.Set.of("example.other")) && older.skipDrawer(java.util.Set.of("example.other")),
                "Older clients keep the shared any-app behavior");
        var font = SafeBitmapText.get(getTargetContext());
        float width = RemoteControlsArtwork.SUBTITLE_WIDTH;
        String subtitle = RemoteControlsArtwork.MEDIA_SUBTITLE;
        float size = RemoteControlsArtwork.subtitleSize(font,subtitle,width);
        check(subtitle.equals("Play, pause, skip & rewind") && size >= 10f && font.width(subtitle,size,false)<=width+.5f,
                "The complete media subtitle fits the Pod card");
    }

    private void checkCapacity1006() throws Exception {
        var c = getTargetContext();
        var activity = startActivitySync(new android.content.Intent(c, SettingsHubActivity.class)
                .putExtra(SettingsSearch.EXTRA_HUB_PAGE, "SETTINGS").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            waitForIdleSync();
            View decor = activity.getWindow().getDecorView();
            View card = decor.findViewWithTag("settings-window-behavior");
            check(card != null, "App window behavior card with both dropdowns");
            check(card.findViewWithTag("settings-full-window-policy") != null
                    && card.findViewWithTag("settings-previous-window-policy") != null, "Two policy selectors");
            android.view.ViewGroup group = (android.view.ViewGroup)card;
            var note = (android.widget.TextView)group.getChildAt(group.getChildCount()-1);
            check(note.getText().toString().replace(LastWords.NO_BREAK,' ').startsWith("Multi-window only: Applies when Toolkit’s App Drawer or an automation opens a new app window. "
                    + "Apps opened from INAIR Home or the Dock aren’t affected."), "Scope and stock launcher exclusion");
            main(() -> {
                card.requestRectangleOnScreen(new android.graphics.Rect(0,0,card.getWidth(),card.getHeight()),true);
                for (android.view.ViewParent p = card.getParent(); p != null; p=p.getParent()) {
                    if (p instanceof android.widget.ScrollView scroll) {
                        android.graphics.Rect box=new android.graphics.Rect(0,0,card.getWidth(),card.getHeight());
                        scroll.offsetDescendantRectToMyCoords(card,box);
                        scroll.scrollTo(0,Math.max(0,box.top-12));
                        break;
                    }
                }
            });
            capacityCapture("capacity-settings",card);
            WindowCapacityChecks.run();
            try (var lease=new DrawerLaunchLease(); var duplicate=android.os.ParcelFileDescriptor.dup(lease.reader().getFileDescriptor())) {
                check(DrawerLaunchLease.isReader(duplicate) && DrawerLaunchLease.active(duplicate),"Drawer launch lease active");
                lease.close();
                check(!DrawerLaunchLease.active(duplicate),"Drawer destruction cancels without an IPC wait");
            }
            check(!SettingsSearch.search("seventh").isEmpty() && !SettingsSearch.search("single window behavior").isEmpty(),
                    "Both window settings are searchable");
            check(AllSettingsCatalog.VALUES.containsKey("Multi-window · When all 6 windows are open")
                    && AllSettingsCatalog.VALUES.containsKey("Single window · When switching apps"), "All settings entries");
            int[] answer={-2};
            var pm=activity.getPackageManager();
            java.util.Map<String,String> apps=new java.util.TreeMap<>();
            for(var item:pm.queryIntentActivities(new android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_LAUNCHER),0)) {
                if(item.activityInfo!=null && !BuildConfig.APPLICATION_ID.equals(item.activityInfo.packageName))
                    apps.put(item.activityInfo.packageName,item.loadLabel(pm).toString());
            }
            for(String pkg:new String[]{"com.android.settings","com.android.documentsui","com.android.contacts","com.android.systemui","android"}) {
                if(apps.size()>=6) break;
                try { apps.put(pkg,pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString()); }
                catch(android.content.pm.PackageManager.NameNotFoundException ignored) {}
            }
            String incomingPackage="com.android.settings";
            String incomingLabel=pm.getApplicationLabel(pm.getApplicationInfo(incomingPackage,0)).toString();
            apps.remove(incomingPackage);
            String[] packages=apps.keySet().stream().sorted(java.util.Comparator.comparing(apps::get))
                    .limit(6).toArray(String[]::new);
            String[] labels=java.util.Arrays.stream(packages).map(apps::get).toArray(String[]::new);
            check(labels.length==6,"Six installed preview apps");
            WindowCapacityPicker[] picker={null};
            View surface=new View(activity) {
                @Override protected void onDraw(android.graphics.Canvas canvas) { picker[0].draw(canvas,getWidth(),getHeight()); }
            };
            main(()->{
                fixture=new Fixture();
                picker[0]=new WindowCapacityPicker(activity,fixture.panel,incomingLabel,incomingPackage,
                        labels,packages,i->answer[0]=i,surface::invalidate);
                surface.setBackgroundResource(R.drawable.toolkit_starfield);
                activity.setContentView(surface);
            });
            waitFor(()->surface.isShown() && surface.getWidth()>0,"Picker visible");
            capacityCapture("capacity-picker",surface);
            main(()->{
                capacityKey(picker[0],android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                check(answer[0]==-2,"Opening confirmation never closes a window");
                capacityKey(picker[0],android.view.KeyEvent.KEYCODE_BACK);
                check(answer[0]==-2,"Back returns to the picker");
                android.graphics.RectF first=((android.graphics.RectF[]) field(picker[0],"targets"))[0];
                float x=first.right-19f*(float)field(picker[0],"unit"), y=first.centerY();
                picker[0].pointer(android.view.MotionEvent.ACTION_DOWN,x,y);
                picker[0].pointer(android.view.MotionEvent.ACTION_UP,x,y);
                check((int)field(picker[0],"selected")==0 && answer[0]==-2,"Row X opens the same confirmation");
            });
            capacityCapture("capacity-confirm",surface);
            main(()->{
                if ("Calendar".equals(labels[0]) && "Settings".equals(incomingLabel))
                    check((boolean)field(picker[0],"singleLine"),"Calendar and Settings fit on one line at the preview width");
                capacityKey(picker[0],android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                capacityKey(picker[0],android.view.KeyEvent.KEYCODE_DPAD_CENTER);
                check(answer[0]>=0,"D-pad confirmation selects a specific window");
            });
            PreviousWindowPrompt[] previous={null};
            try {
                main(()->{
                    previous[0]=new PreviousWindowPrompt(activity,labels[0],packages[0],()->{},()->{},fixture.panel);
                    previous[0].setBackgroundResource(R.drawable.toolkit_starfield);
                    activity.setContentView(previous[0]);
                    String description=previous[0].getContentDescription().toString();
                    check(description.startsWith("Close "+labels[0]+"?") && description.contains("No response keeps"),
                            "Single-window prompt names the app and explains the timeout");
                });
                waitFor(()->previous[0].isShown() && previous[0].getWidth()>0,"Single-window prompt visible");
                capacityCapture("single-window-confirm",previous[0]);
            } finally { main(()->{if(previous[0]!=null) previous[0].release();}); }
        } finally { main(activity::finish); }
    }
    private static void capacityKey(WindowCapacityPicker picker,int key) {
        picker.key(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,key));
        picker.key(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,key));
    }
    private void capacityCapture(String name, View surface) throws Exception {
        waitForIdleSync();
        CountDownLatch frame=new CountDownLatch(1);
        main(()->{
            surface.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);
            surface.invalidate();
        });
        check(frame.await(4,TimeUnit.SECONDS),"Android committed the capacity preview");
        getUiAutomation().waitForIdle(250,2500);
        Bitmap image=getUiAutomation().takeScreenshot();
        check(image!=null,"Android screenshot");
        try (var out=new java.io.FileOutputStream(new java.io.File(getTargetContext().getExternalFilesDir(null),name+".png"))) {
            check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Save preview");
        } finally { image.recycle(); }
    }

    private void checkBootReadiness1013() {
        check(android.os.SystemClock.elapsedRealtime() < 550_000L, "Run the boot fixture early on the isolated emulator");
        PrivilegedUserService helper = new PrivilegedUserService(null);
        Object trigger = field(helper, "connectTrigger");
        var none = PrivilegedUserService.TriggerActions.NONE;
        main(() -> {
            set(trigger, "single", none.withActions(ConnectAutomation.NOTHING, -2, "android", false));
            set(helper, "connectBaseline", true);
            set(helper, "connectPresent", true);
            set(helper, "bootRunAllowed", true);
            invoke(helper, "armBootRun", new Class<?>[0]);
            check(!(boolean) field(helper, "bootRunUsed"), "Wait for the controller before claiming startup");
            invoke(helper, "setControllerEnabled", new Class<?>[]{boolean.class}, true);
        });
        try {
            waitForIdleSync();
            main(() -> {
                check((boolean) field(helper, "bootRunUsed") && (long) field(trigger, "pendingSince") >= 0,
                        "Controller readiness arms an opted-in startup without opening Toolkit");
                set(trigger, "pendingSince", -1L);
                invoke(helper, "armBootRun", new Class<?>[0]);
                check((long) field(trigger, "pendingSince") == -1, "Repeated readiness never repeats the boot launch");
                set(helper, "bootRunUsed", false);
                set(helper, "bootRunAllowed", false);
                invoke(helper, "armBootRun", new Class<?>[0]);
                check(!(boolean) field(helper, "bootRunUsed"), "Startup opt-out is respected");
                set(helper, "bootRunAllowed", true);
                set(helper, "connectPresent", false);
                invoke(helper, "armBootRun", new Class<?>[0]);
                check(!(boolean) field(helper, "bootRunUsed"), "An unplugged display keeps the startup pending");
                set(helper, "connectPresent", true);
                set(trigger, "single", none);
                invoke(helper, "armBootRun", new Class<?>[0]);
                check(!(boolean) field(helper, "bootRunUsed"), "An empty rule never consumes the boot launch");
                set(trigger, "single", none.withActions(ConnectAutomation.NOTHING, -2, "android", false));
                invoke(helper, "armBootRun", new Class<?>[0]);
                check((boolean) field(helper, "bootRunUsed"), "A configured rule arriving after readiness also arms");
                invoke(helper, "updateStartupRun", new Class<?>[]{boolean.class, boolean.class}, false, false);
                check(!(boolean) field(helper, "bootRunAllowed") && (long) field(trigger, "pendingSince") == -1,
                        "Saving startup off revokes an armed startup before launch");
                set(trigger, "pendingSince", 123L);
                invoke(helper, "updateStartupRun", new Class<?>[]{boolean.class, boolean.class}, false, false);
                check((long) field(trigger, "pendingSince") == 123L, "Startup opt-out preserves a normal plug-in");
                check(!helper.configureRunChoicesWithStartup(new String[0], new boolean[3], false, true),
                        "An inconsistent startup grant cannot arm a launch");
            });
        } finally {
            main(() -> invoke(helper, "setControllerEnabled", new Class<?>[]{boolean.class}, false));
            waitForIdleSync();
        }
    }

    private void checkInputDialogs1012() throws Exception {
        var context = getTargetContext();
        var activity = startActivitySync(new android.content.Intent(context, OpenSourceLicensesActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        android.app.AlertDialog[] dialog = {null};
        boolean nativePrecision = TrackpadSettings.smoothPointer(context);
        try {
            main(() -> dialog[0] = TrackpadSettingsPanel.show(activity));
            waitForIdleSync();
            View window = dialog[0].getWindow().getDecorView();
            int width = context.getResources().getDisplayMetrics().widthPixels;
            capacityCapture("trackpad-settings-1012-" + width, window);
            main(() -> {
                android.widget.Button reset = dialog[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
                check(reset.isShown() && "Reset".contentEquals(reset.getText()), "Visible native Reset footer");
                android.widget.Switch precision = window.findViewWithTag("trackpad-smooth");
                precision.performClick();
                check(precision.isChecked() != nativePrecision && TrackpadSettings.smoothPointer(context) == nativePrecision,
                        "A toggle is staged");
                int[] before = new int[2], after = new int[2];
                reset.getLocationOnScreen(before);
                window.findViewWithTag("trackpad-settings-scroll").scrollTo(0, 99999);
                reset.getLocationOnScreen(after);
                check(java.util.Arrays.equals(before, after), "Reset stays fixed while scrolling");
                var outside = android.view.MotionEvent.obtain(0,0,android.view.MotionEvent.ACTION_OUTSIDE,-30,-30,0);
                try { dialog[0].onTouchEvent(outside); } finally { outside.recycle(); }
                check(!dialog[0].isShowing() && TrackpadSettings.smoothPointer(context) == nativePrecision,
                        "Outside tap discards the edit");
                dialog[0] = TrackpadSettingsPanel.show(activity);
                dialog[0].getWindow().getDecorView().findViewWithTag("trackpad-smooth").performClick();
                dialog[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            waitForIdleSync();
            check(TrackpadSettings.smoothPointer(context) != nativePrecision, "Done saves the native setting");
            main(() -> {
                dialog[0] = TrackpadSettingsPanel.show(activity);
                dialog[0].getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
                dialog[0].onBackPressed();
                check(TrackpadSettings.smoothPointer(context) != nativePrecision, "Back discards Reset");
                dialog[0] = TrackpadSettingsPanel.show(activity);
                dialog[0].getWindow().getDecorView().findViewWithTag("trackpad-smooth").performClick();
                dialog[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            checkCompactBluetooth1012(context, width);
            if (width == 810) checkBluetoothFallback1012(context);
        } finally {
            main(() -> { if (dialog[0] != null) dialog[0].dismiss(); activity.finish(); });
        }
    }

    private void checkBluetoothFallback1012(android.content.Context context) throws Exception {
        var dialogField = BluetoothMouseSettingsActivity.class.getDeclaredField("dialog");
        dialogField.setAccessible(true);
        boolean initial = BluetoothMouseSettings.slowPrecision(context);
        for (int visit = 0; visit < 3; visit++) {
            var page = (BluetoothMouseSettingsActivity) startActivitySync(new android.content.Intent(context,
                    BluetoothMouseSettingsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                waitForIdleSync();
                var dialog = (android.app.AlertDialog)dialogField.get(page);
                final int pass = visit;
                main(() -> {
                    android.widget.Switch precision = dialog.getWindow().getDecorView().findViewWithTag("bluetooth-mouse-precision");
                    precision.performClick();
                    check(BluetoothMouseSettings.slowPrecision(context) == (pass == 2 ? !initial : initial),
                            "Android Bluetooth settings stage the choice");
                    check(dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).isShown(), "Fixed Bluetooth Reset");
                    if (pass == 0) dialog.onBackPressed();
                    else dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                });
                waitForIdleSync();
                check(BluetoothMouseSettings.slowPrecision(context) == (pass == 1 ? !initial : initial),
                        "Android Bluetooth Back discards and Done saves");
            } finally { main(page::finish); }
        }
        // Two independently opened editors can change different keys in one grouped save callback.
        InputSettingsDraft first = new InputSettingsDraft(context, BluetoothMouseSettings.STORE);
        InputSettingsDraft second = new InputSettingsDraft(context, BluetoothMouseSettings.STORE);
        float speed = BluetoothMouseSettings.speed(second);
        boolean precise = BluetoothMouseSettings.slowPrecision(second), hold = BluetoothMouseSettings.hold(second);
        int pacing = BluetoothMouseSettings.pointerPacing(second);
        BluetoothMouseSettings.save(first, speed, !precise, hold, pacing);
        BluetoothMouseSettings.save(second, speed, precise, !hold, pacing);
        try {
            check(first.save() && second.save(), "Both independent edits commit");
            check(BluetoothMouseSettings.slowPrecision(context) == !precise && BluetoothMouseSettings.hold(context) == !hold,
                    "Done preserves external changes to untouched keys");
        } finally { BluetoothMouseSettings.save(context, speed, precise, hold, pacing); }
    }

    private void checkCompactBluetooth1012(android.content.Context context, int width) throws Exception {
        var field = PodBluetoothSettingsPopup.class.getDeclaredField("root");
        field.setAccessible(true);
        var frames = new java.util.concurrent.ArrayBlockingQueue<byte[]>(1);
        var host = new PodBluetoothSettingsPopup.Host() {
            public boolean current(PodBluetoothSettingsPopup popup) { return true; }
            public void present(PodBluetoothSettingsPopup popup, byte[] png) {
                if (width == 810) frames.offer(png);
            }
            public void done(PodBluetoothSettingsPopup popup) { popup.close(); }
            public void grant(PodBluetoothSettingsPopup popup, java.util.function.IntConsumer result) {}
        };
        boolean initial = BluetoothMouseSettings.slowPrecision(context);
        boolean reader = BluetoothMouseSettings.readerPageKeys(context);
        PodBluetoothSettingsPopup[] popup = {null};
        try {
            for (int visit = 0; visit < 3; visit++) {
                final int pass = visit;
                main(() -> popup[0] = new PodBluetoothSettingsPopup(context,new Object(),1,1,false,host));
                waitForIdleSync();
                android.view.ViewGroup root = (android.view.ViewGroup) field.get(popup[0]);
                main(() -> {
                    root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[0]).performClick();
                    android.widget.Switch precision = root.findViewWithTag("bluetooth-mouse-precision");
                    precision.performClick();
                    check(BluetoothMouseSettings.slowPrecision(context) == (pass == 2 ? !initial : initial),
                            "Bluetooth edits stay local before Done");
                    root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[2]).performClick();
                    android.widget.Switch keys = root.findViewWithTag("bluetooth-reader-pagekeys");
                    keys.performClick();
                    if (pass == 0) {
                        root.findViewWithTag("bluetooth-settings-reset").performClick();
                        check(!keys.isChecked() && BluetoothMouseSettings.readerPageKeys(context) == reader,
                                "Reader Reset only updates its tab draft");
                    }
                    root.findViewWithTag(PodBluetoothSettingsPopup.TAB_TAGS[0]).performClick();
                    check(precision.isChecked() == (pass == 2 ? initial : !initial), "Switching tabs preserves the draft");
                    if (pass == 0 && width == 810) {
                        frames.clear();
                        popup[0].requestRender();
                    }
                });
                if (pass == 0) {
                    if (width == 810) {
                        byte[] frame = frames.poll(5, java.util.concurrent.TimeUnit.SECONDS);
                        check(frame != null, "Compact settings delivered a frame after switching to Trackpad");
                        try (var out = new java.io.FileOutputStream(new java.io.File(context.getExternalFilesDir(null),
                                "bluetooth-trackpad-1012.png"))) {
                            out.write(frame);
                        }
                    }
                    var dispatch = PodBluetoothSettingsPopup.class.getDeclaredMethod("dispatch", int.class,long.class,long.class,float.class,float.class);
                    dispatch.setAccessible(true);
                    main(() -> {
                        try {
                            dispatch.invoke(popup[0],0,100L,100L,5f,5f);
                            dispatch.invoke(popup[0],1,100L,150L,5f,5f);
                        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
                    });
                    check(BluetoothMouseSettings.slowPrecision(context) == initial
                            && BluetoothMouseSettings.readerPageKeys(context) == reader, "Outside discards both tabs");
                } else {
                    main(() -> root.findViewWithTag("bluetooth-settings-done").performClick());
                    check(BluetoothMouseSettings.slowPrecision(context) == (pass == 2 ? initial : !initial)
                            && BluetoothMouseSettings.readerPageKeys(context) == (pass == 2 ? reader : !reader),
                            "Done commits both tabs");
                }
            }
        } finally { main(() -> { if (popup[0] != null) popup[0].close(); }); }
    }

    private void captureResolutionScreens(DisplayModePanel.DisplayCapabilities output, String prefix) throws Exception {
        var activity = startActivitySync(new android.content.Intent(getTargetContext(), OpenSourceLicensesActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            View canvasView = new View(activity) {
                @Override protected void onDraw(android.graphics.Canvas canvas) {
                    fixture.panel.drawNativePointerPanel(canvas, getWidth(), getHeight());
                }
            };
            main(() -> {
                fixture.output = output;
                reopen();
                canvasView.setBackgroundResource(R.drawable.toolkit_starfield);
                canvasView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
                activity.setContentView(canvasView);
                fixture.panel.setNativePointerView(canvasView);
            });
            waitFor(() -> canvasView.isShown() && canvasView.hasWindowFocus() && canvasView.getWidth() > 0,
                    "Preview attached and focused");
            for (String name : new String[]{prefix + "-link", prefix + "-list"}) {
                if (name.endsWith("list")) main(() -> {
                    fixture.panel.navigate(RawPodInputController.MENU_UP);
                    fixture.panel.navigate(RawPodInputController.MENU_UP);
                    fixture.panel.select();
                    check(fixture.panel.resolutionPopupVisible(), "List is visible for the phone preview");
                });
                CountDownLatch frame = new CountDownLatch(1);
                main(() -> {
                    canvasView.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);
                    canvasView.invalidate();
                });
                check(frame.await(4, TimeUnit.SECONDS), "Android submitted the preview frame");
                getUiAutomation().waitForIdle(200, 2500);
                Bitmap image = getUiAutomation().takeScreenshot();
                check(image != null && image.getWidth() == 810, "Android portrait screenshot");
                try (var out = new java.io.FileOutputStream(new java.io.File(
                        getTargetContext().getExternalFilesDir(null), name + ".png"))) {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Save the screen capture");
                } finally { image.recycle(); }
            }
        } finally { main(activity::finish); }
    }

    private void checkHdmiResolutionNote() {
        fixture = new Fixture();
        Display.Mode hd = mode(1, 1920, 1080, 60);
        Display.Mode uhd = mode(2, 3840, 2160, 60);
        var limited = noteOutput(true, hd, hd);
        var upgraded = noteOutput(true, hd, hd, uhd);
        fixture.current = new DisplayModePanel.ModeState(0, false, true, "3840x2160x30", false);
        fixture.output = limited;
        fixture.target = new int[]{10, 1440, 1080};
        reopen();
        for (int width : new int[]{810, 1440, 1920}) {
            check(noteInk(width, width == 1440), "Missing HDMI resolution should show amber text below 3D SBS output");
        }
        draft().resolution = "1920x1080x60";
        check(noteInk(810, false), "A pending choice must not replace the observed preference");
        draft().resolution = fixture.current.resolution;
        fixture.panel.displayTopologyChanged();
        check(!noteInk(810, false), "Hide the old result as soon as the display changes");
        refreshNoteOutput(limited);
        check(noteInk(810, false), "A retry that still reports the mismatch may show it again");
        refreshNoteOutput(upgraded);
        check(!noteInk(810, false), "Hide while negotiating the upgraded output");
        set(fixture.panel, "pendingCapabilitiesSince", SystemClock.uptimeMillis() - 1000);
        refreshNoteOutput(upgraded);
        check(!noteInk(810, false), "The same resolution at another refresh rate is available");
        set(fixture.panel, "capabilities", noteOutput(true, uhd, hd));
        check(!noteInk(810, false), "A live 4K signal counts even when omitted from the list");
        for (var output : new DisplayModePanel.DisplayCapabilities[]{
                noteOutput(true, hd), noteOutput(true, null, hd), noteOutput(false, hd, hd),
                new DisplayModePanel.DisplayCapabilities(5, "XR", hd, new Display.Mode[]{hd}, true, true, true),
                DisplayModePanel.DisplayCapabilities.unavailable()}) {
            set(fixture.panel, "capabilities", output);
            check(!noteInk(810, false), "Incomplete, wireless, XR and disconnected outputs stay quiet");
        }
        set(fixture.panel, "capabilities", limited);
        var observed = (DisplayModePanel.ModeState) field(fixture.panel, "actual");
        observed.readConfirmed = false;
        check(!noteInk(810, false), "An unreadable preference stays quiet");
        observed.readConfirmed = true;
        observed.resolution = "3840x1080x60";
        check(!noteInk(810, false), "The XR stereo profile is not an HDMI preference");
        observed.resolution = "1920x1080x60";
        check(!noteInk(810, false), "Available 1080p stays quiet");
        set(fixture.panel, "capabilities", noteOutput(true, uhd, uhd));
        check(noteInk(810, false), "Missing 1080p also shows the note");
        check(fixture.writes == 0 && fixture.transitions == 0, "An informational note must not write or switch modes");
    }

    private static DisplayModePanel.DisplayCapabilities noteOutput(boolean wired, Display.Mode active,
            Display.Mode... modes) {
        try {
            return new DisplayModePanel.DisplayCapabilities(5, "Monitor", active, modes, false, true, false, wired);
        } catch (NoSuchMethodError previousBuild) {
            // Render the same synthetic monitor on the previous APK for the negative control.
            return new DisplayModePanel.DisplayCapabilities(5, "Monitor", active, modes, false, true);
        }
    }

    private void refreshNoteOutput(DisplayModePanel.DisplayCapabilities output) {
        invoke(fixture.panel, "refreshCapabilities", new Class<?>[]{DisplayModePanel.DisplayCapabilities.class}, output);
    }

    private boolean noteInk(int width, boolean capture) {
        Bitmap frame = (Bitmap) invoke(fixture.panel, "drawPanel", new Class<?>[]{int.class, int.class}, width, 1080);
        if (capture) {
            var file = new java.io.File(getTargetContext().getExternalFilesDir(null), "hdmi-note-1004.png");
            try (var out = new java.io.FileOutputStream(file)) {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, out), "Write HDMI preview");
            } catch (java.io.IOException error) { throw new AssertionError(error); }
        }
        float scale = PopupSizing.controls(width, 1080);
        int ink = 0;
        int first = frame.getWidth(), last = -1;
        for (int y = (int)(507 * scale); y < (int)(528 * scale); y++) {
            for (int x = 0; x < frame.getWidth(); x++) {
                int pixel = frame.getPixel(x, y);
                if (Color.red(pixel) > 190 && Color.green(pixel) > 140
                        && Color.red(pixel) - Color.blue(pixel) > 80) {
                    first = Math.min(first, x);
                    last = Math.max(last, x);
                    ink++;
                }
            }
        }
        if (ink > 0) check(first >= 36 * scale && last <= 728 * scale, "Keep the note inside both row margins");
        return ink > 40;
    }
    private DisplayModePanel.ModeState draft() {
        return (DisplayModePanel.ModeState)field(fixture.panel,"draft");
    }
    private boolean changeSystem(int row) {
        return (boolean)invoke(fixture.panel,"changeSystemChoice",new Class<?>[]{int.class},row);
    }
    private static DisplayModePanel.DisplayCapabilities xrCaps(int width,int height,boolean known) {
        Display.Mode live=mode(1,width,height,60);
        return new DisplayModePanel.DisplayCapabilities(5,"Synthetic XR",live,new Display.Mode[]{live},true,known);
    }

    private void xrSelectionChecks() {
        PairSwitch pair = new PairSwitch(7, 10000, 8101, 10);
        check(pair.next(true,true,true,true)==PairSwitch.Step.WAIT, "Binder alone");
        pair.result = true;
        check(pair.next(true,false,false,true)==PairSwitch.Step.WAIT, "Result alone");
        check(pair.next(true,true,false,false)==PairSwitch.Step.WAIT, "Background permission");
        check(pair.next(true,true,false,true)==PairSwitch.Step.REQUEST, "Permission");
        check(pair.next(true,true,false,true)==PairSwitch.Step.WAIT, "Single request");
        check(pair.next(true,true,true,false)==PairSwitch.Step.ATTACH, "Live grant");
        check(pair.next(true,true,true,true)==PairSwitch.Step.WAIT, "Single attach");
        for (int bits=0; bits<16; bits++) {
            check(pair.canCommit((bits&1)!=0,(bits&2)!=0,(bits&4)!=0,(bits&8)!=0)==(bits==15),
                    "Current request, matching live server, grant and ready helper");
            check(pair.current((bits&1)!=0?60009:60010,(bits&2)!=0?7:8,(bits&4)!=0,(bits&8)!=0)==(bits==15),
                    "Bounded lifetime, same submission and backend");
        }
        pair.attaching=false;
        check(pair.next(true,true,true,true)==PairSwitch.Step.ATTACH,"One retry");
        pair.attaching=false;
        check(pair.next(true,true,true,true)==PairSwitch.Step.CANCEL,"Bounded retry");
        check(pair.next(false,true,true,true)==PairSwitch.Step.CANCEL,"Expired owner");

        final int down=RawPodInputController.MENU_DOWN, up=RawPodInputController.MENU_UP;
        main(() -> {
            fixture = new Fixture();
            Display.Mode hd = mode(1,1920,1080,60);
            fixture.output = new DisplayModePanel.DisplayCapabilities(10,"Synthetic XR",hd,
                    new Display.Mode[]{hd},true,true,true,true);
            fixture.current = new DisplayModePanel.ModeState(0,false,true,"1920x1080",true);
            fixture.current.selection=0;
            fixture.target=new int[]{10,1920,1080};
            reopen();
            var panel=fixture.panel;
            set(panel,"dpadNavigationEnabled",true);
            set(panel,"focus",3);
            panel.navigate(down);
            check((int)field(panel,"focus")==7,"Down to XR");
            panel.select();
            check(!panel.hasUnappliedChanges(),"Center arms only");
            panel.select();
            check(panel.hasUnappliedChanges() && fixture.selectionWrites==0,"Center checks, no early write");
            saveSelection("focus");
            panel.navigate(up);
            check((int)field(panel,"focus")==3,"Up to Window");
            panel.navigate(down);
            panel.navigate(down);
            check((int)field(panel,"focus")==5,"Down to Apply");
            panel.navigate(up);
            check((int)field(panel,"focus")==7,"Up from Apply");
            panel.navigate(down);
            panel.select();
            panel.select();
        });
        waitFor(()->!(boolean)field(fixture.panel,"applying"),"Isolated write finished");
        main(()->{
            var panel=fixture.panel;
            check(fixture.selectionWrites==1 && fixture.current.selection==1 && fixture.transitions==0
                    && fixture.writes==0 && fixture.dismisses==0 && !panel.hasUnappliedChanges(),
                    "No mode rewrite, launcher restart or input release");
            saveSelection("saved");
            var draft=(DisplayModePanel.ModeState)field(panel,"draft");
            draft.single=false;
            fixture.current.selection=0;
        });
        waitFor(()->((DisplayModePanel.ModeState)field(fixture.panel,"draft")).selection==0,
                "Settings change observed by live poll");
        main(()->{
            var panel=fixture.panel;
            var draft=(DisplayModePanel.ModeState)field(panel,"draft");
            check(!draft.single,"External change preserved window edit");
            draft.single=true;
            set(panel,"dpadNavigationEnabled",false);
            for (int width : new int[]{810,1440,1920}) {
                View surface=new View(getTargetContext());
                surface.layout(0,0,width,1080);
                panel.setNativePointerView(surface);
                float scale=PopupSizing.controls(width,1080);
                float top=(1080-(float)invoke(panel,"maxPageCardHeight",new Class<?>[0])*scale)/2;
                panel.handlePointer(width/2f-320*scale,top+651*scale,false);
                check(draft.selection==0 && (int)field(panel,"focus")==7,"Hover at "+width);
                panel.handlePointer(width/2f-320*scale,top+651*scale,true);
                check(draft.selection==1,"Pointer on checkbox at "+width);
                if(width!=1920) {
                    panel.handlePointer(width/2f-220*scale,top+651*scale,true);
                    check(draft.selection==0,"Pointer on label at "+width);
                }
            }
            fixture.reject=true;
            invoke(panel,"applyDraft",new Class<?>[0]);
        });
        waitFor(()->!(boolean)field(fixture.panel,"applying"),"Rejected write finished");
        main(()->{
            var panel=fixture.panel;
            check(fixture.selectionWrites==2 && fixture.current.selection==0
                    && ((String)field(panel,"statusMessage")).contains("not confirmed"),"Readback required");
            set(panel,"focus",3);
            panel.navigate(down);
            panel.select();
            check(panel.hasUnappliedChanges(),"Pending before disconnect");
            fixture.output=DisplayModePanel.DisplayCapabilities.unavailable();
            panel.displayTopologyChanged();
            check((int)field(panel,"focus")==3 && !panel.hasUnappliedChanges(),"Disconnect clears edit and focus");
            panel.navigate(down);
            check((int)field(panel,"focus")==4,"Skip on disconnect");
            Display.Mode hd=mode(1,1920,1080,60);
            var hdmi=new DisplayModePanel.DisplayCapabilities(11,"HDMI",hd,new Display.Mode[]{hd},false,true,false,true);
            set(panel,"capabilities",hdmi);
            set(panel,"awaitingDisplayRead",false);
            set(panel,"focus",3);
            panel.navigate(down);
            check((int)field(panel,"focus")==4 && !(boolean)invoke(panel,"selectionShown",new Class<?>[0]),
                    "HDMI skips XR selection");
            check(fixture.selectionWrites==2 && fixture.writes==0,"No implicit retry");
        });
    }

    private void saveSelection(String name) {
        Bitmap frame=(Bitmap)invoke(fixture.panel,"drawPanel",new Class<?>[]{int.class,int.class},1920,1080);
        var file=new java.io.File(getTargetContext().getExternalFilesDir(null),"xr-"+name+".png");
        try(var out=new java.io.FileOutputStream(file)) {
            check(frame.compress(Bitmap.CompressFormat.PNG,100,out),"XR screenshot");
        } catch(java.io.IOException failure) { throw new AssertionError(failure); }
    }

    private void create() {
        if (fixture != null) main(() -> fixture.panel.destroy());
        main(() -> { fixture = new Fixture(); reopen(); });
    }
    private void reopen() {
        View pointer = new View(getTargetContext());
        pointer.layout(0,0,fixture.target[1],fixture.target[2]);
        fixture.panel.setNativePointerView(pointer); // Detached View only; never WindowManager.
        check(fixture.panel.show(), "Mock popup is visible without a real surface");
    }
    private void apply(boolean threeD, String resolution, boolean hidden) {
        DisplayModePanel.ModeState draft = (DisplayModePanel.ModeState) field(fixture.panel,"draft");
        draft.is3d=threeD; draft.resolution=resolution;
        set(fixture.panel,"page",hidden ? 2 : 1);
        invoke(fixture.panel,"applyDraft",new Class<?>[0]);
    }
    private void complete(Object request, DisplayModePanel.ModeState observed,
            DisplayModePanel.DisplayCapabilities output,int[] target) {
        invoke(fixture.panel,"completeModeVerification",new Class<?>[]{request.getClass(),
                DisplayModePanel.ModeState.class,DisplayModePanel.DisplayCapabilities.class,int[].class},
                request,observed,output,target);
    }
    private static void expire(Object request) { set(request,"startedAt",SystemClock.uptimeMillis()-20_000L); }

    private final class BulkFixture extends Fixture {
        final List<String> events=new java.util.concurrent.CopyOnWriteArrayList<>();
        boolean invalidateOnRelease, failSettlement;
        int sourceTask = 101;
        @Override public int closePriority(DisplayModePanel.WindowTarget t) {
            if (t.taskId == sourceTask) return 2;
            return t.displayId == 11 ? 1 : 0;
        }
        private String id(DisplayModePanel.WindowTarget t) {
            return t.taskId == 109 ? "Peer" : Integer.toString(t.displayId);
        }
        @Override public void onDismissRequested(DisplayModePanel.DismissReason reason) {
            check(reason == DisplayModePanel.DismissReason.CANCEL, "Handoff failure dismisses the popup");
            events.add("dismiss");
            panel.hide();
        }
        @Override public boolean closeWindow(DisplayModePanel.WindowTarget t) {
            events.add("legacy"+id(t)); return true;
        }
        @Override public BooleanSupplier checkedClose(DisplayModePanel.WindowTarget t) {
            if (android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) throw new AssertionError("Worker check");
            events.add("check"+id(t));
            if (t.displayId==13) return null;
            return ()->{
                events.add("send"+id(t));
                if (t.displayId==14) throw new IllegalStateException("Synthetic lost reply");
                return true;
            };
        }
        @Override public java.util.function.Consumer<Boolean> releaseCloseShield(DisplayModePanel.WindowTarget t) {
            if (android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) throw new AssertionError("Main handoff");
            events.add("shield"+id(t));
            if (invalidateOnRelease) {
                set(panel,"pollGeneration",(int)field(panel,"pollGeneration")+1);
            }
            return accepted->{
                if (failSettlement) throw new IllegalStateException("Synthetic handoff failure");
                if (t.displayId == 18 && accepted) sourceTask = 104;
                if (t.displayId==12 && accepted) {
                    rows().removeIf(row->row.taskId==t.taskId);
                    rows().add(testWindow(12,202,t.packageName));
                }
                events.add("settle"+id(t)+":"+accepted);
            };
        }
        @SuppressWarnings("unchecked")
        List<DisplayModePanel.WindowTarget> rows() { return (List<DisplayModePanel.WindowTarget>) field(panel,"windows"); }
    }

    private static DisplayModePanel.WindowTarget testWindow(int display,int task,String pkg) {
        return new DisplayModePanel.WindowTarget(display,task,pkg,pkg+"/.Main",pkg,800,600,true,false);
    }

    private void checkBulkClose() throws Exception {
        main(()->fixture=new BulkFixture());
        BulkFixture f=(BulkFixture)fixture;
        main(()->{
            set(f.panel,"visible",true);
            set(f.panel,"targetPickerOpen",true);
            set(f.panel,"actionDisplayId",12); // The input shield has since moved to display 11.
            f.rows().add(testWindow(11,101,"example.source"));
            f.rows().add(testWindow(11,109,"example.peer"));
            f.rows().add(testWindow(12,102,"example.other"));
            f.rows().add(testWindow(12,102,"example.other"));
            f.rows().add(testWindow(13,103,"example.gone"));
            f.rows().add(testWindow(14,104,"example.uncertain"));
            f.rows().add(testWindow(15,105,BuildConfig.APPLICATION_ID));
            invoke(f.panel,"activateCloseAll",new Class[]{boolean.class},false);
            check(f.events.isEmpty(),"First click only asks");
            f.rows().add(testWindow(16,106,"example.new"));
            invoke(f.panel,"activateCloseAll",new Class[]{boolean.class},false);
        });
        waitFor(()->!(boolean)field(f.panel,"closingAll"),"Bulk close finished");
        check(f.events.stream().noneMatch(event->event.startsWith("legacy")),
                "Close all must use the guarded individual X route");
        check(f.events.equals(List.of("check12","shield12","send12","settle12:true","check13",
                "check14","shield14","send14","settle14:false","checkPeer","shieldPeer","sendPeer","settlePeer:true","check11","shield11","send11","settle11:true")),
                "Sequence and uncertain delivery: "+f.events);
        main(()->{
            check(f.rows().stream().anyMatch(t->t.taskId==202) && f.rows().stream().noneMatch(t->t.taskId==101),
                    "A replacement in the same slot stays listed");
            check("Couldn't confirm 2 closes".equals(field(f.panel,"pickerNotice")),"Partial failure is reported");
            f.rows().clear();
            f.rows().add(testWindow(12,102,"example.other"));
            f.rows().add(testWindow(11,101,"example.source"));
            f.rows().add(0,testWindow(18,108,"example.first"));
            f.rows().add(testWindow(14,104,"example.nextsource"));
            f.rows().add(testWindow(14,104,"example.nextsource"));
            f.events.clear();
            invoke(f.panel,"activateCloseAll",new Class[]{boolean.class},false);
            f.rows().add(testWindow(16,106,"example.new"));
            check((int)invoke(f.panel,"closeAllCount",new Class[0])==4,"Armed count stays on four distinct tasks");
            invoke(f.panel,"activateCloseAll",new Class[]{boolean.class},false);
        });
        waitFor(()->!(boolean)field(f.panel,"closingAll"),"Owner change during batch");
        check(f.events.indexOf("send14") > f.events.indexOf("send11") && f.events.contains("send11"),
                "The new input owner moves to the end");
        main(()->{
            f.rows().clear();
            f.rows().add(testWindow(12,102,"example.other"));
            f.rows().add(testWindow(11,101,"example.source"));
            f.events.clear(); f.sourceTask=101; f.failSettlement=true;
            invoke(f.panel,"activateCloseAll",new Class[]{boolean.class},true);
        });
        waitFor(()->!(boolean)field(f.panel,"closingAll"),"Unsafe handoff cancels remaining closes");
        check(f.events.equals(List.of("check12","shield12","send12","dismiss")), "No send after lost handoff");
        main(()->{
            set(f.panel,"visible",true);
            f.rows().clear();
            f.rows().add(testWindow(12,102,"example.other"));
            f.rows().add(testWindow(11,101,"example.source"));
            f.events.clear(); f.failSettlement=false; f.invalidateOnRelease=true;
            invoke(f.panel,"activateCloseAll",new Class[]{boolean.class},true);
        });
        waitFor(()->f.events.contains("settle12:false"),"Old generation settles the shield");
        check(f.events.equals(List.of("check12","shield12","settle12:false")),
                "Session change cancels before dispatch and stops subsequent closes");
    }

    private class Fixture implements DisplayModePanel.Host, DisplayModePanel.ModeBackend {
        DisplayModePanel panel = new DisplayModePanel(getTargetContext(),this,this);
        volatile DisplayModePanel.ModeState current = new DisplayModePanel.ModeState(0,true,true,"3840x2160x30",true);
        volatile DisplayModePanel.DisplayCapabilities output = caps(3840,2160,30);
        volatile int[] target = {10,1920,2160};
        volatile int writes, transitions, dismisses, results, guides;
        volatile boolean confirmed, inputReleased, reject, prepareFailure, transitionFailure,
                outputMismatch, blockTransition, prepareOutputChange;
        volatile String resultTitle, resultDetail;
        CountDownLatch transitionGate = new CountDownLatch(1);
        volatile int selectionWrites;
        public boolean writeSelection(int value) {
            selectionWrites++;
            if (!reject) current.selection = value;
            return true; // Test ignored writes even after apparent command success.
        }
        public DisplayModePanel.ModeState read() { return current.copy(); }
        public void prepare(boolean reconnect) throws Exception {
            if (prepareFailure) throw new Exception("Synthetic unsupported transition");
            if (prepareOutputChange) output=caps(3840,2160,30);
        }
        public boolean write(DisplayModePanel.ModeState mode) {
            writes++;
            if (reject) return false;
            current=mode.copy(); current.advanced3dSupported=current.is3d;
            return true;
        }
        public void transition(boolean reconnect) throws Exception {
            check(inputReleased && !panel.isVisible(),"Native transition must follow modal/input release");
            transitions++;
            if (blockTransition) check(transitionGate.await(5,TimeUnit.SECONDS),"Synthetic transition timed out");
            if (transitionFailure) throw new Exception("Synthetic transition rejection");
            if (!outputMismatch) output=current.resolution.contains("2160")
                    ? caps(3840,2160,30) : caps(1920,1080,60);
            target=new int[]{20,1920,1080};
        }
        public int[] getTargetDisplayInfo() { return target.clone(); }
        volatile int capReads, windowReads;
        volatile boolean observing = true;
        public boolean observesDisplayChanges() { return observing; }
        public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() { capReads++; return output; }
        public List<DisplayModePanel.WindowTarget> getAppWindows() { windowReads++; return Collections.emptyList(); }
        public int getPreferredWindowLayout(DisplayModePanel.WindowTarget window) { return 0; }
        public boolean applyWindowLayout(DisplayModePanel.WindowTarget window,int layout) { return false; }
        public boolean relaunchWindow(DisplayModePanel.WindowTarget window) { return false; }
        public boolean isDpadNavigationEnabled() { return false; }
        public void onDpadNavigationRequested(boolean enabled) {}
        public void onDismissRequested(DisplayModePanel.DismissReason reason) {
            check(reason==DisplayModePanel.DismissReason.APPLYING,"Accepted mode closes with its dedicated reason");
            inputReleased=true; panel.hideForModeApply(); dismisses++;
        }
        public void onHaptic(int type) {}
        public void onDpadSelectArmed() {}
        public void onResultReady(String title,String detail) { throw new AssertionError("Mode result must not depend on a visible modal"); }
        public void onNative3dGuideRequested(String resolution) { guides++; panel.hide(); }
        public void onBackgroundApplyResult(String title,String detail,boolean success) {
            check(!panel.isVisible(),"No modal accompanies background feedback");
            results++; resultTitle=title; resultDetail=detail; confirmed=success;
        }
    }

    private static DisplayModePanel.DisplayCapabilities caps(int width,int height,int hz) {
        Display.Mode active=mode(1,width,height,hz);
        Display.Mode hd=mode(2,1920,1080,60);
        Display.Mode fourK=mode(3,3840,2160,30);
        Display.Mode dual=mode(4,3840,1080,60);
        return new DisplayModePanel.DisplayCapabilities(5,"Synthetic HDMI",active,
                new Display.Mode[]{hd,fourK,dual},false,true);
    }
    private static Display.Mode mode(int id,int width,int height,float hz) {
        try {
            for(java.lang.reflect.Executable member : org.lsposed.hiddenapibypass.HiddenApiBypass
                    .getDeclaredMethods(Display.Mode.class)) {
                if (!(member instanceof java.lang.reflect.Constructor<?> constructor)) continue;
                Class<?>[] types=constructor.getParameterTypes();
                if(types.length<4 || types[0]!=int.class || types[1]!=int.class
                        || types[2]!=int.class || types[3]!=float.class) continue;
                Object[] args=new Object[types.length]; args[0]=id;args[1]=width;args[2]=height;args[3]=(float)hz;
                boolean supported=true;
                for(int i=4;i<types.length;i++) {
                    if(types[i]==float.class)args[i]=(float)hz;
                    else if(types[i]==float[].class)args[i]=new float[0];
                    else if(types[i]==int[].class)args[i]=new int[0];
                    else { supported=false;break; }
                }
                if(supported) return (Display.Mode) org.lsposed.hiddenapibypass.HiddenApiBypass
                        .newInstance(Display.Mode.class,args);
            }
            throw new NoSuchMethodException("Synthetic display-mode constructor");
        } catch (Exception failure) { throw new RuntimeException(failure); }
    }
    private void waitFor(BooleanSupplier condition,String message) {
        long end=SystemClock.uptimeMillis()+4_000L;
        while(SystemClock.uptimeMillis()<end) {
            AtomicReference<Boolean> okay=new AtomicReference<>(); main(() -> okay.set(condition.getAsBoolean()));
            if(Boolean.TRUE.equals(okay.get())) return;
            SystemClock.sleep(30);
        }
        throw new AssertionError(message);
    }
    private void main(Runnable action) {
        AtomicReference<Throwable> error=new AtomicReference<>();
        runOnMainSync(() -> { try { action.run(); } catch(Throwable failure) { error.set(failure); } });
        if(error.get()!=null) throw new AssertionError(error.get());
    }
    private static Object field(Object owner,String name) {
        try { Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner); }
        catch(Exception failure) { throw new RuntimeException(failure); }
    }
    private static void set(Object owner,String name,Object value) {
        try { Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);field.set(owner,value); }
        catch(Exception failure) { throw new RuntimeException(failure); }
    }
    private static Object invoke(Object owner,String name,Class<?>[] types,Object... values) {
        try { Method method=owner.getClass().getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(owner,values); }
        catch(Exception failure) { throw new RuntimeException(failure); }
    }
    private static void check(boolean value,String message) { if(!value) throw new AssertionError(message); }
}
