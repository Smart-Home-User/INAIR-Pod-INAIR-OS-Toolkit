package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;

final class ShizukuSetupBundleChecks {
    private ShizukuSetupBundleChecks() {}

    private static ShizukuBuildChooser.Host host(Activity activity) {
        return new ShizukuBuildChooser.Host() {
            @Override public boolean helperReady() { return false; }
            @Override public boolean rootHelperReady() { return false; }
            @Override public boolean shizukuSelected() { return true; }
            @Override public PrivilegeBridge bridge() { return null; }
            @Override public Activity activity() { return activity; }
            @Override public void openPage(String url) { throw new AssertionError("Unexpected browser launch"); }
            @Override public int maxDialogHeight() { return 600; }
        };
    }

    static void verifyFrame1017(Instrumentation test,String which) throws Exception {
        Context app=test.getTargetContext();
        File dir=new File(app.getExternalFilesDir(null),"bundle1017");
        check(dir.isDirectory() || dir.mkdirs(),"Create preview directory");
        if ("frame".equals(which)) {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (var input = app.getResources().openRawResource(R.drawable.pod_screenshot_frame)) {
                byte[] block = new byte[8192];
                int count;
                while ((count = input.read(block)) != -1) digest.update(block, 0, count);
            }
            String fingerprint = new java.math.BigInteger(1, digest.digest()).toString(16);
            check("2b722ae4f212000a4a7f7dac9644a2ecc616746db4e108aabb2a1ac2f89cf616".equals(fingerprint),
                    "Approved matte black Pod frame is packaged");
            android.graphics.Bitmap art=PodScreenshotFrame.load(app);
            check(art!=null,"Load Pod artwork");
            try {
                check(art.getPixel(100,1000)!=art.getPixel(272,900),"Housing has a soft reflection");
                check(android.graphics.Color.alpha(art.getPixel(272,264))==0,"Clear screen aperture");
            } finally { art.recycle(); }
            AtomicReference<android.graphics.Bitmap> rendered=new AtomicReference<>();
            test.runOnMainSync(()->rendered.set(PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",
                    PodWidgetDeckActivity.DeckState.empty(),0)));
            android.graphics.Bitmap clock=rendered.get();
            byte[] composed;
            try (var bytes=new java.io.ByteArrayOutputStream()) {
                clock.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes);
                composed=PodScreenshotFrame.apply(app,bytes.toByteArray());
                check(composed!=null,"Frame the rendered clock widget");
            } finally { clock.recycle(); }
            Files.write(new File(dir,"pod-clock-1017.png").toPath(),composed);
            try { PodScreenshotChecks.verify(test); }
            catch(Exception error) { throw new AssertionError("Screen capture fixture",error); }
            try { CameraPodStyleChecks.verify(app,dir); }
            catch(Exception error) { throw new AssertionError("Camera capture fixture",error); }
            return;
        }
        Activity page=test.startActivitySync(new Intent(app,SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure=new AtomicReference<>();
        test.runOnMainSync(()->{
            try {
                var panel=new ShizukuControlsView(page,false);
                TextView restart=(TextView) field(ShizukuControlsView.class,"restart").get(panel);
                check("Restart Shizuku".contentEquals(restart.getText()),"Restart button names Shizuku");
                var chooser=new ShizukuBuildChooser(page,host(page));
                Class<?> type=ShizukuBuildChooser.class;
                var selected=ShizukuBuildCatalog.NEXT;
                var pkg=ShizukuSigners.installed(app.getPackageManager());
                check(pkg!=null && ShizukuSigners.buildOf(pkg)!=null,"Known emulator Shizuku manager installed");
                selected=ShizukuSigners.buildOf(pkg);
                var installer=ShizukuBuildInstaller.get(app);
                @SuppressWarnings("unchecked")
                var releases=(java.util.Map<String,ShizukuReleaseClient.Release>)field(ShizukuBuildInstaller.class,"releases").get(installer);
                var saved=releases.put(selected.id(),release(selected,selected.releasesUrl()+"/download/v1.2/manager.apk"));
                try {
                    field(type,"installed").setBoolean(chooser,true);
                    field(type,"installedInfo").set(chooser,pkg);
                    field(type,"installedVersion").set(chooser,"1.0");
                    field(type,"selected").setInt(chooser,ShizukuBuildCatalog.BUILDS.indexOf(selected));
                    field(type,"userChose").setBoolean(chooser,true);
                    Method render=type.getDeclaredMethod("render");render.setAccessible(true);render.invoke(chooser);
                    TextView action=chooser.findViewWithTag("shizuku-build-primary");
                    check(action.isEnabled() && action.getText().toString().startsWith("Update"),"Show real Update action");
                    TextView note=(TextView)field(type,"savedNote").get(chooser);
                    check(note.getText().toString().contains("offline"),"Built-in notice explains offline switching");
                    int width=Math.min(page.getResources().getDisplayMetrics().widthPixels-64,Math.round(624*page.getResources().getDisplayMetrics().density));
                    chooser.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                    chooser.layout(0,0,width,chooser.getMeasuredHeight());
                    View selector=(View)field(type,"selector").get(chooser);
                    android.graphics.Rect ar=new android.graphics.Rect(0,0,action.getWidth(),action.getHeight());
                    android.graphics.Rect sr=new android.graphics.Rect(0,0,selector.getWidth(),selector.getHeight());
                    chooser.offsetDescendantRectToMyCoords(action,ar);chooser.offsetDescendantRectToMyCoords(selector,sr);
                    check(ar.right==sr.right,"Update pill aligns with the build selector");
                    android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(width,chooser.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                    try(var stream=new java.io.FileOutputStream(new File(dir,"shizuku-build-"+which+".png"))){
                        android.graphics.Canvas canvas=new android.graphics.Canvas(image);canvas.drawColor(PodUi.BG);chooser.draw(canvas);
                        check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream),"Save chooser preview");
                    } finally {image.recycle();}
                    check(!SettingsSearch.search("restart Shizuku").isEmpty(),"Restart remains searchable");
                } finally {if(saved==null)releases.remove(selected.id());else releases.put(selected.id(),saved);chooser.dispose();}
            } catch(Throwable error){failure.set(error);}
            finally {page.finish();}
        });
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }

    static void verifyPolish(Instrumentation instrumentation) {
        Context app = instrumentation.getTargetContext();
        Activity activity = instrumentation.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            ShizukuBuildCatalog.Build previous = CustomShizukuSource.load(app);
            try {
                CustomShizukuSource.save(app, null);
                ShizukuBuildChooser.Host host = host(activity);
                ShizukuBuildChooser chooser = new ShizukuBuildChooser(activity, host);
                chooser.refresh();
                View toggle = chooser.findViewWithTag("shizuku-build-description-toggle");
                check(toggle != null, "Description disclosure is missing");
                View why = chooser.findViewWithTag("shizuku-build-why");
                View uninstall = chooser.findViewWithTag("shizuku-build-uninstall");
                check(why.getVisibility() == View.GONE && uninstall.getVisibility() == View.VISIBLE,
                        "Only description starts collapsed");
                toggle.performClick();
                check(why.getVisibility() == View.VISIBLE && uninstall.getVisibility() == View.VISIBLE
                                && toggle.getContentDescription().toString().contains("expanded"),
                        "Description expands without moving Uninstall into the disclosure");
                toggle.performClick();
                check(why.getVisibility() == View.GONE, "Description collapses again");
                ShizukuBuildCatalog.Build unsigned = CustomShizukuSource.parse("https://github.com/example/manager", "");
                ShizukuBuildCatalog.Build signed = CustomShizukuSource.parse(unsigned.pageUrl(), "0".repeat(64));
                java.lang.reflect.Field released = ShizukuBuildInstaller.class.getDeclaredField("releases");
                released.setAccessible(true);
                @SuppressWarnings("unchecked")
                var releases = (java.util.Map<String, ShizukuReleaseClient.Release>)
                        released.get(ShizukuBuildInstaller.get(app));
                java.lang.reflect.Field selected = ShizukuBuildChooser.class.getDeclaredField("selected");
                selected.setAccessible(true);
                java.lang.reflect.Field userChose = ShizukuBuildChooser.class.getDeclaredField("userChose");
                userChose.setAccessible(true);
                for (var build : new ShizukuBuildCatalog.Build[]{unsigned, signed}) {
                    CustomShizukuSource.save(app, build);
                    ShizukuReleaseClient.Release available = release(build,
                            build.releasesUrl() + "/download/v1.2/manager.apk");
                    check(available.installable(), "The synthetic GitHub release has an APK");
                    releases.put(build.id(), available);
                    chooser = new ShizukuBuildChooser(activity, host);
                    selected.setInt(chooser, ShizukuBuildCatalog.BUILDS.size());
                    userChose.setBoolean(chooser, true);
                    chooser.refresh();
                    TextView primary = chooser.findViewWithTag("shizuku-build-primary");
                    TextView status = chooser.findViewWithTag("shizuku-build-status");
                    // Without a fingerprint the action is enabled too: the first install asks to trust
                    // the downloaded APK's certificate.
                    boolean unsignedNote = ShizukuBuildChooser.FIRST_INSTALL_NOTE.equals(
                            status.getText().toString().replace('\u00a0', ' '));
                    check(primary.getText().toString().replace('\u00a0', ' ').equals("Switch to this build")
                                    && primary.isEnabled() && unsignedNote == build.signerSha256().isEmpty()
                                    && chooser.findViewWithTag("shizuku-build-github").getVisibility() == View.VISIBLE,
                            "Switch state with fingerprint present=" + !build.signerSha256().isEmpty()
                                    + " was " + primary.getText() + " enabled=" + primary.isEnabled()
                                    + " custom=" + chooser.selectedBuild().custom()
                                    + " github=" + chooser.findViewWithTag("shizuku-build-github").getVisibility());
                    field(ShizukuBuildChooser.class, "installed").setBoolean(chooser, false);
                    field(ShizukuBuildChooser.class, "installedInfo").set(chooser, null);
                    Method render = ShizukuBuildChooser.class.getDeclaredMethod("render");
                    render.setAccessible(true);
                    render.invoke(chooser);
                    check(primary.getText().toString().replace('\u00a0', ' ').equals("Install 1.2")
                                    && primary.isEnabled(),
                            "Custom Install is enabled with or without a fingerprint (961: trust on first download)");
                }
                long install = ShizukuSetupGuide.shizukuInstallTime(app);
                check(install > 0 && !ShizukuSetupGuide.recordFirstAuthorizationOffer(app, install + 1)
                                && ShizukuSetupGuide.recordFirstAuthorizationOffer(app, install)
                                && !ShizukuSetupGuide.recordFirstAuthorizationOffer(app, install),
                        "One automatic authorization offer for the matching installation");
                verifyStaleSetupGrant(app, install);
            } catch (Throwable error) { failure.set(error); }
            finally {
                CustomShizukuSource.save(app, previous);
                activity.finish();
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private static void verifyStaleSetupGrant(Context app, long installTime) throws Exception {
        check(!rikka.shizuku.Shizuku.pingBinder(), "No live Shizuku server in the stale-grant fixture");
        PrivilegeBridge bridge = PrivilegeBridge.get(app);
        java.lang.reflect.Field pending = field(PrivilegeBridge.class, "pendingSetupAuthorization");
        var constructor = pending.getType().getDeclaredConstructor(android.os.IBinder.class, long.class);
        constructor.setAccessible(true);
        pending.set(bridge, constructor.newInstance(new android.os.Binder(), installTime));
        java.lang.reflect.Field requesting = field(PrivilegeBridge.class, "shizukuPermissionPending");
        requesting.setBoolean(bridge, true);
        java.lang.reflect.Field startup = field(PrivilegeBridge.class, "startupShizukuPermission");
        int permissionBefore = startup.getInt(bridge);
        AppPreferences.PrivilegeMode modeBefore = AppPreferences.getPrivilegeMode(app);
        var listener = (rikka.shizuku.Shizuku.OnRequestPermissionResultListener)
                field(PrivilegeBridge.class, "permissionListener").get(bridge);
        int requestCode = field(PrivilegeBridge.class, "SHIZUKU_SETUP_REQUEST").getInt(null);
        listener.onRequestPermissionResult(requestCode, android.content.pm.PackageManager.PERMISSION_GRANTED);
        check(!requesting.getBoolean(bridge) && pending.get(bridge) == null
                        && startup.getInt(bridge) == permissionBefore
                        && AppPreferences.getPrivilegeMode(app) == modeBefore && !bridge.isConnected(),
                "A grant from a stale server cannot mark readiness or change the backend");
    }

    private static java.lang.reflect.Field field(Class<?> type, String name) throws NoSuchFieldException {
        java.lang.reflect.Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    static void run(Instrumentation instrumentation) throws Exception {
        int[] missing = ShizukuSetupSteps.states(false, false, false);
        int[] unpaired = ShizukuSetupSteps.states(true, false, false);
        int[] paired = ShizukuSetupSteps.states(true, true, false);
        check(!ShizukuSetupSteps.canShow(1, missing) && ShizukuSetupSteps.shown(2, missing) == 0,
                "Next and step selection require installation");
        check(ShizukuSetupSteps.canShow(1, unpaired) && ShizukuSetupSteps.shown(2, unpaired) == 1,
                "Start is gated while pairing is pending");
        check(ShizukuSetupSteps.canShow(2, paired) && ShizukuSetupSteps.canShow(0, paired),
                "Successful or explicitly confirmed pairing allows Start and Back");
        for (ShizukuBuildCatalog.Build build : new ShizukuBuildCatalog.Build[]{ShizukuBuildCatalog.THEDJCHI,
                ShizukuBuildCatalog.RIKKA}) {
            String note = ShizukuBuildCatalog.note(build);
            check(note.endsWith("On INAIR OS, you’ll usually enter the pairing code in Shizuku’s own dialog.")
                    && !note.contains("multi-window"), "Pairing note follows the build features");
        }
        Context app = instrumentation.getTargetContext();
        String signer = ShizukuBuildCatalog.NEXT.signerSha256();
        ShizukuBuildCatalog.Build verified = CustomShizukuSource.parse("https://github.com/Example/Manager/releases/", signer);
        ShizukuBuildCatalog.Build browse = CustomShizukuSource.parse("https://github.com/example/manager", "");
        check(verified.label().equals("example/manager · Custom") && !verified.id().equals(browse.id()),
                "Trust and repository identity are part of the custom cache key");
        check(ShizukuBuildCatalog.pairingSteps(verified).contains("**I’ve paired in Shizuku**"),
                "An installed custom manager gets an in-app pairing route");
        for (String invalid : new String[]{"https://github.com.evil.example/org/repo", "https://github.com@evil.example/a/b",
                "http://github.com/a/b", "https://github.com/a/../b", "https://github.com/a/b?token=example"}) {
            try {
                CustomShizukuSource.parse(invalid, "");
                throw new AssertionError("Accepted an invalid GitHub source");
            } catch (IllegalArgumentException expected) { }
        }
        CustomShizukuSource.save(app, verified);
        check(verified.equals(CustomShizukuSource.load(app)), "The device-local source round trips");
        CustomShizukuSource.save(app, null);
        check(CustomShizukuSource.load(app) == null, "Remove clears the repository and its trust");
        check(release(verified, "https://github.com/Example/Manager/releases/download/v1.2/manager.apk").installable(),
                "Release metadata accepts the selected repository with canonical casing");
        check(!release(verified, "https://github.com/Example/Manager-Other/releases/download/v1.2/manager.apk").installable(),
                "A different repository's asset is excluded");

        File fixture = File.createTempFile("shizuku-signature", ".apk", app.getCacheDir());
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation()
                .executeShellCommand("cat /data/local/tmp/toolkit-shizuku-next-fixture.apk"))) {
            Files.copy(in, fixture.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            PackageInfo info = ShizukuSigners.archive(app.getPackageManager(), fixture.getPath());
            check(ShizukuSigners.matches(verified, info) && !ShizukuSigners.matches(browse, info)
                    && !ShizukuSigners.matches(CustomShizukuSource.parse(verified.pageUrl(), "0".repeat(64)), info)
                    && ShizukuSigners.buildOf(info) == ShizukuBuildCatalog.NEXT,
                    "APK archive signer must match the custom pin without changing built-in identity");
        } finally {
            Files.deleteIfExists(fixture.toPath());
        }
        Method target = ShizukuBuildInstaller.class.getDeclaredMethod("targetSystemActivity", Intent.class);
        target.setAccessible(true);
        Intent install = new Intent("android.intent.action.INSTALL_PACKAGE")
                .setDataAndType(Uri.parse("content://app.inairos.toolkit.shizukubuilds/fixture.apk"),
                        "application/vnd.android.package-archive");
        check((boolean) target.invoke(ShizukuBuildInstaller.get(app), install) && install.getComponent() != null,
                "A custom APK is granted to Android’s resolved system installer");
        verifyGuide(instrumentation, app);
    }

    private static void verifyGuide(Instrumentation instrumentation, Context app) {
        Activity activity = instrumentation.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try {
                class GuideHost implements ShizukuSetupGuide.Host {
                    boolean installed;
                    @Override public void openShizukuControls() { }
                    @Override public boolean shizukuInstalled() { return installed; }
                    @Override public boolean shizukuRunning() { return false; }
                    @Override public ShizukuBuildChooser newBuildChooser() { return null; }
                    @Override public void openPage(String url) { }
                }
                GuideHost host = new GuideHost();
                ShizukuSetupGuide guide = new ShizukuSetupGuide(activity, host);
                View next = guide.findViewWithTag("main-shizuku-guide-next");
                View start = guide.findViewWithTag("main-shizuku-guide-step:2");
                TextView counter = guide.findViewWithTag("main-shizuku-guide-step-count");
                check(next.getVisibility() == View.VISIBLE && !next.isEnabled() && !start.isEnabled(),
                        "Install shows an inactive Next and Start circle");
                host.installed = true;
                ShizukuSetupGuide.setPairAgain(activity, true); // Keep the full guide visible for the signed fixture.
                guide.render();
                check(!next.isEnabled() && !start.isEnabled() && counter.getText().toString().equals("Step 2 of 3"),
                        "Detected install advances to Pair, where Next and Start wait");
                View confirm = guide.findViewWithTag("main-shizuku-guide-confirm-pairing");
                check(confirm.getVisibility() == View.VISIBLE, "In-app pairing has an explicit way to continue");
                confirm.performClick();
                check(start.isEnabled() && counter.getText().toString().equals("Step 3 of 3"),
                        "Explicit confirmation opens Start");
            } catch (Throwable error) { failure.set(error); }
            finally { activity.finish(); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private static ShizukuReleaseClient.Release release(ShizukuBuildCatalog.Build build, String asset) throws Exception {
        JSONObject release = new JSONObject().put("tag_name", "v1.2");
        release.put("assets", new JSONArray().put(new JSONObject().put("name", "manager.apk").put("size", 100)
                .put("browser_download_url", asset).put("id", 1)));
        return ShizukuReleaseClient.parse(build, release, 0);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
