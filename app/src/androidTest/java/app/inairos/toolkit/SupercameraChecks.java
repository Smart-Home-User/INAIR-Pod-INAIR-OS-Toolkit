package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import java.util.List;

/** The fanless Pod's 3301:200A descriptor values, with an isolated last-used UVC camera. */
final class SupercameraChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void historyProcess(Context app, String test) {
        CameraInfo.attachHistory(app);
        if (test.equals("scopeHistoryWrite")) {
            PreviewHistory.clear(PreviewHistory.revision());
            for (int i=0; i<7; i++) {
                PreviewHistory.Trial trial = new PreviewHistory.Trial(i%2==0, false);
                trial.input = "1280 × 720 · 15.0 fps";
                trial.lensNote = " · Lens OK";
                trial.lensEvidence = "Switch to 1 · 9 B · 27 ms";
                trial.stage = "Stop sent · Held";
                trial.save("Preview finished", i, i);
            }
        } else if (test.equals("scopeHistoryRead")) {
            String[] saved = PreviewHistory.details();
            check(saved.length==5 && saved[0].contains(" · Pod · ") && saved[0].contains("6 shown")
                    && saved[0].contains("9 B · 27 ms") && saved[1].contains(" · External display · ")
                    && saved[4].contains("2 shown") && PreviewHistory.lastInput().contains("1280"), "Shared history lost");
            long revision = PreviewHistory.revision();
            PreviewHistory.clear(revision-1);
            check(PreviewHistory.revision()==revision, "Stale clear removed new results");
            PreviewHistory.clear(revision);
        } else {
            check(test.equals("scopeHistoryEmpty") && PreviewHistory.details().length==0
                    && PreviewHistory.lastInput().isEmpty(), "Cleared history returned");
        }
    }

    static void run(Context app) {
        check(PodCameraController.matchesSupercamera(0x3301,0x200a,255,240,1),"DEPSTECH interface");
        check(!PodCameraController.matchesSupercamera(0x3301,0x200a,255,240,0),"iAP alone");
        check(!PodCameraController.matchesSupercamera(0x3301,0x2001,255,240,1),"Sibling camera");
        check(!PodCameraController.matchesSupercamera(0x9999,0x200a,255,240,1),"Other vendor");
        check(!PodCameraController.matchesSupercamera(0x3301,0x200a,14,2,1),"UVC interface");
        check(!PodCameraController.matchesSupercamera(0x3301,0x200a,255,241,1),"Other protocol");
        var empty=PodCameraController.camera(null);
        check(empty.video()==null && !empty.supercamera(),"USB unavailable");
        Context c=new android.view.ContextThemeWrapper(app, R.style.Theme_INAIROSToolkit) {
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences(name.equals(CameraInfo.PREFS) ? "qa_camera_1154" : name,mode);
            }
        };
        CameraSettingsPanel panel=new CameraSettingsPanel(c,new CameraSettingsPanel.Listener() {
            public void sizeChanged() { throw new AssertionError("Changed size while detecting"); }
            public void styleChanged(int style) { throw new AssertionError("Changed style while detecting"); }
        });
        View test=panel.findViewWithTag("camera-test-preview");
        check(test!=null, "Missing manual preview test");
        check(test.getVisibility()==View.GONE, "Preview test exposed for unknown device");
        CameraInfo.remember(c,"1234:5678","Test UVC",List.of(new UvcDescriptors.Frame(1,640,480,333333)));
        CameraInfo.Camera before=CameraInfo.last(c);
        panel.refresh(true);
        check(panel.size.getVisibility()==View.VISIBLE && "Test UVC".contentEquals(panel.cameraName.getText()),"Normal UVC");
        check(test.getVisibility()==View.GONE, "Preview test exposed for UVC");
        panel.refresh(false,true);
        check(panel.size.getVisibility()==View.GONE && panel.cameraName.getText().toString().contains("DEPSTECH")
                && panel.cameraStatus.getText().toString().contains("UVC"),"Wrong camera details");
        PodCameraWidget.State state=new PodCameraWidget.State();
        state.mode=PodCameraWidget.UNSUPPORTED;
        state.detail=PodCameraController.SUPERCAMERA_DETAIL;
        check(!state.live() && PodCameraWidget.title(state).contains("not supported")
                && PodCameraWidget.detail(state).contains("DEPSTECH"),"Widget status");
        check(SafeBitmapText.get(c).width(state.detail,13f,false)<=280f,"Widget line too wide");
        panel.refresh(false);
        check(panel.size.getVisibility()==View.VISIBLE && "Test UVC".contentEquals(panel.cameraName.getText())
                && before.equals(CameraInfo.last(c)),"Remembered UVC camera changed");
        state.detail = PodCameraWidget.SCOPE_SETUP;
        check(PodCameraWidget.title(state).equals("DEPSTECH borescope") && !state.live()
                && !PodCameraWidget.detail(state).contains("DEPSTECHCAM"), "Supported external setup idle state");
        CameraInfo.clearVideoSize(c, CameraInfo.SCOPE_OUTPUT);
        CameraInfo.setVideoSize(c, before.id(), 640, 480);
        panel.refresh(false, true, true);
        check(panel.cameraInput.getVisibility() == View.VISIBLE && panel.sizeHeading.getText().equals("Save resolution")
                && panel.cameraInput.getText().toString().contains("Measured once"), "Input before preview");
        var sizes = SettingsSearch.search("save resolution");
        var input = SettingsSearch.search("camera input");
        var video = sizes.stream().filter(row -> row.page() == CameraSettingsActivity.class
                && row.title().equals("Video size")).findFirst().orElseThrow();
        check(input.contains(video) && SettingsSearch.findLabel(panel, video.find()) == panel.sizeHeading
                && AllSettingsCatalog.rows().stream().anyMatch(row -> row.entry().equals(video)
                && row.foundIn(input) && row.foundIn(sizes)), "Camera input and save resolution search");
        panel.setCameraInput("Last measured · 1280 × 720 · 15.6 fps");
        check(CameraInfo.scopeSize(c).equals(CameraInfo.QHD) && panel.size.selectedIndex() == 0
                && panel.size.getVisibility() == View.VISIBLE, "Default borescope output");
        try {
            var choose = CameraSettingsPanel.class.getDeclaredMethod("chooseSize", int.class);
            choose.setAccessible(true);
            choose.invoke(panel, 1);
            panel.refresh(false, true, true);
            check(CameraInfo.scopeSize(c).equals(CameraInfo.FHD) && panel.size.selectedIndex() == 1
                    && CameraInfo.videoSize(c, before.id())[0] == 640 && before.equals(CameraInfo.last(c)),
                    "Separate output sizes, no stream restart");
            check(panel.cameraInput.getText().toString().replace(LastWords.NO_BREAK, ' ').endsWith("1280 × 720 · 15.6 fps")
                    && panel.sizeNote.getText().toString().contains("upscale"), "Independent measurement");
            choose.invoke(panel, 2);
            panel.refresh(false, true, true);
            check(CameraInfo.scopeSize(c).equals(CameraInfo.HD) && panel.size.selectedIndex() == 2
                    && CameraInfo.videoSize(c, before.id())[0] == 640 && before.equals(CameraInfo.last(c)),
                    "720p save only, regular USB choice intact");
            choose.invoke(panel, 3);
            check(CameraInfo.scopeSize(c).equals(CameraInfo.HD), "Unknown save option ignored");
            choose.invoke(panel, 0);
            check(CameraInfo.videoSize(c, CameraInfo.SCOPE_OUTPUT) == null, "Restore 1440p default");
            CameraInfo.setVideoSize(c, CameraInfo.SCOPE_OUTPUT, 3000, 2000);
            check(CameraInfo.scopeSize(c).equals(CameraInfo.QHD), "Invalid output fallback");
        } catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
        finally {
            CameraInfo.clearVideoSize(c, CameraInfo.SCOPE_OUTPUT);
            CameraInfo.clearVideoSize(c, before.id());
        }
        panel.refresh(true, false, false);
        check(panel.cameraInput.getVisibility() == View.GONE && panel.sizeHeading.getText().equals("Video size")
                && SettingsSearch.findLabel(panel, video.find()) == panel.sizeHeading,
                "UVC retains Video size");
        panel.refresh(false, true, true);
        DepstechChecks.run();
        check(PodCameraWidget.valid(new int[]{9,1,0,0x5700000a}), "Missing Pod test controls");
        check(panel.recentTests.getVisibility()==View.GONE && panel.testDetails.getVisibility()==View.GONE,
                "Empty history must be hidden");
        PodPreviewChecks.run(app);
        boolean[] permission = {true};
        android.content.Context scratch = new android.content.ContextWrapper(c) {
            @Override public int checkSelfPermission(String p) {
                return permission[0] ? android.content.pm.PackageManager.PERMISSION_GRANTED : android.content.pm.PackageManager.PERMISSION_DENIED;
            }
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("consent1207_" + name, mode);
            }
        };
        CameraInfo.reconnect(scratch, false);
        check(!CameraInfo.reconnect(scratch), "No implicit upgrade consent");
        CameraInfo.reconnect(scratch, true);
        check(CameraInfo.reconnect(scratch), "Remember supported profile");
        permission[0] = false;
        check(!CameraInfo.reconnect(scratch), "Observed camera revocation");
        permission[0] = true;
        check(!CameraInfo.reconnect(scratch), "Later permission does not revive forgotten intent");
        panel.testPreview.setVisibility(View.VISIBLE);
        panel.diagnosticsHeading.setVisibility(View.VISIBLE);
        panel.recentTests.setVisibility(View.VISIBLE);
        panel.recentTests.setText("Hide tests");
        panel.refresh(false, true, true);
        check(panel.switchLens.getVisibility()==View.GONE && panel.clearHistory.getVisibility()==View.GONE,
                "No premature lens or clear control");
        for (String term : new String[]{"switch camera", "clear history"}) {
            var found = SettingsSearch.search(term);
            check(found.stream().anyMatch(row -> row.title().equals("USB Camera"))
                    && AllSettingsCatalog.rows().stream().anyMatch(row -> row.entry().title().equals("USB Camera")
                    && row.foundIn(found)), "Both searches " + term);
        }
        PreviewHistory.Trial pod = new PreviewHistory.Trial(true,false);
        pod.stage="Reuse stop · Held · 08";
        pod.input="1280 × 720 · 15.0 fps";
        pod.lensNote=" · Lens OK";
        pod.lensEvidence="Switch to 1 · 9 B · 27 ms · Status 0 · Index 1 · Size code 8";
        pod.complete=71;
        pod.save("Preview stopped",70,70);
        panel.showTestDetails(PreviewHistory.details());
        panel.historyNote.setVisibility(View.VISIBLE);
        panel.clearHistory.setVisibility(View.VISIBLE);
        panel.switchLens.setVisibility(View.VISIBLE);
        panel.lensStatus.setText("Lens change unconfirmed");
        panel.lensStatus.setVisibility(View.VISIBLE);
        panel.testDetails.setVisibility(View.VISIBLE);
        panel.testPreview.setText("Stop preview");
        panel.cameraStatus.setText("Preview · 64 frames");
        int width = Math.round(410 * c.getResources().getDisplayMetrics().density);
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        panel.layout(0,0,width,panel.getMeasuredHeight());
        check(panel.testDetails.getLineCount()>=34 && panel.testDetails.getTop()>=panel.recentTests.getBottom()
                && panel.recentTests.getTop()>=panel.testPreview.getBottom(), "Expanded results layout");
        View row = (View)panel.switchLens.getParent();
        check(panel.switchLens.getTop()>=0 && panel.switchLens.getBottom()<=row.getHeight()
                && panel.lensStatus.getTop()>=0 && panel.lensStatus.getBottom()<=row.getHeight()
                && panel.lensStatus.getRight()<=row.getWidth(), "Unclipped switch row");
        check(panel.switchLens.getWidth()>0 && panel.lensStatus.getLeft()>=panel.switchLens.getRight()
                && panel.lensStatus.getWidth()>65 && panel.clearHistory.getTop()>=panel.testDetails.getBottom(),
                "Lens status and clear action fit");
        android.graphics.Bitmap sheet = android.graphics.Bitmap.createBitmap(width, panel.historyNote.getBottom(),
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(sheet);
        canvas.drawColor(0xff0a101d);
        panel.draw(canvas);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(app.getExternalFilesDir(null),"audit/1157/details.png"))) {
            check(sheet.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out),"Panel capture");
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        finally { sheet.recycle(); }
        panel.testDetails.setVisibility(View.GONE);
        panel.testPreview.setText("Open preview");
        panel.clearHistory.setVisibility(View.GONE);
        panel.historyNote.setVisibility(View.GONE);
        panel.switchLens.setVisibility(View.GONE);
        panel.lensStatus.setVisibility(View.GONE);
        panel.cameraStatus.setText("Connected · Open the camera on the Pod for photos and video.");
        panel.recentTests.setText("Recent tests");
        panel.accessNote.setVisibility(View.VISIBLE);
        panel.forgetAccess.setVisibility(View.VISIBLE);
        panel.releaseUsb.setVisibility(View.VISIBLE);
        panel.releaseNote.setVisibility(View.VISIBLE);
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        panel.layout(0, 0, width, panel.getMeasuredHeight());
        check(panel.cameraInputHeading.getTop() >= panel.testPreview.getBottom()
                && panel.cameraInput.getTop() >= panel.cameraInputHeading.getBottom()
                && panel.sizeHeading.getTop() >= panel.cameraInput.getBottom()
                && panel.size.getTop() >= panel.sizeHeading.getBottom(), "Input above save resolution");
        check(panel.reset.getVisibility() == View.GONE && panel.styleSelector.getTop() >= panel.size.getBottom()
                && panel.forgetAccess.getTop() >= panel.styleSelector.getBottom()
                && panel.diagnosticsHeading.getTop() >= panel.accessNote.getBottom()
                && panel.recentTests.getTop() >= panel.diagnosticsHeading.getBottom()
                && panel.releaseUsb.getTop() >= panel.recentTests.getBottom()
                && panel.releaseNote.getTop() >= panel.releaseUsb.getBottom(), "Camera style and diagnostics order");
        sheet = android.graphics.Bitmap.createBitmap(width, panel.getMeasuredHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        canvas = new android.graphics.Canvas(sheet);
        canvas.drawColor(0xff0a101d);
        panel.draw(canvas);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(app.getExternalFilesDir(null), "audit/1157/scope-settings.png"))) {
            check(sheet.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out), "Size selector");
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        finally { sheet.recycle(); }
    }
}
