package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Reusable presentation-only Media form. The host owns every action and state source, the surrounding
 * surface (card/padding) and scrolling. No preview, timer, preferences or Activity launch lives here.
 */
final class MediaControlsSettingsPanel extends LinearLayout {
    interface Actions {
        boolean networkEnabled();
        boolean notificationGranted();
        String castStatus();
        void networkChanged(boolean enabled);
        void pairedDevices();
        void receivers();
        void adbDevices();
        void notificationAccess();
    }

    private final Actions actions;
    private final Switch network;
    private final TextView access, status, paired;
    private boolean labelsBound, pairedEnabled, accessGranted;
    private String lastCast;
    private boolean binding;

    MediaControlsSettingsPanel(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setOrientation(VERTICAL);
        setTag("media-settings-panel");
        Context c = context;

        TextView explanation = PodUi.readingText(c,
                "Choose how the Media Controls widget connects to playback devices.", 13, PodUi.SECONDARY);
        explanation.setLineSpacing(0, 1.08f);
        addView(explanation, lp(-1, -2, 0));
        network = new Switch(c);
        network.setTag("media-settings-network");
        network.setText("Network media controls");
        PodUi.styleSwitch(network);
        network.setMinHeight(dp(56)); network.setMinimumHeight(dp(56));
        network.setPadding(dp(14), dp(4), dp(14), dp(4));
        network.setDefaultFocusHighlightEnabled(false);
        network.setBackground(GlassSurface.control(context, 14));
        addView(network, lp(-1, -2, 12));
        paired = row("Paired devices", "TVs and streaming devices", () -> { if (this.actions != null) this.actions.pairedDevices(); });
        paired.setTag("media-settings-paired");
        addView(paired, lp(-1, -2, 8));
        TextView receivers = row("Media receivers", "Google Cast and Samsung YouTube", () -> { if (this.actions != null) this.actions.receivers(); });
        receivers.setTag("media-settings-receivers");
        addView(receivers, lp(-1, -2, 8));
        addView(row("ADB devices", "Unencrypted", () -> { if (this.actions != null) this.actions.adbDevices(); }),
                lp(-1, -2, 8));
        access = row("Notification access", "", () -> { if (this.actions != null) this.actions.notificationAccess(); });
        access.setTag("media-settings-notification");
        addView(access, lp(-1, -2, 8));
        LinearLayout castPanel = new LinearLayout(c);
        castPanel.setOrientation(VERTICAL);
        castPanel.setPadding(dp(14), dp(2), dp(14), 0);
        status = PodUi.readingText(c, "", 13, PodUi.TEXT);
        status.setTag("media-settings-status");
        status.setLineSpacing(0, 1.08f);
        castPanel.addView(status, lp(-1, -2, 0));
        TextView note = PodUi.readingText(c,
                "Each source keeps its connection method. A disconnected source never redirects controls to another device. "
                        + "LG webOS TVs pair from Paired devices on the same Wi-Fi; approve the request on your TV. "
                        + "Samsung TV discovery is local. Allow YouTube for a TV in the widget to share its screen ID "
                        + "and playing video ID with YouTube. A changed screen ID needs your approval again. Turning off Network media clears these permissions.",
                12, PodUi.SECONDARY);
        note.setLineSpacing(0, 1.08f);
        castPanel.addView(note, lp(-1, -2, 6));
        addView(castPanel, lp(-1, -2, 12));

        network.setOnCheckedChangeListener((button, checked) -> {
            if (!binding && this.actions != null) this.actions.networkChanged(checked);
        });
        refresh();
    }

    /** Reads current state only; never writes. The binding guard keeps setChecked from reaching networkChanged. */
    void refresh() {
        if (actions == null) return;
        boolean enabled = actions.networkEnabled();
        boolean was = binding;
        binding = true;
        try { if (network.isChecked() != enabled) network.setChecked(enabled); }
        finally { binding = was; }
        boolean granted = actions.notificationGranted();
        if (!labelsBound || pairedEnabled != enabled) {
            paired.setText(label("Paired devices",
                    enabled ? "TVs and streaming devices" : "Turn on Network media controls first to pair an LG TV"));
            pairedEnabled = enabled;
        }
        if (!labelsBound || accessGranted != granted) {
            access.setText(label("Notification access", granted ? "Granted" : "Optional for Cast"));
            accessGranted = granted;
        }
        String cast = actions.castStatus();
        if (cast == null) cast = "";
        if (!cast.equals(lastCast)) {
            String nextStatus = "Cast status: " + cast;
            status.setText(nextStatus);
            lastCast = cast;
        }
        labelsBound = true;
    }


    private CharSequence label(String title, String detail) {
        if (detail.isEmpty()) return title;
        SpannableString s = new SpannableString(title + "\n" + detail);
        int from = title.length() + 1;
        s.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), from, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new RelativeSizeSpan(.92f), from, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** Navigation entry: neutral surface, blue hover/focus, trailing drawn chevron. */
    private Button row(String title, String detail, Runnable action) {
        Button b = PodUi.button(getContext(), "", false);
        b.setText(label(title, detail));
        b.setMinHeight(dp(56)); b.setMinimumHeight(dp(56));
        b.setSingleLine(false);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), dp(8), dp(12), dp(8));
        b.setDefaultFocusHighlightEnabled(false);
        b.setBackground(GlassSurface.control(getContext(), 14));
        b.setCompoundDrawablesRelative(null, null, new Chevron(getContext()), null);
        b.setCompoundDrawablePadding(dp(12));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** Stateful chevron: grey at rest, lighter on press/hover/focus of the owning button. */
    private static final class Chevron extends Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int size;
        Chevron(Context c) {
            size = PodUi.dp(c, 20);
            ink.setStyle(Paint.Style.STROKE); ink.setStrokeCap(Paint.Cap.ROUND); ink.setStrokeJoin(Paint.Join.ROUND);
            ink.setStrokeWidth(2f * PodUi.scale(c));
            setBounds(0, 0, size, size);
        }
        @Override public void draw(Canvas canvas) {
            ink.setColor(GlassSurface.ROW_ARROW.getColorForState(getState(), PodUi.SECONDARY));
            Rect r = getBounds(); float w = r.width();
            path.reset();
            path.moveTo(r.left + .38f * w, r.top + .2f * w);
            path.lineTo(r.left + .62f * w, r.top + .5f * w);
            path.lineTo(r.left + .38f * w, r.top + .8f * w);
            canvas.drawPath(path, ink);
        }
        @Override public boolean isStateful() { return true; }
        @Override protected boolean onStateChange(int[] state) { invalidateSelf(); return true; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private int dp(float v) { return PodUi.dp(getContext(), v); }
    private LayoutParams lp(int w, int h, int gap) { LayoutParams p = new LayoutParams(w, h); p.topMargin = dp(gap); return p; }
}
