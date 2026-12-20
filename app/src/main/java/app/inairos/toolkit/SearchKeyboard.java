package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.Context;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.util.List;
import java.util.Locale;

/** Shared search input for Toolkit lists and app pickers. Results resize above the keypad. */
@SuppressLint("ViewConstructor") // Built around an existing page and search field.
final class SearchKeyboard extends LinearLayout {
    static final String TAG = "toolkit-search-keyboard";

    private final EditText search;
    private final DrawerKeypad keypad;
    private final DrawerLetterRail letters;
    private boolean searchAvailable = true;

    SearchKeyboard(View content, EditText search) {
        super(content.getContext());
        this.search = search;
        Context context = getContext();
        setTag(TAG);
        setOrientation(VERTICAL);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.addView(content, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        letters = new DrawerLetterRail(context, this::typeSideKey, true);
        letters.setTag("toolkit-search-side-keys");
        setLetters(DrawerLetterRail.ALL);
        row.addView(letters, new LayoutParams(PodUi.dp(context, 34), LayoutParams.MATCH_PARENT));
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        keypad = new DrawerKeypad(context, search, this::hideKeypad,
                type -> HapticEngine.perform(context, type),
                DrawerPrefs.searchKeyboard(context) == DrawerPrefs.KEYBOARD_COMPACT);
        keypad.setVisibility(GONE);
        keypad.setEditingControls(search, letters);
        addView(keypad, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        SearchImeSupport.configure(search, search.getImeOptions());
        search.setOnClickListener(view -> showForSearch());
        VoiceSearch.attach(search, true);  // The mic at the field's end (the clear once it has text)
        syncChoice();
    }

    /** Leave the page or dialog's existing surface and padding on its outer container. */
    static void wrapContents(LinearLayout host, EditText search) {
        LinearLayout content = new LinearLayout(host.getContext());
        content.setOrientation(host.getOrientation());
        content.setGravity(host.getGravity());
        while (host.getChildCount() > 0) {
            View child = host.getChildAt(0);
            host.removeViewAt(0);
            content.addView(child);
        }
        host.addView(new SearchKeyboard(content, search),
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    static class SearchDialog extends Dialog {
        private Object backCallback;

        SearchDialog(Context context) { super(context); }

        @Override protected void onStart() {
            super.onStart();
            if (Build.VERSION.SDK_INT >= 33) {
                android.window.OnBackInvokedCallback callback = this::onBackPressed;
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
                backCallback = callback;
            }
        }

        @Override protected void onStop() {
            if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) backCallback);
                backCallback = null;
            }
            super.onStop();
        }

        @SuppressLint("GestureBackNavigation") // The registered callback uses this same path.
        @Override public void onBackPressed() {
            if (!dismissIn(getWindow())) super.onBackPressed();
        }
    }

    static boolean dismissIn(Window window) {
        if (window == null) return false;
        View input = window.getDecorView().findViewWithTag(TAG);
        return input instanceof SearchKeyboard keyboard && keyboard.hideKeypad();
    }

    void setSearchAvailable(boolean available) {
        if (searchAvailable == available) return;
        searchAvailable = available;
        syncChoice();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) syncChoice();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        boolean dismiss = keypad.outsideTap(event);
        boolean handled = super.dispatchTouchEvent(event);
        // Finish the original tap before changing any row positions.
        if (dismiss) hideKeypad();
        return handled || dismiss;
    }

    private void syncChoice() {
        int choice = DrawerPrefs.searchKeyboard(getContext());
        boolean builtIn = searchAvailable && DrawerPrefs.isKeypad(choice);
        search.setShowSoftInputOnFocus(!builtIn);
        letters.setVisibility(searchAvailable && DrawerPrefs.sideKeys(choice) ? VISIBLE : GONE);
        if (builtIn) keypad.setCompact(choice == DrawerPrefs.KEYBOARD_COMPACT);
        else hideKeypad();
    }

    private void showForSearch() {
        syncChoice();
        if (!searchAvailable || search.getShowSoftInputOnFocus()) return;
        search.requestFocus();
        InputMethodManager ime = getContext().getSystemService(InputMethodManager.class);
        if (ime != null && search.getWindowToken() != null)
            ime.hideSoftInputFromWindow(search.getWindowToken(), 0);
        keypad.setVisibility(VISIBLE);
    }

    private boolean hideKeypad() {
        if (keypad.getVisibility() != VISIBLE) return false;
        keypad.stopRepeat();
        keypad.setVisibility(GONE);
        return true;
    }

    private void typeSideKey(String key) {
        if (DrawerLetterRail.DIGITS_KEY.equals(key)) setLetters(DrawerLetterRail.DIGITS);
        else if (DrawerLetterRail.LETTERS_KEY.equals(key)) setLetters(DrawerLetterRail.ALL);
        else if (search.length() < DrawerKeypad.MAX_LENGTH) {
            search.getText().append(key.toLowerCase(Locale.ROOT));
            search.setSelection(search.length());
        }
        HapticEngine.perform(getContext(), HapticEngine.KEY);
    }

    private void setLetters(List<String> keys) {
        letters.setLetters(keys, keys, null);
    }
}
