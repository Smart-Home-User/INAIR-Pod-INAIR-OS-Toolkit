package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic library/power states only. No installed providers, real settings, input or Root grant. */
public final class WidgetPickerInstrumentation extends Instrumentation {
    private boolean keyboardOnly, catalogOnly;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        String fixture = args == null ? "" : args.getString("fixture","");
        keyboardOnly = "widgetSearch917".equals(fixture);
        catalogOnly = "catalog999".equals(fixture);
        start();
    }
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        check(!rikka.shizuku.Shizuku.pingBinder(),"No real Shizuku for synthetic tests");
        if(keyboardOnly){
            main(this::searchKeyboard);
            result.putString("result","PASS: widget picker uses the saved Compact keyboard, filters by app-name prefix and keeps the query after Back");
            finish(-1,result);return;
        }
        main(()->{picker();missingRefreshGuards();providerSelection();previewSources();sizeRenders();presentationStates();disconnect();});
        checkHelperProcess();
        if (catalogOnly) {
            result.putString("result","PASS: live catalog, exact component registration, recovery marker, previews, layout, search, disabled entries and shell-UID process check");
            finish(-1,result);return;
        }
        int[] loading=new int[1];main(()->{try{loading[0]=WidgetLoadingChecks.run(getTargetContext());}catch(Exception e){throw new RuntimeException(e);}});
        result.putString("result","PASS: responsive unified catalogue, exact provider selection, registered and declared preview layouts/images, one-tap declared widget action, declaration/package guards and durable restore marker, lazy previews/search/empty/disabled states, lifecycle cleanup, synthetic 1080p/4K/SBS/window renders; bounded disconnect guards without hardware mutations; shell-UID process check and "+loading[0]+" widget loading checks");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}

    // The app cannot reliably enumerate processes on recent Android versions.
    // Run this part of both fixtures with the helper's shell identity, only on the QA emulator.
    private void checkHelperProcess() throws Exception {
        String apk = getTargetContext().getApplicationInfo().sourceDir;
        String test = getContext().getApplicationInfo().sourceDir;
        String cmd = "/system/bin/app_process -Djava.class.path=" + apk + ":" + test
                + " /system/bin app.inairos.toolkit.WidgetLoadingChecks";
        try (var input = new android.os.ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(cmd));
             var reader = new java.io.BufferedReader(new java.io.InputStreamReader(input))) {
            check(reader.lines().anyMatch("WIDGET_PROCESS_OK"::equals), "Shell helper identifies running and absent widget processes");
        }
    }

    private void searchKeyboard() {
        Context context = getTargetContext();
        var prefs = context.getSharedPreferences(DrawerPrefs.STORE, Context.MODE_PRIVATE);
        boolean hadChoice = prefs.contains(DrawerPrefs.SEARCH_KEYBOARD);
        int saved = DrawerPrefs.searchKeyboard(context);
        AndroidWidgetPicker picker = null;
        try {
            check(DrawerPrefs.setSearchKeyboard(context, DrawerPrefs.KEYBOARD_COMPACT), "Select shared compact keyboard");
            var example = new AndroidWidgetPicker.Item("Photo Studio", "qa.photo", "Photo widget",
                    "Available", "", "", "", true, new ColorDrawable(Color.GRAY), new ColorDrawable(Color.GRAY),
                    () -> null, () -> {});
            picker = new AndroidWidgetPicker(context, java.util.List.of(example), null);
            DrawerKeypad keypad = picker.panel.findViewWithTag(DrawerKeypad.TAG);
            check(keypad != null && picker.search.performClick() && keypad.getVisibility() == View.VISIBLE
                            && keypad.compact() && !picker.search.getShowSoftInputOnFocus(),
                    "Widget search opens the shared Compact built-in keyboard");
            check(keypad.findViewWithTag(DrawerKeypad.KEY_TAG + "p").performClick()
                            && "p".contentEquals(picker.search.getText()) && picker.rows.groups.size() == 1,
                    "The keyboard types into the widget app-name filter");
            picker.onBackPressed();
            check(keypad.getVisibility() == View.GONE && "p".contentEquals(picker.search.getText()),
                    "Back dismisses the keyboard and keeps the search");
        } finally {
            if (picker != null) picker.dismiss();
            var restore = prefs.edit();
            if (hadChoice) restore.putInt(DrawerPrefs.SEARCH_KEYBOARD, saved);
            else restore.remove(DrawerPrefs.SEARCH_KEYBOARD);
            check(restore.commit(), "Restore prior search choice");
        }
    }
    private void picker()throws Exception{
        Context c=getTargetContext();int[] loads={0},selections={0},closes={0};
        ArrayList<AndroidWidgetPicker.Item> items=new ArrayList<>();
        for(int app=0;app<8;app++)for(int widget=0;widget<5;widget++){
            int a=app,w=widget;boolean supported=w!=4;
            items.add(new AndroidWidgetPicker.Item("Example App "+a,"synthetic."+a,"Widget "+w,
                    (w+1)+" × 1 cells · Minimum "+(110+w*50)+" × 100 dp",
                    supported?(w==1?"Tap to add · Setup required":"Tap to add widget"):"Exceeds layout limit",
                    w==2?"INAIR restricted a previous background update":"",supported?"":"Minimum 1200 × 1200 dp · Maximum layout 1024 × 1024 dp",supported,
                    new ColorDrawable(Color.rgb(94,127,153)),new ColorDrawable(Color.GRAY),
                    ()->{loads[0]++;return w==1?null:new ColorDrawable(Color.rgb(65+w*12,88,102));},()->selections[0]++));
        }
        check(AndroidWidgetPicker.columnsForWindow(810,1080)==1,"Portrait ceiling");
        check(AndroidWidgetPicker.columnsForWindow(1080,810)==2,"Landscape ceiling");
        check(AndroidWidgetPicker.columnsForWindow(1920,1080)==3,"Wide ceiling");
        check(WidgetPreviewSize.gridPlan(200,12,144,130)[0]==1,"Narrow fallback");
        check(WidgetPreviewSize.gridPlan(700,12,144,130)[0]==4,"Wide grids keep fixed cells");
        for(int[] size:new int[][]{{810,1080},{1080,810},{1920,1080},{2160,2160},{3840,2160},{3840,1080}}){
            Context geometry=geometry(c,size[0],size[1]);
            AndroidWidgetPicker picker=new AndroidWidgetPicker(geometry,items,()->closes[0]++);check(loads[0]==0,"Collapsed apps never load previews");
            picker.resize(size[0],size[1]);layout(picker.panel,picker.getWindow().getAttributes().width,picker.getWindow().getAttributes().height);
            int before=loads[0];
            check(picker.rows.columns==AndroidWidgetPicker.columnsForWindow(size[0],size[1]),"App cards use promised adaptive columns");
            save(picker.panel,"picker-apps-"+size[0]+"x"+size[1]+".png");
            AndroidWidgetPicker.Group group=picker.rows.groups.get(Math.min(picker.rows.columns-1,7));
            group.heading.performClick();layout(picker.panel,picker.panel.getWidth(),picker.panel.getHeight());
            check(loads[0]==before+5,"Only the expanded app loads its available widget previews");
            AndroidWidgetPicker.Grid grid=group.grid;
            int expected=WidgetPreviewSize.gridPlan(grid.getWidth(),PodUi.dp(geometry,12),PodUi.dp(geometry,WidgetPreviewSize.GRID_CELL_DP),
                    PodUi.dp(geometry,WidgetPreviewSize.GRID_MIN_CELL_DP))[0];
            check(grid.columns==expected,"Measured widget columns at "+size[0]+"x"+size[1]);
            check(group.details.getWidth()==picker.rows.getWidth(),"Expanded widgets span full library width");
            check(picker.rows.indexOfChild(group.details)==picker.rows.indexOfChild((View)group.heading.getParent())+1,"Details immediately follow selected app row");
            check(picker.scroll.getHeight()>0,"A bounded list remains visible in short windows");
            if(size[1]>=PodUi.dp(geometry,600))check(picker.scroll.getHeight()>PodUi.dp(geometry,300),"Tall window exceeds old list cap");
            for(int i=0;i<grid.getChildCount();i++){
                ViewGroup row=(ViewGroup)grid.getChildAt(i);
                for(int j=0;j<row.getChildCount();j++){View card=row.getChildAt(j);
                    check(card instanceof AndroidWidgetPicker.Card,"Rows hold only widget cards, no filler views");
                    check(card.getWidth()>=Math.min(PodUi.dp(geometry,WidgetPreviewSize.GRID_MIN_CELL_DP),grid.getWidth()),"Tiles remain readable");
                    check(card.getTop()==0,"Cards are top-aligned, never stretched to a neighbour");
                    check(card.getRight()<=grid.getWidth(),"No tile overlaps reserved rail gutter");
                }
            }
            check(!grid.cards.get(4).isEnabled(),"Unsupported widget remains disabled");
            save(picker.panel,"picker-"+size[0]+"x"+size[1]+".png");
            AndroidWidgetPicker.Group other=picker.rows.groups.get(7);
            other.heading.performClick();layout(picker.panel,picker.panel.getWidth(),picker.panel.getHeight());
            check(picker.rows.opened==other&&grid.cards.isEmpty(),"Selecting another app closes/releases old previews");
            check(other.heading.getContentDescription().toString().contains("expanded"),"Selected app is identified");
            other.heading.performClick();layout(picker.panel,picker.panel.getWidth(),picker.panel.getHeight());
            check(other.grid.cards.isEmpty()&&picker.rows.opened==null,"Retap collapses active app");
            picker.dismiss();loads[0]=0;
            check(picker.rows.getChildCount()==0&&picker.rows.groups.isEmpty(),"Dismiss releases all cards");
            check(!((Handler)field(picker,"updates")).hasCallbacks((Runnable)field(picker,"filterAction")),"Dismiss clears search work");
        }
        AndroidWidgetPicker picker=new AndroidWidgetPicker(c,items,()->closes[0]++);
        picker.search.setText("Example App 7");invoke(picker,"filter");check(picker.rows.groups.size()==1,"Search filters apps");
        layout(picker.panel,PodUi.dp(c,800),PodUi.dp(c,680));
        check(picker.rows.opened!=null,"Search opens one matching group, not all");
        View chosen=picker.rows.opened.grid.cards.get(0);chosen.performClick();chosen.performClick();check(selections[0]==1,"One selection only");
        AndroidWidgetPicker empty=new AndroidWidgetPicker(c,items,null);empty.search.setText("not present");invoke(empty,"filter");
        layout(empty.panel,PodUi.dp(c,800),PodUi.dp(c,680));
        check(empty.rows.groups.isEmpty()&&empty.rows.getChildCount()==1&&empty.rows.getChildAt(0) instanceof TextView,"Readable empty result");empty.dismiss();
        check(AndroidWidgetPicker.revealTarget(500,400,790,1100)==700,"Reveal just first row, not list top");
        check(AndroidWidgetPicker.revealTarget(500,400,590,800)==500,"Visible first row leaves scroll unchanged");
        check(AndroidWidgetPicker.revealTarget(500,400,490,900)==490,"Keep app row visible");
        check(AndroidWidgetPicker.revealTarget(0,100,200,700)==200,"Oversized row never hides app row");
        check(closes[0]==7,"Close callback once per picker");
        int[] rescanCalls={0};
        AndroidWidgetPicker finder=new AndroidWidgetPicker(c,java.util.Collections.emptyList(),null,()->rescanCalls[0]++);
        View rescanButton=finder.panel.findViewWithTag("widget-rescan");
        check(rescanButton!=null,"Catalogue rescan is visible in the picker");
        rescanButton.performClick();rescanButton.performClick();
        check(rescanCalls[0]==1,"Rescan requests one fresh read without package changes");
        ArrayList<AndroidWidgetPicker.Item> named=new ArrayList<>();
        for(String name:new String[]{"ChatGPT","MacroDroid"})for(int i=0;i<2;i++)named.add(new AndroidWidgetPicker.Item(name,"com.synthetic",i==0?"Clock":"Widget",
                "1 × 1 cells","Tap to add","","",true,null,null,()->null,()->{}));
        AndroidWidgetPicker prefix=new AndroidWidgetPicker(c,named,null);
        check("Search app names...".contentEquals(prefix.search.getHint()),"Honest app-name-only hint");
        prefix.search.setText(" c ");invoke(prefix,"filter");
        check(prefix.rows.groups.size()==1&&prefix.rows.groups.get(0).members.get(0).app.equals("ChatGPT"),"C matches ChatGPT, not MacroDroid substring/package/Clock label");
        check(prefix.count.getText().toString().contains("2 of 4"),"All widgets belonging to the matching app are kept");
        prefix.search.setText("Clock");invoke(prefix,"filter");check(prefix.rows.groups.isEmpty(),"Provider label is not an app match");
        prefix.search.setText("");invoke(prefix,"filter");check(prefix.rows.groups.size()==2,"Clearing search restores every app");prefix.dismiss();
    }
    private void missingRefreshGuards(){
        Context context=getTargetContext();
        java.util.List<android.appwidget.AppWidgetProviderInfo> installed=android.appwidget.AppWidgetManager.getInstance(context).getInstalledProviders();
        java.util.HashSet<String> registeredComponents=new java.util.HashSet<>(),declaredComponents=new java.util.HashSet<>();
        if(installed!=null)for(android.appwidget.AppWidgetProviderInfo info:installed)
            if(info.provider!=null)registeredComponents.add(info.provider.flattenToString());
        for(WidgetProviderCatalog.Declaration entry:WidgetProviderCatalog.find(context,installed)){
            check(declaredComponents.add(entry.componentName),"One catalogue card per missing declaration");
            check(!registeredComponents.contains(entry.componentName),"Registered widgets are not duplicated as declarations");
            check(!entry.refreshable||entry.unavailableReason.isEmpty(),"Only eligible entries offer app refresh");
        }
        check(WidgetProviderRefresh.validPackage("net.sourceforge.opencamera"),"Normal app package allowed");
        check(!WidgetProviderRefresh.validPackage("app.inairos.toolkit"),"Toolkit cannot refresh itself");
        check(!WidgetProviderRefresh.validPackage("com.example;reboot"),"Package name cannot inject a shell command");
        check(!WidgetProviderRefresh.validPackage("../package"),"Path-like package rejected");
        check("invalid".equals(WidgetProviderRefresh.refresh(context,"app.inairos.toolkit",0)),"Self refresh fails before package operation");
        check("invalid".equals(WidgetProviderRefresh.refresh(context,"net.sourceforge.opencamera",10)),"Other-user refresh fails before package operation");
        check("protected".equals(WidgetProviderRefresh.refresh(context,"com.android.systemui",0)),"System app cannot be cycled");
        check("invalid".equals(WidgetProviderRefresh.restore(context,"app.inairos.toolkit",0)),"Self restore fails before package operation");
        check("protected".equals(WidgetProviderRefresh.restore(context,"com.android.systemui",0)),"System app cannot be restored by this feature");
        String fixture="com.synthetic.widgetrefresh";
        check(WidgetRefreshRecovery.pending(context)==null,"Isolated emulator has no pending live recovery");
        check(WidgetRefreshRecovery.record(context,fixture,"Synthetic widget"),"Restore marker commits before dispatch");
        check(!WidgetRefreshRecovery.record(context,"com.other.widget","Other"),"Second package cannot displace pending restore");
        check(WidgetRefreshRecovery.pending(context)!=null
                && fixture.equals(WidgetRefreshRecovery.pending(context).packageName),"Pending package survives readback");
        WidgetRefreshRecovery.clear(context,"com.other.widget");
        check(WidgetRefreshRecovery.pending(context)!=null,"Unrelated package cannot clear marker");
        check(WidgetRefreshRecovery.safeTerminal("refreshed")
                && WidgetRefreshRecovery.safeTerminal("busy"),"Known no-risk result may clear marker");
        for(String uncertain:new String[]{"unknown","restore_needed","", "new_status"})
            check(!WidgetRefreshRecovery.safeTerminal(uncertain),"Uncertain or new result keeps marker");
        check(!WidgetRefreshRecovery.safeTerminal(null),"Null result keeps marker");
        WidgetRefreshRecovery.clear(context,fixture);
        check(WidgetRefreshRecovery.pending(context)==null,"Matching package clears marker");
    }
    private void providerSelection(){
        android.appwidget.AppWidgetProviderInfo first=new android.appwidget.AppWidgetProviderInfo();
        first.provider=new android.content.ComponentName("com.example.widgets","com.example.widgets.Clock");
        android.appwidget.AppWidgetProviderInfo second=new android.appwidget.AppWidgetProviderInfo();
        second.provider=new android.content.ComponentName("com.example.widgets","com.example.widgets.Mail");
        android.appwidget.AppWidgetProviderInfo other=new android.appwidget.AppWidgetProviderInfo();
        other.provider=new android.content.ComponentName("com.example.other","com.example.other.Mail");
        java.util.List<android.appwidget.AppWidgetProviderInfo> providers=java.util.Arrays.asList(first,second,other);
        check(WidgetProviderSelection.find(providers,"com.example.widgets",second.provider.flattenToString())==second,
                "Tapped declaration resolves its exact registered widget");
        check(WidgetProviderSelection.find(providers,"com.example.widgets",other.provider.flattenToString())==null,
                "A different package cannot be bound for the selected widget");
        check(WidgetProviderSelection.find(providers,"com.example.widgets","com.example.widgets/.Missing")==null,
                "Another widget in the same app cannot replace the selected widget");
        check(WidgetProviderSelection.find(providers,"com.example.widgets","malformed")==null,
                "Malformed component is rejected");
        check(WidgetProviderSelection.hasPackage(providers,"com.example.widgets"),"Registered sibling blocks package cycling");
        check(!WidgetProviderSelection.hasPackage(providers,"com.absent.widgets"),"Unregistered package remains eligible for guarded preparation");
    }
    private void previewSources(){
        Context test=getContext(),target=getTargetContext();
        int layoutXml=test.getResources().getIdentifier("picker_preview_fixture","xml",test.getPackageName());
        int layoutOnlyXml=test.getResources().getIdentifier("picker_layout_fixture","xml",test.getPackageName());
        int imageXml=test.getResources().getIdentifier("picker_image_fixture","xml",test.getPackageName());
        check(layoutXml!=0&&layoutOnlyXml!=0&&imageXml!=0,"Synthetic preview metadata is packaged in test APK");
        float density=target.getResources().getDisplayMetrics().density;
        android.graphics.drawable.Drawable both=WidgetPreviewRenderer.declared(target,test.getPackageName(),layoutXml);
        check(both instanceof android.graphics.drawable.BitmapDrawable&&sizedAs(both,1,1,density),
                "Declaration with both previews renders previewLayout at its default 1 x 1 size, as launchers do");
        android.graphics.drawable.Drawable scalable=WidgetPreviewRenderer.declared(target,test.getPackageName(),layoutOnlyXml);
        check(scalable instanceof android.graphics.drawable.BitmapDrawable&&sizedAs(scalable,1,1,density),
                "Unregistered declaration renders Android 12+ previewLayout without a static image");
        android.graphics.drawable.Drawable legacy=WidgetPreviewRenderer.declared(target,test.getPackageName(),imageXml);
        check(spanned(legacy,1,1)&&legacy.getIntrinsicWidth()<=100*density+2
                        &&Math.abs(legacy.getIntrinsicHeight()-legacy.getIntrinsicWidth())<=legacy.getIntrinsicWidth()/5,
                "Static previewImage keeps its own (square) shape within the widget's default width, with no letterbox");
        int sizedXml=test.getResources().getIdentifier("picker_sized_fixture","xml",test.getPackageName());
        int minimumXml=test.getResources().getIdentifier("picker_minimum_fixture","xml",test.getPackageName());
        check(sizedXml!=0&&minimumXml!=0,"Sized preview metadata is packaged in test APK");
        android.graphics.drawable.Drawable targeted=WidgetPreviewRenderer.declared(target,test.getPackageName(),sizedXml);
        check(sizedAs(targeted,4,1,density)&&spanned(targeted,4,1),
                "Declared target cells (4 x 1) set the preview size, not the 56 dp minimum");
        android.graphics.drawable.Drawable minimum=WidgetPreviewRenderer.declared(target,test.getPackageName(),minimumXml);
        check(spanned(minimum,2,1)&&minimum.getIntrinsicWidth()<=208*density+2&&minimum.getIntrinsicWidth()>100*density,
                "Without target cells, the minimum size picks the cells (180 x 110 dp = 2 x 1)");
        android.appwidget.AppWidgetProviderInfo info=new android.appwidget.AppWidgetProviderInfo();
        info.provider=new android.content.ComponentName("android","android.WidgetFixture");
        info.previewLayout=android.R.layout.simple_list_item_1;
        info.minWidth=240;info.minHeight=120;
        android.graphics.drawable.Drawable registered=WidgetPreviewRenderer.registered(target,info);
        check(registered instanceof android.graphics.drawable.BitmapDrawable&&sizedAs(registered,3,2,density)&&spanned(registered,3,2),
                "Registered widget renders previewLayout at its default size (240 x 120 dp = 3 x 2)");
        info.targetCellWidth=4;info.targetCellHeight=2;
        check(sizedAs(WidgetPreviewRenderer.registered(target,info),4,2,density),"Registered target cells win over the minimum");
        check(WidgetPreviewRenderer.declared(target,test.getPackageName(),0)==null,
                "No provider preview metadata leaves icon fallback available");
    }
    /** Renders mixed widget sizes (synthetic fixtures, then the emulator's real providers) for review. */
    private void sizeRenders()throws Exception{
        Context test=getContext(),target=getTargetContext(),c=geometry(target,1080,810);
        String pkg=test.getPackageName();
        int[] fixtures={test.getResources().getIdentifier("picker_sized_fixture","xml",pkg),
                test.getResources().getIdentifier("picker_minimum_fixture","xml",pkg),
                test.getResources().getIdentifier("picker_image_fixture","xml",pkg)};
        String[] names={"Wide bar 4 x 1","Two cells 2 x 1","Small 1 x 1"};
        ArrayList<AndroidWidgetPicker.Item> items=new ArrayList<>();
        for(int i=0;i<fixtures.length;i++){int xml=fixtures[i];
            items.add(new AndroidWidgetPicker.Item("Sizes","sizes",names[i],names[i],"","","",true,
                    new ColorDrawable(Color.GRAY),new ColorDrawable(Color.GRAY),
                    ()->WidgetPreviewRenderer.declared(target,pkg,xml),()->{}));}
        AndroidWidgetPicker picker=new AndroidWidgetPicker(c,items,null);
        try{picker.resize(1080,810);layout(picker.panel,PodUi.dp(c,960),PodUi.dp(c,700));
            picker.rows.groups.get(0).heading.performClick();layout(picker.panel,PodUi.dp(c,960),PodUi.dp(c,700));
            AndroidWidgetPicker.Grid grid=picker.rows.groups.get(0).grid;
            int gap=PodUi.dp(c,12),cell=grid.columnWidth,cap=PodUi.dp(c,WidgetPreviewSize.MAX_CARD_PREVIEW_DP);
            int base=PodUi.dp(c,WidgetPreviewSize.GRID_CELL_DP),gridWidth=grid.getWidth()-grid.getPaddingLeft()-grid.getPaddingRight();
            check(grid.columns>=4&&cell>=base&&cell<=base+base/4,"A wide picker uses base-size columns stretched by at most a quarter");
            check(grid.columns*cell+(grid.columns-1)*gap<=gridWidth&&(gridWidth-(grid.columns*cell+(grid.columns-1)*gap)<=grid.columns+1||cell==base+base/4),
                    "Stretched columns fill the row");
            AndroidWidgetPicker.Card bar=null,small=null;
            for(View v:grid.cards){AndroidWidgetPicker.Card card=(AndroidWidgetPicker.Card)v;
                int inner=card.getWidth()-card.getPaddingLeft()-card.getPaddingRight();
                check(card.preview.getBackground()==null,"Real previews sit on the card, with no grey box");
                check(card.preview.getWidth()<=inner&&card.preview.getHeight()<=cap,"Preview fits its card and the height cap");
                int k=Math.round((card.getWidth()+gap)/(float)(cell+gap));
                check(card.getWidth()==k*cell+(k-1)*gap,"Cards are whole columns wide");
                if(k>1)check((k-1)*cell+(k-2)*gap-2*card.getPaddingLeft()<card.preview.getWidth()-1,"Card is the fewest columns that hold its preview");
                android.graphics.RectF drawn=new android.graphics.RectF(card.preview.getDrawable().getBounds());
                card.preview.getImageMatrix().mapRect(drawn);
                check(Math.abs(drawn.width()-card.preview.getWidth())<=2&&Math.abs(drawn.height()-card.preview.getHeight())<=2,
                        "The picture fills its box (box has the picture's shape)");
                if(card.spanX==4)bar=card;if(card.spanX==1)small=card;
            }
            check(bar!=null&&small!=null&&bar.getWidth()>small.getWidth(),"A 4 x 1 widget's card is wider than a 1 x 1's");
            check(small!=null&&small.getWidth()==cell,"A 1 x 1 widget spans one column");
            check(bar!=null&&Math.round((bar.getWidth()+gap)/(float)(cell+gap))<=2,"A 4-cell widget's card is at most two columns (compact previews)");
            boolean shared=false;
            for(int r=0;r<grid.getChildCount();r++){ViewGroup row=(ViewGroup)grid.getChildAt(r);
                if(row.getChildCount()<2)continue;shared=true;int used=0;boolean differ=false;
                for(int j=0;j<row.getChildCount();j++){View card=row.getChildAt(j);used+=card.getWidth()+(j>0?gap:0);
                    check(card.getTop()==0,"Cards in a row are top-aligned");
                    if(card.getHeight()!=row.getChildAt(0).getHeight())differ=true;}
                check(used<=grid.getWidth(),"Packed row fits the grid");
                check(differ,"Cards of different sizes keep their own heights");
            }
            check(shared,"A small card packs beside a bigger one");
            save(picker.panel,"picker-sizes.png");
            layout(picker.panel,PodUi.dp(c,420),PodUi.dp(c,700));
            check(grid.columns==2,"A narrow picker uses two shared columns");
            for(View v:grid.cards){AndroidWidgetPicker.Card card=(AndroidWidgetPicker.Card)v;
                check(card.getWidth()<=grid.getWidth()&&card.preview.getWidth()<=card.getWidth(),"Narrow cards fit");}
            check(bar.getWidth()<=grid.getWidth(),"A 4 x 1 widget fits the narrow row");
            save(picker.panel,"picker-sizes-narrow.png");}finally{picker.dismiss();}

        java.util.List<android.appwidget.AppWidgetProviderInfo> real=
                android.appwidget.AppWidgetManager.getInstance(store160(target)).getInstalledProviders();
        if(real.isEmpty())return;
        java.util.Map<String,ArrayList<android.appwidget.AppWidgetProviderInfo>> byApp=new java.util.TreeMap<>();
        for(android.appwidget.AppWidgetProviderInfo info:real)
            byApp.computeIfAbsent(info.provider.getPackageName(),k->new ArrayList<>()).add(info);
        String busiest=null;for(String app:byApp.keySet())if(busiest==null||byApp.get(app).size()>byApp.get(busiest).size())busiest=app;
        ArrayList<AndroidWidgetPicker.Item> realItems=new ArrayList<>();
        for(android.appwidget.AppWidgetProviderInfo info:byApp.get(busiest))
            realItems.add(new AndroidWidgetPicker.Item(busiest,busiest,info.loadLabel(target.getPackageManager()),
                    "Minimum "+info.minWidth+" × "+info.minHeight,"","","",true,new ColorDrawable(Color.GRAY),
                    new ColorDrawable(Color.GRAY),()->WidgetPreviewRenderer.registered(target,info),()->{}));
        AndroidWidgetPicker realPicker=new AndroidWidgetPicker(c,realItems,null);
        try{realPicker.resize(1080,810);layout(realPicker.panel,PodUi.dp(c,960),PodUi.dp(c,700));
            realPicker.rows.groups.get(0).heading.performClick();layout(realPicker.panel,PodUi.dp(c,960),PodUi.dp(c,700));
            save(realPicker.panel,"picker-real-sizes.png");}finally{realPicker.dismiss();}
    }
    /** Like AndroidWidgetStore: a 160 dpi context, so provider sizes come back in dp. */
    private static Context store160(Context base){
        android.content.res.Configuration config=new android.content.res.Configuration(base.getResources().getConfiguration());
        config.densityDpi=160;return base.createConfigurationContext(config);
    }
    private static boolean sizedAs(android.graphics.drawable.Drawable d,int spanX,int spanY,float density){
        if(d==null)return false;int[] dp=WidgetPreviewSize.layoutSizeDp(spanX,spanY);
        return Math.abs(d.getIntrinsicWidth()-dp[0]*density)<=2&&Math.abs(d.getIntrinsicHeight()-dp[1]*density)<=2;
    }
    private static boolean spanned(android.graphics.drawable.Drawable d,int spanX,int spanY){
        return d instanceof WidgetPreviewRenderer.Preview&&((WidgetPreviewRenderer.Preview)d).spanX==spanX
                &&((WidgetPreviewRenderer.Preview)d).spanY==spanY;
    }
    private void presentationStates()throws Exception{
        Context c=geometry(getTargetContext(),810,1080);int[] selections={0};
        String app="An intentionally long application title for a compact widget library";
        String label="An intentionally long widget name that must remain accessible when ellipsized";
        ArrayList<AndroidWidgetPicker.Item> items=new ArrayList<>();
        items.add(new AndroidWidgetPicker.Item(app,"synthetic.long",label,
                "4 × 2 cells · Minimum 320 × 180 dp","Tap to add · Setup required","","",true,
                new ColorDrawable(Color.GRAY),new ColorDrawable(Color.GRAY),()->null,()->selections[0]++));
        items.add(new AndroidWidgetPicker.Item(app,"synthetic.long","Unavailable widget",
                "8 × 8 cells","Exceeds layout limit","","Minimum 1200 × 1200 dp · Maximum layout 1024 × 1024 dp",false,
                null,new ColorDrawable(Color.GRAY),()->null,()->selections[0]++));
        AndroidWidgetPicker picker=new AndroidWidgetPicker(c,items,null);
        try{
            picker.resize(810,1080);layout(picker.panel,PodUi.dp(c,320),PodUi.dp(c,600));
            AndroidWidgetPicker.Group group=picker.rows.groups.get(0);
            check(picker.count.getText().toString().startsWith("2 widgets · 1 app · 1 ready"),"Count uses singular app wording and availability");
            check(group.heading.getContentDescription().toString().contains(app),"Full long app name stays accessible");
            check(group.heading.isFocusable()&&group.heading.isClickable()&&group.heading.getBackground().isStateful(),"Collapsed app row retains hover/focus feedback");
            group.heading.performClick();layout(picker.panel,PodUi.dp(c,320),PodUi.dp(c,600));
            check(picker.rows.opened==group&&group.heading.getBackground().isStateful(),"Expanded app row retains hover/focus feedback");
            int width=group.heading.getWidth(),height=group.heading.getHeight();
            group.heading.setHovered(true);group.heading.setPressed(true);
            layout(picker.panel,PodUi.dp(c,320),PodUi.dp(c,600));
            check(group.heading.getWidth()==width&&group.heading.getHeight()==height,"Hover/press do not resize the app row");
            group.heading.setHovered(false);group.heading.setPressed(false);
            View card=group.grid.cards.get(0),disabled=group.grid.cards.get(1);
            check(card.getContentDescription().toString().contains(label),"Full long widget name stays accessible");
            check(!disabled.isEnabled()&&!disabled.isClickable()&&!disabled.isFocusable(),"Unavailable card retains disabled eligibility");
            disabled.performClick();check(selections[0]==0,"Unavailable card cannot select a provider");
            save(picker.panel,"picker-long-state.png");
            card.performClick();card.performClick();check(selections[0]==1,"Supported long-name card still selects only once");
        }finally{picker.dismiss();}
        AndroidWidgetPicker single=new AndroidWidgetPicker(c,java.util.Collections.singletonList(items.get(0)),null);
        try{check("1 widget · 1 app".equals(single.count.getText().toString().replace(LastWords.NO_BREAK,' ')),"Single widget/app wording is grammatical");}
        finally{single.dismiss();}
        int[] refreshes={0};
        AndroidWidgetPicker.Item declaration=new AndroidWidgetPicker.Item("Example","example.widget","Declared clock",
                "Declared by app · Not registered","Adding may briefly restart this app · Requires Root or Shizuku","","",
                AndroidWidgetPicker.Availability.NEEDS_REGISTRATION,new ColorDrawable(Color.GRAY),new ColorDrawable(Color.GRAY),
                ()->WidgetPreviewRenderer.declared(c,getContext().getPackageName(),
                        getContext().getResources().getIdentifier("picker_preview_fixture","xml",getContext().getPackageName())),
                ()->refreshes[0]++);
        AndroidWidgetPicker mixed=new AndroidWidgetPicker(c,java.util.Arrays.asList(items.get(0),declaration,items.get(1)),null);
        try{
            check(mixed.count.getText().toString().contains("1 ready · 1 need registration"),"Mixed catalogue counts describe availability");
            AndroidWidgetPicker.Group example=null;
            for(AndroidWidgetPicker.Group group:mixed.rows.groups)if("Example".equals(group.members.get(0).app))example=group;
            check(example!=null,"Declared widget joins the same catalogue");
            example.heading.performClick();layout(mixed.panel,PodUi.dp(c,600),PodUi.dp(c,600));
            save(mixed.panel,"picker-mixed-state.png");
            check(example.grid.cards.get(0).isEnabled(),"Eligible declaration opens its guarded path");
            android.widget.ImageView artwork=((AndroidWidgetPicker.Card)example.grid.cards.get(0)).preview;
            check(artwork.getDrawable() instanceof android.graphics.drawable.BitmapDrawable,
                    "Eligible declaration card uses actual preview artwork before registration");
            example.grid.cards.get(0).performClick();
            check(refreshes[0]==1,"Declared widget selection starts one add attempt without another confirmation");
        }finally{mixed.dismiss();}
        // The app-level note shows once in the app's panel, cards keep a short status line,
        // and a row whose title wraps reserves two title lines on every card.
        java.util.List<AndroidWidgetPicker.Item> sameApp=new java.util.ArrayList<>();
        String[] names={"Clear cache","Freeze apps","AppMgr, Circle with a much longer name (1x1)"};
        for(String name:names)sameApp.add(new AndroidWidgetPicker.Item("Tools","tools.package",name, // One app: groups use this package key.
                "Declared by app · Not registered","","","",AndroidWidgetPicker.Availability.NEEDS_REGISTRATION,
                new ColorDrawable(Color.GRAY),new ColorDrawable(Color.GRAY),()->null,()->{})
                .appNote("Adding one may briefly restart Tools · Requires Root or Shizuku").spans(1,1));
        AndroidWidgetPicker notes=new AndroidWidgetPicker(c,sameApp,null);
        try{
            AndroidWidgetPicker.Group tools=notes.rows.groups.get(0);
            tools.heading.performClick();layout(notes.panel,PodUi.dp(c,900),PodUi.dp(c,600));
            int noteViews=0;
            for(int i=0;i<tools.details.getChildCount();i++)
                if("android-widget-app-note".equals(tools.details.getChildAt(i).getTag()))noteViews++;
            check(noteViews==1,"App note shown once in the panel: "+noteViews);
            int twoLineTitles=0;
            for(View card:tools.grid.cards){
                AndroidWidgetPicker.Card widget=(AndroidWidgetPicker.Card)card;
                String meta=((TextView)widget.getChildAt(1)).getText().toString();
                check(meta.startsWith("Needs registration")&&!meta.contains("restart"),"Card keeps a short status line: "+meta);
                check(card.getContentDescription().toString().contains("briefly restart"),"Spoken description keeps the note");
                if(widget.name.getMinLines()==2)twoLineTitles++;
            }
            StringBuilder why=new StringBuilder(" cols="+tools.grid.columns+" colW="+tools.grid.columnWidth+" rows="+tools.grid.getChildCount());
            for(View card:tools.grid.cards){AndroidWidgetPicker.Card w=(AndroidWidgetPicker.Card)card;why.append(" [name="+(w.name!=null)+" min="+(w.name==null?-9:w.name.getMinLines())
                    +" lp="+(w.getLayoutParams()==null?-1:w.getLayoutParams().width)+" text="+(w.name==null?0:(int)w.name.getPaint().measureText(w.name.getText().toString()))+"]");}
            check(twoLineTitles==names.length,"A wrapping title makes its row reserve two lines: "+twoLineTitles+why);
            int[] plan=WidgetPreviewSize.gridPlan(tools.grid.getWidth()-tools.grid.getPaddingLeft()-tools.grid.getPaddingRight(),
                    PodUi.dp(c,12),PodUi.dp(c,WidgetPreviewSize.GRID_CELL_DP),PodUi.dp(c,WidgetPreviewSize.GRID_MIN_CELL_DP));
            check(plan[1]>=PodUi.dp(c,WidgetPreviewSize.GRID_CELL_DP),"Columns never narrower than the base cell");
            save(notes.panel,"picker-app-note.png");
        }finally{notes.dismiss();}
    }
    private static Context geometry(Context base,int width,int height){
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());
        metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new android.content.res.Configuration(base.getResources().getConfiguration())){
            @Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}
        };
        return new ContextWrapper(base){
            @Override public Resources getResources(){return resources;}
            @Override public Object getSystemService(String name){return Context.DISPLAY_SERVICE.equals(name)?null:super.getSystemService(name);}
            @Override public android.view.Display getDisplay(){throw new UnsupportedOperationException("Synthetic surface geometry only");}
        };
    }
    private static final class FakeHost implements WidgetDisconnectMonitor.Host {
        boolean allowed=true,awake=true,ready=true;int opens;
        public boolean allowed(){return allowed;}public boolean ready(){return ready;}
        public boolean awakeUnlocked(){return awake;}public boolean restore(){opens++;return true;}
    }
    private void disconnect()throws Exception{
        Handler handler=new Handler(android.os.Looper.getMainLooper());FakeHost host=new FakeHost();
        WidgetDisconnectMonitor monitor=new WidgetDisconnectMonitor(handler,host);monitor.start();
        invoke(monitor,"attempt");check(host.opens==0,"Headless boot is not a disconnect request");
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);invoke(monitor,"attempt");
        check(host.opens==1&&!monitor.pending(),"Fresh ready frame opens once");invoke(monitor,"attempt");check(host.opens==1,"No replay");
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);monitor.connected();invoke(monitor,"attempt");check(host.opens==1,"Reconnect cancels");
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);long old=monitor.generation();monitor.cancel();
        check(old!=monitor.generation(),"Manual boundary invalidates even queued Binder events");
        invoke(monitor,"attempt");check(host.opens==1,"Manual open/dismiss wins");
        host.awake=false;monitor.request(android.os.SystemClock.elapsedRealtime()+4000);invoke(monitor,"attempt");
        check(monitor.pending()&&host.opens==1,"Initial transition blackout waits without waking screen");
        host.awake=true;invoke(monitor,"attempt");check(host.opens==2&&!monitor.pending(),"Natural awake transition can finish pending handoff");
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);host.awake=false;monitor.cancel();host.awake=true;
        invoke(monitor,"attempt");check(host.opens==2,"Genuine sleep signal cancels even if screen wakes later");
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);host.allowed=false;invoke(monitor,"attempt");
        check(!monitor.pending(),"Stop/disable/loss cancels");host.allowed=true;
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);host.ready=false;
        for(int i=0;i<6;i++)invoke(monitor,"attempt");check(!monitor.pending()&&host.opens==2,"Readiness retry bounded");host.ready=true;
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);Field deadline=monitor.getClass().getDeclaredField("deadline");deadline.setAccessible(true);deadline.setLong(monitor,0);
        invoke(monitor,"attempt");check(host.opens==2&&!monitor.pending(),"Expired edge cannot open later");
        monitor.request(android.os.SystemClock.elapsedRealtime()+4000);monitor.stop();invoke(monitor,"attempt");
        check(host.opens==2&&!monitor.pending(),"Stop/destruction releases work");monitor.start();invoke(monitor,"attempt");
        check(host.opens==2,"Restart cannot replay old disconnect");monitor.stop();handler.removeCallbacksAndMessages(null);
    }
    private void save(View v,String name)throws Exception{
        Bitmap bitmap=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);v.draw(new Canvas(bitmap));
        try(FileOutputStream stream=new FileOutputStream(new File(getTargetContext().getCacheDir(),name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,stream);}finally{bitmap.recycle();}
    }
    private static void layout(View v,int w,int h){v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h);}
    private void main(Work work)throws Exception{AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
    private interface Work{void run()throws Exception;}
    private static Object field(Object v,String name)throws Exception{Field f=v.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(v);}
    private static void invoke(Object v,String name)throws Exception{Method m=v.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(v);}
    private static void check(boolean value,String text){if(!value)throw new AssertionError(text);}
}
