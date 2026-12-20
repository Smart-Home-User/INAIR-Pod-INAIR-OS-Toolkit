package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** INAIR-themed GitHub Releases status page. */
public final class UpdateActivity extends ToolkitActivity {
    static final String NO_RELEASE = "No release found. The project may be private or not have a release yet.";
    // Set this to the public GitHub repository URL when the project is published.
    private static final String REPOSITORY_URL = "https://github.com/Smart-Home-User/INAIR-Pod-INAIR-OS-Toolkit";
    private static final String STATUS_PREFERENCES = "update_header_status";
    private static final String KEY_STATE = "state";
    static final String STATE_SOURCE_NEEDED = "source_needed";
    static final String STATE_CHECKING = "checking";
    static final String STATE_UPDATE_AVAILABLE = "update_available";
    static final String STATE_UP_TO_DATE = "up_to_date";
    static final String STATE_CHECK_FAILED = "check_failed";

    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "inair-update-check");
        thread.setDaemon(true);
        return thread;
    });

    private TextView status;
    private TextView latestVersion;
    private TextView message;
    private CheckRow checking;
    private TextView releaseName;
    private TextView releaseNotes;
    private TextView checkedAt;
    private Button checkButton;
    private Button releasesButton;
    private String latestReleaseUrl = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(buildContent());
        PodUi.immersive(getWindow().getDecorView());
        if (REPOSITORY_URL.isBlank()) renderNotConfigured();
        else checkNow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override
    protected void onDestroy() {
        checking.stop();
        executor.shutdownNow();
        super.onDestroy();
    }

    private View buildContent() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackground(PodUi.pageBackground(this));

        LinearLayout header = new LinearLayout(this);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            onBackPressed();
        });
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, "App updates", 20, PodUi.TEXT);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        page.addView(PodUi.pageHeader(this, header, back, title,
                "GitHub releases for INAIR OS Toolkit"),
                new LinearLayout.LayoutParams(-1, -2));
        PodUi.addFixedSectionGap(page);

        int contentInset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 18 : 34;

        LinearLayout statusCard = card("Update status",
                "Compare this installed build with the latest published release");
        status = statusText("Source pending", PodUi.WARNING);
        statusCard.addView(status, wrap(11));
        statusCard.addView(valueRow("Current version", "Ver: " + BuildConfig.VERSION_NAME),
                wrap(9));
        latestVersion = valueRow("Latest version", "Not available");
        statusCard.addView(latestVersion, wrap(7));
        message = body("Add the project GitHub URL to enable update checks.");
        statusCard.addView(message, wrap(10));
        checking = new CheckRow(this);
        statusCard.addView(checking, wrap(10));
        checkedAt = body("Not checked");
        checkedAt.setTextColor(PodUi.SECONDARY);
        statusCard.addView(checkedAt, wrap(4));

        LinearLayout releaseCard = card("Latest release", "Release name and notes");
        releaseName = body("No published release loaded");
        releaseName.setTextColor(PodUi.TEXT);
        releaseName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        releaseCard.addView(releaseName, wrap(11));
        releaseNotes = body("Release notes will appear here after a successful check.");
        releaseCard.addView(releaseNotes, wrap(7));

        LinearLayout actions = card("Actions", "Check now or open the configured releases page");
        checkButton = action("Check for updates", true);
        checkButton.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            checkNow();
        });
        releasesButton = action("Open GitHub releases", false);
        releasesButton.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            openReleases();
        });
        // Side by side (portrait too), each half the row.
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setTag("update-actions-row");
        actionRow.addView(checkButton, new LinearLayout.LayoutParams(0, PodUi.dp(this, 48), 1f));
        LinearLayout.LayoutParams releasesParams = new LinearLayout.LayoutParams(0, PodUi.dp(this, 48), 1f);
        releasesParams.setMarginStart(PodUi.dp(this, 8));
        actionRow.addView(releasesButton, releasesParams);
        actions.addView(actionRow, lp(-1, 48, 11));

        UpdateColumns columns = new UpdateColumns(this, statusCard, releaseCard, actions,
                PodUi.dp(this, contentInset));
        columns.setTag("update-columns");
        page.addView(columns, new LinearLayout.LayoutParams(-1, 0, 1f));
        return page;
    }

    /**
     * Narrow: one scroll with status, release and actions (capped near 800, centered). Wide:
     * status and actions on the left, the release (notes can be long) on the right, each
     * column scrolling on its own inside a centered 1224-unit canvas.
     */
    static final class UpdateColumns extends LinearLayout {
        static final int SPLIT_DP = 900;
        private final View status, release, actions;
        private final int inset;
        private Boolean split;
        private Pane single, left, right;
        private final LayoutParams statusParams = new LayoutParams(-1, -2);
        private final LayoutParams releaseParams = new LayoutParams(-1, -2);
        private final LayoutParams actionsParams = new LayoutParams(-1, -2);

        UpdateColumns(android.content.Context c, View status, View release, View actions, int inset) {
            super(c);
            this.status = status;
            this.release = release;
            this.actions = actions;
            this.inset = inset;
        }

        boolean split() { return Boolean.TRUE.equals(split); }

        private int dp(int value) { return PodUi.dp(getContext(), value); }

        /** Lazily retained for this page. Only the active panes own cards. */
        private final class Pane {
            final ToolkitScrollView scroll = new ToolkitScrollView(getContext());
            final LinearLayout content;

            Pane(String tag, boolean centered, LayoutParams placement) {
                scroll.setTag(tag);
                scroll.setAdaptiveRailGutter(true);
                scroll.setFillViewport(true);
                scroll.setLayoutParams(placement);
                content = centered ? new LinearLayout(getContext()) {
                    @Override protected void onMeasure(int w, int h) {
                        int cap = PodUi.dp(getContext(), 800);
                        if (MeasureSpec.getMode(w) != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(w) > cap)
                            w = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.getMode(w));
                        super.onMeasure(w, h);
                    }
                } : new LinearLayout(getContext());
                content.setOrientation(VERTICAL);
                ScrollView.LayoutParams child = new ScrollView.LayoutParams(-1, -2);
                if (centered) child.gravity = Gravity.CENTER_HORIZONTAL;
                scroll.addView(content, child);
            }

            void clear() {
                scroll.restoreLayoutGaps();
                content.removeAllViews();
            }

            void attach(int side) {
                content.setPadding(side, 0, side, dp(24));
                scroll.scrollTo(0, 0);
                addView(scroll);
            }
        }

        private void arrange(boolean wide) {
            if (split != null) {
                if (split) {
                    left.clear();
                    right.clear();
                } else single.clear();
                removeAllViews();
            }
            split = wide;
            setOrientation(wide ? HORIZONTAL : VERTICAL);
            actionsParams.topMargin = dp(12);
            releaseParams.topMargin = wide ? 0 : dp(12);
            if (wide) {
                if (left == null) {
                    left = new Pane("update-status-scroll", false, new LayoutParams(0, -1, 5f));
                    right = new Pane("update-release-scroll", false, new LayoutParams(0, -1, 7f));
                }
                ((LayoutParams) left.scroll.getLayoutParams()).setMarginEnd(dp(16));
                left.content.addView(status, statusParams);
                left.content.addView(actions, actionsParams);
                right.content.addView(release, releaseParams);
                left.attach(0);
                right.attach(0);
            } else {
                if (single == null) single = new Pane("update-scroll", true, new LayoutParams(-1, -1));
                single.content.addView(status, statusParams);
                single.content.addView(release, releaseParams);
                single.content.addView(actions, actionsParams);
                single.attach(inset);
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            boolean next = width - 2 * inset >= dp(SPLIT_DP);
            if (split == null || split != next) arrange(next);
            if (next) {
                // Center a canvas of at most 1224 units, keeping the page inset on each side.
                int side = Math.max(inset, (width - dp(PodSetupLayout.MAX_WIDTH_DP)) / 2);
                if (getPaddingLeft() != side || getPaddingRight() != side) setPadding(side, 0, side, 0);
            } else if (getPaddingLeft() != 0 || getPaddingRight() != 0) setPadding(0, 0, 0, 0);
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** A release metadata request has no reliable total size. Only count time while visible. */
    static final class CheckRow extends LinearLayout {
        private final TextView elapsed;
        private final Runnable clock = this::tick;
        private long start;
        private boolean shown;

        CheckRow(Context context) {
            super(context);
            setGravity(Gravity.CENTER_VERTICAL);
            setOrientation(HORIZONTAL);
            setVisibility(GONE);
            int side = PodUi.dp(context, 18);
            android.widget.ProgressBar spinner = new android.widget.ProgressBar(context, null,
                    android.R.attr.progressBarStyleSmall);
            spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(PodUi.CYAN));
            addView(spinner, new LayoutParams(side, side));
            elapsed = PodUi.readingText(context, "", 13, PodUi.SECONDARY);
            LayoutParams text = new LayoutParams(0, -2, 1);
            text.setMarginStart(PodUi.dp(context, 10));
            addView(elapsed, text);
        }

        void begin() {
            elapsed.setText("Contacting GitHub…");
            start = android.os.SystemClock.elapsedRealtime();
            setVisibility(VISIBLE);
            tick();
        }

        void stop() {
            setVisibility(GONE);
            removeCallbacks(clock);
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            shown = visible;
            tick();
        }

        @Override protected void onDetachedFromWindow() {
            shown = false;
            removeCallbacks(clock);
            super.onDetachedFromWindow();
        }

        private void tick() {
            removeCallbacks(clock);
            if (!shown || !isAttachedToWindow() || getVisibility() != VISIBLE) return;
            long ms = android.os.SystemClock.elapsedRealtime() - start;
            if (ms >= 1000) elapsed.setText(String.format(java.util.Locale.ROOT, "Contacting GitHub · %d s elapsed", ms / 1000));
            postDelayed(clock, 1000 - ms % 1000);
        }
    }

    private void checkNow() {
        if (REPOSITORY_URL.isBlank()) {
            renderNotConfigured();
            Toast.makeText(this, "GitHub update source is not configured yet",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        styleStatus("Checking", PodUi.WARNING);
        saveHeaderState(STATE_CHECKING);
        message.setVisibility(View.GONE);
        checking.begin();
        checkButton.setEnabled(false);
        executor.execute(() -> {
            try {
                LatestRelease release = loadLatestRelease();
                runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) renderRelease(release); });
            } catch (Exception exception) {
                runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) renderError(exception.getMessage()); });
            }
        });
    }

    private LatestRelease loadLatestRelease() throws Exception {
        String apiUrl = githubApiUrl(REPOSITORY_URL);
        HttpURLConnection connection = (HttpURLConnection) new URL(apiUrl).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(12_000);
        // "full" adds GitHub's rendering of the notes (body_html), shown as GitHub shows it.
        connection.setRequestProperty("Accept", "application/vnd.github.full+json");
        connection.setRequestProperty("User-Agent", "INAIR-OS-Toolkit/" + BuildConfig.VERSION_NAME);
        int response = connection.getResponseCode();
        InputStream stream = response >= 200 && response < 300
                ? connection.getInputStream() : connection.getErrorStream();
        String payload = readAll(stream);
        connection.disconnect();
        if (response < 200 || response >= 300) {
            throw new IOException(response == 404 ? NO_RELEASE
                    : "GitHub returned HTTP " + response);
        }
        JSONObject json = new JSONObject(payload);
        return new LatestRelease(
                json.optString("tag_name"),
                json.optString("name"),
                json.optString("body"),
                json.optString("body_html"),
                json.optString("html_url"));
    }

    private void renderRelease(LatestRelease release) {
        checking.stop();
        message.setVisibility(View.VISIBLE);
        checkButton.setEnabled(true);
        String latest = cleanVersion(release.tag);
        latestReleaseUrl = release.url;
        int versionOrder = compareVersions(latest, BuildConfig.VERSION_NAME);
        // Same visible version: a hidden build number in the notes can still mark a newer build.
        boolean newerBuild = ReleaseBuildMarker.newerBuild(versionOrder,
                ReleaseBuildMarker.build(release.notes), BuildConfig.VERSION_CODE);
        boolean newer = versionOrder > 0 || newerBuild;
        setValue(latestVersion, "Latest version", latest.isBlank() ? "Not available"
                : newerBuild ? latest + " (newer build)" : latest);
        styleStatus(newer ? "Update available" : "Up to date",
                newer ? PodUi.WARNING : PodUi.SUCCESS);
        saveHeaderState(newer ? STATE_UPDATE_AVAILABLE : STATE_UP_TO_DATE);
        message.setText(newerBuild ? "A newer build of this version is available."
                : newer ? "A newer INAIR OS Toolkit release is available."
                : "This installed build matches or is newer than the latest release.");
        releaseName.setText(release.name.isBlank() ? "Latest GitHub release" : release.name);
        // Rendered like GitHub (headings, lists, links, code); the hidden build marker is an HTML comment.
        ReleaseNotesRenderer.show(releaseNotes, release.notesHtml, release.notes);
        checkedAt.setText("Last checked · " + DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM, DateFormat.SHORT).format(new Date()));
    }

    private void renderNotConfigured() {
        if (status == null) return;
        styleStatus("Source pending", PodUi.WARNING);
        saveHeaderState(STATE_SOURCE_NEEDED);
        setValue(latestVersion, "Latest version", "Not configured");
        message.setText("The update page is ready. Add the project GitHub URL to enable checks.");
        releaseName.setText("GitHub repository pending");
        releaseNotes.setText("Once configured, release notes and version status will appear here.");
        checkedAt.setText("Not checked");
        checkButton.setEnabled(true);
        releasesButton.setEnabled(false);
    }

    private void renderError(String detail) {
        checking.stop();
        message.setVisibility(View.VISIBLE);
        checkButton.setEnabled(true);
        releasesButton.setEnabled(true);
        styleStatus("Check failed", PodUi.WARNING);
        saveHeaderState(STATE_CHECK_FAILED);
        message.setText(detail == null || detail.isBlank()
                ? "Could not contact GitHub." : detail);
        checkedAt.setText("Last attempted · " + DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM, DateFormat.SHORT).format(new Date()));
    }

    private void styleStatus(String label, int color) {
        status.setText("●  " + label);
        status.setTextColor(color);
    }

    static String headerState(Context context) {
        if (REPOSITORY_URL.isBlank()) return STATE_SOURCE_NEEDED;
        return context.getSharedPreferences(STATUS_PREFERENCES, MODE_PRIVATE)
                .getString(KEY_STATE, "not_checked");
    }

    private void saveHeaderState(String state) {
        getSharedPreferences(STATUS_PREFERENCES, MODE_PRIVATE)
                .edit().putString(KEY_STATE, state).apply();
    }

    private void openReleases() {
        String target = latestReleaseUrl.isBlank() ? REPOSITORY_URL + "/releases" : latestReleaseUrl;
        if (target.isBlank()) {
            Toast.makeText(this, "GitHub update source is not configured yet",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target)));
    }

    private LinearLayout card(String heading, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(PodUi.dp(this, 16), PodUi.dp(this, 14),
                PodUi.dp(this, 16), PodUi.dp(this, 16));
        card.setBackground(PodUi.pageCard(16, this));
        TextView title = PodUi.readingText(this, heading, 16, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView detail = PodUi.readingText(this, subtitle, 12, PodUi.SECONDARY);
        card.addView(detail, wrap(2));
        return card;
    }

    /** Status is information, not a control: coloured text, no pill, not focusable. */
    private TextView statusText(String value, int color) {
        TextView view = PodUi.readingText(this, "●  " + value, 15, color);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setMinHeight(PodUi.dp(this, 24));
        return view;
    }

    private TextView valueRow(String label, String value) {
        TextView view = PodUi.readingText(this, "", 14, PodUi.TEXT);
        setValue(view, label, value);
        return view;
    }

    /** Small secondary label above the value, in one plain text view. */
    private void setValue(TextView view, String label, String value) {
        android.text.SpannableString text = new android.text.SpannableString(label + "\n" + value);
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), 0, label.length(),
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new android.text.style.RelativeSizeSpan(.86f), 0, label.length(),
                android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
    }

    private Button action(String label, boolean primary) {
        Button button = PodUi.pageButton(this, label, primary);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        button.setMinHeight(PodUi.dp(this, 48));
        button.setMinimumHeight(PodUi.dp(this, 48));
        button.setStateListAnimator(null);
        button.setElevation(0f);
        button.setDefaultFocusHighlightEnabled(false);
        return button;
    }

    private TextView body(String value) {
        TextView view = PodUi.readingText(this, value, 13, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.TOP);
        view.setLineSpacing(0f, 1.12f);
        return view;
    }

    private LinearLayout.LayoutParams lp(int width, int heightDp, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width < 0 ? ViewGroup.LayoutParams.MATCH_PARENT : PodUi.dp(this, width),
                PodUi.dp(this, heightDp));
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    private LinearLayout.LayoutParams wrap(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = PodUi.dp(this, topDp);
        return params;
    }

    private static String githubApiUrl(String repositoryUrl) {
        Uri uri = Uri.parse(repositoryUrl.trim());
        if (!"github.com".equalsIgnoreCase(uri.getHost())) {
            throw new IllegalArgumentException("Update source must be a GitHub repository URL");
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        path = path.replaceAll("^/+|/+$", "").replaceAll("\\.git$", "");
        String[] parts = path.split("/");
        if (parts.length < 2) throw new IllegalArgumentException("Invalid GitHub repository URL");
        return "https://api.github.com/repos/" + parts[0] + "/" + parts[1]
                + "/releases/latest";
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) output.append(line).append('\n');
        }
        return output.toString();
    }

    private static String cleanVersion(String value) {
        if (value == null) return "";
        return value.trim().replaceFirst("^[vV]", "");
    }

    private static int compareVersions(String left, String right) {
        int[] a = numericVersion(left);
        int[] b = numericVersion(right);
        for (int index = 0; index < Math.max(a.length, b.length); index++) {
            int av = index < a.length ? a[index] : 0;
            int bv = index < b.length ? b[index] : 0;
            if (av != bv) return Integer.compare(av, bv);
        }
        return 0;
    }

    private static int[] numericVersion(String value) {
        String[] pieces = cleanVersion(value).split("[^0-9]+");
        int[] result = new int[pieces.length];
        for (int index = 0; index < pieces.length; index++) {
            try {
                result[index] = pieces[index].isBlank() ? 0 : Integer.parseInt(pieces[index]);
            } catch (NumberFormatException ignored) {
                result[index] = 0;
            }
        }
        return result;
    }

    private static final class LatestRelease {
        final String tag;
        final String name;
        final String notes;
        final String notesHtml;  // GitHub's own rendering of the notes
        final String url;

        LatestRelease(String tag, String name, String notes, String notesHtml, String url) {
            this.tag = tag == null ? "" : tag;
            this.name = name == null ? "" : name;
            this.notes = notes == null ? "" : notes;
            this.notesHtml = notesHtml == null ? "" : notesHtml;
            this.url = url == null ? "" : url;
        }
    }
}
