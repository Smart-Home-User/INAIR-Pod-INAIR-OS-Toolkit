package app.inairos.toolkit;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.Choreographer;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Activity-owned library: browsing never binds widgets or talks to a privileged helper. */
final class AndroidWidgetPicker extends SearchKeyboard.SearchDialog {
    static final int PANEL = PodUi.DIALOG_FILL, TILE = PodUi.CONTROL_FILL;
    /** Faint box behind an app icon when a widget has no preview. */
    static final int PLACEHOLDER = Color.rgb(0x31, 0x36, 0x3D);
    enum Availability { READY, NEEDS_REGISTRATION, UNAVAILABLE }
    static final class Item {
        final String app, key, label, size, detail, warning, reason;
        final boolean supported;
        final Availability availability;
        final Drawable appIcon, fallback;
        final Supplier<Drawable> preview;
        final Runnable select;
        /** Default cells when known without loading the preview (0 = unknown). */
        int spanX, spanY;
        /** About the whole app (e.g. what adding involves); shown once in its panel, not per card. */
        String appNote = "";
        Item spans(int x,int y){spanX=x;spanY=y;return this;}
        Item appNote(String note){appNote=note==null?"":note;return this;}
        Item(String app,String key,String label,String size,String detail,String warning,String reason,boolean supported,
                Drawable appIcon,Drawable fallback,Supplier<Drawable> preview,Runnable select) {
            this(app,key,label,size,detail,warning,reason,
                    supported?Availability.READY:Availability.UNAVAILABLE,appIcon,fallback,preview,select);
        }
        Item(String app,String key,String label,String size,String detail,String warning,String reason,Availability availability,
                Drawable appIcon,Drawable fallback,Supplier<Drawable> preview,Runnable select) {
            this.app=app;this.key=key;this.label=label;this.size=size;this.detail=detail;this.warning=warning;this.reason=reason;
            this.availability=availability;this.supported=availability!=Availability.UNAVAILABLE;
            this.appIcon=appIcon;this.fallback=fallback;this.preview=preview;this.select=select;
        }
    }
    final LinearLayout panel;
    final AppLibrary rows;
    final ToolkitScrollView scroll;
    final EditText search;
    final TextView count;
    // Only this dialog owns the provider snapshot. A rescan creates a new picker.
    private final List<Group> catalog=new ArrayList<>(),matches=new ArrayList<>();
    private final int widgetCount;
    private final String overview;
    private boolean filterPending;
    private final Runnable rescan;
    private String expandedKey;
    private final Runnable closed;
    private View owner;
    private boolean disposed, selected;
    private int maxColumns=1, revealGeneration;
    private final android.os.Handler updates=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable filterAction=this::filter;
    private final View.OnLayoutChangeListener bounds = (v,l,t,r,b,ol,ot,or,ob)->resize(r-l,b-t);
    private final TextWatcher watcher = new TextWatcher() {
        public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
        public void onTextChanged(CharSequence s,int start,int before,int count) {
            if(disposed)return;
            filterPending=true;
            updates.removeCallbacks(filterAction);updates.postDelayed(filterAction,120);
        }
        public void afterTextChanged(Editable e) {}
    };
    AndroidWidgetPicker(Context c,List<Item> items,Runnable closed) {
        this(c,items,closed,null);
    }
    AndroidWidgetPicker(Context c,List<Item> items,Runnable closed,Runnable rescan) {
        super(c);widgetCount=items.size();this.closed=closed;this.rescan=rescan;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        panel=vertical(c);panel.setPadding(dp(22),dp(14),dp(22),dp(18));
        panel.setBackground(PodUi.roundRect(PANEL,PodUi.PAGE_CARD_BORDER,22,c));
        LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("Choose widget",22,PodUi.TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(header);
        count=text("",13,PodUi.SECONDARY);panel.addView(count);
        TextView source=text("Widgets are loaded when you open this list. Toolkit prepares a missing provider when you select it.",12,PodUi.SECONDARY);
        source.setMaxLines(3);panel.addView(source);
        View rescanButton=null;
        if(rescan!=null){
            android.widget.Button reload=PodUi.button(c,"Rescan widget list",false);
            reload.setTag("widget-rescan");
            reload.setMinHeight(dp(44));
            reload.setContentDescription("Rescan Android's widget list without changing any apps");
            reload.setOnClickListener(v->{if(disposed||selected)return;selected=true;dismiss();rescan.run();});
            LinearLayout.LayoutParams reloadParams=new LinearLayout.LayoutParams(-1,-2);
            reloadParams.topMargin=dp(10);panel.addView(reload,reloadParams);
            rescanButton=reload;
        }
        LinearLayout input=new LinearLayout(c);input.setGravity(Gravity.CENTER_VERTICAL);
        input.setPadding(dp(10),0,dp(12),0);input.setBackground(PodUi.roundRect(TILE,PodUi.CONTROL_BORDER,12,c));
        Glyph magnify=new Glyph(c,1);magnify.setClickable(false);magnify.setFocusable(false);
        magnify.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        input.addView(magnify,new LinearLayout.LayoutParams(dp(32),dp(48)));
        search=new EditText(c);search.setSingleLine(true);search.setTextColor(PodUi.TEXT);search.setHintTextColor(PodUi.SECONDARY);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(15));search.setPadding(dp(8),dp(10),0,dp(10));
        search.setBackgroundColor(Color.TRANSPARENT);search.setHint("Search app names...");search.setContentDescription("Search app names");
        SearchImeSupport.configure(search,
                android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.addView(search,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams inputParams=new LinearLayout.LayoutParams(-1,-2);inputParams.topMargin=dp(16);inputParams.bottomMargin=dp(8);
        panel.addView(input,inputParams);
        scroll=new ToolkitScrollView(c);scroll.setAdaptiveRailGutter(true);
        scroll.setPalette(PANEL,PodUi.BORDER,PodUi.BLUE);scroll.setFillViewport(false);
        scroll.setTopEdgeDivider(true,0,0,PodUi.BORDER);
        rows=new AppLibrary(c);
        // Children remain independently keyboard-focusable; do not let adding them steal viewport focus.
        rows.setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        scroll.addView(rows);panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        View footerDivider=new View(c);footerDivider.setBackgroundColor(PodUi.BORDER);
        footerDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerParams=new LinearLayout.LayoutParams(-1,dp(1));dividerParams.topMargin=dp(12);
        panel.addView(footerDivider,dividerParams);
        android.widget.Button cancel=PodUi.button(c,"Cancel",false);cancel.setTag("widget-picker-cancel");
        cancel.setMinHeight(dp(48));cancel.setOnClickListener(v->dismiss());
        LinearLayout.LayoutParams cancelParams=new LinearLayout.LayoutParams(-1,-2);cancelParams.topMargin=dp(10);
        panel.addView(cancel,cancelParams);
        if(rescanButton==null)SearchImeSupport.collapseAboveResults(search,scroll,count,source);
        else SearchImeSupport.collapseAboveResults(search,scroll,count,source,rescanButton);
        SearchKeyboard.wrapContents(panel,search);
        overview=index(items);
        setContentView(panel);search.addTextChangedListener(watcher);filter();
        panel.setFocusableInTouchMode(true);panel.requestFocus();
        Window window=getWindow();if(window!=null){window.setBackgroundDrawableResource(android.R.color.transparent);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);}
    }
    void showWithin(View owner) {
        this.owner=owner;owner.addOnLayoutChangeListener(bounds);resize(owner.getWidth(),owner.getHeight());
        Window window=getWindow();
        if(window!=null){window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);window.setDimAmount(.6f);}
        show();
        PodUi.immersive(getWindow().getDecorView());
    }
    static int columnsForWindow(int width,int height) { return width<height*.9f?1:width>height*1.5f?3:2; }
    /** App rows: as many {@code minimum}-wide app cards as fit, up to the window ceiling. */
    static int appColumns(int width,int gap,int minimum,int limit){return Math.max(1,Math.min(limit,(width+gap)/(minimum+gap)));}
    void resize(int width,int height) {
        if(disposed||width<=0||height<=0)return;
        maxColumns=columnsForWindow(width,height);rows.requestLayout();
        Window window=getWindow();if(window!=null)window.setLayout(Math.min(dp(1060),Math.max(1,width-dp(32))),
                Math.min(dp(680),Math.max(1,height-dp(32))));
    }
    private int dp(int n){return PodUi.dp(getContext(),n);}
    private static LinearLayout vertical(Context c){LinearLayout v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private TextView text(String s,int size,int color){TextView v=PodUi.readingText(getContext(),s,size,color);v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);return v;}
    private Drawable feedback(int fill) {
        return feedback(fill,PodUi.CONTROL_BORDER);
    }
    private Drawable feedback(int fill,int border) {
        StateListDrawable states=new StateListDrawable();
        for(int state:new int[]{android.R.attr.state_pressed,android.R.attr.state_hovered,android.R.attr.state_focused})
            states.addState(new int[]{state},PodUi.roundRect(Color.rgb(34,44,62),PodUi.BLUE,14,getContext()));
        states.addState(new int[]{},PodUi.roundRect(fill,border,14,getContext()));return states;
    }
    private String index(List<Item> items) {
        Map<String,List<Item>> groups=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        int ready=0,needs=0,unavailable=0;
        for(Item item:items){
            groups.computeIfAbsent(item.app+"\u0000"+item.key,k->new ArrayList<>()).add(item);
            if(item.availability==Availability.READY)ready++;
            else if(item.availability==Availability.NEEDS_REGISTRATION)needs++;
            else unavailable++;
        }
        for(Map.Entry<String,List<Item>> entry:groups.entrySet())catalog.add(new Group(entry.getKey(),entry.getValue()));
        return widgetCount+(widgetCount==1?" widget · ":" widgets · ")+groups.size()
                +(groups.size()==1?" app":" apps")+(needs+unavailable>0?" · "+ready+" ready · "+needs+" need registration · "+unavailable+" unavailable":"");
    }
    private void filter() {
        if(disposed)return;
        filterPending=false;
        ++revealGeneration;
        String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        matches.clear();
        int widgets=0;
        Group wanted=null;
        for(Group group:catalog)if(WidgetPickerSearch.matches(group.members.get(0).app,query)){
            matches.add(group);widgets+=group.members.size();
            if(group.key.equals(expandedKey))wanted=group;
        }
        count.setText(query.isEmpty()?overview:widgets+" of "+widgetCount+" widgets");
        if(!query.isEmpty()&&wanted==null&&!matches.isEmpty())wanted=matches.get(0);
        rows.showMatches(matches,wanted);
        scroll.scrollTo(0,0);
    }
    final class Group {
        final String key;final List<Item> members;final LinearLayout heading,details;final Grid grid;final Glyph arrow;
        private final TextView label;
        private final String title;
        private PreviewLoad loading;
        Group(String key,List<Item> members){
            this.key=key;this.members=members;Context c=getContext();
            heading=new LinearLayout(c);heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.setPadding(dp(12),dp(12),dp(8),dp(12));
            heading.setClickable(true);heading.setFocusable(true);heading.setDefaultFocusHighlightEnabled(false);
            ImageView icon=new ImageView(c);icon.setImageDrawable(members.get(0).appIcon);heading.addView(icon,new LinearLayout.LayoutParams(dp(34),dp(34)));
            LinearLayout copy=vertical(c);TextView name=text(members.get(0).app,15,PodUi.TEXT);
            name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);
            int ready=0,missing=0;
            for(Item member:members)if(member.availability==Availability.READY)ready++;
                else if(member.availability==Availability.NEEDS_REGISTRATION)missing++;
            String summary=members.size()+(members.size()==1?" widget":" widgets");
            if(missing==members.size())summary+=" · Needs registration";
            else if(missing>0)summary+=" · "+ready+" ready, "+missing+" to register";
            copy.addView(text(summary,12,PodUi.SECONDARY));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.setMarginStart(dp(10));heading.addView(copy,cp);
            arrow=new Glyph(c,2);arrow.setClickable(false);arrow.setFocusable(false);
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);heading.addView(arrow,new LinearLayout.LayoutParams(dp(26),dp(32)));
            heading.setOnClickListener(v->{
                if(disposed||filterPending||!rows.groups.contains(this))return;
                expandedKey=rows.opened==this?null:key;
                rows.open(rows.opened==this?null:this,true);
            });
            details=vertical(c);details.setPadding(dp(12),dp(12),dp(12),dp(12));
            details.setBackground(PodUi.roundRect(PANEL,Color.rgb(75,82,93),16,c));
            title=c.getString(R.string.widget_previews_title,members.get(0).app);
            label=text(title,15,PodUi.TEXT);label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            label.setPadding(dp(2),0,dp(2),dp(10));details.addView(label);
            java.util.LinkedHashSet<String> notes=new java.util.LinkedHashSet<>();
            boolean allNeedRegistration=missing==members.size();
            for(Item member:members)if(!member.appNote.isEmpty())notes.add(member.appNote);
            for(String note:notes){
                TextView line=text((allNeedRegistration?"":"Widgets that need registration: ")+note,12,PodUi.WARNING);
                line.setTag("android-widget-app-note");line.setPadding(dp(2),0,dp(2),dp(10));details.addView(line);
            }
            grid=new Grid(c);details.addView(grid);state(false);
        }
        void state(boolean open){
            arrow.opened=open;arrow.invalidate();
            heading.setBackground(open?feedback(Color.rgb(35,38,44),Color.rgb(113,125,143)):feedback(TILE));
            heading.setContentDescription(members.get(0).app+", "+members.size()+" widgets, "+(open?"expanded":"collapsed"));
        }
        void load(){
            if(!grid.cards.isEmpty())return;
            // Detached renderers need a complete layout immediately and have no display frames.
            if(!isShowing()){
                for(Item item:members)grid.cards.add(card(item));
                grid.requestLayout();
                return;
            }
            if(loading==null){
                loading=new PreviewLoad();
                label.setText(R.string.widget_previews_loading);
            }
            loading.schedule();
        }
        // RemoteViews may inflate Views. Keep that work on the UI thread, one provider per
        // frame, then attach the completed grid once so cards cannot move under a finger.
        private final class PreviewLoad implements Choreographer.FrameCallback {
            private final Choreographer frames=Choreographer.getInstance();
            private final List<Card> prepared=new ArrayList<>();
            private boolean queued;

            void schedule(){
                if(!queued){
                    queued=true;
                    frames.postFrameCallback(this);
                }
            }
            @Override public void doFrame(long frameTimeNanos){
                queued=false;
                if(disposed||loading!=this||rows.opened!=Group.this||filterPending)return;
                Card next=card(members.get(prepared.size()));
                if(disposed||loading!=this||rows.opened!=Group.this){
                    detach(next);
                    return;
                }
                prepared.add(next);
                if(prepared.size()<members.size()){
                    schedule();
                    return;
                }
                loading=null;
                label.setText(title);
                grid.cards.addAll(prepared);
                prepared.clear();
                grid.requestLayout();
            }
            void cancel(){
                if(queued)frames.removeFrameCallback(this);
                for(Card card:prepared)detach(card);
                prepared.clear();
            }
        }
        private void detach(Card card){
            card.setOnClickListener(null);
            card.preview.setImageDrawable(null);
        }
        void release(){
            if(loading!=null){
                loading.cancel();
                loading=null;
                label.setText(title);
            }
            for(View view:grid.cards)detach((Card)view);
            grid.clearCards();
        }
    }
    final class AppLibrary extends LinearLayout {
        final List<Group> groups=new ArrayList<>();Group opened,pendingReveal;
        // A measure pass may try multiple widths before the scroll rail settles.
        // Grow to the largest layout seen in this dialog, at most one row per app and two empty slots.
        private final List<LinearLayout> headings=new ArrayList<>();
        private final List<View> spacers=new ArrayList<>();
        private Group displayed;
        int columns;
        private int rowGap;
        AppLibrary(Context c){super(c);setOrientation(VERTICAL);}
        private TextView empty;
        private void detachRows(){
            for(LinearLayout row:headings)if(row.getChildCount()!=0)row.removeAllViews();
            removeAllViews();
            displayed=null;columns=0;
        }
        private void prepareRows(int columns){
            int required=(groups.size()+columns-1)/columns;
            while(headings.size()<required)headings.add(new LinearLayout(getContext()));
            while(spacers.size()<required*columns-groups.size())spacers.add(new View(getContext()));
        }
        void showMatches(List<Group> next,Group wanted){
            pendingReveal=null;
            if(!groups.equals(next)){
                detachRows();
                groups.clear();groups.addAll(next);
                requestLayout();
            }
            if(opened!=wanted)open(wanted,false);
            else if(wanted!=null&&wanted.loading!=null)wanted.load();
        }
        void clear(){
            if(opened!=null)opened.release();
            detachRows();
            headings.clear();spacers.clear();groups.clear();
            opened=pendingReveal=null;empty=null;
        }
        void open(Group next,boolean reveal){
            ++revealGeneration;
            if(opened!=null&&opened!=next){opened.release();opened.state(false);}
            opened=next;
            if(next!=null){next.state(true);next.load();}
            pendingReveal=reveal?next:null;requestLayout();
        }
        @Override protected void onMeasure(int w,int h){
            int gap=dp(12),width=MeasureSpec.getSize(w);
            int next=appColumns(width,gap,dp(210),maxColumns);
            View focused=null;
            // Keep the app headings attached across expansion and collapse.
            if(columns!=next||rowGap!=gap){
                if(columns!=0){
                    if(displayed!=null&&displayed==opened)focused=displayed.grid.findFocus();
                    detachRows();
                }
                prepareRows(next);
                columns=next;
                rowGap=gap;
                if(groups.isEmpty()){
                    if(empty==null){
                        empty=text("No matching widgets available from Android in this profile.",15,PodUi.SECONDARY);
                        empty.setPadding(dp(12),dp(24),dp(12),dp(24));
                    }
                    addView(empty);
                }
                int used=0,emptySlots=0;
                for(int i=0;i<groups.size();i+=columns){
                    LinearLayout row=headings.get(used++);
                    for(int j=0;j<columns;j++){
                        View heading;
                        if(i+j<groups.size())heading=groups.get(i+j).heading;
                        else heading=spacers.get(emptySlots++);
                        LayoutParams p=(LayoutParams)heading.getLayoutParams();
                        if(p==null)p=new LayoutParams(0,-1,1);
                        p.setMarginStart(j>0?gap:0);
                        row.addView(heading,p);
                    }
                    LayoutParams rp=(LayoutParams)row.getLayoutParams();
                    if(rp==null)rp=new LayoutParams(-1,-2);
                    rp.bottomMargin=gap;addView(row,rp);
                }
            }
            if(displayed!=opened){
                if(displayed!=null)removeView(displayed.details);
                displayed=opened;
                if(displayed!=null){
                    int row=indexOfChild((View)displayed.heading.getParent());
                    LayoutParams detail=(LayoutParams)displayed.details.getLayoutParams();
                    if(detail==null)detail=new LayoutParams(-1,-2);
                    detail.bottomMargin=gap;
                    addView(displayed.details,row+1,detail);
                }
            }
            super.onMeasure(w,h);
            if(focused!=null&&!focused.isFocused())focused.requestFocus();
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            if(pendingReveal!=null&&pendingReveal.loading!=null)return;
            Group selected=pendingReveal;pendingReveal=null;int ticket=revealGeneration;
            if(selected!=null)post(()->{if(!disposed&&ticket==revealGeneration&&opened==selected)reveal(selected);});
        }
    }
    void reveal(Group group) {
        Grid grid=group.grid;if(grid.getChildCount()==0||!(group.heading.getParent() instanceof View))return;
        View appRow=(View)group.heading.getParent();
        int top=appRow.getTop(),bottom=group.details.getTop()+grid.getTop()+grid.getPaddingTop()+grid.getChildAt(0).getHeight()+dp(8);
        scroll.smoothScrollTo(0,revealTarget(scroll.getScrollY(),scroll.getHeight(),top,bottom));
    }
    static int revealTarget(int y,int viewport,int headingTop,int firstRowBottom){
        if(headingTop<y)return headingTop;
        if(firstRowBottom>y+viewport)return Math.max(y,Math.min(headingTop,firstRowBottom-viewport));
        return y;
    }
    /** The widget's cells: from its rendered preview, else from the item, else 1 × 1. */
    static int[] spanOf(Item item,Drawable artwork){
        if(artwork instanceof WidgetPreviewRenderer.Preview){
            WidgetPreviewRenderer.Preview preview=(WidgetPreviewRenderer.Preview)artwork;return new int[]{preview.spanX,preview.spanY};
        }
        if(item.spanX>0&&item.spanY>0)return WidgetPreviewSize.spans(item.spanX,item.spanY,0,0);
        return new int[]{1,1};
    }
    private Card card(Item item) {
        Context c=getContext();
        Drawable artwork=null;try{artwork=item.preview.get();}catch(RuntimeException ignored){}
        int[] span=spanOf(item,artwork);
        Card card=new Card(c,span[0],span[1]);card.setPadding(dp(12),dp(12),dp(12),dp(12));card.setBackground(feedback(TILE));
        card.setDefaultFocusHighlightEnabled(false);card.setEnabled(item.supported);card.setFocusable(item.supported);card.setClickable(item.supported);
        LinearLayout title=new LinearLayout(c);title.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=text(item.label,15,item.supported?PodUi.TEXT:PodUi.SECONDARY);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        card.name=name;card.plus=item.availability==Availability.READY;
        if(item.availability==Availability.READY){Glyph plus=new Glyph(c,3);plus.setClickable(false);plus.setFocusable(false);plus.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            title.addView(plus,new LinearLayout.LayoutParams(dp(24),dp(28)));}card.addView(title);
        String status=item.availability==Availability.READY?"Ready"
                :item.availability==Availability.NEEDS_REGISTRATION?"Needs registration":"Unavailable";
        int statusColor=item.availability==Availability.READY?PodUi.SUCCESS
                :item.availability==Availability.NEEDS_REGISTRATION?PodUi.WARNING:PodUi.SECONDARY;
        // One meta line: status, cells and what adding involves. It wraps rather than hiding consent text.
        SpannableStringBuilder line=new SpannableStringBuilder(status);
        line.setSpan(new ForegroundColorSpan(statusColor),0,status.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.setSpan(new StyleSpan(Typeface.BOLD),0,status.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        line.append(" · ").append(String.valueOf(span[0])).append(" × ").append(String.valueOf(span[1])); // "1 × 1" never splits
        if(!item.detail.isEmpty())line.append(" · ").append(item.detail);
        TextView meta=text("",12,PodUi.SECONDARY);meta.setText(line);meta.setPadding(0,dp(3),0,0);card.addView(meta);
        boolean sized=artwork!=null&&artwork.getIntrinsicWidth()>0&&artwork.getIntrinsicHeight()>0;
        PreviewBox preview=new PreviewBox(c,sized);card.preview=preview;
        preview.setImageDrawable(artwork==null?item.fallback:artwork);
        if(!sized){
            // No usable preview: a faint placeholder with the app's widget icon, not a full-size grey box.
            preview.setScaleType(artwork==null?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.FIT_XY);
            if(artwork==null)preview.setPadding(0,dp(20),0,dp(20));
            preview.setBackground(PodUi.roundRect(PLACEHOLDER,Color.TRANSPARENT,10,c));
        }
        preview.setContentDescription(item.label+(artwork==null?" app icon; no preview provided":" preview"));
        LinearLayout.LayoutParams image=new LinearLayout.LayoutParams(-2,-2);image.gravity=Gravity.CENTER_HORIZONTAL;image.topMargin=dp(10);
        card.addView(preview,image);
        if(!item.warning.isEmpty()){TextView warning=text(item.warning,12,PodUi.WARNING);warning.setMaxLines(2);
            warning.setEllipsize(TextUtils.TruncateAt.END);warning.setPadding(0,dp(8),0,0);card.addView(warning);}
        if(!item.reason.isEmpty()){TextView reason=text(item.reason,12,PodUi.SECONDARY);reason.setPadding(0,dp(8),0,0);card.addView(reason);}
        if(item.availability==Availability.UNAVAILABLE)preview.setAlpha(.45f);
        else if(item.availability==Availability.NEEDS_REGISTRATION)preview.setAlpha(.75f);
        StringBuilder spoken=new StringBuilder(item.label).append(", ").append(status).append(", ")
                .append(span[0]).append(" by ").append(span[1]).append(" cells");
        for(String part:new String[]{item.size,item.detail,item.appNote,item.warning,item.reason})if(!part.isEmpty())spoken.append(", ").append(part);
        card.setContentDescription(spoken);
        if(item.supported)card.setOnClickListener(v->{
            if(disposed||selected||filterPending||rows.opened==null||!rows.opened.grid.cards.contains(v))return;
            selected=true;dismiss();item.select.run();
        });
        return card;
    }
    @Override public void dismiss(){
        if(!disposed){disposed=true;++revealGeneration;search.removeTextChangedListener(watcher);
            updates.removeCallbacksAndMessages(null);
            if(owner!=null)owner.removeOnLayoutChangeListener(bounds);owner=null;
            rows.clear();matches.clear();catalog.clear();expandedKey=null;
            if(closed!=null)closed.run();}super.dismiss();
    }
    /** A widget card: its cells and preview, so the grid can size and pack it. */
    static final class Card extends LinearLayout {
        final int spanX,spanY;PreviewBox preview;TextView name;boolean plus;
        Card(Context c,int spanX,int spanY){super(c);setOrientation(VERTICAL);this.spanX=spanX;this.spanY=spanY;}
    }
    /**
     * A preview shown at the box its grid gives it. A sized preview keeps its shape (the box has the
     * same shape); an unsized one (icon fallback) fills a faint placeholder box.
     */
    static final class PreviewBox extends ImageView {
        final boolean sized;int boxWidth,boxHeight;
        PreviewBox(Context c,boolean sized){super(c);this.sized=sized;setScaleType(ScaleType.FIT_CENTER);}
        void setBox(int width,int height){
            if(width==boxWidth&&height==boxHeight)return;
            boxWidth=width;boxHeight=height;forceLayout();
        }
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getMode(w)==MeasureSpec.UNSPECIFIED?boxWidth:Math.min(boxWidth,MeasureSpec.getSize(w));
            setMeasuredDimension(Math.max(0,width),Math.max(0,boxHeight));
        }
    }
    /**
     * The expanded app's widget cards on fixed-size columns ({@link WidgetPreviewSize#gridPlan}).
     * Each card is as many columns wide as its preview needs, rows are packed first-fit with the
     * biggest cards first, and cards keep their own height (top-aligned, never stretched).
     */
    static final class Grid extends LinearLayout {
        final List<View> cards=new ArrayList<>();int columns,columnWidth;
        private final int[] plan=new int[2];
        // Allocate only for the expanded provider. Drop the entire pool when its previews go away.
        private List<LinearLayout> rows;
        private WidgetPreviewSize.Packing packing;
        private int rowGap;
        void clearCards(){
            for(int i=0;i<getChildCount();i++)((LinearLayout)getChildAt(i)).removeAllViews();
            removeAllViews();cards.clear();rows=null;packing=null;
            columns=columnWidth=rowGap=0;
        }
        Grid(Context c){super(c);setOrientation(VERTICAL);}
        private int dp(int value){return PodUi.dp(getContext(),value);}
        @Override protected void onMeasure(int w,int h){
            int gap=dp(12),width=MeasureSpec.getSize(w)-getPaddingLeft()-getPaddingRight();
            WidgetPreviewSize.gridPlan(width,gap,dp(WidgetPreviewSize.GRID_CELL_DP),dp(WidgetPreviewSize.GRID_MIN_CELL_DP),plan);
            if(!cards.isEmpty()&&(plan[0]!=columns||plan[1]!=columnWidth||gap!=rowGap||getChildCount()==0))
                rebuild(plan[0],plan[1],gap);
            super.onMeasure(w,h);
        }
        private void rebuild(int columns,int columnWidth,int gap){
            if(packing==null){
                packing=new WidgetPreviewSize.Packing(cards.size());
                rows=new ArrayList<>();
            }
            this.columns=columns;this.columnWidth=columnWidth;rowGap=gap;
            int pad=dp(12),count=cards.size();float perDp=getResources().getDisplayMetrics().density;
            float columnInner=columnWidth-2f*pad,maxHeight=dp(WidgetPreviewSize.MAX_CARD_PREVIEW_DP);
            float scale=WidgetPreviewSize.previewScale(columns,columnInner,perDp,PodUi.scale(getContext()));
            float[] size=packing.size;
            for(int i=0;i<count;i++){
                Card card=(Card)cards.get(i);PreviewBox box=card.preview;
                int span=WidgetPreviewSize.gridColumns(card.spanX,columns);
                float inner=span*columnWidth+(span-1)*gap-2f*pad;
                Drawable d=box.getDrawable();
                if(box.sized&&d!=null){
                    WidgetPreviewSize.cardPreviewSize(inner,d.getIntrinsicWidth(),d.getIntrinsicHeight(),scale,maxHeight,size);
                    box.setBox(Math.max(1,Math.round(size[0])),Math.max(1,Math.round(size[1])));
                    span=WidgetPreviewSize.columnsToHold(size[0],span,columnWidth,gap,pad);packing.heights[i]=size[1];
                }else{span=1;box.setBox(Math.max(1,Math.round(columnInner)),dp(80));packing.heights[i]=dp(80);}
                packing.widths[i]=span;card.forceLayout();
            }
            packing.pack(columns);
            boolean move=!sameRows();
            View focused=move?findFocus():null;
            if(move){
                for(int i=0;i<getChildCount();i++)rows.get(i).removeAllViews();
                while(getChildCount()>packing.rowCount)removeViewAt(getChildCount()-1);
            }
            for(int r=0;r<packing.rowCount;r++){
                if(r==rows.size()){
                    LinearLayout row=new LinearLayout(getContext());
                    row.setGravity(Gravity.TOP|Gravity.START);row.setBaselineAligned(false);
                    row.setLayoutParams(new LayoutParams(-1,-2));
                    rows.add(row);
                }
                LinearLayout row=rows.get(r);
                ((LayoutParams)row.getLayoutParams()).topMargin=r==0?0:gap;
                if(row.getParent()==null)addView(row);
                for(int i=packing.first[r];i!=-1;i=packing.next[i]){
                    View card=cards.get(i);
                    LayoutParams p=(LayoutParams)card.getLayoutParams();
                    if(p==null)p=new LayoutParams(0,-2);
                    int span=packing.widths[i];
                    p.width=span*columnWidth+(span-1)*gap;
                    p.setMarginStart(i==packing.first[r]?0:gap);
                    if(move)row.addView(card,p);
                }
                alignTitles(row,pad,gap);
                row.forceLayout();
            }
            if(focused!=null&&!focused.isFocused())focused.requestFocus();
        }
        private boolean sameRows(){
            if(getChildCount()!=packing.rowCount)return false;
            for(int r=0;r<packing.rowCount;r++){
                LinearLayout row=rows.get(r);
                int child=0;
                for(int i=packing.first[r];i!=-1;i=packing.next[i])
                    if(row.getChildAt(child++)!=cards.get(i))return false;
                if(child!=row.getChildCount())return false;
            }
            return true;
        }
    }
    /** Keeps status lines and previews level across a row: two title lines if any title wraps. */
    static void alignTitles(LinearLayout row,int pad,int gap){
        boolean wraps=false;
        for(int i=0;i<row.getChildCount();i++){
            Card card=(Card)row.getChildAt(i);if(card.name==null)continue;
            int width=((LinearLayout.LayoutParams)card.getLayoutParams()).width-2*pad
                    -(card.plus?PodUi.dp(card.getContext(),24):0);
            if(card.name.getPaint().measureText(card.name.getText().toString())>width)wraps=true;
        }
        for(int i=0;i<row.getChildCount();i++){
            Card card=(Card)row.getChildAt(i);if(card.name==null)continue;
            int lines=wraps?2:1;
            if(card.name.getMinLines()!=lines)card.name.setMinLines(lines);
            card.name.setGravity(Gravity.START|(wraps?Gravity.TOP:Gravity.CENTER_VERTICAL));
        }
    }
    private static final class Glyph extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final int kind;boolean opened;
        private final Path arrow;
        Glyph(Context c,int kind){
            super(c);
            this.kind=kind;
            setClickable(true);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            if(kind==1||kind==3){
                arrow=null;
            }else{
                arrow=new Path();
                arrow.moveTo(-3,-6);
                arrow.lineTo(3,0);
                arrow.lineTo(-3,6);
            }
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
        @Override protected void onDraw(Canvas canvas){
            int save=canvas.save();canvas.translate(getWidth()/2f,getHeight()/2f);float scale=PodUi.scale(getContext());canvas.scale(scale,scale);
            p.setColor(isPressed()||isHovered()||isFocused()?PodUi.TEXT:PodUi.SECONDARY);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            if(kind==1){canvas.drawCircle(-2,-2,6,p);canvas.drawLine(3,3,8,8,p);}
            else if(kind==3){canvas.drawLine(-5,0,5,0,p);canvas.drawLine(0,-5,0,5,p);}
            else {if(opened)canvas.rotate(90);canvas.drawPath(arrow,p);}
            canvas.restoreToCount(save);
        }
    }
}
