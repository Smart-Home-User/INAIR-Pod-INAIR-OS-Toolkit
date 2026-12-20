package app.inairos.toolkit;

/** Uses the target's logical window, never guesses an eye layout from HDMI timing. */
final class FeedbackPopupPlacement {
    static float[] place(int width, int height, int displayWidth, int displayHeight) {
        return place(width,height,displayWidth,displayHeight,displayWidth,displayHeight);
    }
    static float[] place(int width,int height,int displayWidth,int displayHeight,
            int referenceWidth,int referenceHeight) {
        float dw = Math.max(1, displayWidth), dh = Math.max(1, displayHeight);
        float shortSide = Math.min(dw, dh);
        float margin = shortSide * .06f;
        float desired = shortSide <= 480 ? 1f
                : PopupSizing.feedback(width,height,referenceWidth,referenceHeight);
        float scale = Math.min(desired, Math.min((dw - margin * 2) / Math.max(1, width),
                (dh - margin * 2) / Math.max(1, height)));
        // Keep compact hints inside the circular Pod, not just its bounding square.
        if (shortSide <= 480) scale = Math.min(scale,
                shortSide * .88f / (float) Math.hypot(width, height));
        return new float[]{scale, (dw - width * scale) / 2, (dh - height * scale) / 2};
    }
}
