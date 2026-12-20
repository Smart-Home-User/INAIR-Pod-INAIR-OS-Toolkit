package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class SecurityPrivacyActivity extends ToolkitActivity {
    static final String TITLE = "Security & privacy";
    static final String SUMMARY = "How Toolkit uses permissions, stores your data, and connects to devices.";

    static final String BUILD_NOTE_TITLE = "How Toolkit was built";
    static final String BUILD_NOTE = "Codex and Claude were used to write the original code for INAIR OS Toolkit, "
            + "review it for security and privacy issues, and help fix the issues found.";

    static final String BUILD_NOTE_TAG = "security-build-note";
    private static final String SUBTITLE = "Access, saved data and device connections";
    private static final String SCROLL_TAG = "security-guide-scroll";
    /** One readable column: long lines are hard to read on landscape and widescreen windows. */
    private static final int COLUMN_MAX_DP = 640;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Context context = this;

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(context));

        Button back = PodUi.backButton(context);
        back.setOnClickListener(view -> finish());
        TextView title = PodUi.readingText(context, TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setMinHeight(PodUi.dp(context, 46));
        LinearLayout row = new LinearLayout(context);
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(PodUi.dp(this,inset), PodUi.dp(this,12), PodUi.dp(this,inset), PodUi.dp(this,10));
        row.setBackgroundColor(PodUi.SURFACE_RAISED);
        row.addView(back, PodUi.backLayout(this));
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(PodUi.pageHeader(context, row, back, title, SUBTITLE),
                new LinearLayout.LayoutParams(-1, -2));

        PodUi.addFixedSectionGap(root);
        Column column = new Column(context, PodUi.dp(context, COLUMN_MAX_DP));
        column.setOrientation(LinearLayout.VERTICAL);
        addCard(column, BUILD_NOTE_TITLE, BUILD_NOTE, true);
        addQuestion(column, R.string.security_access_question, R.string.security_access_answer);
        addQuestion(column, R.string.security_storage_question, R.string.security_storage_answer);
        addQuestion(column, R.string.security_backup_question, R.string.security_backup_answer);
        addQuestion(column, R.string.security_network_question, R.string.security_network_answer);

        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setTag(SCROLL_TAG);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        // The page has nothing else to focus, so the scroll area itself takes D-pad up/down.
        scroll.setFocusable(true);
        scroll.setDefaultFocusHighlightEnabled(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        FrameLayout.LayoutParams columnParams = new FrameLayout.LayoutParams(
                -1, -2, Gravity.CENTER_HORIZONTAL);
        int side = PodUi.dp(context, 16);
        columnParams.setMargins(side, 0, side, 0);
        column.setPadding(0, PodUi.dp(context, 11), 0, PodUi.dp(context, 16));
        scroll.addView(column, columnParams);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        PodUi.immersive(root);
    }

    private void addQuestion(LinearLayout column, int question, int answer) {
        addCard(column, getString(question), getString(answer), false);
    }

    private void addCard(LinearLayout column, String title, String text, boolean buildNote) {
        Context context = this;
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PodUi.pageCard(16, context));
        int pad = PodUi.dp(context, 16);
        int vertical = buildNote ? PodUi.dp(context, 12) : pad;
        card.setPadding(pad, vertical, pad, vertical);
        if (buildNote) card.setTag(BUILD_NOTE_TAG);

        TextView heading = PodUi.readingText(context, title, buildNote ? 14 : 16, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setAccessibilityHeading(true);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        for (String paragraph : text.trim().split("\\n\\s*\\n")) {
            TextView body = PodUi.readingText(context, paragraph.trim(), 14, PodUi.SECONDARY);
            body.setLineSpacing(PodUi.dp(context, 3), 1f);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = PodUi.dp(context, buildNote ? 6 : 10);
            card.addView(body, params);
        }

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        if (column.getChildCount() > 0) cardParams.topMargin = PodUi.dp(context, 12);
        column.addView(card, cardParams);
    }

    /** Vertical column that never grows past {@code maxWidth}; the scroll area centres it. */
    private static final class Column extends LinearLayout {
        private final int maxWidth;

        Column(Context context, int maxWidth) {
            super(context);
            this.maxWidth = maxWidth;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                    && MeasureSpec.getSize(widthSpec) > maxWidth)
                widthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY);
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
