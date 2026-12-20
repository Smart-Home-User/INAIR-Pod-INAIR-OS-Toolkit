package app.inairos.toolkit;

import android.graphics.LinearGradient;
import android.graphics.Shader;

final class WindowPromptStyle {
    static final int PANEL_BORDER = 0xff40516d;
    static final int BUTTON = 0xff202d41, ACTIVE = 0xff233b59, FOCUS = 0xff83baff;
    static final int BUTTON_BORDER = 0xff425772, BUTTON_TEXT = 0xffb8d8ff;
    static final int CLOSE = 0xff342531, CLOSE_ACTIVE = 0xff52313f;
    static final int CLOSE_BORDER = 0xff825563, CLOSE_TEXT = 0xffffb4b4;

    private WindowPromptStyle() {}

    static Shader background(float top, float bottom) {
        return new LinearGradient(0, top, 0, bottom, 0xff182136, 0xff0e1320, Shader.TileMode.CLAMP);
    }
}
