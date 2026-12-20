package app.inairos.toolkit;

import android.text.method.PasswordTransformationMethod;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import java.util.WeakHashMap;

/** Capture protection belongs to the window that actually draws the credential. UI thread only. */
final class CredentialDisplay {
    private static final int SECURE = WindowManager.LayoutParams.FLAG_SECURE;
    private static final class Owners {
        int count;
        long generation;
        final boolean alreadySecure;
        Owners(Window window) { alreadySecure = (window.getAttributes().flags & SECURE) != 0; }
    }
    private static final WeakHashMap<Window, Owners> owners = new WeakHashMap<>();
    private Window held;

    boolean protect(Window window) {
        if (window == null) return false;
        Display display = window.getWindowManager().getDefaultDisplay();
        if (display == null || (display.getFlags() & Display.FLAG_SECURE) == 0) return false;
        if (held == window) return true;
        release();
        Owners state = owners.get(window);
        if (state == null) {
            state = new Owners(window);
            owners.put(window, state);
            window.addFlags(SECURE);
        }
        state.generation++;
        state.count++;
        held = window;
        return true;
    }

    void release() {
        Window window = held;
        if (window == null) return;
        held = null;
        Owners state = owners.get(window);
        if (--state.count != 0) return;
        // Wait for the renderer to commit a replacement frame before permitting capture.
        long generation = ++state.generation;
        View root = window.getDecorView();
        Runnable finish = () -> {
            if (owners.get(window) != state || state.count != 0 || state.generation != generation) return;
            if (!state.alreadySecure) window.clearFlags(SECURE);
            owners.remove(window);
        };
        if (!root.isAttachedToWindow()) {
            finish.run();
        } else if (root.isHardwareAccelerated()) {
            root.postOnAnimation(() -> {
                if (!root.isAttachedToWindow() || state.generation != generation) return;
                root.getViewTreeObserver().registerFrameCommitCallback(() -> root.post(finish));
                root.invalidate();
            });
        }
        // Software windows cannot acknowledge frame commits. Keep them protected until teardown.
    }

    static void privateEntry(EditText field) {
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setSaveEnabled(false);
    }

    /** Never echo the last typed digit or a composing character on an unprotected screen. */
    static final PasswordTransformationMethod MASK = new PasswordTransformationMethod() {
        @Override public CharSequence getTransformation(CharSequence source, View view) {
            return new CharSequence() {
                @Override public int length() { return source.length(); }
                @Override public char charAt(int index) { return '\u2022'; }
                @Override public CharSequence subSequence(int start, int end) {
                    return new String(new char[end - start]).replace('\0', '\u2022');
                }
                @Override public String toString() { return subSequence(0, length()).toString(); }
            };
        }
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
    };
}
