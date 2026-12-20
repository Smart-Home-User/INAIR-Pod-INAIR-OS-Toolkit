package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;

/** Presentation only. Visibility/order/preferred policy stays with the activity. */
final class WidgetPageRow extends LinearLayout {
    /** Space between the title and its status line, the same in every row. */
    static final int STATE_GAP_DP=6;
    /**
     * Space above the title, the same in every row. In gear rows the gear's target spans this space,
     * the title line and the status gap (48 wide, about 40 tall), so it never sits over the status line.
     */
    static final int TITLE_INSET_DP=13;
    final LinearLayout nameTarget;
    final TextView name,state,preview;
    final View favorite,up,down,eye,rowUp,rowDown;
    /** Optional per-widget settings gear; null on rows that have nothing to configure. */
    View settings;
    private TitleSettings titleSettings;
    /** Status line with the Preview cue; the gap above it lives in the gear row's title block when there is one. */
    private final LinearLayout stateRow;
    private final LinearLayout identity;
    ImageView modeIcon;
    private final LinearLayout top,actions,corner;
    private final TextView actionCaption,reason;
    private final LayoutParams narrowActions,wideActions;
    private final String label;
    private final int pageNumber;
    private final boolean shown,preferred,canMoveEarlier,canMoveLater;
    private boolean shortcut,pageBlocked,toggleAllowed=true;
    /** Gesture mode rows (Gesture modes page): own status text, no star; pinned rows have no controls. */
    private boolean gestureMode,pinned;
    private String modeStatus;
    private String toggleReason;
    private Boolean stacked;
    private int orderColumns = 1, orderColumn, movableBefore, movableAfter;

    WidgetPageRow(Context c){this(c,"Widget",1,true,false,false,false,()->{},()->{},()->{},()->{});}
    WidgetPageRow(Context c,String label,int pageNumber,boolean shown,boolean preferred,
            boolean canMoveUp,boolean canMoveDown,Runnable toggle,Runnable choose,Runnable moveUp,Runnable moveDown){
        // Text stays 12 units in: 6 of row padding plus 6 inside the name block, which shows link feedback.
        // The title's top inset sits inside the name block so gear rows can use it as target height.
        super(c);setOrientation(VERTICAL);setPadding(dp(6),0,dp(4),dp(TITLE_INSET_DP-4));
        top=new LinearLayout(c);top.setGravity(Gravity.CENTER_VERTICAL);
        nameTarget=new LinearLayout(c);nameTarget.setOrientation(VERTICAL);
        nameTarget.setGravity(Gravity.TOP);nameTarget.setMinimumHeight(dp(48));nameTarget.setPadding(dp(6),0,dp(6),dp(4));
        this.label=label;this.pageNumber=pageNumber;this.shown=shown;this.preferred=preferred;
        canMoveEarlier=canMoveUp;canMoveLater=canMoveDown;
        // Information only: the eye is the sole visibility control and Preview is its own link.
        nameTarget.setClickable(false);nameTarget.setFocusable(false);
        // Hidden rows use the disabled grey (the lighter secondary grey read as nearly shown).
        name=PodUi.readingText(c,label,16,shown?PodUi.TEXT:PodUi.HIDDEN_TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        name.setMaxLines(3);name.setEllipsize(TextUtils.TruncateAt.END);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        state=PodUi.readingText(c,"",12,PodUi.SECONDARY);
        state.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        reason=PodUi.readingText(c,"",12,androidx.core.graphics.ColorUtils.blendARGB(PodUi.SECONDARY,PodUi.TEXT,.25f));
        reason.setVisibility(GONE);reason.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        preview=PodUi.readingText(c,"Preview",13,PodUi.CYAN);preview.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        preview.setTextColor(PodUi.linkText());preview.setVisibility(GONE);
        // Only the Preview word is the link; its own padded background shows hover/press/focus.
        preview.setPadding(dp(PodUi.HOVER_GAP_DP),dp(3),dp(PodUi.HOVER_GAP_DP),dp(3));preview.setDefaultFocusHighlightEnabled(false);
        stateRow=new LinearLayout(c);stateRow.setGravity(Gravity.CENTER_VERTICAL);
        stateRow.addView(state,new LayoutParams(-2,-2));LayoutParams previewParams=new LayoutParams(-2,-2);
        // Negative margins keep the word where it sat before the padding was added.
        previewParams.setMarginStart(dp(2));previewParams.topMargin=-dp(3);previewParams.bottomMargin=-dp(3);
        stateRow.addView(preview,previewParams);
        PodUi.allowOverhang(preview);  // Its highlight was cut off at the top and bottom
        // The card's top block can end right at the link (tiles without a gear), so the card lets it overhang too.
        setClipChildren(false);
        LayoutParams stateParams=new LayoutParams(-1,-2);stateParams.topMargin=dp(STATE_GAP_DP);
        nameTarget.addView(name,titleParams());nameTarget.addView(stateRow,stateParams);
        LayoutParams reasonParams=new LayoutParams(-1,-2);reasonParams.topMargin=dp(4);nameTarget.addView(reason,reasonParams);
        identity=new LinearLayout(c);
        identity.addView(nameTarget,new LayoutParams(-1,-2));
        top.addView(identity,new LayoutParams(0,-2,1));addView(top,new LayoutParams(-1,-2));
        actions=new LinearLayout(c);actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        corner=new LinearLayout(c);
        actionCaption=PodUi.readingText(c,"Page controls",12,PodUi.SECONDARY);actions.addView(actionCaption,new LayoutParams(0,-2,1));
        favorite=new Glyph(c,0,preferred);favorite.setContentDescription(preferred?label+" is the Preferred Widget":"Make "+label+" the Preferred Widget; shows the page if hidden");
        favorite.setSelected(preferred);favorite.setOnClickListener(v->choose.run());
        up=new Glyph(c,1,false);up.setEnabled(canMoveUp);up.setContentDescription("Move "+label+" earlier in saved page order"+(canMoveUp?"":"; already first"));up.setOnClickListener(v->moveUp.run());
        down=new Glyph(c,2,false);down.setEnabled(canMoveDown);down.setContentDescription("Move "+label+" later in saved page order"+(canMoveDown?"":"; already last"));down.setOnClickListener(v->moveDown.run());
        up.setTooltipText("Move earlier");down.setTooltipText("Move later");
        rowUp=new Glyph(c,1,false);rowDown=new Glyph(c,2,false);
        rowUp.setContentDescription("Move "+label+" one row up");rowDown.setContentDescription("Move "+label+" one row down");
        rowUp.setTooltipText("Move one row up");rowDown.setTooltipText("Move one row down");
        showDirection(up,canMoveUp);showDirection(down,canMoveDown);
        showDirection(rowUp,false);showDirection(rowDown,false);
        eye=new Glyph(c,3,shown);eye.setOnClickListener(v->toggle.run());
        for(View v:new View[]{favorite,up,down,eye})actions.addView(v,new LayoutParams(dp(48),dp(48)));
        narrowActions=new LayoutParams(-1,dp(48));narrowActions.topMargin=dp(4);
        // Center the page controls on the title and status block rather than on the inset above it.
        wideActions=new LayoutParams(-2,dp(48));wideActions.topMargin=dp(TITLE_INSET_DP/2f-2);top.addView(actions,wideActions);
        refresh();
    }
    /** Enables or disables the eye; reason is shown only while it is disabled. Presentation only. */
    void setToggleAllowed(boolean allowed,String reason){toggleAllowed=allowed;toggleReason=reason;refresh();}
    /** Adds a 48dp gear target right after the name block. Independent of the eye, so hidden pages keep it enabled. */
    void setSettingsAction(String description,Runnable action){
        detachSettings();
        settings=null;
        if(action!=null){
            Glyph gear=new Glyph(getContext(),4,false);gear.setContentDescription(description);gear.setTooltipText(description);
            gear.setOnClickListener(v->action.run());settings=gear;
        }
        placeSettings(orderColumns>1);
    }

    private void detachSettings(){
        if(stateRow.getParent()==this){
            removeView(stateRow);
            nameTarget.addView(stateRow,1,new LayoutParams(-1,-2));
            stateRow.setPadding(0,0,0,0);
            stateRow.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams link=(LayoutParams)preview.getLayoutParams();link.topMargin=-dp(3);link.bottomMargin=-dp(3);
        }
        if(settings!=null && settings.getParent() instanceof ViewGroup parent)parent.removeView(settings);
        if(titleSettings==null)return;
        titleSettings.removeView(name);nameTarget.removeView(titleSettings);titleSettings=null;
        nameTarget.addView(name,0,titleParams());
    }

    private void placeSettings(boolean tiles){
        LayoutParams statusParams=(LayoutParams)stateRow.getLayoutParams();
        statusParams.topMargin=dp(tiles?2:STATE_GAP_DP);
        boolean widgetTileWithGear=tiles&&!gestureMode&&settings!=null;
        ((LayoutParams)top.getLayoutParams()).weight=tiles&&!widgetTileWithGear?1f:0f;
        if(settings!=null){
            nameTarget.removeView(name);
            titleSettings=new TitleSettings(getContext(),name,(Glyph)settings,tiles,!gestureMode);
            nameTarget.addView(titleSettings,0,new LayoutParams(-1,-2));
            if(widgetTileWithGear){
                // Keep the status and Preview link below all of the top controls.
                nameTarget.removeView(stateRow);
                stateRow.setPaddingRelative(dp(6),0,dp(6),0);
                stateRow.setGravity(Gravity.TOP|Gravity.START);
                LayoutParams link=(LayoutParams)preview.getLayoutParams();link.topMargin=0;link.bottomMargin=0;
                addView(stateRow,1,new LayoutParams(-1,-2,1f));
            }else{
                statusParams.topMargin=0;
            }
        }
        // Bring the star toward the eye while keeping the eye on the right-arrow axis.
        ((Glyph)favorite).setVisibleEndInset(tiles?name.getPaint().measureText(" "):Float.NaN);
    }
    /**
     * Shows a cyan Preview link beside the state that opens the floating preview. Only the word itself
     * is the target and the only part with hover feedback; the name stays plain information.
     */
    void setPreviewAction(Runnable action){
        boolean on=action!=null;preview.setVisibility(on?VISIBLE:GONE);
        preview.setOnClickListener(on?v->action.run():null);preview.setClickable(on);preview.setFocusable(on);
        preview.setBackground(on?PodUi.linkStates(getContext()):null);
        preview.setContentDescription(on?"Preview "+label:null);
    }
    /**
     * Reuses the row for a gesture mode: a leading mode icon, the given status line and no star.
     * A pinned row (Native Air Mouse) keeps no controls, since it is always first and always shown.
     */
    void asGestureMode(android.graphics.drawable.Drawable icon,String status,boolean pinnedRow){
        gestureMode=true;pinned=pinnedRow;modeStatus=status;
        favorite.setVisibility(GONE);favorite.setSelected(false);favorite.setContentDescription(null);
        favorite.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        actionCaption.setText("Mode controls");
        up.setContentDescription("Move "+label+" earlier in the gesture cycle"+(up.isEnabled()?"":"; already first"));
        down.setContentDescription("Move "+label+" later in the gesture cycle"+(down.isEnabled()?"":"; already last"));
        if(icon!=null){
            modeIcon=new ImageView(getContext());modeIcon.setScaleType(ImageView.ScaleType.FIT_XY);
            modeIcon.setImageDrawable(icon);modeIcon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams iconSize=new LayoutParams(dp(26),dp(22));
            iconSize.setMarginEnd(dp(6));iconSize.topMargin=pinned?0:dp(TITLE_INSET_DP);
            identity.addView(modeIcon,0,iconSize);
            nameTarget.setLayoutParams(new LayoutParams(pinned?LayoutParams.WRAP_CONTENT:0,-2,pinned?0f:1f));
            identity.setGravity(pinned?Gravity.CENTER:Gravity.TOP|Gravity.START);
            identity.setPaddingRelative(pinned?0:dp(6),0,0,0);
            nameTarget.setPadding(0,0,0,0);name.setGravity(Gravity.START);state.setGravity(Gravity.START);
        }
        if(pinned){
            actions.setVisibility(GONE);nameTarget.setMinimumHeight(0);
            identity.setLayoutParams(new LayoutParams(-2,-2));
            top.setGravity(Gravity.CENTER);
            ((LayoutParams)name.getLayoutParams()).topMargin=0;
            setPadding(dp(12),dp(12),dp(12),dp(12));
            setBackgroundColor(0x20000000);
        }
        refresh();
    }
    /** Reuses the row as a navigation shortcut; pageEnabled is whether the widget page itself is shown. */
    void asShortcut(boolean pageEnabled){
        shortcut=true;pageBlocked=!pageEnabled;
        favorite.setVisibility(GONE);favorite.setSelected(false);favorite.setContentDescription(null);
        favorite.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        actionCaption.setText("Button controls");
        up.setContentDescription("Move "+label+" earlier in saved shortcut order");
        down.setContentDescription("Move "+label+" later in saved shortcut order");refresh();
    }
    private void refresh(){
        String s=gestureMode?modeStatus:shortcut?(pageBlocked?"Widget page hidden":shown?"Button shown":"Button hidden")
                :shown?"Page "+pageNumber+(preferred?" · Preferred":" · Shown"):"Hidden";
        state.setText(s);state.setTextColor(preferred&&!shortcut&&!gestureMode?PodUi.SUCCESS:shown?PodUi.SECONDARY:PodUi.HIDDEN_TEXT);
        nameTarget.setContentDescription(label+", "+(gestureMode||shortcut?s:shown?"shown, page "+pageNumber:"hidden")
                +(preferred&&!shortcut&&!gestureMode?", Preferred Widget":""));
        boolean allowed=toggleAllowed&&!pageBlocked;
        String why=pageBlocked?"Show its widget page first.":toggleAllowed||toggleReason==null||toggleReason.isEmpty()?null:toggleReason;
        eye.setEnabled(allowed);
        reason.setText(why==null?"":why);reason.setVisibility(!allowed&&why!=null?VISIBLE:GONE);
        eye.setContentDescription((shown?"Hide ":"Show ")+label+(gestureMode?" in the gesture cycle":shortcut?" shortcut button":" page")
                +(!allowed&&why!=null?". "+why:""));
    }
    @Override protected void onMeasure(int width,int height){
        if(orderColumns>1){
            // The Activity's display scale can settle after construction. Match the gear title's layout-time inset.
            if(titleSettings==null)((LayoutParams)name.getLayoutParams()).topMargin=pinned?0:dp(TITLE_INSET_DP);
            super.onMeasure(width,height);
            return;
        }
        // Controls stay beside the name when the visible 48-unit controls leave the name 120
        // units plus a gear's 48 (it wraps if longer); otherwise they stack under the name.
        boolean narrow=MeasureSpec.getSize(width)<sideBySideWidth();
        if(stacked==null||stacked!=narrow){
            View focusedAction=actions.findFocus();
            stacked=narrow;((LinearLayout)actions.getParent()).removeView(actions);
            if(narrow)addView(actions,narrowActions);else top.addView(actions,wideActions);
            if(focusedAction!=null)focusedAction.requestFocus();
        }
        actionCaption.setVisibility(narrow&&MeasureSpec.getSize(width)>=dp(320)?VISIBLE:GONE);
        if(pinned)actions.setVisibility(GONE);
        super.onMeasure(width,height);
    }
    boolean stacked(){return Boolean.TRUE.equals(stacked);}

    void setRowMoves(java.util.function.IntConsumer swapRows, int before, int after) {
        movableBefore=before;
        movableAfter=after;
        rowUp.setOnClickListener(v->swapRows.accept(-orderColumns));
        rowDown.setOnClickListener(v->swapRows.accept(orderColumns));
        updateRowMoves();
    }

    void setOrderPosition(int count,int slot) {
        int column=slot%count;
        View focused=count!=orderColumns||column!=orderColumn?findFocus():null;
        boolean tiles=count>1;
        boolean layoutChanged=tiles!=(orderColumns>1);
        orderColumns=count;
        orderColumn=column;
        if(layoutChanged) arrangeActions(tiles);
        float angle = tiles ? (getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 90f : -90f) : 0f;
        if (up.getRotation() != angle) {
            up.setRotation(angle);
            down.setRotation(angle);
        }
        updateRowMoves();
        if(focused==rowUp || focused==rowDown || focused==up || focused==down){
            if(focused.isShown() && focused.isEnabled()) focused.requestFocus();
            else {
                boolean vertical=focused==rowUp||focused==rowDown;
                boolean earlier=focused==up||focused==rowUp;
                View opposite=vertical?(earlier?rowDown:rowUp):(earlier?down:up);
                View sameDirection=vertical?(earlier?up:down):(earlier?rowUp:rowDown);
                View last=vertical?(earlier?down:up):(earlier?rowDown:rowUp);
                for(View next:new View[]{opposite,sameDirection,last,eye}){
                    if(next.isShown() && next.isEnabled() && next.requestFocus()) break;
                }
            }
        }
    }

    private void updateRowMoves() {
        boolean grid=orderColumns>1;
        showDirection(up,canMoveEarlier&&(!grid||orderColumn>0));
        showDirection(down,canMoveLater&&(!grid||orderColumn<orderColumns-1));
        showDirection(rowUp,grid&&movableBefore>=orderColumns);
        showDirection(rowDown,grid&&movableAfter>=orderColumns);
        if(grid)actions.setVisibility(up.isEnabled()||down.isEnabled()||rowUp.isEnabled()||rowDown.isEnabled()?VISIBLE:GONE);
    }

    private void showDirection(View arrow, boolean available) {
        arrow.setEnabled(available);
        arrow.setClickable(available);
        arrow.setFocusable(available);
        // Keep the outer positions fixed and let the available vertical directions center together.
        arrow.setVisibility(available?VISIBLE:(arrow==rowUp||arrow==rowDown?GONE:INVISIBLE));
    }

    private LayoutParams actionSize() { return new LayoutParams(dp(48),dp(48)); }

    private void arrangeActions(boolean tiles) {
        View focus=findFocus();
        detachSettings();
        ((ViewGroup)actions.getParent()).removeView(actions);
        if(corner.getParent()!=null)top.removeView(corner);
        corner.removeAllViews();
        actions.removeAllViews();
        setBackground(tiles?(pinned?PodUi.roundRect(0x09ffffff,GlassSurface.EDGE,14,getContext(),1):PodUi.pageCard(14,getContext())):null);
        // When a sibling wraps, keep the tile header at the top and the move controls at the bottom.
        ((LayoutParams)top.getLayoutParams()).weight=tiles?1f:0f;
        top.setGravity(pinned?Gravity.CENTER:tiles?Gravity.TOP:Gravity.CENTER_VERTICAL);
        setPadding(dp(tiles?4:6),0,dp(4),dp(tiles?2:TITLE_INSET_DP-4));
        nameTarget.setPaddingRelative(dp(6),0,tiles?0:dp(6),dp(tiles?0:4));
        if(gestureMode)nameTarget.setPadding(0,0,0,0);
        if(pinned){
            setPadding(dp(12),dp(12),dp(12),dp(12));
            if(!tiles)setBackgroundColor(0x20000000);
        }
        if(tiles){
            corner.addView(favorite,actionSize());
            corner.addView(eye,actionSize());
            corner.setVisibility(pinned?GONE:VISIBLE);
            LayoutParams cornerParams=new LayoutParams(-2,dp(48));
            cornerParams.gravity=Gravity.TOP|Gravity.END;
            top.addView(corner,cornerParams);
            actions.addView(up,actionSize());
            actions.addView(new android.widget.Space(getContext()),new LayoutParams(0,1,1));
            actions.addView(rowUp,actionSize());
            actions.addView(rowDown,actionSize());
            actions.addView(new android.widget.Space(getContext()),new LayoutParams(0,1,1));
            actions.addView(down,actionSize());
            addView(actions,new LayoutParams(-1,dp(48)));
        }else{
            actions.addView(actionCaption,new LayoutParams(0,-2,1));
            for(View child:new View[]{favorite,up,down,eye})actions.addView(child,actionSize());
            top.addView(actions,wideActions);
            actions.setVisibility(pinned?GONE:VISIBLE);
        }
        placeSettings(tiles);
        stacked=null;
        if(focus!=null&&focus.isShown())focus.requestFocus();
    }
    /**
     * Same width rule for every row of a list: controls inline when the name keeps 120 units plus
     * room for a settings gear (rows with and without a gear then switch together).
     */
    private int sideBySideWidth(){
        int controls=0;for(View v:new View[]{favorite,up,down,eye})if(v.getVisibility()!=GONE)controls+=dp(48);
        return controls+dp(120+48)+getPaddingLeft()+getPaddingRight()+dp(12+8);
    }
    private LayoutParams titleParams(){LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(TITLE_INSET_DP);return p;}
    private int dp(float value){return PodUi.dp(getContext(),value);}
    /** Widget gears follow the displayed title. Gesture modes keep their existing title block. */
    private static final class TitleSettings extends ViewGroup {
        private final TextView title;
        private final Glyph gear;
        private final boolean tiled,widget;
        TitleSettings(Context c,TextView title,Glyph gear,boolean tiled,boolean widget){
            super(c);this.title=title;this.gear=gear;this.tiled=tiled;this.widget=widget;addView(title);addView(gear);
        }
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w),box=PodUi.dp(getContext(),48);
            // The leading area of the gear target can cover the static title without covering its letters.
            int titleRoom=tiled&&widget?PodUi.dp(getContext(),14):0;
            title.measure(MeasureSpec.makeMeasureSpec(Math.max(0,width-box+titleRoom-gestureGap()),MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            int height=PodUi.dp(getContext(),TITLE_INSET_DP)+title.getMeasuredHeight()+PodUi.dp(getContext(),STATE_GAP_DP);
            if(tiled&&widget)height=Math.max(box,height);
            gear.measure(MeasureSpec.makeMeasureSpec(box,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
            setMeasuredDimension(width,resolveSize(height,h));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            int width=r-l,titleWidth=title.getMeasuredWidth(),box=gear.getMeasuredWidth();
            int inset=PodUi.dp(getContext(),TITLE_INSET_DP);
            boolean rtl=getLayoutDirection()==LAYOUT_DIRECTION_RTL;
            int titleX=rtl?width-titleWidth:0;
            title.layout(titleX,inset,titleX+titleWidth,inset+title.getMeasuredHeight());
            android.text.Layout layout=title.getLayout();
            if(layout==null||layout.getLineCount()==0){
                int gearX=rtl?0:Math.max(0,width-box);
                gear.layout(gearX,0,gearX+box,gear.getMeasuredHeight());
                return;
            }
            int line=widget?layout.getLineCount()-1:0;
            float titleEnd=rtl?titleWidth-title.getTotalPaddingLeft()-layout.getLineLeft(line)
                    :title.getTotalPaddingLeft()+layout.getLineRight(line);
            int gearStart=widget?Math.max(0,Math.min((int)titleEnd,width-box)):titleWidth+gestureGap();
            int gearX=rtl?width-gearStart-box:gearStart;
            gear.layout(gearX,0,gearX+box,gear.getMeasuredHeight());
            gear.setInlineCenterY(inset+title.getTotalPaddingTop()+(layout.getLineTop(line)+layout.getLineBottom(line))/2f);
            float spaces=title.getPaint().measureText("  ");
            gear.setInlineVisibleStart(widget?titleEnd-gearStart+spaces:spaces-gestureGap());
        }
        private int gestureGap(){return !widget&&!tiled?PodUi.dp(getContext(),4):0;}
    }
    private static final class Glyph extends View {
        private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);private final Path path=new Path(),extra=new Path();
        private final RectF outlineBounds=new RectF(),halo=new RectF();private final Paint soft=new Paint(Paint.ANTI_ALIAS_FLAG);private float inlineVisibleStart=Float.NaN,inlineCenterY=Float.NaN,visibleEndInset=Float.NaN;
        private final int type;private final boolean chosen;
        Glyph(Context c,int type,boolean chosen){
            super(c);this.type=type;this.chosen=chosen;setClickable(true);setFocusable(true);setDefaultFocusHighlightEnabled(false);setBackground(null);
            if(type==0){for(int i=0;i<10;i++){double angle=-Math.PI/2+i*Math.PI/5;float r=i%2==0?8:3.8f;
                float x=12+(float)Math.cos(angle)*r,y=12+(float)Math.sin(angle)*r;if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}path.close();}
            else if(type==4){
                WidgetNavigationGlyphs.settingsGear(path,extra);path.computeBounds(outlineBounds,true);
            }
            else if(type==3){
                path.moveTo(2.5f,12);path.cubicTo(5.5f,6.8f,8.5f,5,12,5);path.cubicTo(15.5f,5,18.5f,6.8f,21.5f,12);
                path.cubicTo(18.5f,17.2f,15.5f,19,12,19);path.cubicTo(8.5f,19,5.5f,17.2f,2.5f,12);path.close();
                extra.addCircle(12,12,3f,Path.Direction.CW);
                if(!chosen){extra.moveTo(4.5f,19.5f);extra.lineTo(19.5f,4.5f);}
            }
            else{
                float direction=type==1?-1:1;
                path.moveTo(12,12-direction*7);path.lineTo(12,12+direction*7);
                path.moveTo(7,12+direction*2);path.lineTo(12,12+direction*7);path.lineTo(17,12+direction*2);
            }
            if(type==0)path.computeBounds(outlineBounds,true);
        }
        void setVisibleEndInset(float value){if(Float.compare(visibleEndInset,value)!=0){visibleEndInset=value;invalidate();}}
        void setInlineVisibleStart(float value){float next=Math.max(0,value);if(Float.compare(inlineVisibleStart,next)!=0){inlineVisibleStart=next;invalidate();}}
        void setInlineCenterY(float value){if(Float.compare(inlineCenterY,value)!=0){inlineCenterY=value;invalidate();}}
        @Override protected void onDraw(Canvas canvas){
            boolean active=isPressed()||isHovered()||isFocused();
            int eyeRest=chosen?PodUi.SUCCESS:PodUi.SECONDARY;
            // Unavailable controls stay readable (about 4:1 on the card) but clearly quieter than live ones.
            ink.setColor(!isEnabled()?PodUi.DISABLED_TEXT:type==3?PodUi.iconFeedbackTint(eyeRest).getColorForState(getDrawableState(),eyeRest)
                    :active?(type==0?PodUi.SUCCESS:PodUi.BLUE):chosen?PodUi.SUCCESS:PodUi.SECONDARY);
            ink.setStyle(type==0&&chosen?Paint.Style.FILL:Paint.Style.STROKE);ink.setStrokeWidth(1.9f);ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeJoin(Paint.Join.ROUND);
            int saved=canvas.save();float unit=PodUi.dp(getContext(),20)/24f;
            float left=(getWidth()-24*unit)/2;
            if(Float.isFinite(inlineVisibleStart)){
                float stroke=ink.getStyle()==Paint.Style.STROKE?ink.getStrokeWidth()/2f:0f;
                left=getLayoutDirection()==LAYOUT_DIRECTION_RTL?getWidth()-inlineVisibleStart-(outlineBounds.right+stroke)*unit
                        :Math.max(0,inlineVisibleStart-(outlineBounds.left-stroke)*unit);
            }
            if(Float.isFinite(visibleEndInset)){
                float stroke=ink.getStyle()==Paint.Style.STROKE?ink.getStrokeWidth()/2f:0f;
                left=getLayoutDirection()==LAYOUT_DIRECTION_RTL?visibleEndInset-(outlineBounds.left-stroke)*unit
                        :getWidth()-visibleEndInset-(outlineBounds.right+stroke)*unit;
            }
            float glyphTop=Float.isFinite(inlineCenterY)?inlineCenterY-12*unit:(getHeight()-24*unit)/2;
            if(isEnabled()&&(active)){
                // A soft square around the icon, kept inside this view. Near an edge it is smaller on both sides, so the
                // icon stays in its middle.
                float pad=Math.min(PodUi.dp(getContext(),5),Math.min(left,getWidth()-left-24*unit));
                halo.set(left-pad,glyphTop-pad,left+24*unit+pad,glyphTop+24*unit+pad);
                halo.intersect(0,0,getWidth(),getHeight());
                soft.setColor(isPressed()?PodUi.SOFT_PRESS_FILL:PodUi.HOVER_FILL);
                float r=PodUi.dp(getContext(),8);canvas.drawRoundRect(halo,r,r,soft);
            }
            canvas.translate(left,glyphTop);canvas.scale(unit,unit);canvas.drawPath(path,ink);
            if(type==3||type==4)canvas.drawPath(extra,ink);
            canvas.restoreToCount(saved);
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
    }
}
