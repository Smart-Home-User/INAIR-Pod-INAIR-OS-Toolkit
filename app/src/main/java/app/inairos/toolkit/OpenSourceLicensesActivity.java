package app.inairos.toolkit;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.stream.Collectors;

/**
 * "Open-source licenses" (Settings, Resources tab): the libraries inside INAIR OS Toolkit with their license,
 * copyright and project page, then the license texts and ZXing's notice. Read-only; nothing is downloaded.
 */
public final class OpenSourceLicensesActivity extends ToolkitActivity {
    static final String TITLE = "Open-source licenses";
    static final String SUMMARY = "Licenses for Toolkit’s original code, libraries and fonts.";
    static final String SUBTITLE = "Original code, libraries and fonts";

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(build());
        PodUi.immersive(getWindow().getDecorView());
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(PodUi.pageBackground(this));
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, TITLE, 20, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMinHeight(dp(46));
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(PodUi.pageHeader(this, header, back, title, SUBTITLE), new LinearLayout.LayoutParams(-1, -2));
        PodUi.addFixedSectionGap(root);

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("licenses-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(inset), dp(10), dp(inset), dp(28));
        content.addView(librariesCard(), new LinearLayout.LayoutParams(-1, -2));
        content.addView(textCard("licenses-apache", OpenSourceLicenses.APACHE,
                OpenSourceLicenses.COMPONENTS.stream()
                        .filter(component -> OpenSourceLicenses.APACHE.equals(component.license()))
                        .map(OpenSourceLicenses.Component::name)
                        .collect(Collectors.joining(", ")), OpenSourceLicenses.APACHE_TEXT),
                rowParams(10));
        content.addView(textCard("licenses-mit", "MIT License", "Original Toolkit code, " + OpenSourceLicenses.COMPONENTS.stream()
                        .filter(component -> OpenSourceLicenses.MIT.equals(component.license()))
                        .map(OpenSourceLicenses.Component::name).collect(Collectors.joining(", ")),
                OpenSourceLicenses.MIT_SHIZUKU_TEXT.replace("Copyright (c) 2021 RikkaW",
                        "Copyright (c) 2026 Smart-Home-User\n" + OpenSourceLicenses.COMPONENTS.stream()
                                .filter(component -> OpenSourceLicenses.MIT.equals(component.license()))
                                .map(OpenSourceLicenses.Component::copyright).collect(Collectors.joining("\n")))), rowParams(10));
        try (java.io.InputStream notice = OpenSourceLicenses.class.getResourceAsStream("cast-trust/NOTICE.txt")) {
            if (notice != null) {
                java.util.Scanner reader = new java.util.Scanner(notice, "UTF-8").useDelimiter("\\A");
                if (reader.hasNext()) content.addView(textCard("licenses-cast", "Chromium Open Screen notice",
                        null, reader.next()), rowParams(10));
            }
        } catch (java.io.IOException ignored) { /* The component and source link remain available. */ }
        content.addView(textCard("licenses-ir-profiles", "IRext",
                "Optional IR remote commands from GitHub and the decoder used to read them.",
                "IRext database and decoder\nhttps://github.com/irext/database\nhttps://github.com/irext/core\n\nMIT License\n\nCopyright (c) 2019 IRext (database)\nCopyright (c) 2017 IRext (decoder)\n\nPermission is hereby granted, free of charge, to any person obtaining a copy\nof this software and associated documentation files (the \"Software\"), to deal\nin the Software without restriction, including without limitation the rights\nto use, copy, modify, merge, publish, distribute, sublicense, and/or sell\ncopies of the Software, and to permit persons to whom the Software is\nfurnished to do so, subject to the following conditions:\n\nThe above copyright notice and this permission notice shall be included in all\ncopies or substantial portions of the Software.\n\nTHE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\nIMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\nFITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\nAUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\nLIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\nOUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\nSOFTWARE.\n"), rowParams(10));
        content.addView(textCard("licenses-zxing", "ZXing notice", null, OpenSourceLicenses.ZXING_NOTICE),
                rowParams(10));
        content.addView(textCard("licenses-dejavu", "DejaVu fonts", "The font image Toolkit draws text with on the external display "
                + "and the Pod's screen is made from DejaVu Sans and DejaVu Sans Bold.", OpenSourceLicenses.DEJAVU_TEXT),
                rowParams(10));
        scroll.addView(content, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private View librariesCard() {
        LinearLayout card = card("licenses-libraries");
        card.addView(heading("Libraries"));
        card.addView(PodUi.readingText(this, "INAIR OS Toolkit includes these libraries. Each one keeps its own license.",
                12.5f, PodUi.SECONDARY), rowParams(6));
        // 1, 2 or 3 columns by width (ColumnGrid). Each card is only as tall as its text (no gap above a
        // shorter card's link), so cards stack by column with the same gap between them.
        ColumnGrid grid = new ColumnGrid(this);
        grid.setOwnHeights(true);
        grid.setTag("licenses-grid");
        for (OpenSourceLicenses.Component component : OpenSourceLicenses.COMPONENTS) grid.addView(componentRow(component));
        card.addView(grid, rowParams(10));
        return card;
    }

    private View componentRow(OpenSourceLicenses.Component component) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setTag("licenses-component");
        row.setPadding(dp(12), dp(10), dp(12), dp(4));
        row.setBackground(GlassSurface.panel(this, 12));
        TextView name = PodUi.readingText(this, component.name(), 14, PodUi.TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(name, new LinearLayout.LayoutParams(-1, -2));
        row.addView(PodUi.readingText(this, component.parts(), 12, PodUi.SECONDARY), rowParams(2));
        TextView license = PodUi.readingText(this, component.license(), 12.5f, PodUi.TEXT);
        row.addView(license, rowParams(6));
        row.addView(PodUi.readingText(this, component.copyright(), 12, PodUi.SECONDARY), rowParams(2));
        row.addView(link("Project page", component.name(), component.url()), new LinearLayout.LayoutParams(-2, dp(40)));
        return row;
    }

    private View textCard(String tag, String title, String intro, String text) {
        LinearLayout card = card(tag);
        card.addView(heading(title));
        if (intro != null) card.addView(PodUi.readingText(this, intro, 12.5f, PodUi.SECONDARY), rowParams(6));
        TextView body = new TextView(this);
        body.setText(reflow(text));
        body.setTextSize(12);
        body.setTextColor(PodUi.SECONDARY);
        body.setLineSpacing(0f, 1.15f);
        body.setTextIsSelectable(true);
        card.addView(body, rowParams(10));
        return card;
    }

    /**
     * The license files wrap their lines for a fixed-width terminal; on the Pod's narrow page that leaves ragged lines.
     * Paragraphs (separated by blank lines) are kept; the lines inside one are joined so they wrap to the page. Pure.
     */
    static String reflow(String text) {
        StringBuilder out = new StringBuilder();
        StringBuilder paragraph = new StringBuilder();
        for (String raw : text.split("\n", -1)) {
            String line = raw.trim();
            if (line.isEmpty()) {
                if (paragraph.length() > 0) {
                    if (out.length() > 0) out.append("\n\n");
                    out.append(paragraph);
                    paragraph.setLength(0);
                }
                continue;
            }
            if (paragraph.length() > 0) paragraph.append(line.startsWith("---") || line.startsWith("===") ? "\n" : " ");
            paragraph.append(line);
        }
        if (paragraph.length() > 0) {
            if (out.length() > 0) out.append("\n\n");
            out.append(paragraph);
        }
        return out.toString();
    }

    // ---- small parts ------------------------------------------------------------------------------------------
    private LinearLayout card(String tag) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag(tag);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(PodUi.pageCard(16, this));
        return card;
    }

    private TextView heading(String text) {
        TextView view = PodUi.readingText(this, text, 15, PodUi.TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setAccessibilityHeading(true);
        return view;
    }

    private TextView link(String text, String what, String url) {
        TextView view = PodUi.readingText(this, text, 13, PodUi.CYAN);
        view.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setClickable(true);
        view.setFocusable(true);
        view.setContentDescription(what + " project page");
        PodUi.linkHover(view);
        view.setDefaultFocusHighlightEnabled(false);
        android.graphics.drawable.Drawable chevron = getDrawable(R.drawable.ic_link_chevron);
        if (chevron != null) {
            chevron = chevron.mutate();
            chevron.setBounds(0, 0, dp(8), dp(12));
            chevron.setTintList(view.getTextColors());
            view.setCompoundDrawablesRelative(null, null, chevron, null);
            view.setCompoundDrawablePadding(Math.round(view.getPaint().measureText("  ")));
        }
        view.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (RuntimeException noBrowser) {
                Toast.makeText(this, "No app can open web pages", Toast.LENGTH_SHORT).show();
            }
        });
        return view;
    }

    private LinearLayout.LayoutParams rowParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(this, value); }
}
