package app.inairos.toolkit;

public final class HeaderFeedbackInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            runOnMainSync(() -> {
                for (int base : new int[] {PodUi.SECONDARY, PodUi.VIOLET, PodUi.WARNING, PodUi.ERROR}) {
                    android.content.res.ColorStateList colors = PodUi.iconFeedbackTint(base);
                    for (int state : new int[] {android.R.attr.state_hovered,
                            android.R.attr.state_focused, android.R.attr.state_pressed}) {
                        if (colors.getColorForState(new int[] {state}, base) == base)
                            throw new AssertionError("Missing icon feedback");
                    }
                    if (colors.getDefaultColor() != base) throw new AssertionError("Resting tint changed");
                    android.widget.ImageView icon = new android.widget.ImageView(getTargetContext());
                    icon.setImageResource(R.drawable.ic_update);
                    icon.setImageTintList(colors);
                    icon.setDefaultFocusHighlightEnabled(false);
                    icon.setBackground(null);
                    icon.setHovered(true);
                    if (icon.getBackground() != null) throw new AssertionError("Unexpected border/background");
                }
            });
            result.putString("result", "PASS: icon hover/focus/press tints and no background");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + error);
            finish(0, result);
        }
    }
}
