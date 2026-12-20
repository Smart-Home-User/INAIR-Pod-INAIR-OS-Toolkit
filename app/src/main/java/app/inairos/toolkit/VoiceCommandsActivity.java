package app.inairos.toolkit;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Voice commands: every command (All | External display | Pod screen), the ways to say each one, the user's own
 * phrases, a typed test that never runs anything, and the choices (Offline or Online speech recognition, with
 * English's download status, asking before closing an app, showing what was heard).
 */
public final class VoiceCommandsActivity extends ToolkitActivity {
    static final String TITLE = "Voice commands";
    static final String SUBTITLE = "Press your Voice commands button, then say a command";
    static final String[] TAB_NOTES = {
            "Press the button you set to Voice commands, then speak. English only.",
            "These need an external display.",
            "These work on the Pod itself; widgets and timers only without an external display."};

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout groups;
    private final Map<String, String> searchText = new LinkedHashMap<>();
    private final Map<String, CommandCard> cards = new LinkedHashMap<>();
    private Map<String, View> plainRows = new LinkedHashMap<>();
    private int renderedTab = -1;
    private TextView tabNote, offlineStatus;
    private Button download;
    private EditText search;
    private int tab;
    private String query = "";
    private PodUi.Selector recognition;
    private SpeechRecognizer checker, downloader;
    // Test a command: the dialog, its listening recognizer, and a Shizuku/Root microphone grant in progress.
    private static final int MICROPHONE_REQUEST = 1088;
    private AlertDialog testDialog;
    /** The page that's testing, so a press can take the microphone (one at a time). Main thread. */
    private static final String NEUTRAL_ANSWER = "Nothing runs: this only shows what would happen.";
    private static java.lang.ref.WeakReference<VoiceCommandsActivity> testing;
    private boolean resumed;
    /** Bumped by typing or leaving the page: a pending one-tap grant then doesn't start listening by itself. */
    private int listenWanted;
    /** The test that asked Android's prompt for the microphone, and whether to listen once the page is back. */
    private TestUi grantFor;
    private boolean startOnResume;
    private TestUi testUi;
    private SpeechRecognizer tester;
    private int testTicket, grantTicket;
    /** The words a test has heard so far (see HeardWords), and the pause that completes them. */
    private final HeardWords testWords = new HeardWords();
    private Runnable testSettle;
    private long testSettleAt;
    /** When the test last heard new words (uptime ms; -1 none yet). */
    private long testLastWordsAt = -1L;
    private boolean grantBusy;

    /** The parts of the Test a command dialog that change. */
    private record TestUi(VoiceTestMic mic, TextView status, TextView heard, Button allow, TextView answer) {}

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(PodUi.BG);
        getWindow().setNavigationBarColor(PodUi.BG);
        if (saved != null) { tab = Math.max(0, Math.min(2, saved.getInt("tab", 0))); query = saved.getString("query", ""); }
        setContentView(build());
        PodUi.immersive(getWindow().getDecorView());
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        // Allowed in Android's prompt for this dialog: listen now that the page is back in front.
        if (startOnResume) {
            startOnResume = false;
            if (testUi != null && testUi == grantFor && micAllowed()) startTest(testUi);
        }
        renderGroups();  // Names (apps, automations) are read fresh
        checkOffline();
    }

    @Override protected void onPause() {
        resumed = false;
        listenWanted++;  // A microphone grant still on its way doesn't start listening later
        stopTest();  // The microphone is only used while this page (and the test) is in front
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putString("query", query);
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        stopTest();
        grantTicket++;
        releaseChecker();
        releaseDownloader();
        super.onDestroy();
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

        // Tabs, their note, then search and Test a command, all centred and fixed above the list.
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setGravity(Gravity.CENTER_HORIZONTAL);
        tools.setPadding(dp(inset), dp(6), dp(inset), dp(8));
        DrawerTabs tabs = new DrawerTabs(this, new String[]{"All", "External display", "Pod screen"},
                new String[]{"voice-tab-all", "voice-tab-display", "voice-tab-pod"},
                new String[]{"All commands", "Commands for an external display", "Commands for the Pod screen"},
                value -> { tab = value; renderGroups(); });
        tabs.select(tab);
        tools.addView(tabs, new LinearLayout.LayoutParams(-2, -2));
        tabNote = PodUi.readingText(this, TAB_NOTES[tab], 12.5f, PodUi.SECONDARY);
        tabNote.setGravity(Gravity.CENTER_HORIZONTAL);
        tabNote.setTag("voice-tab-note");
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-2, -2);
        noteParams.topMargin = dp(2);
        tools.addView(tabNote, noteParams);
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        search = new EditText(this);
        search.setTag("voice-search");
        search.setSingleLine(true);
        search.setHint("Search commands...");
        search.setText(query);
        search.setHintTextColor(PodUi.SECONDARY);
        search.setTextColor(PodUi.TEXT);
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(this));
        search.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 14, this));
        search.setPadding(dp(14), 0, dp(14), 0);
        SearchImeSupport.configure(search, EditorInfo.IME_ACTION_DONE);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s == null ? "" : s.toString();
                renderGroups();
            }
            @Override public void afterTextChanged(Editable value) { }
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button test = PodUi.pageButton(this, "Test a command", false);
        test.setTag("voice-test");
        test.setOnClickListener(v -> showTest());
        LinearLayout.LayoutParams testParams = new LinearLayout.LayoutParams(-2, dp(44));
        testParams.setMarginStart(dp(10));
        searchRow.addView(test, testParams);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(8);
        int width = PodUi.dp(this, 640);
        LinearLayout centred = new LinearLayout(this);
        centred.setGravity(Gravity.CENTER_HORIZONTAL);
        centred.addView(searchRow, new LinearLayout.LayoutParams(Math.min(width,
                getResources().getDisplayMetrics().widthPixels - dp(inset * 2)), -2));
        tools.addView(centred, rowParams);
        root.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(this);
        scroll.setTag("voice-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(inset), dp(6), dp(inset), dp(28));
        content.addView(optionsCard(), new LinearLayout.LayoutParams(-1, -2));
        groups = new LinearLayout(this);
        groups.setOrientation(LinearLayout.VERTICAL);
        groups.setTag("voice-groups");
        content.addView(groups, params(12));
        scroll.addView(content, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    // ---- options --------------------------------------------------------------------------------------------
    private View optionsCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag("voice-options");
        card.setPadding(dp(16), dp(14), dp(16), dp(12));
        card.setBackground(PodUi.pageCard(16, this));
        card.addView(heading("Speech recognition"));
        card.addView(PodUi.readingText(this, "Offline turns speech into text on this Pod. Online uses Google's speech "
                + "service over the internet and can be more accurate. Toolkit never switches between them itself, "
                + "and keeps no recordings.", 12.5f, PodUi.SECONDARY), params(6));
        recognition = new PodUi.Selector(this, "Speech recognition", index -> {
            VoiceCommandSettings.setOnline(this, index == 1);
            checkOffline();
        });
        recognition.setTag("voice-recognition");
        recognition.setOptions("Offline (on this Pod)", "Online (internet)");
        recognition.setSelectedIndex(VoiceCommandSettings.online(this) ? 1 : 0);
        LinearLayout.LayoutParams selector = new LinearLayout.LayoutParams(Math.min(dp(460),
                getResources().getDisplayMetrics().widthPixels - dp(80)), -2);
        selector.topMargin = dp(10);
        card.addView(recognition, selector);
        offlineStatus = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        offlineStatus.setTag("voice-offline-status");
        offlineStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(offlineStatus, params(10));
        download = PodUi.pageButton(this, "Download English", false);
        download.setTag("voice-download");
        download.setOnClickListener(v -> download());
        download.setVisibility(View.GONE);
        card.addView(download, new LinearLayout.LayoutParams(-2, dp(44)));
        card.addView(check("Ask before closing an app", VoiceCommandSettings.askBeforeClosing(this),
                "voice-ask-close", on -> VoiceCommandSettings.setAskBeforeClosing(this, on)), params(8));
        card.addView(check("Show what I said on the card", VoiceCommandSettings.showHeard(this),
                "voice-show-heard", on -> VoiceCommandSettings.setShowHeard(this, on)), params(0));
        card.addView(check("Play sounds when listening starts and ends", VoiceCommandSettings.sounds(this),
                "voice-sounds", on -> VoiceCommandSettings.setSounds(this, on)), params(0));
        card.addView(PodUi.readingText(this, "Turning off Bluetooth and setting the fan to Silent or Off always ask "
                + "first. Say “yes” or “no”, or press the Pod’s Volume + for yes and Volume − for no.", 12.5f,
                PodUi.SECONDARY), params(6));
        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER_VERTICAL);
        links.addView(link("Choose a button", "voice-buttons", () ->
                startActivity(new Intent(this, ButtonRemappingActivity.class))), new LinearLayout.LayoutParams(-2, dp(40)));
        LinearLayout.LayoutParams privacy = new LinearLayout.LayoutParams(-2, dp(40));
        privacy.setMarginStart(dp(24));
        links.addView(link(SecurityPrivacyActivity.TITLE, "voice-privacy", () ->
                startActivity(new Intent(this, SecurityPrivacyActivity.class))), privacy);
        card.addView(links, params(4));
        return card;
    }

    private Intent recognizerIntent() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, VoiceCommandSettings.LANGUAGE);
    }

    /** English's offline status, from the Pod's on-device recognizer (Android 13 and later can say). */
    private void checkOffline() {
        if (offlineStatus == null) return;
        releaseChecker();  // A newer check (or an early answer) replaces one still waiting
        boolean online = VoiceCommandSettings.online(this);
        boolean onDevice = VoiceCommandSession.offlineAvailable(this);
        if (online && !SpeechRecognizer.isRecognitionAvailable(this)) {
            status("This Pod has no speech recognition service turned on", PodUi.WARNING, false);
            return;
        }
        if (!onDevice) {
            status(online ? "Online: needs Wi-Fi when you speak"
                    : "This Pod's speech service can't recognize speech offline: choose Online", online
                    ? PodUi.SECONDARY : PodUi.WARNING, false);
            return;
        }
        if (Build.VERSION.SDK_INT < 33) {
            status(online ? "Online: needs Wi-Fi when you speak" : "Offline: this Android version can't say whether "
                    + "English is downloaded", PodUi.SECONDARY, false);
            return;
        }
        releaseChecker();
        status("Checking English…", PodUi.SECONDARY, false);
        try {
            SpeechRecognizer mine = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            checker = mine;
            mine.checkRecognitionSupport(recognizerIntent(), getMainExecutor(), new RecognitionSupportCallback() {
                @Override public void onSupportResult(RecognitionSupport support) {
                    if (checker != mine) return;  // A newer check replaced this one (and destroyed it)
                    releaseChecker();
                    if (isFinishing() || isDestroyed()) return;
                    boolean installed = english(support.getInstalledOnDeviceLanguages());
                    boolean pending = english(support.getPendingOnDeviceLanguages());
                    boolean offered = english(support.getSupportedOnDeviceLanguages());
                    boolean nowOnline = VoiceCommandSettings.online(VoiceCommandsActivity.this);
                    if (installed) status("English is downloaded for offline use" + (nowOnline
                            ? " (Online is chosen)" : ""), PodUi.SUCCESS, false);
                    else if (pending) status("English is downloading…", PodUi.SECONDARY, false);
                    else if (offered) status(nowOnline ? "Online: English isn't downloaded for offline use"
                            : "English isn't downloaded yet: Offline won't work until it is", PodUi.WARNING, true);
                    else status(nowOnline ? "Online: needs Wi-Fi when you speak"
                            : "The speech service doesn't offer English offline: choose Online", PodUi.WARNING, false);
                }

                @Override public void onError(int error) {
                    if (checker != mine) return;
                    releaseChecker();
                    if (isFinishing() || isDestroyed()) return;
                    status("The speech service didn't say whether English is downloaded", PodUi.SECONDARY, true);
                }
            });
        } catch (RuntimeException unavailable) {
            releaseChecker();
            status("The speech service didn't say whether English is downloaded", PodUi.SECONDARY, true);
        }
    }

    private static boolean english(List<String> languages) {
        if (languages == null) return false;
        // The language recognition asks for (en-US): another English (en-GB) doesn't make Offline work.
        for (String language : languages)
            if (language != null && language.replace('_', '-').equalsIgnoreCase(VoiceCommandSettings.LANGUAGE)) return true;
        return false;
    }

    private void download() {
        if (Build.VERSION.SDK_INT < 33 || !VoiceCommandSession.offlineAvailable(this)) return;
        releaseDownloader();
        try {
            SpeechRecognizer mine = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            downloader = mine;
            mine.triggerModelDownload(recognizerIntent());
            main.postDelayed(() -> { if (downloader == mine) releaseDownloader(); }, 3_000L);
            status("Downloading English… This can take a few minutes on Wi-Fi", PodUi.SECONDARY, false);
            main.postDelayed(this::checkOffline, 8_000L);
        } catch (RuntimeException failed) {
            releaseDownloader();
            Toast.makeText(this, "Couldn't start the download", Toast.LENGTH_SHORT).show();
        }
    }

    private void releaseDownloader() {
        SpeechRecognizer current = downloader;
        downloader = null;
        if (current != null) try { current.destroy(); } catch (RuntimeException ignored) { }
    }

    private void status(String text, int color, boolean offerDownload) {
        offlineStatus.setText(text);
        offlineStatus.setTextColor(color);
        download.setVisibility(offerDownload && Build.VERSION.SDK_INT >= 33 ? View.VISIBLE : View.GONE);
    }

    private void releaseChecker() {
        SpeechRecognizer current = checker;
        checker = null;
        if (current != null) try { current.destroy(); } catch (RuntimeException ignored) { }
    }

    // ---- commands ---------------------------------------------------------------------------------------------
    private record CommandCard(LinearLayout view, TextView count, AllSettingsActivity.RowGrid grid) {}

    private void renderGroups() {
        if (groups == null) return;
        if (renderedTab != tab) {
            tabNote.setText(TAB_NOTES[tab]);
            plainRows.clear();  // The Pod screen badge depends on the selected tab.
            renderedTab = tab;
        }
        Boolean pod = tab == 0 ? null : tab == 2;
        List<VoiceCommands.Command> listed = VoiceCommands.listed(pod, query, searchText);
        Map<String, List<VoiceCommands.Own>> phrases = new LinkedHashMap<>();
        for (VoiceCommands.Own own : VoiceCommandSettings.ownPhrases(this))
            phrases.computeIfAbsent(own.command(), key -> new ArrayList<>()).add(own);
        VoiceCommands.Names empty = VoiceCommands.Names.none(), names = null;
        Map<String, View> nextRows = new LinkedHashMap<>();
        List<View> visibleCards = new ArrayList<>();
        for (String group : VoiceCommands.GROUPS) {
            List<View> rows = new ArrayList<>();
            for (VoiceCommands.Command command : listed) {
                if (!command.group().equals(group)) continue;
                List<VoiceCommands.Own> own = phrases.get(command.id());
                if (own == null) {
                    View row = plainRows.get(command.id());
                    if (row == null) row = commandRow(command, empty, List.of());
                    nextRows.put(command.id(), row);
                    rows.add(row);
                } else {
                    // Labels can change outside this page. Never reuse a custom phrase or its removal action.
                    if (names == null) names = VoiceCommandSession.names(this);
                    rows.add(commandRow(command, names, own));
                }
            }
            if (rows.isEmpty()) {
                CommandCard hidden = cards.remove(group);
                if (hidden != null) hidden.grid().removeAllViews();
                continue;
            }
            CommandCard card = cards.computeIfAbsent(group, this::groupCard);
            if (card.grid().getChildCount() != rows.size()) {
                String count = rows.size() == 1 ? "1 command" : rows.size() + " commands";
                card.count().setText(count);
            }
            showInOrder(card.grid(), rows);
            int top = visibleCards.isEmpty() ? 0 : 12;
            if (!(card.view().getLayoutParams() instanceof LinearLayout.LayoutParams lp) || lp.topMargin != dp(top))
                card.view().setLayoutParams(params(top));
            visibleCards.add(card.view());
        }
        plainRows = nextRows;
        if (visibleCards.isEmpty()) {
            TextView none = PodUi.readingText(this, "No commands match “" + query.trim() + "”", 13,
                    PodUi.SECONDARY);
            none.setGravity(Gravity.CENTER_HORIZONTAL);
            none.setLayoutParams(params(16));
            visibleCards.add(none);
        }
        showInOrder(groups, visibleCards);
    }

    /** Filters preserve catalog order. Detach excluded views so the grid measures only real matches. */
    private static void showInOrder(ViewGroup parent, List<View> wanted) {
        for (int i = parent.getChildCount() - 1; i >= 0; i--)
            if (!wanted.contains(parent.getChildAt(i))) parent.removeViewAt(i);
        for (int i = 0; i < wanted.size(); i++)
            if (parent.getChildAt(i) != wanted.get(i)) parent.addView(wanted.get(i), i);
    }

    private CommandCard groupCard(String group) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag("voice-group:" + group);
        card.setBackground(PodUi.roundRect(AllSettingsActivity.CARD_FILL, AllSettingsActivity.CARD_EDGE, 18, this, 1));
        card.setClipToOutline(true);
        card.setPadding(0, 0, 0, dp(3));
        LinearLayout strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setMinimumHeight(dp(40));
        strip.setPadding(dp(14), dp(8), dp(14), dp(8));
        strip.setBackgroundColor(AllSettingsActivity.STRIP_FILL);
        TextView name = PodUi.readingText(this, group, 14, PodUi.TEXT);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setAccessibilityHeading(true);
        strip.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView count = PodUi.text(this, "", 12, PodUi.SECONDARY);
        strip.addView(count, new LinearLayout.LayoutParams(-2, -2));
        card.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        AllSettingsActivity.RowGrid grid = new AllSettingsActivity.RowGrid(this);
        grid.setPadding(0, dp(3), 0, 0);
        card.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        return new CommandCard(card, count, grid);
    }

    private View commandRow(VoiceCommands.Command command, VoiceCommands.Names names, List<VoiceCommands.Own> own) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setTag("voice-command:" + command.id());
        item.setPadding(dp(14), dp(10), dp(14), dp(10));
        TextView title = PodUi.readingText(this, command.title(), 14.5f, PodUi.TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        item.addView(title, new LinearLayout.LayoutParams(-1, -2));
        StringBuilder examples = new StringBuilder();
        for (String example : command.examples())
            if (!example.isEmpty())
                examples.append(examples.length() == 0 ? "" : "  ·  ").append('“').append(example).append('”');
        // A command with no words of its own: what to do instead of examples.
        if (examples.length() == 0) examples.append("Add your own phrase, then choose an app shortcut or activity");
        item.addView(PodUi.readingText(this, examples.toString(), 12.5f, PodUi.SECONDARY), params(2));
        if ("gemini_screen".equals(command.id()) || "grok_screen".equals(command.id()))
            item.addView(AssistantPicker.screenShareWarning(this, 12.5f), params(4));
        List<String> tags = new ArrayList<>();
        if (tab == 0 && command.podScreen()) tags.add("Pod screen");
        if (command.where() == VoiceCommands.Where.MULTI) tags.add("Multi-window");
        if (command.where() == VoiceCommands.Where.NO_DISPLAY) tags.add("Without an external display");
        if (command.asks()) tags.add("Asks first");
        if (!tags.isEmpty()) {
            TextView tagLine = PodUi.readingText(this, String.join("  ·  ", tags), 12, PodUi.TEXT);
            item.addView(tagLine, params(4));
        }
        if (command.id().equals("cancel") || command.id().equals("help")) return item;
        for (VoiceCommands.Own phrase : own) {
            if (!phrase.command().equals(command.id())) continue;
            String target = VoiceCommands.targetName(command, phrase.target(), names);
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setTag("voice-own:" + phrase.phrase());
            String label = "“" + phrase.phrase() + "”" + (target == null ? "  ·  no longer installed"
                    : target.isEmpty() ? "" : "  →  " + VoiceCommands.title(command, target));
            TextView words = PodUi.readingText(this, label, 13, target == null ? PodUi.WARNING : PodUi.TEXT);
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView remove = PodUi.readingText(this, "Remove", 12.5f, PodUi.ERROR);
            remove.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
            remove.setGravity(Gravity.CENTER);
            remove.setClickable(true);
            remove.setFocusable(true);
            remove.setContentDescription("Remove the phrase " + phrase.phrase());
            PodUi.linkHover(remove);
            remove.setOnClickListener(v -> removePhrase(phrase));
            line.addView(remove, new LinearLayout.LayoutParams(-2, dp(36)));
            item.addView(line, params(4));
        }
        item.addView(link("+ Add a phrase", "voice-add:" + command.id(), () -> addPhrase(command)),
                new LinearLayout.LayoutParams(-2, dp(36)));
        return item;
    }

    // ---- own phrases -------------------------------------------------------------------------------------------
    private void addPhrase(VoiceCommands.Command command) {
        VoiceCommands.Names names = VoiceCommandSession.names(this);
        switch (command.slot()) {
            case NONE -> askPhrase(command, "", command.title());
            case PERCENT, DURATION -> askNumber(command);
            case WINDOW_VALUE -> askWindowValue(command);
            case CHANNEL -> askChannel(command);
            case TARGET -> LaunchTargetPicker.show(this, "Choose a shortcut or activity", "", chosen -> {
                if (chosen == null || chosen.length() > VoiceCommandSettings.MAX_LAUNCH_TARGET_LENGTH
                        || !LaunchTarget.validStored(chosen) || chosen.isEmpty()) {
                    Toast.makeText(this, "That one can't be used for a phrase · Choose another", Toast.LENGTH_SHORT).show();
                    return;
                }
                String name = VoiceCommandSession.targetLabel(getPackageManager(), LaunchTarget.parse(chosen));
                askPhrase(command, chosen, VoiceCommands.title(command, name == null ? "it" : name));
            });
            default -> {
                // Apps sharing a name are listed one by one, so a phrase can point at the one you mean.
                Map<String, String> choices = new LinkedHashMap<>();
                for (Map.Entry<String, String> entry : names.of(command.slot()).entrySet()) {
                    String[] ids = entry.getValue().split("\\|");
                    if (ids.length == 1) choices.put(entry.getKey(), ids[0]);
                    else for (String id : ids) choices.put(entry.getKey() + " (" + id + ")", id);
                }
                if (choices.isEmpty()) {
                    Toast.makeText(this, "Nothing to choose yet", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] labels = choices.keySet().toArray(new String[0]);
                ToolkitDialog.builder(this).setTitle(command.title() + ": which one?")
                        .setItems(labels, (dialog, which) -> askPhrase(command, choices.get(labels[which]),
                                VoiceCommands.title(command, labels[which])))
                        .setNegativeButton("Cancel", null).show();
            }
        }
    }

    private void askWindowValue(VoiceCommands.Command command) {
        VoiceWindow op=VoiceWindow.from(command.id());
        boolean absolute=op==VoiceWindow.DISTANCE;
        String hint=absolute?"Distance, 1.3 to 9.0":"Steps, 1 to 999";
        EditText number=field(hint);
        number.setInputType(InputType.TYPE_CLASS_NUMBER|(absolute?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        ToolkitDialog.builder(this).setTitle(command.title()).setView(wrap(number))
                .setPositiveButton("Next",(dialog,which)->{
                    int value=op.parseAmount(number.getText().toString().trim().replace(',','.'));
                    if(value<0){Toast.makeText(this,hint,Toast.LENGTH_SHORT).show();return;}
                    String target=absolute?VoiceWindow.decimal(value):Integer.toString(value);
                    askPhrase(command,target,op.label(target));
                }).setNegativeButton("Cancel",null).show();
    }

    private void askNumber(VoiceCommands.Command command) {
        boolean minutes = command.slot() == VoiceCommands.Slot.DURATION;
        EditText number = field(minutes ? "Minutes" : "Percent, 0 to 100");
        number.setInputType(InputType.TYPE_CLASS_NUMBER);
        ToolkitDialog.builder(this).setTitle(command.title()).setView(wrap(number))
                .setPositiveButton("Next", (dialog, which) -> {
                    int value;
                    try { value = Integer.parseInt(number.getText().toString().trim()); }
                    catch (RuntimeException invalid) { value = -1; }
                    if (minutes ? value < 1 || value > 24 * 60 : value < 0 || value > 100) {
                        Toast.makeText(this, minutes ? "1 to 1440 minutes" : "0 to 100", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String target = Integer.toString(minutes ? value * 60 : value);
                    askPhrase(command, target, VoiceCommands.title(command,
                            minutes ? VoiceCommands.durationText(value * 60) : target));
                }).setNegativeButton("Cancel", null).show();
    }

    /** A channel for the phrase, typed as on the TV Remote's keypad: 7, 11-1 or 11.1. */
    private void askChannel(VoiceCommands.Command command) {
        EditText number = field("Channel, like 7 or 11-1");
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        ToolkitDialog.builder(this).setTitle(command.title()).setView(wrap(number))
                .setPositiveButton("Next", (dialog, which) -> {
                    String channel = VoiceText.channel(number.getText().toString());
                    if (!VoiceText.validChannel(channel)) {
                        Toast.makeText(this, "A channel number, like 7, 11-1 or 11.1", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    askPhrase(command, channel, VoiceCommands.title(command, channel));
                }).setNegativeButton("Cancel", null).show();
    }

    private void askPhrase(VoiceCommands.Command command, String target, String what) {
        EditText words = field("What you'll say");
        ToolkitDialog.builder(this).setTitle("Say this for “" + what + "”")
                .setView(wrap(words))
                .setPositiveButton("Add", (dialog, which) -> savePhrase(command, target, words.getText().toString()))
                .setNegativeButton("Cancel", null).show();
    }

    private void savePhrase(VoiceCommands.Command command, String target, String phrase) {
        String trimmed = phrase.trim();
        VoiceCommands.Own added = new VoiceCommands.Own(trimmed, command.id(), target);
        if (!VoiceCommandSettings.valid(added)) {
            Toast.makeText(this, "Use a few words, up to " + VoiceCommandSettings.MAX_PHRASE_LENGTH + " letters",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        List<VoiceCommands.Own> own = new ArrayList<>(VoiceCommandSettings.ownPhrases(this));
        String said = VoiceText.sorted(VoiceCommands.heard(trimmed));
        for (VoiceCommands.Own existing : own) {
            if (VoiceText.sorted(VoiceCommands.heard(existing.phrase())).equals(said)) {
                Toast.makeText(this, "You already use “" + existing.phrase() + "”", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        // A phrase that already means something else exactly ("close Mail" for closing Gallery) is refused, on the
        // glasses (multi- and single-window) and on the Pod's screen, since what a phrase means can differ there.
        VoiceCommands.Names names = VoiceCommandSession.names(this);
        for (VoiceCommands.State state : List.of(new VoiceCommands.State(true, false, true, true),
                new VoiceCommands.State(true, true, true, true), new VoiceCommands.State(false, false, true, true))) {
            VoiceCommands.Match builtIn = VoiceCommands.matchOne(trimmed, names, List.of(), state);
            if (builtIn != null && builtIn.exact()
                    && !(builtIn.command().id().equals(command.id()) && builtIn.target().equals(target))) {
                Toast.makeText(this, "That already means “" + builtIn.title() + "”", Toast.LENGTH_LONG).show();
                return;
            }
        }
        if (own.size() >= VoiceCommandSettings.MAX_PHRASES) {
            Toast.makeText(this, "Up to " + VoiceCommandSettings.MAX_PHRASES + " phrases", Toast.LENGTH_SHORT).show();
            return;
        }
        own.add(added);
        VoiceCommandSettings.setOwnPhrases(this, own);
        renderGroups();
    }

    private void removePhrase(VoiceCommands.Own phrase) {
        List<VoiceCommands.Own> own = new ArrayList<>(VoiceCommandSettings.ownPhrases(this));
        own.remove(phrase);
        VoiceCommandSettings.setOwnPhrases(this, own);
        renderGroups();
    }

    // ---- test ----------------------------------------------------------------------------------------------------
    /**
     * Say or type a command and see what it would do; nothing runs. Listening starts right away when Toolkit may use
     * the microphone (with the chosen Offline or Online recognition); otherwise one tap allows it, through Shizuku or
     * Root when connected, else Android's own prompt.
     */
    private void showTest() {
        stopTest();
        if (testDialog != null) testDialog.dismiss();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));
        VoiceTestMic mic = new VoiceTestMic(this);
        mic.setTag("voice-test-mic");
        box.addView(mic, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView status = centred(PodUi.readingText(this, "", 14, PodUi.SECONDARY));
        status.setTag("voice-test-status");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(status, params(6));
        TextView heard = centred(PodUi.readingText(this, "", 16, PodUi.TEXT));
        heard.setTag("voice-test-heard");
        heard.setVisibility(View.GONE);
        box.addView(heard, params(6));
        Button allow = PodUi.pageButton(this, "Allow microphone", true);
        allow.setTag("voice-test-allow");
        allow.setVisibility(View.GONE);
        box.addView(allow, new LinearLayout.LayoutParams(-2, dp(44)));
        TextView answer = centred(PodUi.readingText(this, NEUTRAL_ANSWER, 13, PodUi.SECONDARY));
        answer.setTag("voice-test-answer");
        box.addView(answer, params(8));
        View divider = new View(this);
        divider.setBackgroundColor(PodUi.BORDER);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        line.topMargin = dp(14);
        box.addView(divider, line);
        TextView typeLabel = PodUi.readingText(this, "Or type it", 12.5f, PodUi.SECONDARY);
        box.addView(typeLabel, new LinearLayout.LayoutParams(-1, -2) {{ topMargin = dp(10); }});
        EditText words = field("Type what you'd say");
        words.setTag("voice-test-words");
        box.addView(words, new LinearLayout.LayoutParams(-1, dp(44)) {{ topMargin = dp(6); }});
        TestUi ui = new TestUi(mic, status, heard, allow, answer);
        words.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String text = s == null ? "" : s.toString();
                listenWanted++;  // Any edit: a microphone grant still on its way doesn't start listening
                grantFor = null;
                startOnResume = false;
                if (text.isBlank()) { neutral(ui); return; }
                stopTest();  // Typing instead of speaking
                heard.setVisibility(View.GONE);
                status(ui, micAllowed() ? "Tap the microphone to speak instead" : "", PodUi.SECONDARY);
                showResult(ui, List.of(text));
            }
            @Override public void afterTextChanged(Editable value) { }
        });
        mic.setOnClickListener(v -> {
            if (tester != null) {  // Stop now and see what was heard (stopping early drops it, so use the words so far)
                if (testWords.any()) testHeard(ui, testWords.all()); else tester.stopListening();
                return;
            }
            if (micAllowed()) startTest(ui); else allowMicrophone(ui);
        });
        allow.setOnClickListener(v -> allowMicrophone(ui));
        testUi = ui;
        testDialog = ToolkitDialog.builder(this).setTitle("Test a command").setView(box)
                .setPositiveButton("Done", null).create();
        testDialog.setOnDismissListener(d -> {
            if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(true);
            grantFor = null;
            startOnResume = false;
            stopTest();
            grantTicket++;
            grantBusy = false;
            testDialog = null;
            testUi = null;
        });
        // The microphone is the first choice: the keyboard doesn't open by itself.
        if (testDialog.getWindow() != null)
            testDialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        // What was heard stays out of the Recents thumbnail while the test is open.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        testDialog.show();
        mic.requestFocus();
        if (micAllowed()) startTest(ui); else showAllow(ui, false);
    }

    private boolean micAllowed() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    /** Microphone not allowed yet: one tap allows it (Shizuku or Root when connected, else Android's prompt). */
    private void showAllow(TestUi ui, boolean androidOnly) {
        ui.mic().setListening(false);
        PrivilegeBridge bridge = PrivilegeBridge.get(this);
        String helper = AppPreferences.getPrivilegeMode(this) == AppPreferences.PrivilegeMode.ROOT ? "Root" : "Shizuku";
        ui.allow().setText(!androidOnly && bridge.isConnected() ? "Allow with " + helper : "Allow microphone");
        ui.allow().setEnabled(true);
        ui.allow().setVisibility(View.VISIBLE);
        status(ui, "Voice tests need the microphone. Typing works without it.", PodUi.SECONDARY);
    }

    private void allowMicrophone(TestUi ui) {
        if (grantBusy || micAllowed()) { if (micAllowed()) startTest(ui); return; }
        PrivilegeBridge bridge = PrivilegeBridge.get(this);
        if (!bridge.isConnected() || ui.allow().getText().toString().equals("Allow microphone")) {
            grantFor = ui;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE_REQUEST);
            return;
        }
        grantBusy = true;
        int ticket = ++grantTicket, wanted = listenWanted;
        ui.allow().setEnabled(false);
        status(ui, "Allowing the microphone…", PodUi.SECONDARY);
        Runnable timeout = () -> {
            if (ticket != grantTicket || !grantBusy) return;
            grantBusy = false;
            grantTicket++;
            if (testUi == ui) { showAllow(ui, true); status(ui, "Couldn't confirm it: use Android's prompt instead", PodUi.WARNING); }
        };
        main.postDelayed(timeout, 15_000L);
        bridge.setToolkitRuntimePermission(Manifest.permission.RECORD_AUDIO, true, accepted -> {
            if (ticket != grantTicket) return;
            main.removeCallbacks(timeout);
            grantBusy = false;
            if (testUi != ui || isFinishing() || isDestroyed()) return;
            // The helper's answer isn't the permission itself: check what Android now says.
            if (!micAllowed()) { showAllow(ui, true); status(ui, "Couldn't allow it: use Android's prompt instead", PodUi.WARNING); }
            else if (resumed && wanted == listenWanted) startTest(ui);
            else {  // Typed meanwhile, or the page left the front: allowed, but don't listen unasked
                ui.allow().setVisibility(View.GONE);
                status(ui, "Microphone allowed · Tap it to speak", PodUi.SECONDARY);
            }
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != MICROPHONE_REQUEST || testUi == null) return;
        if (!micAllowed()) { status(testUi, "Microphone not allowed. Typing still works.", PodUi.WARNING); return; }
        if (grantFor != testUi) return;  // Another test, or typed meanwhile
        if (resumed) { grantFor = null; startTest(testUi); } else startOnResume = true;
    }

    /** Listens once with the chosen recognition (the same request as a press); the result shows what would happen. */
    private void startTest(TestUi ui) {
        stopTest();
        testWords.clear();
        ui.allow().setVisibility(View.GONE);
        ui.heard().setVisibility(View.GONE);
        neutral(ui);
        if (VoiceCommandSession.listening) {
            status(ui, "A voice command is listening · Try again after it", PodUi.WARNING);
            return;
        }
        boolean online = VoiceCommandSettings.online(this);
        if (!online && !VoiceCommandSession.offlineAvailable(this)) {
            status(ui, "This Pod can't recognize speech offline: choose Online above", PodUi.WARNING);
            return;
        }
        if (online && !SpeechRecognizer.isRecognitionAvailable(this)) {
            status(ui, "No speech recognition service is turned on", PodUi.WARNING);
            return;
        }
        if (testing != null && testing.get() != this) stopTests();  // Another window's test gives the microphone back
        int ticket = ++testTicket;
        SpeechRecognizer recognizer;
        try {
            recognizer = VoiceCommandSession.createRecognizer(this, online);
        } catch (RuntimeException unavailable) {
            status(ui, "Speech recognition unavailable · Try again", PodUi.WARNING);
            return;
        }
        tester = recognizer;
        testing = new java.lang.ref.WeakReference<>(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {
                if (ticket != testTicket) return;
                ui.mic().setListening(true);
                status(ui, "Listening… say a command", PodUi.ACTIVE);
                VoiceCues.play(VoiceCommandsActivity.this, VoiceCues.LISTEN);
            }
            // As a press: a new stretch of speech starts a new part of the command (see HeardWords).
            @Override public void onBeginningOfSpeech() {
                if (ticket != testTicket) return;
                testWords.nextPart();
                testSettleAfter(ui, ticket, HeardWords.SPEECH_START_SETTLE_MS);
            }
            @Override public void onRmsChanged(float rmsdB) { if (ticket == testTicket) ui.mic().setLevel(rmsdB); }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() { if (ticket == testTicket) testSettleAfter(ui, ticket, HeardWords.SETTLE_MS); }
            @Override public void onPartialResults(Bundle partial) {
                if (ticket == testTicket) testPartial(ui, ticket, partial, false);
            }
            @Override public void onSegmentResults(Bundle segment) {
                if (ticket == testTicket) testPartial(ui, ticket, segment, true);
            }
            @Override public void onEndOfSegmentedSession() {
                if (ticket != testTicket) return;
                if (testWords.any()) { testHeard(ui, testWords.all()); return; }
                stopTest();
                status(ui, "Didn't hear a command · Tap the microphone to try again", PodUi.WARNING);
            }
            @Override public void onResults(Bundle results) {
                if (ticket != testTicket) return;
                List<String> said = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                testWords.result(said);  // The current part's final guesses, after the parts said before it
                if (testWords.any()) { testHeard(ui, testWords.all()); return; }
                stopTest();
                status(ui, "Didn't hear a command · Tap the microphone to try again", PodUi.WARNING);
            }
            @Override public void onError(int error) {
                if (ticket != testTicket) return;
                if (HeardWords.useAfter(error) && testWords.any()) { testHeard(ui, testWords.all()); return; }
                stopTest();
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { showAllow(ui, false); return; }
                status(ui, testError(error, online), PodUi.WARNING);
            }
            @Override public void onEvent(int eventType, Bundle params) { }
        });
        status(ui, "Starting the microphone…", PodUi.SECONDARY);
        try {
            recognizer.startListening(VoiceCommandSession.recognizerIntent(this, online, true));
        } catch (RuntimeException failed) {
            stopTest();
            status(ui, "Couldn't start listening · Try again", PodUi.WARNING);
            return;
        }
        // A test listens about as long as a press does; a recognizer that never answers is let go after that.
        main.postDelayed(() -> {
            if (ticket != testTicket || tester == null) return;
            if (testWords.any()) testHeard(ui, testWords.all()); else tester.stopListening();  // Stopping can drop the words
        }, 9_000L);
        main.postDelayed(() -> {
            if (ticket != testTicket || tester == null) return;
            if (testWords.any()) { testHeard(ui, testWords.all()); return; }
            stopTest();
            status(ui, "Didn't hear a command · Tap the microphone to try again", PodUi.WARNING);
        }, 13_000L);
    }

    /** New words for the current part (a partial result) or a finished part (a segment); shows what's heard so far. */
    private void testPartial(TestUi ui, int ticket, Bundle bundle, boolean segment) {
        List<String> text = bundle == null ? null : bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (!segment && (text == null || text.isEmpty())) return;  // A segment with no words still ends its part
        boolean blankEnd = segment && HeardWords.blank(text);
        boolean changed = segment ? testWords.segment(text) : testWords.update(text);
        String best = testWords.words();
        if (!best.isEmpty()) {
            String quoted = "“" + best + "”";
            ui.heard().setText(quoted);
            ui.heard().setVisibility(View.VISIBLE);
        }
        if (blankEnd) {  // As a press: a part with no words gives back its wait once no newer stretch is open
            if (!testWords.stretchOpen() && testLastWordsAt >= 0)
                testSettleAtTime(ui, ticket, testLastWordsAt + HeardWords.SETTLE_MS);
        } else if (changed) {  // New words: a pause after them completes it (a late correction keeps a new stretch's wait)
            testLastWordsAt = android.os.SystemClock.uptimeMillis();
            if (segment && testWords.revisedLast()) testSettleNoSooner(ui, ticket, HeardWords.SETTLE_MS);
            else testSettleAfter(ui, ticket, HeardWords.SETTLE_MS);
        }
    }

    /** The pause wait starts again (only once some words were heard). */
    private void testSettleAfter(TestUi ui, int ticket, long delay) {
        testSettleAtTime(ui, ticket, android.os.SystemClock.uptimeMillis() + delay);
    }

    /** The pause wait ends at {@code at} (now at the earliest), never more than 3 s after the last new words (as a press). */
    private void testSettleAtTime(TestUi ui, int ticket, long at) {
        if (!testWords.any()) return;
        if (testSettle != null) main.removeCallbacks(testSettle);
        testSettle = () -> { if (ticket == testTicket && testWords.any()) testHeard(ui, testWords.all()); };
        testSettleAt = Math.max(android.os.SystemClock.uptimeMillis(), HeardWords.settleTime(at, testLastWordsAt));
        main.postAtTime(testSettle, testSettleAt);
    }

    /** As testSettleAfter, but a later pending wait (a new stretch of speech) stays. */
    private void testSettleNoSooner(TestUi ui, int ticket, long delay) {
        if (testSettle != null && main.hasCallbacks(testSettle)
                && android.os.SystemClock.uptimeMillis() + delay < testSettleAt) return;
        testSettleAfter(ui, ticket, delay);
    }

    /** What was heard, and what it would do; listening stops (the recognizer's own late answer is ignored). */
    private void testHeard(TestUi ui, List<String> said) {
        List<String> others = testWords.others();  // Before stopping (that clears the words)
        stopTest();
        String shown = said.get(0).trim();
        for (String guess : said) if (shown.isEmpty()) shown = guess.trim();  // A blank best guess: the next one
        String quoted = "“" + shown + "”";
        ui.heard().setText(quoted);
        ui.heard().setVisibility(View.VISIBLE);
        status(ui, "Heard · tap the microphone to try again", PodUi.SECONDARY);
        showResult(ui, said, others);
    }

    /** What a recognition error means for the test. */
    private static String testError(int error, boolean online) {
        // 12 and 13: language not supported or not downloaded (named only from Android 12).
        if (error == 12 || error == 13) return "English isn't downloaded · Download it above, or choose Online";
        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            return "Didn't hear a command · Tap the microphone to try again";
        if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                || error == SpeechRecognizer.ERROR_SERVER)
            return online ? "No internet · Connect Wi-Fi, or choose Offline above"
                    : "English isn't ready offline · Download it above, or choose Online";
        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) return "Speech recognition is busy · Try again";
        return "Speech recognition stopped · Tap the microphone to try again";
    }

    /** A press started listening: a test on this page stops (there's one microphone). */
    static void stopTests() {
        VoiceCommandsActivity page = testing == null ? null : testing.get();
        if (page == null || page.tester == null) return;
        page.stopTest();
        if (page.testUi != null) page.status(page.testUi, "Stopped: a voice command is listening", PodUi.WARNING);
    }

    private void neutral(TestUi ui) {
        ui.answer().setText(NEUTRAL_ANSWER);
        ui.answer().setTextColor(PodUi.SECONDARY);
    }

    /** Stops listening (nothing heard after this counts) and gives the microphone back. */
    private void stopTest() {
        testTicket++;
        if (testSettle != null) { main.removeCallbacks(testSettle); testSettle = null; }
        testWords.clear();  // Not kept after the test stops
        testLastWordsAt = -1L;
        SpeechRecognizer current = tester;
        tester = null;
        if (testUi != null) testUi.mic().setListening(false);
        if (testing != null && testing.get() == this) testing = null;
        if (current == null) return;
        try { current.cancel(); } catch (RuntimeException ignored) { }
        try { current.destroy(); } catch (RuntimeException ignored) { }
    }

    private void status(TestUi ui, String text, int color) {
        ui.status().setText(text);
        ui.status().setTextColor(color);
        ui.status().setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showResult(TestUi ui, List<String> said) {
        showResult(ui, said, List.of());
    }

    /** {@code others}: guesses checked on their own for "cancel" (see HeardWords.others). */
    private void showResult(TestUi ui, List<String> said, List<String> others) {
        String[] result = testResult(said, others);
        ui.answer().setText(result[0]);
        ui.answer().setTextColor(result[1].equals("ok") ? PodUi.SUCCESS : result[1].equals("ask") ? PodUi.TEXT
                : PodUi.WARNING);
    }

    private TextView centred(TextView view) {
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        return view;
    }

    private boolean utilitiesShown() {
        for (int id : AppPreferences.getEnabledWidgetPageIds(this))
            if (id == AppPreferences.WidgetPage.SENSORS.id) return true;
        return false;
    }

    /** What a typed command would do now: the answer, and "ok", "ask" or "no". */
    private String[] testResult(String text) {
        return testResult(text == null || text.isBlank() ? List.of() : List.of(text), List.of());
    }

    /** What a command (the recognizer's guesses, most likely first) would do now; "cancel" in {@code others} wins. */
    private String[] testResult(List<String> said, List<String> others) {
        if (said.isEmpty()) return new String[]{NEUTRAL_ANSWER, "no"};
        boolean display = ExternalDisplayMonitor.isExternalOrMiracastActive(this);
        // As a press would see it: installed assistant apps and the last-used TV too.
        VoiceCommands.State state = VoiceCommandSession.state(this, display, false);
        VoiceCommands.Names names = VoiceCommandSession.names(this);
        List<VoiceCommands.Own> own = VoiceCommandSettings.ownPhrases(this);
        // As a press: "cancel" heard on its own wins over anything but an exact command of the joined words.
        VoiceCommands.Match match = VoiceCommands.match(said, others, names, own, state);
        if (match == null) return new String[]{"Not a command. Try “what can I say”.", "no"};
        String why = VoiceCommands.unavailable(match.command(), state);
        if (why == null && match.command().id().startsWith("tool_") && !utilitiesShown())
            why = "Utilities is hidden · Show it in Customize Widget Deck";  // As a press says
        if (why == null) why = VoiceCommands.ambiguous(match);
        if (why != null) return new String[]{match.title() + ": " + why, "no"};
        if (!match.exact()) return new String[]{"Would ask: Did you mean “" + match.title() + "”?", "ask"};
        boolean asks = match.command().asks()
                && (!match.command().id().equals("close_app") || VoiceCommandSettings.askBeforeClosing(this));
        return asks ? new String[]{"Would ask first: " + match.title() + "?", "ask"}
                : new String[]{"Would run: " + match.title() + (match.own() ? " (your phrase)" : ""), "ok"};
    }

    // ---- small parts ------------------------------------------------------------------------------------------
    private EditText field(String hint) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setHintTextColor(PodUi.SECONDARY);
        field.setTextColor(PodUi.TEXT);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15f * PodUi.scale(this));
        field.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 12, this));
        field.setPadding(dp(14), 0, dp(14), 0);
        field.setMinHeight(dp(46));
        return field;
    }

    private LinearLayout wrap(View view) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        box.addView(view, new LinearLayout.LayoutParams(-1, dp(46)));
        return box;
    }

    private CheckBox check(String label, boolean checked, String tag, java.util.function.Consumer<Boolean> changed) {
        CheckBox box = new CheckBox(this);
        box.setTag(tag);
        box.setText(label);
        box.setChecked(checked);
        box.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13.5f * PodUi.scale(this));
        box.setTextColor(PodUi.TEXT);
        box.setMinHeight(dp(40));
        PodUi.hoverSelf(box);
        box.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{PodUi.ACTIVE, PodUi.SECONDARY}));
        box.setOnCheckedChangeListener((view, on) -> changed.accept(on));
        return box;
    }

    private TextView heading(String text) {
        TextView view = PodUi.readingText(this, text, 15, PodUi.TEXT);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setAccessibilityHeading(true);
        return view;
    }

    private TextView link(String text, String tag, Runnable action) {
        TextView view = PodUi.readingText(this, text, 13, PodUi.CYAN);
        view.setTag(tag);
        view.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setClickable(true);
        view.setFocusable(true);
        PodUi.linkHover(view);
        view.setDefaultFocusHighlightEnabled(false);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private LinearLayout.LayoutParams params(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(this, value); }
}
