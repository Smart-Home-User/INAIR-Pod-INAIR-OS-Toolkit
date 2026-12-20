package app.inairos.toolkit;

import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.nulabinc.zxcvbn.Zxcvbn;
import java.nio.CharBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Advisory feedback local to one backup creation dialog. */
final class BackupPasswordMeter implements TextWatcher, AutoCloseable {
    private static final int ESTIMATE_LIMIT = 48;
    private final EditText field;
    private final TextView label;
    private final ProgressBar bar;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private final Runnable pending = this::estimate;
    private Zxcvbn estimator; // Only the worker accesses the dictionaries.
    private boolean estimatorUnavailable; // Worker only, for this dialog.
    private int revision;
    private boolean busy, closed;

    BackupPasswordMeter(EditText field, LinearLayout parent) {
        this.field = field;
        label = PodUi.readingText(field.getContext(), "", 13, PodUi.SECONDARY);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        bar = new ProgressBar(field.getContext(), null, android.R.attr.progressBarStyleHorizontal);
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.setMax(3);
        parent.addView(bar, new LinearLayout.LayoutParams(-1, PodUi.dp(field.getContext(), 5)));
        parent.addView(label);
        clearFeedback();
        field.addTextChangedListener(this);
    }

    @Override public void afterTextChanged(Editable text) {
        revision++;
        main.removeCallbacks(pending);
        if (text.length() == 0) clearFeedback();
        else {
            label.setVisibility(View.INVISIBLE);
            bar.setVisibility(View.INVISIBLE);
            main.postDelayed(pending, 300);
        }
    }

    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

    private void clearFeedback() {
        label.setVisibility(View.GONE);
        bar.setVisibility(View.GONE);
    }

    private void estimate() {
        Editable input = field.getText();
        if (closed || input.length() == 0) return;
        int count = Character.codePointCount(input, 0, input.length());
        if (count < BackupEnvelope.MIN_PASSWORD) {
            label.setText(R.string.backup_password_minimum);
            label.setVisibility(View.VISIBLE);
            return;
        }
        if (busy) return;
        busy = true;
        if (worker == null) worker = Executors.newSingleThreadExecutor();
        int request = revision;
        boolean limited = count > ESTIMATE_LIMIT;
        int end = limited ? Character.offsetByCodePoints(input, 0, ESTIMATE_LIMIT) : input.length();
        char[] sample = new char[end];
        input.getChars(0, end, sample, 0);
        worker.execute(() -> {
            int score = -1;
            try {
                if (!estimatorUnavailable) {
                    if (estimator == null) estimator = new Zxcvbn();
                    score = estimator.measure(CharBuffer.wrap(sample), List.of("inair", "toolkit", "backup")).getScore();
                }
            } catch (RuntimeException | LinkageError | OutOfMemoryError unavailable) {
                estimatorUnavailable = true;
                estimator = null;
            } finally {
                Arrays.fill(sample, (char) 0);
            }
            int measured = score;
            main.post(() -> {
                busy = false;
                if (closed) return;
                if (revision == request) display(measured, limited);
                else if (!main.hasCallbacks(pending)) estimate();
            });
        });
    }

    private void display(int score, boolean limited) {
        String text;
        if (score < 0) {
            text = field.getContext().getString(R.string.backup_strength_unavailable);
        } else {
            int level = score <= 2 ? 1 : score == 3 ? 2 : 3;
            text = field.getContext().getString(switch (level) {
                case 1 -> R.string.backup_strength_weak;
                case 2 -> R.string.backup_strength_fair;
                default -> R.string.backup_strength_strong;
            });
            if (limited) text = field.getResources().getQuantityString(
                    R.plurals.backup_strength_prefix, ESTIMATE_LIMIT, text, ESTIMATE_LIMIT);
            int color = level == 3 ? PodUi.SUCCESS : level == 2 ? PodUi.ACTIVE : PodUi.WARNING;
            bar.setProgressTintList(ColorStateList.valueOf(color));
            bar.setProgress(level);
            bar.setVisibility(View.VISIBLE);
        }
        label.setText(text);
        label.setVisibility(View.VISIBLE);
    }

    @Override public void close() {
        closed = true;
        field.removeTextChangedListener(this);
        main.removeCallbacks(pending);
        if (worker != null) {
            worker.execute(() -> estimator = null);
            worker.shutdown();
        }
    }
}
