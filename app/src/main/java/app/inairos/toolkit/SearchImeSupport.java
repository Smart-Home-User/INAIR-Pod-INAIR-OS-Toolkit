package app.inairos.toolkit;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ScrollView;

/** Keep an app search and its results usable when an external-display IME opens. */
final class SearchImeSupport {
    private SearchImeSupport() {}

    static void configure(EditText search, int action) {
        // A fullscreen/extract editor hides Toolkit's live search results in landscape.
        search.setImeOptions(action | EditorInfo.IME_FLAG_NO_FULLSCREEN);
    }

    static void resizeActivity(Window window) {
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    /** Only returns the results to the top when search gains focus or changes; hides nothing.
     *  (Calling collapseAboveResults(search, results) would pick the overload below and hide
     *  the results themselves.) */
    static void scrollResultsToTop(EditText search, ScrollView results) {
        collapseAboveResults(search, results, new View[0]);
    }

    static void collapseAboveResults(EditText search, View panel) {
        collapseAboveResults(search, null, panel);
    }

    static void collapseAboveResults(EditText search, ScrollView results, View... panels) {
        Runnable update = () -> {
            int visibility = search.hasFocus() || search.getText().length() > 0
                    ? View.GONE : View.VISIBLE;
            for (View panel : panels) panel.setVisibility(visibility);
        };
        search.setOnFocusChangeListener((view, focused) -> {
            update.run();
            if (focused && results != null) results.post(() -> results.scrollTo(0, 0));
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start,
                    int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start,
                    int before, int count) {
                update.run();
                if (results != null) results.post(() -> results.scrollTo(0, 0));
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        update.run();
    }
}
