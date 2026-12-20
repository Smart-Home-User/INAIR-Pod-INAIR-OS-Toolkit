package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

public final class WidgetDeckSettingsActivity extends ToolkitActivity {
    static final String WAKE_TITLE="Pod wake behavior";
    static final String INDICATOR_TITLE="Page indicator on Pod";
    static final String STATUS_TITLE="Status row on Pod";
    static final String SCREENSHOTS_TITLE="Screenshots on Pod";

    private OrderGrid pageRows,shortcutRows;
    private LinearLayout shortcutSection;
    private final java.util.Map<String,Button> resetButtons=new java.util.HashMap<>();
    private TextView pageHeading,shortcutHeading,reorderHint;
    private WidgetVisibilityFilter visibilityFilter;
    private int selectedFilter=WidgetVisibilityFilter.ALL;
    private final android.os.Handler refreshHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshRowsAction=this::refreshRows;
    private final SharedPreferences.OnSharedPreferenceChangeListener visibilityListener=(prefs,key)->{
        refreshHandler.removeCallbacks(refreshRowsAction);
        refreshHandler.postDelayed(refreshRowsAction,60);
    };
    private WidgetStartupControls startupControls;
    private Switch shotSwitch;private ScreenshotStyleRow shotStyle;
    /** Pages listed under the current filter, in order; Previous/Next in the preview walk this list. */
    private List<AppPreferences.WidgetPage> listedPages=java.util.Collections.emptyList();
    private WidgetPreviewDialog preview;
    private boolean resumed;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);if(state!=null)selectedFilter=Math.max(0,Math.min(2,state.getInt("visibility_filter",0)));
        getWindow().setStatusBarColor(PodUi.BG);getWindow().setNavigationBarColor(PodUi.BG);
        setContentView(buildContent());PodUi.immersive(getWindow().getDecorView());
        int previewPage=state==null?-1:state.getInt("preview_page",-1);
        if(previewPage>=0)getWindow().getDecorView().post(()->openPreview(AppPreferences.WidgetPage.deckPage(previewPage)));
    }
    @Override protected void onDestroy(){
        refreshHandler.removeCallbacks(refreshRowsAction);
        if(preview!=null){WidgetPreviewDialog open=preview;preview=null;open.dismiss();}
        super.onDestroy();
    }
    @Override protected void onResume(){super.onResume();PodUi.immersive(getWindow().getDecorView());resumed=true;if(preview!=null)preview.resume();
        for(String store:new String[]{"inair_os_toolkit","widget_navigation"})getSharedPreferences(store,0).registerOnSharedPreferenceChangeListener(visibilityListener);
        refreshRows();if(startupControls!=null)startupControls.refresh();
        if(shotSwitch!=null)shotSwitch.setChecked(WidgetScreenshotSettings.enabled(this));
        if(shotStyle!=null)shotStyle.refresh();}
    @Override protected void onPause(){resumed=false;if(preview!=null)preview.pause();
        for(String store:new String[]{"inair_os_toolkit","widget_navigation"})getSharedPreferences(store,0).unregisterOnSharedPreferenceChangeListener(visibilityListener);
        refreshHandler.removeCallbacks(refreshRowsAction);super.onPause();}
    @Override protected void onSaveInstanceState(Bundle state){state.putInt("visibility_filter",selectedFilter);
        View focusOwner=visibilityFilter.hasFocus()?visibilityFilter:shortcutRows.hasFocus()?shortcutRows:pageRows;
        state.putString("order_focus",orderFocusTag(focusOwner));
        state.putInt("preview_page",preview!=null&&preview.isShowing()?preview.page().id:-1);super.onSaveInstanceState(state);}
    @Override protected void onRestoreInstanceState(Bundle state){
        super.onRestoreInstanceState(state);
        String tag=state.getString("order_focus");
        restoreOrderFocusAfterLayout(tag!=null&&tag.startsWith("widget-shortcut-")?shortcutRows:pageRows,tag,visibilityFilter);
    }
    /** Opens the floating preview at this page; Previous/Next follow the rows listed under the filter. */
    void openPreview(AppPreferences.WidgetPage page){
        if(page==null)return;
        page=AppPreferences.WidgetPage.deckPage(page.id);
        if(isFinishing()||isDestroyed())return;
        if(preview!=null){WidgetPreviewDialog open=preview;preview=null;open.dismiss();}
        List<AppPreferences.WidgetPage> pages=listedPages.contains(page)?listedPages:AppPreferences.getWidgetPageOrder(this);
        WidgetPreviewDialog[] shown={null};
        shown[0]=WidgetPreviewDialog.show(this,pages,Math.max(0,pages.indexOf(page)),resumed,()->{if(preview==shown[0])preview=null;});
        preview=shown[0];
    }
    WidgetPreviewDialog previewDialog(){return preview;}

    private LinearLayout buildContent(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(0,0,0,dp(20));root.setBackground(PodUi.pageBackground(this));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=PodUi.backButton(this);back.setOnClickListener(v->onBackPressed());header.addView(back,PodUi.backLayout(this));
        TextView title=heading("Widget Deck",20);header.addView(title,new LinearLayout.LayoutParams(0,dp(48),1));
        root.addView(PodUi.pageHeader(this,header,back,title,
                "For the INAIR Pod screen when no external display is connected."),lp(-1,-2,0));
        PodUi.addFixedSectionGap(root);
        // Per-page setup is each row's gear; each row's name opens a floating preview.
        ToolkitScrollView scroll=new ToolkitScrollView(this);scroll.setTag("widget-deck-scroll");scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PodUi.SURFACE_RAISED,PodUi.BORDER,PodUi.BLUE);scroll.setFillViewport(false);
        LinearLayout pagesHeader=column();pagesHeader.setTag("widget-pages-header");
        LinearLayout pagesList=column();pagesList.setTag("widget-pages-list");
        pagesHeader.setPadding(0,0,dp(4),0);
        pagesList.setPadding(0,0,dp(4),dp(12));
        pageHeading=heading("Pages",16);
        pagesHeader.addView(titleRow(pageHeading,"widget-pages-help","Pages",
                "Use Preview to see a widget as it appears on the INAIR Pod. The gear opens its settings. The eye shows or hides the page. The star sets the Preferred Widget, which opens first. Use the arrows to reorder.\n\nReset page order restores the default order and keeps hidden pages hidden. Show all pages reveals every page and keeps your order."),lp(-1,-2,0));
        pagesHeader.addView(copy("Preview opens a page · Eye shows or hides · Star sets Preferred Widget · Arrows reorder",12),lp(-1,-2,0));
        visibilityFilter=new WidgetVisibilityFilter(this,value->{selectedFilter=value;refreshRows();});
        pagesHeader.addView(visibilityFilter,lp(-1,-2,8));
        reorderHint=copy("Switch to All to reorder.",12);reorderHint.setTag("widget-filter-hint");pagesHeader.addView(reorderHint,lp(-1,-2,4));
        pagesHeader.addView(resetActions("widget-page-reset-order","Reset page order","widget-page-show-all","Show all pages",
                "Reset page order?","Pages return to the default order. Which pages are shown or hidden does not change.",()->WidgetNavigationSettings.resetPageOrder(this),"Could not reset page order.",
                "Show all pages?","Every widget page becomes visible. Page order, your Preferred Widget and widget content are kept.",()->WidgetNavigationSettings.showAllPages(this),"Could not show all pages."),lp(-1,-2,8));
        pageRows=new OrderGrid(this);pageRows.setTag("widget-page-rows");
        pagesList.addView(pageRows,lp(-1,-2,8));
        shortcutSection=column();shortcutSection.setTag("widget-shortcut-section");
        shortcutHeading=heading("Navigation shortcuts",16);
        shortcutSection.addView(titleRow(shortcutHeading,"widget-shortcuts-help","Navigation shortcuts",
                "Choose which buttons appear on the Pod’s Widget Navigation page. Use the eye to show or hide a shortcut button while keeping its widget page available. Use the arrows to reorder the buttons.\n\nShow all shortcuts restores buttons for pages that are shown. Reset shortcut order keeps your visibility choices."),lp(-1,-2,0));
        shortcutSection.addView(copy("Hiding a shortcut button does not hide its widget page.",12),lp(-1,-2,0));
        shortcutSection.addView(resetActions("widget-shortcut-reset-order","Reset shortcut order","widget-shortcut-show-all","Show all shortcuts",
                "Reset shortcut order?","Navigation shortcut buttons return to the default order. Which buttons are shown or hidden does not change.",()->WidgetNavigationSettings.resetShortcutOrder(this),"Could not reset shortcut order.",
                "Show all shortcuts?","Hidden shortcut buttons are shown again for enabled pages only. Hidden pages stay hidden and shortcut order is kept.",()->WidgetNavigationSettings.showAllShortcuts(this),"Could not show all shortcuts."),lp(-1,-2,8));
        shortcutRows=new OrderGrid(this);shortcutRows.setTag("widget-shortcut-rows");shortcutSection.addView(shortcutRows,lp(-1,-2,8));
        pagesList.addView(shortcutSection,lp(-1,-2,14));
        LinearLayout options=column();options.setTag("widget-options");
        startupControls=new WidgetStartupControls(this,true);options.addView(startupControls,lp(-1,-2,0));
        LinearLayout wakeCard=optionBody(options,"widget-wake-card",WAKE_TITLE,"widget-wake-help",
                PodUi.withRequires("Opens your Preferred Widget when the Pod wakes from sleep. The Pod must be unlocked and used on its own, with no external display connected.\n",PodUi.NEEDS_TOOLKIT));
        Switch wake=new Switch(this);wake.setTag("widget-wake-switch");wake.setText(R.string.widget_wake_label);styleDeckSwitch(wake);
        wake.setChecked(WidgetWakeSettings.enabled(this));wake.setOnCheckedChangeListener((button,checked)->{
            WidgetWakeSettings.save(this,checked);PrivilegeBridge.get(this).configureWidgetWake(checked);
        });wakeCard.addView(wake,lp(-1,-2,0));
        // The page indicator (chevrons and page number) at the bottom of the widgets; also on the Pod's Widget setup page.
        LinearLayout indicatorCard=optionBody(options,"widget-indicator-card",INDICATOR_TITLE,"widget-indicator-help",
                choicesHelp(this,INDICATOR_INTRO,PageIndicator.LABELS,TOUCH_CHOICES,INDICATOR_NOTE));
        PodUi.Selector indicator=new PodUi.Selector(this,INDICATOR_TITLE,index->{
            PageIndicator.set(this,index);PrivilegeBridge.get(this).configurePodPageIndicator(index);
        });
        indicator.setTag("widget-indicator-selector");indicator.setOptions(PageIndicator.LABELS);
        indicator.setTriggerHeight(ScreenshotStyleRow.HEIGHT_DP);indicator.setSelectedIndex(PageIndicator.get(this));
        indicatorCard.addView(indicator,lp(-1,-2,0));
        // The status row (battery, Wi-Fi) at the top of the widgets; also on the Pod's Widget setup page.
        LinearLayout statusCard=optionBody(options,"widget-status-card",STATUS_TITLE,"widget-status-help",
                choicesHelp(this,STATUS_INTRO,StatusRowMode.LABELS,TOUCH_CHOICES,STATUS_NOTE));
        PodUi.Selector statusRow=new PodUi.Selector(this,STATUS_TITLE,index->{
            StatusRowMode.set(this,index);PrivilegeBridge.get(this).configurePodStatusRow(index);
        });
        statusRow.setTag("widget-status-selector");statusRow.setOptions(StatusRowMode.LABELS);
        statusRow.setTriggerHeight(ScreenshotStyleRow.HEIGHT_DP);statusRow.setSelectedIndex(StatusRowMode.get(this));
        statusCard.addView(statusRow,lp(-1,-2,0));
        LinearLayout closeCard=optionBody(options,"widget-close-card",WidgetCloseButton.TITLE,"widget-close-help",
                "On touch shows the X when a widget opens and for three seconds after your last touch. Tap a visible X to exit. Sketchpad has Exit in its Tools menu.");
        PodUi.Selector close=new PodUi.Selector(this,WidgetCloseButton.TITLE,index->{
            WidgetCloseButton.set(this,index);PrivilegeBridge.get(this).configurePodCloseButton(index);
        });
        close.setTag("widget-close-selector");close.setOptions(WidgetCloseButton.LABELS);
        close.setTriggerHeight(ScreenshotStyleRow.HEIGHT_DP);close.setSelectedIndex(WidgetCloseButton.get(this));
        closeCard.addView(close,lp(-1,-2,0));
        // Volume ring and % on INAIR's own Pod screen (widgets closed) while the volume buttons change it.
        Switch volumeOverlay=new Switch(this);volumeOverlay.setTag("widget-volume-overlay-switch");
        volumeOverlay.setText(PodVolumeOverlaySettings.TITLE);styleDeckSwitch(volumeOverlay);
        volumeOverlay.setChecked(PodVolumeOverlaySettings.enabled(this));
        volumeOverlay.setOnCheckedChangeListener((button,checked)->{
            PodVolumeOverlaySettings.save(this,checked);PrivilegeBridge.get(this).configurePodVolumeOverlay(checked);
        });
        LinearLayout volumeCard=optionBody(options,"widget-volume-overlay-card",volumeOverlay,null);
        volumeCard.addView(copy(PodVolumeOverlaySettings.SUMMARY,12),lp(-1,-2,0));
        // Same saved setting and helper call as Button remapping's card; both read it on resume.
        // Mirrors Button remapping's card: the titled switch sits beside its help icon.
        shotSwitch=new Switch(this);shotSwitch.setTag("widget-deck-screenshot-switch");shotSwitch.setText(SCREENSHOTS_TITLE);styleDeckSwitch(shotSwitch);
        shotSwitch.setChecked(WidgetScreenshotSettings.enabled(this));shotSwitch.setOnCheckedChangeListener((button,checked)->{
            if(WidgetScreenshotSettings.enabled(this)==checked)return;
            WidgetScreenshotSettings.save(this,checked);PrivilegeBridge.get(this).configureWidgetScreenshot(checked);
            if(shotStyle!=null)shotStyle.refresh();
        });
        LinearLayout shots=optionBody(options,"widget-screenshots-card",shotSwitch,
                help("widget-screenshots-help",SCREENSHOTS_TITLE,WidgetScreenshotSettings.helpText(this)));
        TextView styleLabel=PodUi.readingText(this,PodWidgetSetupLayout.CAPTURE_TITLE,14,PodUi.TEXT);
        styleLabel.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        // Label and dropdown share a line unless the card is too narrow; styles are explained in help.
        shotStyle=new ScreenshotStyleRow(this,"widget-deck-screenshot-style",styleLabel);
        shots.addView(shotStyle,lp(-1,-2,0));
        TextView shotWarning=copy(WidgetScreenshotSettings.PRIVACY,12);shotWarning.setTextColor(PodUi.WARNING);
        shots.addView(shotWarning,lp(-1,-2,8));
        PinnedHeaderScroll pinned=new PinnedHeaderScroll(this,pagesHeader,pagesList,scroll);
        pinned.setTag("widget-pages-column");
        pinned.setPadding(dp(24),0,0,0);
        DeckPanes panes=new DeckPanes(this,pinned,pagesList,options);
        panes.setTag("widget-deck-columns");
        root.addView(panes,new LinearLayout.LayoutParams(-1,0,1));
        refreshRows();
        return root;
    }
    private void refreshRows(){
        refreshHandler.removeCallbacks(refreshRowsAction);
        if(pageRows==null)return;
        OrderGrid focusedGrid=shortcutRows.hasFocus()?shortcutRows:pageRows;
        String focusTag=orderFocusTag(focusedGrid);
        pageRows.removeAllViews();List<AppPreferences.WidgetPage> order=AppPreferences.getWidgetPageOrder(this);int visible=0,content=0;
        List<AppPreferences.WidgetPage> listed=new java.util.ArrayList<>();
        for(AppPreferences.WidgetPage page:order)if(AppPreferences.isWidgetPageEnabled(this,page))visible++;
        for(AppPreferences.WidgetPage page:order)if(page!=AppPreferences.WidgetPage.SHORTCUTS&&AppPreferences.isWidgetPageEnabled(this,page))content++;
        pageHeading.setText("Pages · "+visible+" shown, "+(order.size()-visible)+" hidden");int pageNumber=0;
        visibilityFilter.select(selectedFilter);reorderHint.setVisibility(selectedFilter==WidgetVisibilityFilter.ALL?View.GONE:View.VISIBLE);
        for(int i=0;i<order.size();i++){
            AppPreferences.WidgetPage page=order.get(i);boolean enabled=AppPreferences.isWidgetPageEnabled(this,page);if(enabled)pageNumber++;
            if(!matchesFilter(enabled))continue;
            listed.add(page);
            boolean reorder=selectedFilter==WidgetVisibilityFilter.ALL;
            WidgetPageRow row=new WidgetPageRow(this,page.label,enabled?pageNumber:0,enabled,AppPreferences.getPreferredHomeWidget(this)==page,reorder&&i>0,reorder&&i<order.size()-1,
                    ()->{setPageShown(page,!AppPreferences.isWidgetPageEnabled(this,page));applyPageConfiguration();},
                    ()->{if(!AppPreferences.isWidgetPageEnabled(this,page))setPageShown(page,true);AppPreferences.setPreferredHomeWidget(this,page);applyPageConfiguration();},
                    ()->movePage(order,page,-1),()->movePage(order,page,1));
            row.setRowMoves(offset->movePage(order,page,offset),reorder?i:0,reorder?order.size()-i-1:0);
            row.setToggleAllowed(!enabled||page==AppPreferences.WidgetPage.SHORTCUTS||content>1,"Keep one widget visible.");
            if(!reorder){row.up.setContentDescription("Switch to All to reorder "+page.label);row.down.setContentDescription("Switch to All to reorder "+page.label);}
            row.setTag("widget-page-"+page.id);row.nameTarget.setTag("widget-name-"+page.id);row.favorite.setTag("widget-preferred-"+page.id);
            row.up.setTag("widget-up-"+page.id);row.down.setTag("widget-down-"+page.id);row.eye.setTag("widget-eye-"+page.id);
            row.rowUp.setTag("widget-row-up-"+page.id);row.rowDown.setTag("widget-row-down-"+page.id);
            row.setPreviewAction(()->openPreview(page));row.preview.setTag("widget-preview-"+page.id);
            Runnable settings=settingsAction(page);
            // The gear is independent of visibility, so hidden pages stay configurable.
            if(settings!=null){row.setSettingsAction(page.label+" settings",settings);if(row.settings!=null)row.settings.setTag("widget-settings-"+page.id);}
            pageRows.addView(row,lp(-1,-2,0));
        }
        listedPages=listed;
        if(pageRows.getChildCount()==0)addEmpty(pageRows);
        refreshShortcuts();
        refreshResetActions();
        restoreOrderFocus(focusedGrid,focusTag,visibilityFilter);
    }

    /** Keep the control's identity across a row rebuild, including the delayed preference notification. */
    static String orderFocusTag(View owner){
        View focus=owner.findFocus();
        return focus!=null&&focus.getTag() instanceof String tag?tag:null;
    }

    static void restoreOrderFocusAfterLayout(OrderGrid grid,String tag,WidgetVisibilityFilter filter){
        if(tag==null)return;
        // PinnedHeaderScroll attaches the filter during measurement. Restore once after it and the rows are laid out.
        androidx.core.view.OneShotPreDrawListener.add(grid,()->restoreOrderFocus(grid,tag,filter));
    }

    static void restoreOrderFocus(OrderGrid grid,String tag,WidgetVisibilityFilter filter){
        if(tag==null)return;
        if(focusControl(filter.findViewWithTag(tag)))return;
        View target=grid.findViewWithTag(tag);
        if(focusControl(target))return;
        // A saved row arrow is detached in portrait. Find its original tile across recreation as well.
        for(int i=0;i<grid.getChildCount();i++){
            if(!(grid.getChildAt(i) instanceof WidgetPageRow row))continue;
            boolean rowUp=tag.equals(row.rowUp.getTag()),rowDown=tag.equals(row.rowDown.getTag());
            if(rowUp||rowDown){
                if(focusControl(rowUp?row.rowDown:row.rowUp)||focusControl(rowUp?row.up:row.down)
                        ||focusControl(rowUp?row.down:row.up))return;
            }else if(target==null||row.findViewWithTag(tag)!=target)continue;
            else if(target==row.up||target==row.down){
                boolean earlier=target==row.up;
                if(focusControl(earlier?row.down:row.up)||focusControl(earlier?row.rowUp:row.rowDown)
                        ||focusControl(earlier?row.rowDown:row.rowUp))return;
            }
            if(focusControl(row.eye)||focusControl(row.settings)||focusControl(row.preview))return;
            break;
        }
        // A visibility change can remove the row from the active filter.
        for(int i=0;i<filter.getChildCount();i++){
            View segment=filter.getChildAt(i);
            if(segment.isSelected()){focusControl(segment);return;}
        }
    }

    private static boolean focusControl(View target){
        return target!=null&&target.isEnabled()&&target.getVisibility()==View.VISIBLE&&target.isFocusable()&&target.requestFocus();
    }

    static void announceOrder(OrderGrid grid,String rowTag,String label){
        View row=grid.findViewWithTag(rowTag);
        int index=grid.indexOfChild(row);
        if(index>=0) grid.announceForAccessibility(label+", position "+(index+1)+" of "+grid.getChildCount());
    }

    /** Each reset/show-all greys out when it would change nothing, matching Button remapping. */
    private void refreshResetActions(){
        WidgetNavigationState state=WidgetNavigationSettings.snapshot(this);
        enableReset("widget-page-reset-order",!WidgetNavigationSettings.pageOrderIsDefault(this));
        enableReset("widget-page-show-all",!WidgetNavigationSettings.allPagesShown(this));
        enableReset("widget-shortcut-reset-order",!WidgetNavigationSettings.shortcutOrderIsDefault(state));
        enableReset("widget-shortcut-show-all",!WidgetNavigationSettings.allShortcutsShown(state));
    }
    private void enableReset(String tag,boolean enabled){Button button=resetButtons.get(tag);if(button!=null)button.setEnabled(enabled);}
    private Runnable settingsAction(AppPreferences.WidgetPage page){
        if(page==AppPreferences.WidgetPage.SKETCHPAD)return ()->startActivity(new Intent(this,SketchpadSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.QR)return ()->startActivity(new Intent(this,QrCardSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.ANDROID)return ()->startActivity(new Intent(this,AndroidWidgetSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.SENSORS)return ()->startActivity(new Intent(this,UtilitiesSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.CAMERA)return ()->startActivity(new Intent(this,CameraSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.REMOTE_CONTROLS)return ()->startActivity(new Intent(this,RemoteControlsSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.POD_SETTINGS)return ()->startActivity(new Intent(this,PodSettingsActivity.class));
        if(page==AppPreferences.WidgetPage.WALLPAPER)return ()->startActivity(new Intent(this,WallpaperSettingsActivity.class));
        return null;
    }
    private boolean matchesFilter(boolean shown){return selectedFilter==WidgetVisibilityFilter.ALL||(selectedFilter==WidgetVisibilityFilter.SHOWN)==shown;}
    private void addEmpty(OrderGrid list){TextView empty=copy(selectedFilter==WidgetVisibilityFilter.HIDDEN?"Nothing hidden.":"Nothing shown.",13);empty.setPadding(dp(12),dp(16),dp(12),dp(16));list.addView(empty,lp(-1,-2,0));}
    private void setPageShown(AppPreferences.WidgetPage page,boolean shown){
        boolean accepted=page==AppPreferences.WidgetPage.SHORTCUTS?AppPreferences.setWidgetPageEnabled(this,page,shown)
                :WidgetNavigationSettings.apply(this,WidgetNavigationSettings.snapshot(this).wire(),shown?WidgetNavigationState.SHOW_PAGE:WidgetNavigationState.HIDE_PAGE,page.id,null);
        if(!accepted)Toast.makeText(this,"Keep at least one widget page visible.",Toast.LENGTH_SHORT).show();
        else pageRows.announceForAccessibility(page.label+(shown?" shown":" hidden"));
    }
    private void refreshShortcuts(){
        WidgetNavigationState state=WidgetNavigationSettings.snapshot(this);shortcutSection.setVisibility(state.independent?View.VISIBLE:View.GONE);
        shortcutRows.removeAllViews();if(!state.independent)return;
        String expected=state.wire();
        int[] ids=java.util.Arrays.stream(state.shortcuts).filter(id->id!=WidgetPages.SHORTCUTS).toArray();int shownCount=0;
        for(int id:ids)if(WidgetNavigationState.contains(state.enabled,id)&&!WidgetNavigationState.contains(state.hidden,id))shownCount++;
        shortcutHeading.setText("Navigation shortcuts - "+shownCount+" shown, "+(ids.length-shownCount)+" hidden");
        for(int i=0;i<ids.length;i++){
            int id=ids[i];boolean pageEnabled=WidgetNavigationState.contains(state.enabled,id),shown=pageEnabled&&!WidgetNavigationState.contains(state.hidden,id);
            if(!matchesFilter(shown))continue;
            AppPreferences.WidgetPage page=AppPreferences.WidgetPage.fromId(id);boolean reorder=selectedFilter==WidgetVisibilityFilter.ALL;
            WidgetPageRow row=new WidgetPageRow(this,page.label,0,shown,false,reorder&&i>0,reorder&&i<ids.length-1,
                    ()->{WidgetNavigationSettings.apply(this,expected,shown?WidgetNavigationState.HIDE_SHORTCUT:WidgetNavigationState.SHOW_SHORTCUT,id,null);applyPageConfiguration();},
                    ()->{},()->moveShortcut(expected,id,-1),()->moveShortcut(expected,id,1));
            row.setRowMoves(offset->moveShortcut(expected,id,offset),reorder?i:0,reorder?ids.length-i-1:0);
            row.asShortcut(pageEnabled);row.setTag("widget-shortcut-"+id);row.eye.setTag("widget-shortcut-eye-"+id);
            if(!reorder){row.up.setContentDescription("Switch to All to reorder "+page.label+" shortcut");row.down.setContentDescription("Switch to All to reorder "+page.label+" shortcut");}
            row.up.setTag("widget-shortcut-up-"+id);row.down.setTag("widget-shortcut-down-"+id);
            row.rowUp.setTag("widget-shortcut-row-up-"+id);row.rowDown.setTag("widget-shortcut-row-down-"+id);
            shortcutRows.addView(row,lp(-1,-2,0));
        }
        if(shortcutRows.getChildCount()==0)addEmpty(shortcutRows);
    }
    private void moveShortcut(String expected,int id,int offset){
        if(selectedFilter!=WidgetVisibilityFilter.ALL)return;
        if(!WidgetNavigationSettings.swapShortcut(this,expected,id,offset)){refreshRows();return;}
        applyPageConfiguration();
        announceOrder(shortcutRows,"widget-shortcut-"+id,AppPreferences.WidgetPage.fromId(id).label);
    }
    private void movePage(List<AppPreferences.WidgetPage> expected,AppPreferences.WidgetPage page,int offset){
        if(selectedFilter!=WidgetVisibilityFilter.ALL)return;
        if(!AppPreferences.swapWidgetPages(this,expected,page,offset)){refreshRows();return;}
        applyPageConfiguration();
        announceOrder(pageRows,"widget-page-"+page.id,page.label);
    }
    private void applyPageConfiguration(){
        PrivilegeBridge bridge=PrivilegeBridge.get(this);if(bridge.isConnected())bridge.setPodWidgetDeckPages(AppPreferences.getEnabledWidgetPageIds(this));
        ControlOverlayService.refreshWidgetDeckPolicy(this);ControlOverlayService.refreshHomeButtonPolicy(this);refreshRows();
    }
    private View resetActions(String firstTag,String firstLabel,String secondTag,String secondLabel,
            String firstTitle,String firstMessage,java.util.function.BooleanSupplier firstApi,String firstError,
            String secondTitle,String secondMessage,java.util.function.BooleanSupplier secondApi,String secondError){
        Button first=PodUi.pageButton(this,firstLabel,false),second=PodUi.pageButton(this,secondLabel,false);
        for(Button b:new Button[]{first,second}){b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14f*PodUi.scale(this));b.setMaxLines(2);}
        first.setTag(firstTag);second.setTag(secondTag);resetButtons.put(firstTag,first);resetButtons.put(secondTag,second);
        first.setOnClickListener(v->confirmDeckChange(firstTitle,firstMessage,deckAction(firstApi,firstError)));
        second.setOnClickListener(v->confirmDeckChange(secondTitle,secondMessage,deckAction(secondApi,secondError)));
        ResetActions row=new ResetActions(this);row.addView(first);row.addView(second);return row;
    }
    private Runnable deckAction(java.util.function.BooleanSupplier api,String error){
        return ()->{if(api.getAsBoolean()){applyPageConfiguration();Toast.makeText(this,"Widget Deck updated",Toast.LENGTH_SHORT).show();}else Toast.makeText(this,error,Toast.LENGTH_SHORT).show();};
    }
    private void confirmDeckChange(String title,String message,Runnable action){
        ToolkitDialog.builder(this).setTitle(title).setMessage(message)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton("Confirm",(dialog,which)->action.run()).show();
    }
    private void setupLabel(Button button,String label,Drawable icon){
        icon.setBounds(0,0,dp(24),dp(24));SpannableString text=new SpannableString("\uFFFC "+label);
        text.setSpan(new SetupIconSpan(icon),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new ReplacementSpan(){
            @Override public int getSize(android.graphics.Paint paint,CharSequence value,int start,int end,android.graphics.Paint.FontMetricsInt metrics){return dp(8);}
            @Override public void draw(android.graphics.Canvas canvas,CharSequence value,int start,int end,float x,int top,int y,int bottom,android.graphics.Paint paint){}
        },1,2,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(text);button.setContentDescription(label);
    }
    private void styleDeckSwitch(Switch control){
        // Shared switch colors: on is a white thumb on blue, off a gray thumb on dark gray.
        PodUi.styleSwitch(control);control.setMinimumHeight(dp(48));
        PodUi.hoverSelf(control);  // Hover
    }
    /** Section title with a 48dp help icon; the long explanation lives in the dialog, not the page. */
    private View titleRow(TextView title,String tag,String helpTitle,CharSequence message){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(48),dp(48));p.setMarginStart(dp(4));
        row.addView(help(tag,helpTitle,message),p);
        return row;
    }
    private View help(String tag,String title,CharSequence message){
        View help=new WidgetHelpIcon(this);help.setTag(tag);
        help.setContentDescription(title+" help");help.setTooltipText(title+" help");
        help.setOnClickListener(v->ToolkitDialog.builder(this).setTitle(title).setMessage(message).setPositiveButton("Done",null).show());
        return help;
    }
    // The help names the menu's choices in bold, as a list (it read like "When touched" was a sentence).
    static final String INDICATOR_INTRO="The arrows and page number at the bottom of the Pod’s widget screen.";
    static final String STATUS_INTRO="The battery and Wi-Fi icons at the top of the Pod’s widget screen.";
    static final String[] TOUCH_CHOICES={"always shown.","shown for 3 seconds after each touch on the Pod’s screen, then hidden.","never shown."};
    static final String INDICATOR_NOTE="With it hidden you can still change pages: swipe left or right, or press a volume button. Hold Volume Up for the first page or Volume Down for the last.\n\nYou can also change this on the Pod, in Pod Settings → Widget setup.";
    static final String STATUS_NOTE="Back and Close stay available either way.\n\nYou can also change this on the Pod, in Pod Settings → Widget setup.";

    /** What a setting controls, "Choices" with each menu choice in bold as a bullet, then a note. */
    static CharSequence choicesHelp(Context context,String intro,String[] labels,String[] meanings,String note){
        android.text.SpannableStringBuilder text=new android.text.SpannableStringBuilder(intro).append("\n\n");
        int heading=text.length();
        text.append("Choices");
        text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),heading,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.append('\n');
        for(int i=0;i<labels.length;i++){
            int start=text.length();
            text.append(labels[i]).append(':');
            text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),start,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.append(' ').append(meanings[i]).append('\n');
            text.setSpan(new android.text.style.BulletSpan(PodUi.dp(context,8),PodUi.TEXT,PodUi.dp(context,2)),
                    start,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text.append('\n').append(note);
    }

    private LinearLayout optionBody(LinearLayout options,String tag,String title,String helpTag,CharSequence message){
        return optionBody(options,tag,heading(title,14),help(helpTag,title,message));
    }
    private LinearLayout optionBody(LinearLayout options,String tag,TextView title,View help){
        LinearLayout card=column();card.setTag(tag);
        options.addView(card,lp(-1,-2,12));
        return WidgetOptionCard.attach(card,title,help);
    }
    private LinearLayout column(){LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);return layout;}
    private TextView heading(String value,float size){TextView text=PodUi.readingText(this,value,size,PodUi.TEXT);text.setTypeface(Typeface.DEFAULT,Typeface.BOLD);text.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);return text;}
    private TextView copy(String value,float size){TextView text=PodUi.readingText(this,value,size,PodUi.SECONDARY);text.setLineSpacing(0,1.08f);return text;}
    private int dp(float value){return PodUi.dp(this,value);}
    private LinearLayout.LayoutParams lp(int width,int height,int top){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width<0?width:dp(width),height<0?height:dp(height));p.topMargin=dp(top);return p;}

    private static final class SetupIconSpan extends ReplacementSpan {
        private final Drawable icon;private final android.graphics.Paint.FontMetricsInt font=new android.graphics.Paint.FontMetricsInt();
        SetupIconSpan(Drawable icon){this.icon=icon;}
        @Override public int getSize(android.graphics.Paint paint,CharSequence text,int start,int end,android.graphics.Paint.FontMetricsInt metrics){
            if(metrics!=null){paint.getFontMetricsInt(metrics);int center=(metrics.ascent+metrics.descent)/2,half=icon.getBounds().height()/2;
                metrics.ascent=Math.min(metrics.ascent,center-half);metrics.descent=Math.max(metrics.descent,center+half);metrics.top=metrics.ascent;metrics.bottom=metrics.descent;}
            return icon.getBounds().width();
        }
        @Override public void draw(android.graphics.Canvas canvas,CharSequence text,int start,int end,float x,int top,int y,int bottom,android.graphics.Paint paint){
            paint.getFontMetricsInt(font);int saved=canvas.save();canvas.translate(x,y+(font.ascent+font.descent-icon.getBounds().height())/2f);icon.draw(canvas);canvas.restoreToCount(saved);
        }
    }
    /** Give the arrangement its usable cell width before making room for a separate options pane. */
    @android.annotation.SuppressLint("ViewConstructor") // Created with the existing arrangement and options views.
    static final class DeckPanes extends LinearLayout {
        private final PinnedHeaderScroll arrangement;
        private final LinearLayout list, options;
        private final ToolkitScrollView optionScroll;
        private final android.widget.FrameLayout.LayoutParams beside=new android.widget.FrameLayout.LayoutParams(-1,-2);
        private final LayoutParams below=new LayoutParams(-1,-2);
        private final int side, gap, listRailAndTrim, optionRail, minOptionWidth, preferredOptions;
        private Boolean split;

        DeckPanes(Context context, PinnedHeaderScroll arrangement, LinearLayout list, LinearLayout options) {
            super(context);
            this.arrangement=arrangement;
            this.list=list;
            this.options=options;
            side=PodUi.dp(context,24);
            gap=PodUi.dp(context,12);
            listRailAndTrim=PodUi.dp(context,ScrollRailMetrics.GUTTER)+list.getPaddingRight();
            optionRail=2*side+PodUi.dp(context,ScrollRailRule.BAR_DP);
            minOptionWidth=PodUi.dp(context,248)+optionRail;
            preferredOptions=PodUi.dp(context,320);
            setOrientation(HORIZONTAL);
            addView(arrangement,new LayoutParams(0,-1,1));
            optionScroll=new ToolkitScrollView(context);
            optionScroll.setTag("widget-options-scroll");
            optionScroll.setPalette(PodUi.SURFACE_RAISED,PodUi.BORDER,PodUi.BLUE);
            optionScroll.setAdaptiveRailPadding(side);
            optionScroll.setSideGap(side);
            LayoutParams optionParams=new LayoutParams(preferredOptions,-1);
            optionParams.setMarginStart(gap);
            addView(optionScroll,optionParams);
        }

        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=MeasureSpec.getSize(widthSpec);
            int columns=OrderGrid.columnsFor(Math.max(0,width-side-listRailAndTrim),getContext());
            int listWidth=columns*PodUi.dp(getContext(),OrderGrid.MIN_CELL_DP)
                    +(columns-1)*PodUi.dp(getContext(),ColumnGrid.GAP_DP);
            int room=width-side-listRailAndTrim-listWidth-gap;
            boolean next=columns>=2&&room>=minOptionWidth;
            if(split==null||split!=next){
                // A hidden scroller cannot undo spacing it tightened in its last measure.
                if(split!=null)(split?optionScroll:arrangement.scroll()).restoreLayoutGaps();
                split=next;
                View focus=options.findFocus();
                if(options.getParent() instanceof ViewGroup parent)parent.removeView(options);
                if(next){
                    optionScroll.addView(options,beside);
                }else{
                    below.topMargin=PodUi.dp(getContext(),16);
                    list.addView(options,below);
                }
                optionScroll.setVisibility(next?VISIBLE:GONE);
                arrangement.scroll().setAdaptiveRailPadding(next?0:side);
                arrangement.scroll().setSideGap(next?0:side);
                if(focus!=null)focus.requestFocus();
            }
            if(next)((LayoutParams)optionScroll.getLayoutParams()).width=Math.min(preferredOptions,room);
            super.onMeasure(widthSpec,heightSpec);
        }
    }

    /** Two 48dp buttons side by side when there is room, otherwise stacked, with an 8dp gap. */
    static final class ResetActions extends ViewGroup {
        private boolean stacked;
        ResetActions(Context c){super(c);}
        @Override protected void onMeasure(int width,int height){
            int w=MeasureSpec.getSize(width),gap=PodUi.dp(getContext(),8),row=PodUi.dp(getContext(),48);
            // Side by side whenever each half holds its button's label.
            int natural=0,unspecified=MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED);
            for(int i=0;i<getChildCount();i++){getChildAt(i).measure(unspecified,unspecified);natural=Math.max(natural,getChildAt(i).getMeasuredWidth());}
            stacked=(w-gap)/2<natural;int childWidth=stacked?w:(w-gap)/2;
            for(int i=0;i<getChildCount();i++)getChildAt(i).measure(MeasureSpec.makeMeasureSpec(childWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(row,MeasureSpec.EXACTLY));
            setMeasuredDimension(w,resolveSize(stacked?row*2+gap:row,height));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            int gap=PodUi.dp(getContext(),8),row=PodUi.dp(getContext(),48);
            for(int i=0;i<getChildCount();i++){View child=getChildAt(i);int x=stacked?0:i*(child.getMeasuredWidth()+gap),y=stacked?i*(row+gap):0;
                child.layout(x,y,x+child.getMeasuredWidth(),y+row);}
        }
    }
    static final class SetupActions extends ViewGroup {
        private int columns;
        SetupActions(Context c){super(c);}
        @Override protected void onMeasure(int width,int height){
            int w=MeasureSpec.getSize(width),gap=PodUi.dp(getContext(),8),row=PodUi.dp(getContext(),48);
            columns=w<PodUi.dp(getContext(),320)?1:w<PodUi.dp(getContext(),560)?2:3;
            for(int i=0;i<getChildCount();i++){int childWidth=columns==2&&i==2?w:(w-gap*(columns-1))/columns;
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(childWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(row,MeasureSpec.EXACTLY));}
            int rows=(getChildCount()+columns-1)/columns;setMeasuredDimension(w,resolveSize(rows*row+(rows-1)*gap,height));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            int gap=PodUi.dp(getContext(),8),row=PodUi.dp(getContext(),48);for(int i=0;i<getChildCount();i++){View child=getChildAt(i);int y=i/columns*(row+gap),x=i%columns*(child.getMeasuredWidth()+gap);
                child.layout(x,y,x+child.getMeasuredWidth(),y+row);}
        }
    }
}
