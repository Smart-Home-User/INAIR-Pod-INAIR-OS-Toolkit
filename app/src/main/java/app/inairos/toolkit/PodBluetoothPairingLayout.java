package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Presentation only. The owner binds the genuine request and validates every decision.
 *
 * <p>Geometry is the 416x416 logical Pod bitmap (1x context from the parent) with the same centred 300x300
 * rounded card as the Mouse settings modal. Everything essential is visible at once: no scrolling, no footer.
 * Nothing here accepts, dismisses, reads preferences or extends the deadline; buttons only call the supplied
 * callbacks on an explicit tap while update() says a decision is currently allowed.
 */
final class PodBluetoothPairingLayout {
    private static final int FRAME = 416, CARD = 300, CARD_INSET = (FRAME - CARD) / 2, CARD_RADIUS = 32;

    final FrameLayout root;

    private final boolean comparison;
    private final boolean codeValid;
    private final TextView code;
    private final Rect codeClip=new Rect();
    private final TextView status;
    private final Button accept;
    private final Button reject;
    private boolean submitting;
    private long remainingMillis;
    private String statusText = "";
    private boolean updated;
    private boolean codeDrawn,codePresented;

    PodBluetoothPairingLayout(Context context, boolean comparison, String label, String code,
            Runnable accept, Runnable reject) {
        this.comparison = comparison;
        this.codeValid = comparison && validCode(code);

        root = new FrameLayout(context);
        root.setBackgroundColor(PodUi.BG);

        LinearLayout card = new LinearLayout(context);
        card.setTag("bluetooth-pairing-card");
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, CARD_RADIUS, context, 1));
        card.setPadding(dp(context, 22), dp(context, 16), dp(context, 22), dp(context, 16));
        FrameLayout.LayoutParams cardBounds = new FrameLayout.LayoutParams(CARD, CARD);
        cardBounds.setMargins(CARD_INSET, CARD_INSET, CARD_INSET, CARD_INSET);
        root.addView(card, cardBounds);

        TextView title = PodUi.text(context, "Bluetooth pairing", 16f, PodUi.TEXT);
        title.setTag("bluetooth-pairing-title");
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setHorizontallyScrolling(false);
        title.setEllipsize(TextUtils.TruncateAt.END);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        card.addView(title, new LinearLayout.LayoutParams(-1, dp(context, 28)));

        TextView caption = PodUi.text(context, "Requesting device", 11f, PodUi.SECONDARY);
        caption.setTag("bluetooth-pairing-caption");
        caption.setSingleLine(true);
        caption.setHorizontallyScrolling(false);
        LinearLayout.LayoutParams captionBounds = new LinearLayout.LayoutParams(-1, dp(context, 14));
        captionBounds.topMargin = dp(context, 6);
        card.addView(caption, captionBounds);

        // Fixed-height name box: an overlong label ellipsizes at two lines and never moves anything else.
        TextView name = PodUi.text(context, safeLabel(label), 13f, PodUi.TEXT);
        name.setTag("bluetooth-pairing-label");
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        name.setBackground(PodUi.roundRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, context, 1));
        name.setPadding(dp(context, 10), dp(context, 3), dp(context, 10), dp(context, 3));
        name.setContentDescription("Requesting device: " + safeLabel(label));
        LinearLayout.LayoutParams nameBounds = new LinearLayout.LayoutParams(-1, dp(context, 40));
        nameBounds.topMargin = dp(context, 2);
        card.addView(name, nameBounds);

        TextView codeCaption=PodUi.text(context,"Pairing code",11f,PodUi.SECONDARY);
        codeCaption.setSingleLine(true);
        codeCaption.setHorizontallyScrolling(false);
        codeCaption.setVisibility(comparison?View.VISIBLE:View.GONE);
        LinearLayout.LayoutParams codeCaptionBounds=new LinearLayout.LayoutParams(-1,dp(context,14));
        codeCaptionBounds.topMargin=dp(context,4);
        card.addView(codeCaption,codeCaptionBounds);

        this.code = new TextView(context){
            @Override protected void onDraw(Canvas canvas){
                super.onDraw(canvas);
                codeDrawn=codeGeometryReady()&&canvas.getClipBounds(codeClip)
                        &&codeClip.contains(0,0,getWidth(),getHeight());
            }
        };
        this.code.setTextColor(PodUi.TEXT);
        this.code.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,32f*PodUi.scale(context));
        this.code.setGravity(Gravity.CENTER);
        this.code.setIncludeFontPadding(false);
        this.code.setPadding(dp(context,8),0,dp(context,8),0);
        this.code.setBackground(PodUi.roundRect(PodUi.CONTROL_FILL,PodUi.CONTROL_BORDER,10,context,1));
        this.code.setTag("bluetooth-pairing-code");
        this.code.setSingleLine(true);
        this.code.setHorizontallyScrolling(false);
        this.code.setTypeface(Typeface.create("monospace", Typeface.BOLD));
        LinearLayout.LayoutParams codeBounds = new LinearLayout.LayoutParams(-1, dp(context, 40));
        codeBounds.topMargin = dp(context, 4);
        if (!comparison) {
            // Consent mode never holds or shows the code string.
            this.code.setVisibility(View.GONE);
        } else if (codeValid) {
            this.code.setText(code);
            this.code.setLetterSpacing(0.12f);
            StringBuilder spoken = new StringBuilder("Pairing code");
            for (int i = 0; i < code.length(); i++) spoken.append(' ').append(code.charAt(i));
            this.code.setContentDescription(spoken.toString());
        } else {
            this.code.setText("Code unavailable");
            this.code.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 16f * PodUi.scale(context));
            this.code.setTextColor(PodUi.ERROR);
        }
        card.addView(this.code, codeBounds);

        TextView instruction = PodUi.text(context, !comparison
                ? "Allow this device to pair with the Pod?"
                : codeValid ? "Compare the code and confirm on both devices."
                        : "This pairing can't be confirmed. Reject it.", 12f, PodUi.SECONDARY);
        instruction.setTag("bluetooth-pairing-instruction");
        instruction.setLineSpacing(0, 1.1f);
        instruction.setMaxLines(2);
        instruction.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams instructionBounds = new LinearLayout.LayoutParams(-1, dp(context, 32));
        instructionBounds.topMargin = dp(context, 6);
        card.addView(instruction, instructionBounds);

        View spacer = new View(context);
        spacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1f));

        status = PodUi.text(context, "", 11f, PodUi.SECONDARY);
        status.setTag("bluetooth-pairing-status");
        status.setSingleLine(true);
        status.setHorizontallyScrolling(false);
        status.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(status, new LinearLayout.LayoutParams(-1, dp(context, 14)));

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        this.reject = PodUi.button(context, "Reject", false);
        this.reject.setTag("bluetooth-pairing-reject");
        this.reject.setContentDescription("Reject");
        this.reject.setOnClickListener(view -> {
            if (rejectAllowed() && reject != null) reject.run();
        });
        // 36 px.
        LinearLayout.LayoutParams rejectBounds = new LinearLayout.LayoutParams(0, dp(context, 36), 1f);
        rejectBounds.setMarginEnd(dp(context, 5));
        actions.addView(this.reject, rejectBounds);

        String acceptLabel = comparison ? "Match" : "Pair";
        this.accept = PodUi.button(context, acceptLabel, true);
        this.accept.setTag("bluetooth-pairing-accept");
        this.accept.setContentDescription(acceptLabel);
        this.accept.setOnClickListener(view -> {
            if (acceptAllowed() && accept != null) accept.run();
        });
        LinearLayout.LayoutParams acceptBounds = new LinearLayout.LayoutParams(0, dp(context, 36), 1f);
        acceptBounds.setMarginStart(dp(context, 5));
        actions.addView(this.accept, acceptBounds);
        LinearLayout.LayoutParams actionsBounds = new LinearLayout.LayoutParams(-1, dp(context, 36));
        actionsBounds.topMargin = dp(context, 8);
        card.addView(actions, actionsBounds);

        // Safe, non-actionable initial state until the owner's first update().
        applyState();
    }

    /** Updates existing views only. Never invokes a callback. */
    void update(boolean submitting, long remainingMillis) {
        if (updated && this.submitting == submitting && this.remainingMillis == remainingMillis) return;
        updated = true;
        this.submitting = submitting;
        this.remainingMillis = remainingMillis;
        applyState();
    }

    private boolean rejectAllowed() { return updated && !submitting && remainingMillis > 0; }

    boolean canConfirm() { return acceptAllowed(); }
    void beginCodeFrame() { codeDrawn=false; }
    boolean codeReady() { return !comparison||codeDrawn&&codeGeometryReady(); }
    void codePresented(boolean value) {
        boolean next=value&&codeReady();
        if(codePresented==next)return;
        codePresented=next;applyState();
    }
    private boolean codeGeometryReady() {
        android.text.Layout lines=code.getLayout();
        return codeValid&&code.getVisibility()==View.VISIBLE&&code.getWidth()>0&&code.getHeight()>0
                &&code.getAlpha()>=0.9f&&android.graphics.Color.alpha(code.getCurrentTextColor())>=192
                &&lines!=null&&lines.getLineCount()==1&&lines.getEllipsisCount(0)==0
                &&lines.getWidth()<=code.getWidth()-code.getPaddingLeft()-code.getPaddingRight()
                &&lines.getHeight()<=code.getHeight()-code.getPaddingTop()-code.getPaddingBottom()
                &&lines.getLineWidth(0)<=code.getWidth()-code.getPaddingLeft()-code.getPaddingRight();
    }
    boolean codeInk(Bitmap frame) {
        if(!comparison)return true;
        if(!codeReady())return false;
        Rect bounds=new Rect(0,0,code.getWidth(),code.getHeight());
        root.offsetDescendantRectToMyCoords(code,bounds);
        if(!bounds.intersect(0,0,frame.getWidth(),frame.getHeight()))return false;
        int ink=0;
        for(int y=bounds.top+1;y<bounds.bottom-1;y++)for(int x=bounds.left+1;x<bounds.right-1;x++){
            int color=frame.getPixel(x,y);
            if(android.graphics.Color.alpha(color)>=192&&android.graphics.Color.red(color)>160
                    &&android.graphics.Color.green(color)>160&&android.graphics.Color.blue(color)>160&&++ink>=8)return true;
        }
        return false;
    }
    private boolean acceptAllowed() { return rejectAllowed() && (!comparison || codeValid&&codePresented&&codeReady()); }

    private void applyState() {
        boolean rejectOn = rejectAllowed();
        boolean acceptOn = acceptAllowed();
        if (reject.isEnabled() != rejectOn) reject.setEnabled(rejectOn);
        if (accept.isEnabled() != acceptOn) accept.setEnabled(acceptOn);

        String next;
        int color = PodUi.SECONDARY;
        if (!updated) {
            next = "";
        } else if (submitting) {
            next = "Finishing pairing…";
            color = PodUi.TEXT;
        } else if (remainingMillis <= 0) {
            next = "Request expired";
            color = PodUi.WARNING;
        } else {
            long seconds = 1L + (remainingMillis - 1L) / 1000L;
            next = "Time left " + (seconds / 60L) + ":" + (seconds % 60L < 10 ? "0" : "") + (seconds % 60L);
        }
        if (!next.equals(statusText)) {
            statusText = next;
            status.setText(next);
        }
        if (status.getCurrentTextColor() != color) status.setTextColor(color);
    }

    private static boolean validCode(String value) {
        if (value == null || value.length() != 6) return false;
        for (int i = 0; i < 6; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    /** Untrusted name: flatten control and bidi-override characters so it cannot reshape the layout. */
    private static String safeLabel(String label) {
        String flat = label == null ? "" : label.replaceAll(
                "[\\p{Cntrl}\\u2028\\u2029\\u202A-\\u202E\\u2066-\\u2069]+", " ").trim();
        return flat.isEmpty() ? "Unknown device" : flat;
    }

    private static int dp(Context context, float value) { return PodUi.dp(context, value); }
}
