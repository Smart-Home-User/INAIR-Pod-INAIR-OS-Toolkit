package app.inairos.toolkit;

import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Widget Deck setup page for the USB Camera: a live preview of the camera on the external display
 * beside its settings. The preview streams only while this page is in front, and never while the
 * Pod page has the camera.
 */
public final class CameraSettingsActivity extends ToolkitActivity {
    private static final long REFRESH_MS = 1000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private CameraSetupPreview preview;
    private CameraSettingsPanel panel;
    private DepstechPreview test;
    private CameraSettingsView content;
    private boolean resumed;
    private int style = CameraStyle.FULL;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            refreshNow();
            main.postDelayed(this, REFRESH_MS);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PodUi.BG); getWindow().setNavigationBarColor(PodUi.BG);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = PodUi.backButton(this); back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.text(this, "USB Camera", 20, PodUi.TEXT); header.addView(title);
        root.addView(PodUi.pageHeader(this, header, back, title, "Live preview, video size and saving"));
        PodUi.addFixedSectionGap(root);
        preview = new CameraSetupPreview(this);
        panel = new CameraSettingsPanel(this, new CameraSettingsPanel.Listener() {
            @Override public void sizeChanged() { if (preview != null) preview.live.restart(); }
            @Override public void styleChanged(int chosen) {
                style = CameraStyle.valid(chosen);
                if (preview != null) preview.setStyle(style);
                if (preview != null && content != null) updateCaption();
            }
        });
        test = new DepstechPreview(this, preview, panel, this::updateCaption);
        style = CameraStyle.get(this);
        preview.setStyle(style);
        content = new CameraSettingsView(this, preview, panel);
        preview.onStatusChanged(this::updateCaption);
        updateCaption();
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        PodUi.immersive(root);
    }

    private void refreshNow() {
        if (panel == null || preview == null || content == null) return;
        UsbManager usb = getSystemService(UsbManager.class);
        PodCameraController.CameraInput input = PodCameraController.camera(usb);
        boolean scope = input.supercamera() && input.video() == null && DepstechTest.find(usb) != null;
        panel.refresh(input.video() != null, input.supercamera(), scope);
        test.refresh(scope);
        panel.setCameraInput(scope ? test.cameraInput() : "");
        preview.refresh();
        updateCaption();
    }

    @Override protected boolean closeNavigationMenus() {
        return super.closeNavigationMenus() || (test != null && test.back());
    }

    private void updateCaption() {
        if (test != null && test.testing()) {
            content.previewBox.setCaption(test.caption());
            return;
        }
        if (PodCameraWidget.SCOPE_SETUP.equals(preview.statusDetail())) {
            content.previewBox.setCaption("Use the button beside the camera details to preview the live input.");
            return;
        }
        content.previewBox.setCaption(caption(preview.live.streamInfo(), style, preview.statusDetail()));
    }

    /** Live size/fps, then what the chosen style saves. */
    static String caption(float[] info, int style) {
        return caption(info, style, "");
    }

    static String caption(float[] info, int style, String detail) {
        return caption(info) + (detail == null || detail.isEmpty() ? "" : "\n" + detail)
                + "\n" + CameraStyle.previewHint(style);
    }

    /** "640 × 480 · 14 fps" while the camera streams; the frame rate is what actually arrives. */
    static String caption(float[] info) {
        if (info == null || info[0] <= 0 || info[1] <= 0) return "Live preview";
        String size = (int) info[0] + " × " + (int) info[1];
        return info[2] <= 0 ? size : size + " · " + String.format(Locale.getDefault(), "%.0f fps", info[2]);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (test != null) test.resume();
        if (preview != null) preview.live.show(true);
        main.removeCallbacks(refresh);
        main.post(refresh);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused && test != null) test.focusLost();
    }

    @Override protected void onPause() {
        resumed = false;
        if (test != null) test.pause();
        main.removeCallbacks(refresh);
        if (preview != null) preview.live.show(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        resumed = false;
        if (test != null) test.pause();
        main.removeCallbacks(refresh);
        if (preview != null) preview.live.release();
        super.onDestroy();
    }
}
