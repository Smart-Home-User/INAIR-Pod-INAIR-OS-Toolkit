package app.inairos.toolkit;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Widget Deck setup page for Media Controls. The preview only reads media state; it never sends actions. */
public final class MediaControlsSettingsActivity extends ToolkitActivity {
    private static final long PREVIEW_REFRESH_MS = 1000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaControlsSettingsView content;
    private MediaLivePreview preview;
    private boolean resumed, previewVisible;
    private final android.graphics.Rect visibleArea = new android.graphics.Rect();
    private final android.view.ViewTreeObserver.OnScrollChangedListener viewport = this::viewportChanged;
    private int session, requested, shown;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            boolean alreadyVisible = previewVisible;
            viewportChanged();
            if (alreadyVisible && previewVisible) readMedia();
            if (content != null) content.refresh();
            main.postDelayed(this, PREVIEW_REFRESH_MS);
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
        TextView title = PodUi.text(this, "Media Controls", 20, PodUi.TEXT); header.addView(title);
        root.addView(PodUi.pageHeader(this, header, back, title, "Live preview and playback connections"));
        PodUi.addFixedSectionGap(root);
        MediaSettingsActions commands = new MediaSettingsActions(this, () -> { if (content != null) content.refresh(); });
        preview = new MediaLivePreview(this);
        content = new MediaControlsSettingsView(this, preview, new MediaControlsSettingsView.Actions() {
            public boolean networkEnabled() { return AppPreferences.areRemoteCastControlsEnabled(MediaControlsSettingsActivity.this); }
            public boolean notificationGranted() { return RemoteCastNotificationService.isAccessGranted(MediaControlsSettingsActivity.this); }
            public String castStatus() { return RemoteCastNotificationService.status(MediaControlsSettingsActivity.this); }
            public void networkChanged(boolean enabled) { commands.setRemoteCastControlsEnabled(enabled); }
            public void pairedDevices() { startActivity(new Intent(MediaControlsSettingsActivity.this, TvRemoteSetupActivity.class)); }
            public void receivers() { receivers = MediaReceiverDialog.show(MediaControlsSettingsActivity.this, null); }
            public void adbDevices() { startActivity(new Intent(MediaControlsSettingsActivity.this, AdbDevicesActivity.class)); }
            public void notificationAccess() { commands.showNotificationListenerAccessChoices(); }
        });
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        preview.show(null);
        preview.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> viewportChanged());
        preview.onVisibilityChange = this::viewportChanged;
        PodUi.immersive(root);
    }

    // A stacked preview can scroll entirely out of sight while the settings still need updates.
    private void viewportChanged() {
        if (!resumed || preview == null) return;
        boolean visible = preview.getVisibility() == android.view.View.VISIBLE
                && (!preview.isLaidOut() || (preview.isShown() && preview.getWindowVisibility() == android.view.View.VISIBLE
                && preview.getGlobalVisibleRect(visibleArea)));
        if (previewVisible == visible) return;
        previewVisible = visible;
        if (visible) readMedia();
        else {
            session++; // reject replies from the old viewport, even if scrolled back immediately
            preview.stopStatus();
        }
    }

    /** Same read-only media query the Pod deck uses; late or out-of-order replies are dropped. */
    private void readMedia() {
        int owner = session, ticket = ++requested;
        PrivilegeBridge.get(this).getMediaState(state -> {
            if (!resumed || owner != session || ticket <= shown || isDestroyed() || preview == null) return;
            shown = ticket;
            preview.show(state);
        });
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true; session++;
        previewVisible = true; // the first posted poll reads immediately
        preview.getViewTreeObserver().addOnScrollChangedListener(viewport);
        if (content != null) content.refresh();
        main.removeCallbacks(poll); main.post(poll);
    }
    private android.app.AlertDialog receivers;
    @Override protected void onPause() {
        resumed = false; session++; main.removeCallbacks(poll);
        previewVisible = false;
        preview.stopStatus();
        preview.getViewTreeObserver().removeOnScrollChangedListener(viewport);
        if (receivers != null) receivers.dismiss(); // Its search ends with the page.
        super.onPause();
    }
    @Override protected void onDestroy() {
        resumed = false; session++; main.removeCallbacks(poll);
        if (preview != null) preview.release();
        super.onDestroy();
    }
}
