package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import java.util.function.IntConsumer;

/**
 * Presentation-only action picker. The existing Activity owns all mapping changes. The Pod-only
 * picker reports a row immediately; the external picker stages choices in the open popup and
 * reports them once, on Done.
 */
final class ShortcutActionMenu {
    private static final String DEFAULT_SUFFIX = "  ·  Default";
    private static final int FOCUS = Color.rgb(120, 176, 255);
    private static final int CHOICE_TEXT = Color.rgb(220, 225, 233);
    private static final int GROUP_DIVIDER = Color.rgb(52, 52, 57);
    private static final int MAX_WIDTH_DP = 440;
    private static final int WINDOW_MARGIN_DP = 16;

    private ShortcutActionMenu() { }

    /** Receives a choice with the window mode it was made in (ExternalModeTabs.MODE_*). */
    interface ModeSelection { void onSelected(int mode, int which); }

    /** Lets the owner finish a dependent choice before staging this external row. */
    interface ExternalRowRequest { void onRequested(int mode, int which, Runnable stage); }

    /**
     * Receives the staged state of the external picker when Done is tapped. The indices are
     * picker UI state only: they index the ModeList label arrays, are -1 when that mode had no
     * current choice and none was staged, and are not saved preferences. The receiver must
     * validate them and own all persistence and follow-up pickers. lastMode is the tab that was
     * visible (ExternalModeTabs.MODE_*). Cancel, Back, outside taps and lifecycle dismissal
     * never call this.
     */
    interface ExternalDone {
        void onDone(int singleIndex, int multiIndex, boolean singleTouched,
                boolean multiTouched, int lastMode);
    }

    /** In a choice's detail, what follows this is drawn amber (a caution after the grey description). */
    static final String WARNING_LINE = "\n​";

    /** Starts an amber line that says what a choice needs; drawn bold. */
    static final String REQUIRES = "Requires: ";

    /** Labels and checked index for one window mode; checked is -1 when none is current. */
    static final class ModeList {
        final String[] labels;
        final int checked;
        final int exclusiveCount;
        final int mode;
        /** Optional per-label SECTION_* values (null = legacy layout); caller owns ordering. */
        final int[] sections;
        /** Optional per-label always-visible secondary line; null/blank entries are ignored. */
        final String[] details;
        private String[] destinations;
        private int voiceIndex = -1;
        private int[] positionIndices;

        boolean position(int index) {
            if (positionIndices != null) for (int i : positionIndices) if (i == index) return true;
            return false;
        }

        /** Only actions with a real second step get a chevron and a named accessibility action. */
        ModeList withDestinations(java.util.List<AppPreferences.ShortcutAction> actions) {
            // Keep all three original action codes in the model, including for older backups.
            int[] order = WindowPositionRules.ORDER;
            int[] indices = new int[order.length];
            java.util.Arrays.fill(indices, -1);
            for (int i = 0; i < actions.size(); i++) {
                int rule = WindowPositionRules.ruleForAction(actions.get(i).code);
                for (int k = 0; k < order.length; k++) if (order[k] == rule) indices[k] = i;
            }
            positionIndices = indices;
            for (int i : indices) if (i < 0 || sectionAt(i) != SECTION_MULTI) positionIndices = null;
            voiceIndex = actions.indexOf(AppPreferences.ShortcutAction.VOICE_COMMANDS);
            destinations = new String[labels.length];
            for (int i = 0; i < labels.length; i++) {
                destinations[i] = switch (actions.get(i)) {
                    case LAUNCH_APP -> "Choose what to open";
                    case SYSTEM_ASSISTANT -> "Choose an assistant";
                    case RUN_AUTOMATION -> "Choose an automation";
                    case SEND_IR -> RemoteShortcut.CHOOSE;
                    default -> null;
                };
            }
            return this;
        }

        String destinationAt(int index) {
            return destinations == null ? null : destinations[index];
        }

        ModeList(String[] labels, int checked) {
            this(labels, checked, 0, ExternalShortcutPolicy.UNKNOWN);
        }

        ModeList(String[] labels, int checked, int exclusiveCount, int mode) {
            this.labels = labels == null ? new String[0] : labels;
            this.checked = checked;
            this.exclusiveCount = Math.max(0, Math.min(exclusiveCount, this.labels.length));
            this.mode = mode;
            this.sections = null;
            this.details = null;
        }

        ModeList(String[] labels, int checked, int[] sections, String[] details, int mode) {
            this.labels = labels == null ? new String[0] : labels;
            this.checked = checked;
            this.exclusiveCount = 0;
            this.mode = mode;
            this.sections = sections == null ? new int[0] : sections;
            this.details = details;
        }

        int sectionAt(int index) {
            if (sections == null) return SECTION_LAUNCH;
            return sections.length == 0 || index < 0 ? SECTION_CONTROLS
                    : sections[Math.min(index, sections.length - 1)];
        }

        String detailAt(int index) {
            if (details == null || index < 0 || index >= details.length) return null;
            String value = details[index];
            return value == null || value.trim().isEmpty() ? null : value;
        }
    }

    static final int SECTION_DEFAULT = 0;
    static final int SECTION_CONTROLS = 1;
    static final int SECTION_MULTI = 2;
    static final int SECTION_LAUNCH = 3;
    static final int SECTION_BLOCK = 4;
    static final int SECTION_3D = 5;

    /** Pod-only picker with section/detail metadata. */
    static AlertDialog show(Activity owner, String title, boolean presenting, ModeList data,
            IntConsumer selected) {
        return display(owner, title, presenting, data, null, 0,
                (mode, which) -> { if (selected != null) selected.accept(which); }, null, null);
    }

    static View content(Context context, String title, boolean presenting, ModeList data,
            IntConsumer selected, Runnable cancel) {
        return build(context, title, presenting, data, null, 0,
                (mode, which) -> { if (selected != null) selected.accept(which); }, null,
                cancel, null);
    }

    /** Pod-only picker (no mode tabs). */
    static AlertDialog show(Activity owner, String title, boolean presenting, String[] labels,
            int checked, IntConsumer selected) {
        return display(owner, title, presenting, new ModeList(labels, checked), null, 0,
                (mode, which) -> { if (selected != null) selected.accept(which); }, null, null);
    }

    /**
     * External-display picker with Single/Multi tabs. Tapping a row only stages that choice
     * (the check mark moves, nothing is saved or closed) and tabs keep both staged choices.
     * Done dismisses, then calls onDone once with both staged indices and the visible mode.
     * Cancel, Back, outside taps and lifecycle dismissal report nothing. The ModeList checked
     * values seed the staged state. initialMode is ExternalModeTabs.MODE_SINGLE or MODE_MULTI.
     */
    static AlertDialog showExternal(Activity owner, String title, int initialMode,
            ModeList single, ModeList multi, ExternalDone onDone) {
        return showExternal(owner, title, initialMode, single, multi, onDone, null);
    }

    static AlertDialog showExternal(Activity owner, String title, int initialMode,
            ModeList single, ModeList multi, ExternalDone onDone,
            ExternalRowRequest rowRequest) {
        return display(owner, title, true, single, multi, initialMode,
                null, onDone, rowRequest);
    }

    private static AlertDialog display(Activity owner, String title, boolean presenting,
            ModeList single, ModeList multi, int initialMode,
            ModeSelection selected, ExternalDone onDone, ExternalRowRequest rowRequest) {
        AlertDialog dialog = new AlertDialog.Builder(owner).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        boolean[] done = new boolean[1];
        dialog.setOnDismissListener(ignored -> done[0] = true);
        dialog.setView(build(owner, title, presenting, single, multi, initialMode,
                (mode, which) -> {
                    if (done[0] || !dialog.isShowing()) return;
                    done[0] = true;
                    // Close first so the Activity may immediately open a follow-up picker.
                    dialog.dismiss();
                    if (selected != null) selected.onSelected(mode, which);
                },
                (singleIndex, multiIndex, singleTouched, multiTouched, lastMode) -> {
                    if (done[0] || !dialog.isShowing()) return;
                    done[0] = true;
                    dialog.dismiss();
                    if (onDone != null) onDone.onDone(singleIndex, multiIndex,
                            singleTouched, multiTouched, lastMode);
                }, dialog::dismiss, rowRequest));
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setTitle(title == null ? "" : title);
            dialog.getWindow().setLayout(dialogWidth(owner, grid(owner, presenting, single)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    /** Group headings over the columns (the Multi-window one was the only heading). */
    static final String HEADING_LAUNCH = "Open and run", HEADING_CONTROLS = "Controls and gestures",
            HEADING_MULTI = "Multi-window only";

    /**
     * The external-display action list in 2 or 3 columns (landscape, widescreen) in a wider card, each
     * group under a heading; portrait, the Pod-screen list and ungrouped lists keep the one-column list.
     */
    static boolean grid(Context context, boolean presenting, ModeList data) {
        return presenting && data != null && data.sections != null && gridColumns(context) >= 2;
    }

    /** The Choose app picker's rule (~300 dp per column) for this window. */
    static int gridColumns(Context context) {
        int available = windowSize(context)[0] - 2 * PodUi.dp(context, WINDOW_MARGIN_DP);
        return ColumnGrid.columnsFor(available - PodUi.dp(context, 76), PodUi.dp(context, ColumnGrid.TILE_DP),
                PodUi.dp(context, ColumnGrid.GAP_DP));
    }

    static View content(Context context, String title, boolean presenting, String[] labels,
            int checked, IntConsumer selected, Runnable cancel) {
        return build(context, title, presenting, new ModeList(labels, checked), null, 0,
                (mode, which) -> { if (selected != null) selected.accept(which); }, null,
                cancel, null);
    }

    static View externalContent(Context context, String title, int initialMode,
            ModeList single, ModeList multi, ExternalDone onDone, Runnable cancel) {
        return build(context, title, true, single, multi, initialMode,
                null, onDone, cancel, null);
    }

    /**
     * A null multi list means a Pod-only picker with no tabs: rows call selected immediately.
     * Otherwise rows only stage, and the Done button calls onDone.
     */
    static AlertDialog showSlots(Activity owner, String title, ShortcutDraft draft, ExternalRowRequest rowRequest) {
        AlertDialog dialog = new AlertDialog.Builder(owner).create();
        if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        boolean[] closed = {false};
        dialog.setOnDismissListener(ignored -> closed[0]=true);
        dialog.setView(build(owner, title, true, draft.rows[1], draft.rows[0], draft.current, null,
                (a,b,c,d,slot) -> {
                    if (closed[0] || !dialog.isShowing()) return;
                    closed[0]=true;
                    dialog.dismiss();
                    draft.commit.accept(slot);
                }, dialog::dismiss, (mode,index,stage) -> rowRequest.onRequested(mode,index,() -> {
                    if (!closed[0] && dialog.isShowing()) stage.run();
                }), draft));
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow()!=null) {
            dialog.getWindow().setTitle(title);
            dialog.getWindow().setLayout(dialogWidth(owner,grid(owner,true,draft.rows[1])),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    private static View build(Context context, String title, boolean presenting,
            ModeList single, ModeList multi, int initialMode, ModeSelection selected,
            ExternalDone onDone, Runnable cancel, ExternalRowRequest rowRequest) {
        return build(context,title,presenting,single,multi,initialMode,selected,onDone,cancel,rowRequest,null);
    }

    private static View build(Context context, String title, boolean presenting,
            ModeList single, ModeList multi, int initialMode, ModeSelection selected,
            ExternalDone onDone, Runnable cancel, ExternalRowRequest rowRequest, ShortcutDraft draft) {
        boolean tabbed = multi != null;
        // Staged picker state, indexed by mode; not saved preferences.
        ModeList[] lists = draft == null ? new ModeList[]{multi,single} : draft.rows;
        int[] staged = draft == null ? new int[2] : draft.indices;
        boolean[] touched = draft == null ? new boolean[2] : draft.touched;
        for (int i=0;i<lists.length;i++) if (lists[i]!=null) staged[i]=lists[i].checked;
        if (draft != null) {
            draft.sync();
            draft.rememberAssignments();
        }
        TextView[] unsaved = new TextView[1];
        int[] positions = new int[lists.length];
        boolean grid = grid(context, presenting, single);
        Card card = new Card(context, grid);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(PodUi.dp(context, 14), PodUi.dp(context, 18),
                PodUi.dp(context, 14), PodUi.dp(context, 12));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL, PodUi.PAGE_CARD_BORDER, 20, context));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(PodUi.dp(context, 6), 0, PodUi.dp(context, 6), 0);
        TextView heading = PodUi.readingText(context, title == null ? "" : title, 19f,
                PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ViewCompat.setAccessibilityHeading(heading, true);
        header.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView scope = PodUi.readingText(context,
                presenting ? "External display / Miracast" : "Pod touchscreen", 12f,
                PodUi.SECONDARY);
        LinearLayout.LayoutParams scopeParams = new LinearLayout.LayoutParams(-1, -2);
        scopeParams.topMargin = PodUi.dp(context, 3);
        header.addView(scope, scopeParams);
        if (draft != null && dialogMaxHeight(context)<PodUi.dp(context,520)) scope.setVisibility(View.GONE);
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));

        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setTag("shortcut-menu-scroll");
        // The rail already indicates focus. Android's additional overlay dims the entire picker.
        if (draft != null) scroll.setDefaultFocusHighlightEnabled(false);
        scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED, PodUi.BORDER, PodUi.BLUE);
        scroll.setTopEdgeDivider(true, 0, 0, Color.rgb(52, 52, 57));
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        int startMode = initialMode == ExternalModeTabs.MODE_SINGLE
                ? ExternalModeTabs.MODE_SINGLE : ExternalModeTabs.MODE_MULTI;
        int[] visibleMode = {draft==null ? startMode : draft.current};
        Runnable[] refresh = new Runnable[1];
        // Stages a row in place (keeps focus and scroll), then refreshes the unsaved cue.
        ModeSelection stage = (mode, which) -> {
            if (draft!=null && mode>=2) draft.linked[mode]=false;
            staged[mode] = which;
            touched[mode] = true;
            if (visibleMode[0] == mode) for (ChoiceRow row : rows(list)) {
                if (row.index == which && !lists[mode].position(which)) row.setLabel(lists[mode].labels[which]);
                row.setChecked(row.index == which);
            }
            if (draft!=null) { refresh[0].run(); return; }
            if (unsaved[0] != null) {
                String modes = touched[0] && touched[1] ? "both modes"
                        : touched[ExternalModeTabs.MODE_SINGLE] ? "Single window" : "Multi window";
                unsaved[0].setText(context.getString(R.string.shortcut_pending_modes, modes));
                unsaved[0].setVisibility(View.VISIBLE);
                if (visibleMode[0] == mode) card.showChoice(lists[mode], which, true);
            }
        };
        ModeSelection request = (mode, which) -> {
            if (rowRequest == null) stage.onSelected(mode, which);
            else rowRequest.onRequested(mode, which, () -> stage.onSelected(mode, which));
        };
        LinearLayout stack = new LinearLayout(context);
        stack.setOrientation(LinearLayout.VERTICAL);
        boolean small = draft!=null && dialogMaxHeight(context)<PodUi.dp(context,520);
        if (draft!=null) {
            ShortcutModeHeader tabs = new ShortcutModeHeader(context, draft.current, next -> {
                if (visibleMode[0]==next) return;
                positions[visibleMode[0]] = card.pendingScroll>=0 ? card.pendingScroll : scroll.getScrollY();
                visibleMode[0]=next;
                populate(context,list,lists[next],staged[next],next&1, (ignored,which)->request.onSelected(next,which),grid);
                card.pendingScroll=positions[next];
                refresh[0].run();
            }, link -> {
                int slot=visibleMode[0];
                if(slot<2 || !draft.copyable(slot-2,slot)) return;
                draft.linked[slot]=link;
                touched[slot]=true;
                refresh[0].run();
            });
            tabs.setTag("shortcut-menu-mode-tabs");
            card.bindChoice(tabs.caption,scroll,list);
            LinearLayout dest=small ? stack : card;
            LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);
            tp.setMargins(PodUi.dp(context,6),PodUi.dp(context,8),PodUi.dp(context,6),0);
            dest.addView(tabs,tp);
            TextView both=PodUi.readingText(context,"",12f,PodUi.CYAN);
            if (draft.draw) {
                both.setTag("shortcut-copy-window");
                both.setGravity(Gravity.CENTER);
                both.setMinHeight(PodUi.dp(context,48));
                both.setFocusable(true);
                both.setBackground(background(context,false));
                both.setOnClickListener(v->{
                    int slot=visibleMode[0], other=slot^1;
                    if(!draft.copyable(slot,other)) return;
                    draft.copy(slot,other);
                    draft.linked[other]=false;
                    touched[other]=true;
                    refresh[0].run();
                });
                int pad = PodUi.dp(context, 8);
                both.setPaddingRelative(pad, 0, pad, 0);
                both.setDefaultFocusHighlightEnabled(false);
                LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(-2, -2);
                copyParams.gravity = Gravity.CENTER_HORIZONTAL;
                card.links.addView(both, copyParams);
            }
            refresh[0]=()->{
                int slot=visibleMode[0];
                draft.sync();
                boolean can=draft.copyable(slot&1,slot|2);
                draft.updateChanges();
                tabs.bind(slot,draft.linked[slot] && can,can);
                int format = slot & 2, window = slot & 1;
                tabs.setStatuses(draft.status(format | 1), draft.status(format),
                        draft.status(window), draft.status(window | 2));
                if(draft.draw){
                    both.setVisibility(draft.copyable(slot,slot^1) ? View.VISIBLE : View.GONE);
                    both.setText(context.getString(R.string.window_action_copy_to, ShortcutSlots.title(slot ^ 1)));
                }
                for(ChoiceRow row:rows(list)) {
                    if (!lists[slot].position(row.index)) row.setLabel(lists[slot].labels[row.index]);
                    row.setChecked(row.index==staged[slot]);
                    if (draft.choices.get(slot).get(row.index) == AppPreferences.ShortcutAction.SEND_IR)
                        row.observeSender(row.checked ? draft.targets[slot] : null);
                }
                card.showChoice(lists[slot],staged[slot],false);
                if(unsaved[0]!=null) {
                    String cue=draft.pending();
                    unsaved[0].setText(cue);
                    unsaved[0].setVisibility(cue.isEmpty()?View.GONE:View.VISIBLE);
                }
            };
            int start=visibleMode[0];
            populate(context,list,lists[start],staged[start],start&1,(ignored,which)->request.onSelected(start,which),grid);
            refresh[0].run();
        } else if (tabbed) {
            ExternalModeTabs tabs = new ExternalModeTabs(context, startMode, mode -> {
                // A second switch can arrive before the first list has been laid out.
                positions[visibleMode[0]] = card.pendingScroll >= 0 ? card.pendingScroll : scroll.getScrollY();
                visibleMode[0] = mode;
                populate(context, list, lists[mode], staged[mode], mode, request, grid);
                card.pendingScroll = positions[mode];
                card.showChoice(lists[mode], staged[mode], touched[mode]);
            }, "");
            card.bindChoice(tabs.caption, scroll, list);
            card.showChoice(lists[startMode], staged[startMode], false);
            tabs.setTag("shortcut-menu-mode-tabs");
            LinearLayout.LayoutParams tabsParams = new LinearLayout.LayoutParams(-1, -2);
            tabsParams.topMargin = PodUi.dp(context, 12);
            tabsParams.setMarginStart(PodUi.dp(context, 6));
            tabsParams.setMarginEnd(PodUi.dp(context, 6));
            card.addView(tabs, tabsParams);
            populate(context, list, lists[startMode], staged[startMode], startMode, request, grid);
        } else {
            populate(context, list, single, single.checked, ExternalModeTabs.MODE_MULTI,
                    selected, grid);
        }
        if(small) {
            stack.addView(list,new LinearLayout.LayoutParams(-1,-2));
        }
        scroll.addView(small?stack:list, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = PodUi.dp(context, tabbed ? 0 : 12);
        card.addView(scroll, scrollParams);

        if (tabbed) {
            TextView cue = PodUi.readingText(context,
                    "", 12f, PodUi.SECONDARY);
            cue.setGravity(Gravity.CENTER);
            cue.setTag("shortcut-menu-unsaved");
            cue.setVisibility(View.GONE);
            cue.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            unsaved[0] = cue;
            LinearLayout.LayoutParams cueParams = new LinearLayout.LayoutParams(-1, -2);
            cueParams.topMargin = PodUi.dp(context, 8);
            cueParams.setMarginStart(PodUi.dp(context, 6));
            cueParams.setMarginEnd(PodUi.dp(context, 6));
            card.addView(cue, cueParams);
        }

        View divider = new View(context);
        divider.setTag("shortcut-menu-divider");
        divider.setBackgroundColor(Color.rgb(52, 52, 57));
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, PodUi.dp(context, 1));
        dividerParams.topMargin = PodUi.dp(context, 10);
        dividerParams.setMarginStart(PodUi.dp(context, 6));
        dividerParams.setMarginEnd(PodUi.dp(context, 6));
        card.addView(divider, dividerParams);

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        Button close = footerButton(context, context.getText(android.R.string.cancel), false);
        close.setOnClickListener(view -> { if (cancel != null) cancel.run(); });
        footer.addView(close, new LinearLayout.LayoutParams(0, -2, 1f));
        if (tabbed) {
            Button confirm = footerButton(context, "Done", true);
            confirm.setTag("shortcut-menu-done");
            confirm.setOnClickListener(view -> {
                if (onDone != null) {
                    onDone.onDone(staged[ExternalModeTabs.MODE_SINGLE],
                            staged[ExternalModeTabs.MODE_MULTI],
                            touched[ExternalModeTabs.MODE_SINGLE],
                            touched[ExternalModeTabs.MODE_MULTI], visibleMode[0]);
                }
            });
            // A real gap keeps the two outlines apart at narrow widths.
            LinearLayout.LayoutParams confirmParams = new LinearLayout.LayoutParams(0, -2, 1f);
            confirmParams.setMarginStart(PodUi.dp(context, 12));
            footer.addView(confirm, confirmParams);
        }
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = PodUi.dp(context, 10);
        card.addView(footer, footerParams);
        return card;
    }

    private static Button footerButton(Context context, CharSequence text, boolean primary) {
        Button button = new Button(context);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(primary ? Color.WHITE : PodUi.CYAN);
        button.setIncludeFontPadding(false);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(2);
        button.setMinHeight(PodUi.dp(context, 48));
        button.setMinimumHeight(PodUi.dp(context, 48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(PodUi.dp(context, 14), 0, PodUi.dp(context, 14), 0);
        button.setStateListAnimator(null);
        button.setElevation(0f);
        button.setDefaultFocusHighlightEnabled(false);
        button.setBackground(primary ? primaryBackground(context) : background(context, true));
        return button;
    }

    /** Every choice row in the list, including ones inside a 960 column grid. */
    private static java.util.List<ChoiceRow> rows(ViewGroup parent) {
        java.util.List<ChoiceRow> found = new java.util.ArrayList<>();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof ChoiceRow row) found.add(row);
            else if (child instanceof ViewGroup group) found.addAll(rows(group));
        }
        return found;
    }

    /** A group's heading over its columns, or null for INAIR default and No action. */
    static String heading(int section) {
        return switch (section) {
            case SECTION_LAUNCH -> HEADING_LAUNCH;
            case SECTION_CONTROLS -> HEADING_CONTROLS;
            case SECTION_MULTI -> HEADING_MULTI;
            case SECTION_3D -> "3D only";
            default -> null;
        };
    }

    // Long-press Home offers both. Pair them visually while preserving the original
    // indices used by saved choices, the current draft and the Pod's immediate callback.
    private static int nativeBlockIndex(ModeList data) {
        if (data.sections == null) return -1;
        boolean hasDefault = false;
        for (int i = 0; i < data.labels.length; i++) {
            if (data.sectionAt(i) == SECTION_DEFAULT) hasDefault = true;
            if (hasDefault && data.sectionAt(i) == SECTION_BLOCK) return i;
        }
        return -1;
    }

    private static ChoiceRow choice(Context context, ModeList data, int checked, int index,
                                    int mode, ModeSelection selected) {
        return new ChoiceRow(context, data.labels[index], index, index == checked,
                data.detailAt(index), data.destinationAt(index), index == data.voiceIndex,
                () -> { if (selected != null) selected.onSelected(mode, index); });
    }

    private static LinearLayout nativePair(Context context, ModeList data, int checked,
                                           int first, int block, int mode, ModeSelection selected) {
        LinearLayout pair = new LinearLayout(context);
        boolean narrow = dialogWidth(context, false) < PodUi.dp(context, 320);
        pair.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int index : new int[]{first, block}) {
            ChoiceRow row = choice(context, data, checked, index, mode, selected);
            row.setBackground(tileBackground(context));
            LinearLayout.LayoutParams params = narrow ? new LinearLayout.LayoutParams(-1, -2)
                    : new LinearLayout.LayoutParams(0, -1, 1f);
            if (!narrow) {
                int inset = PodUi.dp(context, 8);
                row.setPadding(inset, row.getPaddingTop(), inset, row.getPaddingBottom());
                ((LinearLayout.LayoutParams) row.mark.getLayoutParams()).setMarginStart(PodUi.dp(context, 4));
                if (index == block) params.setMarginStart(inset);
            } else if (index == block) params.topMargin = PodUi.dp(context, 4);
            pair.addView(row, params);
        }
        return pair;
    }

    /** One expandable entry. Only its three real choices participate in checked state and Done. */
    private static final class PositionGroup {
        final LinearLayout surface;
        final PositionChoices header;
        final StateListDrawable closedBackground;
        final StateListDrawable openBackground;
        final LinearLayout panel;
        final ChoiceRow[] options;
        final int[] indices;
        private int current = -1;

        PositionGroup(Context context, ModeList data, int checked, boolean grid, int mode,
                      ModeSelection selected) {
            indices = data.positionIndices;
            header = new PositionChoices(context, grid);
            surface = new LinearLayout(context);
            surface.setOrientation(LinearLayout.VERTICAL);
            surface.setTag("shortcut-menu-position-group");
            surface.addView(header, new LinearLayout.LayoutParams(-1, -2));
            closedBackground = grid ? tileBackground(context) : background(context, false);
            openBackground = positionBackground(context, true);
            header.setBackground(closedBackground);
            options = new ChoiceRow[indices.length];
            for (int k = 0; k < indices.length; k++) {
                int index = indices[k], rule = WindowPositionRules.ORDER[k];
                String hint = WindowPositionRules.menuLine(WindowPositionRules.FOCUSED_WINDOW, rule, false);
                if (rule == WindowPositionRules.BOTTOM_CENTER)
                    hint += WARNING_LINE + WindowPositionRules.MENU_WARNING_BOTTOM;
                options[k] = new ChoiceRow(context, WindowPositionRules.label(rule), index, index == checked,
                        hint, null, false, () -> {
                            if (open() && selected != null) selected.onSelected(mode, index);
                        });
                options[k].setBackground(positionBackground(context, false));
            }
            panel = PositionChoices.panel(context, options);
            surface.addView(panel, new LinearLayout.LayoutParams(-1, -2));
            panel.setVisibility(View.GONE);
            bind(checked);
            header.setOnClickListener(v -> {
                setOpen(!open());
                if (!open()) return;
                // Request the actual measured row, including on small scrolling dialogs.
                View target = current < 0 ? options[0] : options[current];
                androidx.core.view.OneShotPreDrawListener.add(surface, () -> {
                    if (!panel.isShown() || !panel.isAttachedToWindow()) return;
                    if (!header.isInTouchMode() && header.isFocused()) target.requestFocus();
                    View reveal = target;
                    for (android.view.ViewParent p = surface.getParent(); p != null; p = p.getParent()) {
                        if (p instanceof ToolkitScrollView viewport) {
                            if (surface.getHeight() <= viewport.getHeight() - viewport.getPaddingTop()
                                    - viewport.getPaddingBottom()) reveal = surface;
                            break;
                        }
                    }
                    reveal.requestRectangleOnScreen(new Rect(0, 0, reveal.getWidth(), reveal.getHeight()), true);
                });
            });
        }

        private boolean open() { return panel.getVisibility() == View.VISIBLE; }

        void bind(int active) {
            current = -1;
            for (int k = 0; k < indices.length; k++) if (indices[k] == active) current = k;
            updateHeader();
        }

        private void updateHeader() {
            header.bind(current < 0 ? null : WindowPositionRules.label(WindowPositionRules.ORDER[current]), open());
        }

        void setOpen(boolean expand) {
            if (expand == open()) return;
            if (!expand && panel.hasFocus()) header.requestFocus();
            header.setBackground(expand ? openBackground : closedBackground);
            surface.setBackground(expand ? PodUi.roundRect(Color.rgb(33, 36, 42),
                    Color.rgb(65, 70, 79), 12, surface.getContext(), 1) : null);
            panel.setVisibility(expand ? View.VISIBLE : View.GONE);
            if (!expand) for (ChoiceRow option : options) option.cancelArrival();
            updateHeader();
        }

    }

    /** Rebuilds the rows for one mode; the mode is captured per row, not read later. */
    private static void populate(Context context, LinearLayout list, ModeList data, int checked,
            int mode, ModeSelection selected, boolean grid) {
        list.removeAllViews();
        String[] items = data.labels;
        int block = nativeBlockIndex(data);
        PositionGroup group = data.positionIndices == null ? null
                : new PositionGroup(context, data, checked, grid, mode, selected);
        list.setTag(group);
        if (grid && data.sections != null) {
            // Each group's rows left to right in 2 or 3 columns; a line's rows share the tallest height.
            AppRowGrid columns = null;
            int previous = -1;
            for (int index = 0; index < items.length; index++) {
                if (index == block || (data.position(index) && index != group.indices[0])) continue;
                int section = data.sectionAt(index);
                boolean paired = section == SECTION_DEFAULT && block >= 0;
                if (columns == null || section != previous) {
                    String title = heading(section);
                    if (title != null) {
                        addGroupHeading(context, list, title);
                        ((LinearLayout.LayoutParams) list.getChildAt(list.getChildCount() - 1).getLayoutParams())
                                .topMargin = PodUi.dp(context, index == 0 ? 2 : 12);
                    } else if (index > 0 && !paired) {
                        View rule = new View(context);
                        rule.setTag("shortcut-menu-group-divider");
                        rule.setBackgroundColor(GROUP_DIVIDER);
                        rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                        LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(-1, PodUi.dp(context, 1));
                        ruleParams.setMargins(PodUi.dp(context, 12), PodUi.dp(context, 12),
                                PodUi.dp(context, 12), PodUi.dp(context, 8));
                        list.addView(rule, ruleParams);
                    }
                    columns = new AppRowGrid(context);
                    columns.setTag("shortcut-menu-grid-" + section);
                    LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(-1, -2);
                    gridParams.topMargin = PodUi.dp(context, paired && index > 0 ? 12 : 2);
                    list.addView(columns, gridParams);
                }
                previous = section;
                if (data.position(index)) {
                    // Keep the heading and its three choices on the same full-width surface.
                    LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-1, -2);
                    placement.topMargin = PodUi.dp(context, 8);
                    list.addView(group.surface, placement);
                    continue;
                }
                ChoiceRow row = choice(context, data, checked, index, mode, selected);
                row.setBackground(tileBackground(context));
                columns.addView(row, new ViewGroup.LayoutParams(-1, -2));
                if (paired) {
                    ChoiceRow other = choice(context, data, checked, block, mode, selected);
                    other.setBackground(tileBackground(context));
                    columns.addView(other, new ViewGroup.LayoutParams(-1, -2));
                }
            }
            return;
        }
        if (data.sections != null) {
            int previous = -1;
            for (int index = 0; index < items.length; index++) {
                if (index == block || (data.position(index) && index != group.indices[0])) continue;
                int section = data.sectionAt(index);
                boolean paired = section == SECTION_DEFAULT && block >= 0;
                boolean first = index == 0;
                if (!first && section != previous && !paired) {
                    View rule = new View(context);
                    rule.setTag("shortcut-menu-group-divider");
                    rule.setBackgroundColor(GROUP_DIVIDER);
                    rule.setFocusable(false);
                    rule.setClickable(false);
                    rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(
                            -1, PodUi.dp(context, 1));
                    ruleParams.setMargins(PodUi.dp(context, 12), PodUi.dp(context, 8),
                            PodUi.dp(context, 12), PodUi.dp(context, 4));
                    list.addView(rule, ruleParams);
                }
                if ((first || section != previous) && (section == SECTION_MULTI || section == SECTION_3D)) {
                    addGroupHeading(context, list, heading(section));
                }
                previous = section;
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = PodUi.dp(context, first ? 2 : paired ? 12 : 4);
                params.bottomMargin = PodUi.dp(context, index == items.length - 1 ? 2 : 0);
                if (data.position(index)) {
                    list.addView(group.surface, params);
                    continue;
                }
                list.addView(paired ? nativePair(context, data, checked, index, block, mode, selected)
                        : choice(context, data, checked, index, mode, selected), params);
            }
            return;
        }
        if (data.mode != ExternalShortcutPolicy.UNKNOWN && data.exclusiveCount > 0) {
            addGroupHeading(context, list, ShortcutSlots.window(data.mode) == ExternalShortcutPolicy.MULTI
                    ? "Multi-window only" : "Single-window only");
        }
        for (int index = 0; index < items.length; index++) {
            if (data.mode != ExternalShortcutPolicy.UNKNOWN && index == data.exclusiveCount) {
                if (index > 0) {
                    View divider = new View(context);
                    divider.setBackgroundColor(GROUP_DIVIDER);
                    divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                            -1, PodUi.dp(context, 1));
                    dividerParams.setMargins(PodUi.dp(context, 12), PodUi.dp(context, 10),
                            PodUi.dp(context, 12), PodUi.dp(context, 8));
                    list.addView(divider, dividerParams);
                }
                addGroupHeading(context, list, "Works in both modes");
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = PodUi.dp(context, index == 0 ? 2 : 4);
            params.bottomMargin = PodUi.dp(context, index == items.length - 1 ? 2 : 0);
            int which = index;
            list.addView(new ChoiceRow(context, items[index], index, index == checked,
                    () -> { if (selected != null) selected.onSelected(mode, which); }), params);
        }
    }

    private static void addGroupHeading(Context context, LinearLayout list, String title) {
        TextView heading = PodUi.readingText(context, title, 12f, PodUi.SECONDARY);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ViewCompat.setAccessibilityHeading(heading, true);
        heading.setPadding(PodUi.dp(context, 14), 0, PodUi.dp(context, 14), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = PodUi.dp(context, 8);
        params.bottomMargin = PodUi.dp(context, 4);
        list.addView(heading, params);
    }

    /** Idle paired hubs can connect on demand. Unknown USB state is not evidence of a missing sender. */
    static String senderWarning(int via, IrBlaster.State usb, boolean paired) {
        if (via == IrBlaster.VIA_HUB) return paired ? null : "Pair the Bluetooth IR hub first";
        if (via == IrBlaster.VIA_AUTO && paired) return null;
        if (usb == IrBlaster.State.NONE) return via == IrBlaster.VIA_USB
                ? "Connect the USB IR blaster" : "No IR sender detected";
        if (usb == IrBlaster.State.FAILED || usb == IrBlaster.State.NEEDS_ACCESS)
            return "USB IR blaster isn’t ready";
        return null;
    }

    /** One 48dp+ choice row. setChecked updates the mark in place so focus and scroll stay. */
    private static final class ChoiceRow extends LinearLayout {
        final int index;
        private final TextView name;
        private final CheckMark mark;
        private boolean checked;

        private final String detail;
        private TextView detailView, remoteTarget;
        private final boolean compactChoice;
        private String fullLabel;
        private boolean namedChoice;
        private IrBlaster observed;
        private IrBlaster.Listener senderListener;
        private String senderNote;
        private boolean irTarget;

        void observeSender(String target) {
            stopObserving();
            irTarget = IrSend.valid(target);
            if (detailView != null) detailView.setText(senderDetail());
            setContentDescription(describe(fullLabel));
            IrBlaster sender = IrBlaster.existing();
            if (sender == null || !IrSend.valid(target)) return;
            IrRemotes.Remote remote = IrRemotes.find(getContext(), IrSend.id(target));
            if (remote == null) return;
            int via = remote.via;
            observed = sender;
            senderListener = () -> {
                if (observed == sender && checked)
                    showSenderNote(senderWarning(via, sender.observedState(), sender.hubPaired()));
            };
            if (isAttachedToWindow()) sender.addListener(senderListener);
            senderListener.irChanged();
        }

        private String senderDetail() {
            return irTarget ? "Needs a compatible USB IR blaster or Bluetooth IR hub" : detail;
        }

        private void showSenderNote(String note) {
            if (detailView == null || android.text.TextUtils.equals(note, senderNote)) return;
            senderNote = note;
            detailView.setText(note == null ? senderDetail() : note);
            detailView.setTextColor(note == null ? PodUi.SECONDARY : PodUi.WARNING);
            setContentDescription(describe(fullLabel));
        }

        private void stopObserving() {
            if (observed == null) return;
            observed.removeListener(senderListener);
            observed = null;
            senderListener = null;
            showSenderNote(null);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (observed != null) {
                observed.addListener(senderListener);
                senderListener.irChanged();
            }
        }

        ChoiceRow(Context context, String label, int index, boolean checked, Runnable onClick) {
            this(context, label, index, checked, null, null, VoiceCommandsActivity.TITLE.equals(label), onClick);
        }

        ChoiceRow(Context context, String label, int index, boolean checked, String detail,
                String destination, boolean voice, Runnable onClick) {
            super(context);
            this.index = index;
            setTag("shortcut-menu-choice-" + index);
            this.detail = detail;
            String raw = label == null ? "" : label;
            this.checked = checked;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(PodUi.dp(context, 48));
            setPadding(PodUi.dp(context, 14), PodUi.dp(context, 9),
                    PodUi.dp(context, 12), PodUi.dp(context, 9));
            setClickable(true);
            setFocusable(true);
            setSelected(checked);
            setDefaultFocusHighlightEnabled(false);
            setBackground(background(context, false));
            namedChoice = destination != null;
            name = PodUi.readingText(context, raw, 15f, CHOICE_TEXT);
            name.setLineSpacing(PodUi.dp(context, 2), 1f);
            name.setSingleLine(false);
            name.setMaxLines(Integer.MAX_VALUE);
            name.setEllipsize(null);
            name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            boolean remote = RemoteShortcut.CHOOSE.equals(destination);
            if (detail == null && !remote && !voice) {
                addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            } else {
                LinearLayout text = new LinearLayout(context);
                text.setOrientation(VERTICAL);
                text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (remote || voice) {
                    addSettingsHeading(context, text, voice);
                } else {
                    text.addView(name, new LinearLayout.LayoutParams(-1, -2));
                }
                addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
                if (detail != null) addDetail(context, text, detail);
            }
            if (namedChoice && !remote) name.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (r-l != or-ol) setLabel(fullLabel);
            });
            setLabel(raw);

            mark = new CheckMark(context, checked);
            LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(
                    PodUi.dp(context, 22), PodUi.dp(context, 22));
            compactChoice = (namedChoice || voice) && dialogWidth(context, false) < PodUi.dp(context, 320);
            markParams.setMarginStart(PodUi.dp(context, compactChoice ? 3 : 12));
            if (compactChoice) {
                setPaddingRelative(PodUi.dp(context, 8), getPaddingTop(), PodUi.dp(context, 6), getPaddingBottom());
                markParams.width = markParams.height = PodUi.dp(context, 16);
                mark.setVisibility(checked ? VISIBLE : GONE);
            }
            addView(mark, markParams);
            if (destination != null) {
                android.widget.ImageView arrow = new android.widget.ImageView(context);
                arrow.setImageResource(R.drawable.ic_link_chevron);
                arrow.setColorFilter(PodUi.SECONDARY);
                arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                arrow.setTag("shortcut-menu-next-" + index);
                arrow.setScaleX(getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1);
                LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(
                        PodUi.dp(context, 8), PodUi.dp(context, 12));
                arrowParams.setMarginStart(PodUi.dp(context, compactChoice ? 3 : 8));
                addView(arrow, arrowParams);
            }

            ViewCompat.setAccessibilityDelegate(this, new AccessibilityDelegateCompat() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,
                        AccessibilityNodeInfoCompat info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.RadioButton");
                    info.setCheckable(true);
                    info.setChecked(ChoiceRow.this.checked);
                    info.setSelected(ChoiceRow.this.checked);
                    if (destination != null) {
                        info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, destination));
                    }
                }
            });
            setOnClickListener(view -> { if (onClick != null) onClick.run(); });
            bind();
        }

        private void addDetail(Context context, LinearLayout text, String detail) {
            TextView extra = PodUi.readingText(context, detail, 12f, PodUi.SECONDARY);
            int warning = detail.indexOf(WARNING_LINE);  // An amber line after the grey one
            if (warning >= 0) {
                android.text.SpannableString styledDetail = new android.text.SpannableString(detail);
                styledDetail.setSpan(new ForegroundColorSpan(PodUi.WARNING), warning + WARNING_LINE.length(),
                        detail.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                int needs = warning + WARNING_LINE.length();
                if (detail.startsWith(REQUIRES, needs)) styledDetail.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),
                        needs, needs + REQUIRES.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                extra.setText(styledDetail);
            }
            detailView = extra;
            extra.setTag("shortcut-menu-choice-detail-" + index);
            extra.setSingleLine(false);
            extra.setMaxLines(Integer.MAX_VALUE);
            extra.setEllipsize(null);
            extra.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams extraParams = new LinearLayout.LayoutParams(-1, -2);
            extraParams.topMargin = PodUi.dp(context, 2);
            text.addView(extra, extraParams);
        }

        // Measure a wrap-content heading, reserving the gear's touch area even when the title wraps.
        private void addSettingsHeading(Context context, LinearLayout text, boolean voice) {
            LinearLayout heading = new LinearLayout(context);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.addView(name, new LinearLayout.LayoutParams(-2, -2, 1f));
            android.widget.ImageButton gear = new android.widget.ImageButton(context);
            String description = voice ? "Open voice commands" : "Paired devices";
            gear.setTag(voice ? "shortcut-voice-settings" : "shortcut-remote-settings");
            gear.setContentDescription(description);
            gear.setTooltipText(description);
            gear.setFocusable(true);
            gear.setDefaultFocusHighlightEnabled(false);
            ButtonRemappingActivity.InlineGear icon = new ButtonRemappingActivity.InlineGear(PodUi.dp(context,19));
            gear.setImageDrawable(icon);
            gear.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            int inset = PodUi.dp(context,14);
            int gap = PodUi.dp(context,12);
            // The gear sits close to the title, left of the middle of its touch area. The highlight is centered on the
            // gear, not on the touch area, and stays clear of the title.
            int side = PodUi.dp(context,6);
            boolean mirrored = context.getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int near = gap-side, far = 2*inset-gap-side;
            gear.setBackground(new android.graphics.drawable.InsetDrawable(background(context,false),
                    mirrored ? far : near, inset-side, mirrored ? near : far, inset-side));
            gear.setPaddingRelative(gap,inset,2*inset-gap,inset);
            gear.setOnClickListener(v -> {
                if (voice) context.startActivity(new android.content.Intent(context, VoiceCommandsActivity.class));
                else RemoteShortcutPicker.settings(context);
            });
            heading.addView(gear,new LinearLayout.LayoutParams(PodUi.dp(context,48),PodUi.dp(context,48)));
            text.addView(heading, new LinearLayout.LayoutParams(-2, -2));
            if (voice) return;
            remoteTarget = PodUi.readingText(context, "", 14f, CHOICE_TEXT);
            remoteTarget.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            text.addView(remoteTarget, new LinearLayout.LayoutParams(-1, -2));
        }

        private final Runnable clearArrival = () -> setForeground(null);

        void indicateArrival() {
            removeCallbacks(clearArrival);
            setForeground(PodUi.roundRect(Color.argb(36, 72, 217, 255), PodUi.CYAN, 12, getContext(), 2));
            postDelayed(clearArrival, 850L);
        }

        private void cancelArrival() {
            removeCallbacks(clearArrival);
            setForeground(null);
        }

        @Override protected void onDetachedFromWindow() {
            cancelArrival();
            stopObserving();
            super.onDetachedFromWindow();
        }

        void setChecked(boolean value) {
            if (value == checked) return;
            if (!value) cancelArrival();
            checked = value;
            setSelected(value);
            if (compactChoice)
                mark.setVisibility(value ? VISIBLE : GONE);
            mark.setChecked(value);
            bind();
            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent
                    .TYPE_WINDOW_CONTENT_CHANGED);
        }

        void setLabel(String label) {
            String raw = label == null ? "" : label;
            fullLabel = raw;
            setContentDescription(describe(raw));
            if (remoteTarget != null) {
                String prefix = RemoteShortcut.LABEL + ": ";
                String value = raw.startsWith(prefix) ? raw.substring(prefix.length())
                        : raw.startsWith("Send ") && !raw.equals(RemoteShortcut.LABEL) ? raw.substring(5) : "";
                remoteTarget.setVisibility(value.isEmpty() ? GONE : VISIBLE);
                remoteTarget.setText(value);
                name.setText(RemoteShortcut.LABEL);
                return;
            }
            if (namedChoice && name.getWidth() > 0 && name.getPaint().measureText(raw) > name.getWidth()) {
                int cut = raw.indexOf(": ");
                if (raw.startsWith("Launch · ")) raw = "Launch\n" + raw.substring(9);
                else if (raw.startsWith("Open ")) raw = "Open\n" + raw.substring(5);
                else if (cut > 0) raw = raw.substring(0, cut) + "\n" + raw.substring(cut+2);
            }
            name.setText(raw);
            if (raw.endsWith(DEFAULT_SUFFIX)) {
                SpannableString styled = new SpannableString(raw);
                int start = raw.length() - DEFAULT_SUFFIX.length();
                styled.setSpan(new AbsoluteSizeSpan(Math.round(12f * PodUi.scale(getContext())),
                        false), start, raw.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                styled.setSpan(new ForegroundColorSpan(PodUi.SECONDARY), start, raw.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                name.setText(styled);
            }
        }

        private String describe(String raw) {
            String base = raw.replace("  ·  ", ", ");
            if (senderNote != null) return base + ", " + senderNote;
            return detail == null ? base : base + ", " + senderDetail();
        }

        private void bind() {
            name.setTextColor(checked ? PodUi.TEXT : CHOICE_TEXT);
            name.setTypeface(Typeface.create(checked ? "sans-serif-medium" : "sans-serif",
                    Typeface.NORMAL));
        }
    }

    /** Keep selection blue, pointer hover neutral and keyboard focus cyan in every column count. */
    private static StateListDrawable background(Context context, boolean outlined) {
        return choiceStates(context, outlined ? PodUi.CONTROL_FILL : Color.TRANSPARENT,
                outlined ? PodUi.CONTROL_BORDER : Color.TRANSPARENT);
    }

    private static StateListDrawable tileBackground(Context context) {
        return choiceStates(context, GlassSurface.FILL, GlassSurface.EDGE);
    }

    private static StateListDrawable choiceStates(Context context, int fill, int edge) {
        return choiceStates(context, fill, edge, Color.rgb(28, 42, 68), PodUi.BLUE);
    }

    private static StateListDrawable positionBackground(Context context, boolean heading) {
        return choiceStates(context, Color.TRANSPARENT, Color.TRANSPARENT,
                heading ? Color.TRANSPARENT : Color.rgb(28, 42, 68), Color.TRANSPARENT);
    }

    private static StateListDrawable choiceStates(Context context, int fill, int edge,
            int selectedFill, int selectedEdge) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 50, 76), PodUi.BLUE, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_focused, android.R.attr.state_selected},
                PodUi.roundRect(Color.rgb(28, 42, 68), PodUi.CYAN, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(42, 47, 54), PodUi.CYAN, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_selected, android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(34, 52, 84), FOCUS, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(52, 56, 63), Color.rgb(109, 116, 128), 12, context, 1));
        states.addState(new int[] {android.R.attr.state_selected},
                PodUi.roundRect(selectedFill, selectedEdge, 12, context, 1));
        states.addState(new int[] {}, PodUi.roundRect(fill, edge, 12, context, 1));
        return states;
    }

    /** Filled blue Done button; brighter on hover, ringed on focus, darker when pressed. */
    private static StateListDrawable primaryBackground(Context context) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                PodUi.roundRect(Color.rgb(36, 84, 160), Color.WHITE, 12, context, 1));
        states.addState(new int[] {android.R.attr.state_focused},
                PodUi.roundRect(Color.rgb(48, 104, 196), Color.WHITE, 12, context, 2));
        states.addState(new int[] {android.R.attr.state_hovered},
                PodUi.roundRect(Color.rgb(44, 103, 194), FOCUS, 12, context, 1));
        states.addState(new int[] {},
                PodUi.roundRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 12, context, 1));
        return states;
    }

    /** Width bounded by the live window of this context, not by the physical display. */
    private static int[] windowSize(Context context) {
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (manager != null) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                Rect bounds = manager.getCurrentWindowMetrics().getBounds();
                return new int[] {bounds.width(), bounds.height()};
            }
            Point size = new Point();
            manager.getDefaultDisplay().getSize(size);
            return new int[] {size.x, size.y};
        }
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return new int[] {metrics.widthPixels, metrics.heightPixels};
    }

    private static int dialogWidth(Context context) {
        return dialogWidth(context, false);
    }

    /** The grid's card is the Choose app picker's width for its columns (760 or 1080 dp). */
    private static int dialogWidth(Context context, boolean grid) {
        int margin = PodUi.dp(context, WINDOW_MARGIN_DP);
        int wanted = grid ? PodUi.dp(context, LauncherAppPicker.dialogWidthDp(gridColumns(context)))
                : PodUi.dp(context, MAX_WIDTH_DP);
        return Math.max(1, Math.min(wanted, windowSize(context)[0] - 2 * margin));
    }

    private static int dialogMaxHeight(Context context) {
        int margin = PodUi.dp(context, WINDOW_MARGIN_DP);
        return Math.max(PodUi.dp(context, 160), windowSize(context)[1] - 2 * margin);
    }

    /** Applies the responsive width/height bounds so synthetic renders match the dialog. */
    private static final class Card extends LinearLayout {
        private final boolean grid;
        private ToolkitScrollView scroll;
        private LinearLayout list;
        private TextView jump;
        private int pendingScroll = -1;
        private int activeIndex = -1;
        private ChoiceLinks links;
        private boolean pendingReveal;
        private int linkLength;

        void bindChoice(TextView caption, ToolkitScrollView scroll, LinearLayout list) {
            this.scroll = scroll;
            this.list = list;
            jump = caption;
            // Both types of mode header supply their own caption. Keep its text and
            // accessibility identity when grouping it with the optional Draw shortcut.
            LinearLayout header = (LinearLayout) caption.getParent();
            int position = header.indexOfChild(caption);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) caption.getLayoutParams();
            params.topMargin = PodUi.dp(getContext(), 2);
            header.removeViewAt(position);
            links = new ChoiceLinks(getContext());
            links.addView(jump, new LinearLayout.LayoutParams(-1, -2));
            header.addView(links, position, params);
            jump.setMinHeight(PodUi.dp(getContext(), 48));
            jump.setGravity(Gravity.CENTER);
            jump.setMaxLines(2);
            jump.setEllipsize(android.text.TextUtils.TruncateAt.END);
            jump.setDefaultFocusHighlightEnabled(false);
            // Keep the whole caption tappable, but paint hover, press and keyboard focus
            // around the link only. Read the final centered text position after wrapping.
            jump.setBackground(new android.graphics.drawable.DrawableWrapper(background(getContext(), false)) {
                @Override public void draw(Canvas canvas) {
                    android.text.Layout layout = jump.getLayout();
                    if (!jump.isEnabled() || layout == null || linkLength == 0) return;
                    int x = jump.getCompoundPaddingLeft() - jump.getScrollX();
                    int y = jump.getTotalPaddingTop() - jump.getScrollY();
                    int dx = PodUi.dp(getContext(), 8);
                    int dy = layout.getLineCount() > 1 ? 0 : PodUi.dp(getContext(), 4);
                    int left = x + Math.round(layout.getLineLeft(0));
                    int width = Math.round(jump.getPaint().measureText(jump.getText(), 0, linkLength));
                    getDrawable().setBounds(left - dx, y - dy, left + width + dx,
                            y + layout.getLineBottom(0) + dy);
                    super.draw(canvas);
                }
            });
            int inset = PodUi.dp(getContext(), 12);
            jump.setPaddingRelative(inset, 0, inset, 0);
            jump.setOnClickListener(view -> {
                if (activeIndex < 0) return;
                if (list.getTag() instanceof PositionGroup group && group.current >= 0) group.setOpen(true);
                pendingScroll = -1;
                if (list.isLayoutRequested() && isAttachedToWindow()) {
                    pendingReveal = true;
                    requestLayout();
                } else reveal();
            });
        }

        void showChoice(ModeList data, int index, boolean pending) {
            pendingReveal = false;
            activeIndex = index >= 0 && index < data.labels.length ? index : -1;
            if (list.getTag() instanceof PositionGroup group) group.bind(activeIndex);
            boolean available = activeIndex >= 0;
            jump.setEnabled(available);
            jump.setClickable(available);
            jump.setFocusable(available);
            if (!available) {
                linkLength = 0;
                jump.setText(R.string.shortcut_no_selection);
                jump.setContentDescription(null);
                return;
            }
            String label = data.labels[index] == null ? "" : data.labels[index].replace(DEFAULT_SUFFIX, "");
            String link = pending ? "Show pending choice" : "Show selection";
            links.show(link, label);
            jump.setContentDescription(link + ", " + label);
        }

        /** Fit the selected name first. Only share a row with Copy when both fit in full. */
        private final class ChoiceLinks extends LinearLayout {
            private static final String SEPARATOR = "\u2002   ·   ";
            private String link, label;
            private int inlineWidth;
            private boolean stackedLabel;

            ChoiceLinks(Context context) {
                super(context);
                setGravity(Gravity.CENTER);
                setBaselineAligned(false);
            }

            void show(String link, String label) {
                this.link = link;
                this.label = label;
                linkLength = link.length();
                // Allow for the link outline before the middle dot.
                inlineWidth = (int) Math.ceil(jump.getPaint().measureText(link + SEPARATOR + label))
                        + jump.getCompoundPaddingLeft() + jump.getCompoundPaddingRight();
                render(getWidth() > 0 && inlineWidth > getWidth());
            }

            private void render(boolean wrap) {
                stackedLabel = wrap;
                String separator = wrap ? "\n" : SEPARATOR;
                SpannableString text = new SpannableString(link + separator + label);
                text.setSpan(new ForegroundColorSpan(PodUi.CYAN), 0, link.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                jump.setText(text);
            }

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                if (jump.isEnabled() && stackedLabel != (inlineWidth > width)) render(inlineWidth > width);
                TextView copy = getChildCount() > 1 ? (TextView) getChildAt(1) : null;
                boolean visible = copy != null && copy.getVisibility() == VISIBLE;
                int gap = PodUi.dp(getContext(), 12);
                boolean beside = false;
                if (visible) {
                    int copyWidth = (int) Math.ceil(android.text.Layout.getDesiredWidth(copy.getText(), copy.getPaint()))
                            + copy.getCompoundPaddingLeft() + copy.getCompoundPaddingRight();
                    beside = !stackedLabel && inlineWidth + gap + copyWidth <= width;
                    // Child direction was resolved before measurement. Apply the gap in this pass.
                    boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
                    ((LayoutParams) copy.getLayoutParams()).setMargins(
                            beside && !rtl ? gap : 0, 0, beside && rtl ? gap : 0, 0);
                }
                setOrientation(beside ? HORIZONTAL : VERTICAL);
                jump.getLayoutParams().width = beside ? -2 : -1;
                int inset = PodUi.dp(getContext(), 12);
                jump.setPaddingRelative(inset, visible && !beside ? PodUi.dp(getContext(), 10) : 0, inset, 0);
                super.onMeasure(widthSpec, heightSpec);
            }
        }

        private void reveal() {
            View target = list.findViewWithTag("shortcut-menu-choice-" + activeIndex);
            if (!(target instanceof ChoiceRow row) || !row.checked) return;
            Rect bounds = new Rect();
            row.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(row, bounds);
            int y = scroll.getScrollY();
            int top = scroll.getPaddingTop(), bottom = scroll.getHeight() - scroll.getPaddingBottom();
            if (bounds.top < y + top || bounds.bottom > y + bottom) {
                y = bounds.top - top - Math.max(0, (bottom - top - bounds.height()) / 2);
            }
            if (!isInTouchMode()) row.requestFocus();
            moveTo(y);
            row.indicateArrival();
        }

        private void moveTo(int y) {
            scroll.scrollTo(0, Math.max(0, y));
            // Replace any in-flight motion at the clamped destination. Starting a zero
            // fling before scrollTo can restore the old position on the next frame.
            if (scroll.isAttachedToWindow()) scroll.fling(0);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (pendingReveal) {
                pendingReveal = false;
                reveal();
            } else if (pendingScroll >= 0) {
                moveTo(pendingScroll);
                pendingScroll = -1;
            }
        }

        Card(Context context) { this(context, false); }

        Card(Context context, boolean grid) {
            super(context);
            this.grid = grid;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Context context = getContext();
            int width = dialogWidth(context, grid);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                width = Math.min(width, MeasureSpec.getSize(widthSpec));
            }
            int height = dialogMaxHeight(context);
            if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                height = Math.min(height, MeasureSpec.getSize(heightSpec));
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        }
    }

    /** Drawn selection mark; unselected rows keep the space so labels stay aligned. */
    private static final class CheckMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean checked;

        CheckMark(Context context, boolean checked) {
            super(context);
            this.checked = checked;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setChecked(boolean value) {
            checked = value;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!checked) return;
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PodUi.BLUE);
            canvas.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(Math.max(2f, w / 10f));
            paint.setColor(Color.WHITE);
            path.reset();
            path.moveTo(w * .29f, h * .52f);
            path.lineTo(w * .44f, h * .66f);
            path.lineTo(w * .72f, h * .36f);
            canvas.drawPath(path, paint);
        }
    }
}
