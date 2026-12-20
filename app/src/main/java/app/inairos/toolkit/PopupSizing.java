package app.inairos.toolkit;

/** Logical surface geometry only: SBS surfaces must not be divided a second time. */
final class PopupSizing {
    private static final float READABILITY_BOOST = 1.15f;
    static float fit(float contentWidth,float contentHeight,int width,int height,float preferred) {
        return fit(contentWidth,contentHeight,width,height,preferred,.04f);
    }
    private static float fit(float contentWidth,float contentHeight,int width,int height,float preferred,float gutter) {
        float w=Math.max(1,width),h=Math.max(1,height);
        float margin=Math.min(w,h)*gutter;
        return Math.max(.0001f,Math.min(preferred,Math.min(
                (w-margin*2)/Math.max(1,contentWidth),(h-margin*2)/Math.max(1,contentHeight))));
    }
    static float controls(int width,int height) {
        // Largest tab includes the Toolkit link; include its2-unit shadow. Use one scale for
        // all tabs and their hit targets, not larger text/reflow. The fitted height stays 888:
        // the Window tab's extra rows use the room the lighter Toolkit link gave back.
        // The compact layout keeps build 978's fitted scale, so its text stays the same size and the
        // popup gets shorter.
        return fit(764,Math.max(PopupControlLayout.MAX_CARD_HEIGHT,PopupControlLayout.SIZING_CARD_HEIGHT),
                width,height,Math.max(1,height)/1080f*1.24f,.03f);
    }
    static float feedback(int contentWidth,int contentHeight,int width,int height) {
        // Reserve a portrait-safe reference width even on the wide INAIR launcher.
        float preferred=Math.min(Math.max(1,height)/1080f*1.15f*READABILITY_BOOST,
                Math.max(1,height)*.66f*READABILITY_BOOST/Math.max(1,contentWidth));
        return fit(contentWidth,contentHeight,width,height,preferred);
    }
}
