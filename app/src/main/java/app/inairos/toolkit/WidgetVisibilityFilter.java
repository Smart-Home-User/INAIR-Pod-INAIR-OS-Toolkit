package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.util.function.IntConsumer;

/** Presentation-only filter; owning activity supplies selection and counts. */
final class WidgetVisibilityFilter extends LinearLayout {
    static final int ALL=0, SHOWN=1, HIDDEN=2;
    private static final String[] LABELS={"All","Shown","Hidden"};
    private static final String[] TAGS={"widget-filter-all","widget-filter-shown","widget-filter-hidden"};
    private final String[] labels, descriptions, details;
    // A see-through track and a see-through blue choice (were solid).
    private static final int ACTIVE_TEXT=ColorUtils.blendARGB(PodUi.TEXT,PodUi.ACTIVE,.22f);
    private static final int REST_TEXT=ColorUtils.blendARGB(PodUi.SECONDARY,PodUi.TEXT,.14f);
    private static final int TRIGGER_ACCENT=Color.rgb(70,194,192);
    private static final int ACTIVE_STATUS=ColorUtils.blendARGB(PodUi.SECONDARY,PodUi.TEXT,.42f);
    private final TextView[] segments;
    private int selected=ALL;

    WidgetVisibilityFilter(Context context, IntConsumer changed) { this(context, changed, "widgets"); }

    WidgetVisibilityFilter(Context context, IntConsumer changed, String noun) {
        this(context, changed, LABELS, TAGS, new String[]{"All "+noun, "Shown "+noun, "Hidden "+noun});
    }

    /** The same segmented look with other choices (the Automations window-mode tabs). */
    WidgetVisibilityFilter(Context context, IntConsumer changed, String[] labels, String[] tags, String[] descriptions) {
        this(context, changed, labels, tags, descriptions, false, false);
    }

    /**
     * Opt-in segmented tabs that match the shortcut mode tabs. {@code trigger} false is a Window mode
     * pair (blue); true is an event pair such as Opens/Closes (teal).
     */
    WidgetVisibilityFilter(Context context, IntConsumer changed, String[] labels, String[] tags, String[] descriptions,
            final boolean trigger) {
        this(context, changed, labels, tags, descriptions, trigger, true);
    }

    private WidgetVisibilityFilter(Context context, IntConsumer changed, String[] labels, String[] tags,
            String[] descriptions, boolean trigger, boolean tabs) {
        super(context);
        this.labels=labels.clone();
        this.descriptions=descriptions.clone();
        details=new String[labels.length];
        segments=new TextView[labels.length];
        setOrientation(HORIZONTAL);
        int pad=tabs?0:PodUi.dp(context,1);
        setPadding(pad,pad,pad,pad);
        setBackground(PodUi.roundRect(GlassSurface.FILL,GlassSurface.EDGE,12,context));
        ColorStateList ink=new ColorStateList(new int[][]{
                {-android.R.attr.state_enabled},{android.R.attr.state_selected},
                {android.R.attr.state_pressed},{android.R.attr.state_hovered},{android.R.attr.state_focused},{}},
                new int[]{PodUi.DISABLED_TEXT,ACTIVE_TEXT,PodUi.TEXT,PodUi.TEXT,PodUi.TEXT,REST_TEXT});
        for (int i=0;i<labels.length;i++) {
            final int value=i;
            TextView segment;
            if (tabs) {
                segment=new Segment(context,labels[i],trigger?TRIGGER_ACCENT:PodUi.ACTIVE);
            } else {
                segment=PodUi.text(context,labels[i],13,PodUi.SECONDARY);
                segment.setGravity(Gravity.CENTER);
                segment.setTextColor(ink);
                segment.setSingleLine(true);
                segment.setHorizontallyScrolling(false);
                segment.setMinHeight(PodUi.dp(context,48));
                segment.setBackground(segmentBackground(context,PodUi.ACTIVE,false));
                segment.setPadding(PodUi.dp(context,4),0,PodUi.dp(context,4),0);
            }
            segment.setTag(tags[i]);
            segment.setClickable(true);
            segment.setFocusable(true);
            segment.setDefaultFocusHighlightEnabled(false);
            segment.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.RadioButton");
                    info.setText(WidgetVisibilityFilter.this.labels[value]);
                    info.setCheckable(true);
                    info.setChecked(host.isSelected());
                }
            });
            segment.setOnClickListener(v -> {
                if (selected == value) return;
                select(value);
                changed.accept(value);
            });
            segments[i]=segment;
            addView(segment,new LayoutParams(0,LayoutParams.MATCH_PARENT,1));
        }
        setMinimumHeight(PodUi.dp(context,tabs?54:48));
        select(ALL);
    }

    /** Updates the visual and accessibility state only; never invokes the callback. */
    void select(int value) {
        if (value<0||value>=segments.length) return;
        selected=value;
        for (int i=0;i<segments.length;i++) {
            boolean on=i==value;
            boolean changed=segments[i].isSelected()!=on;
            segments[i].setSelected(on);
            if (segments[i] instanceof Segment tab) {
                if (changed) tab.refresh();
            } else {
                segments[i].setTypeface(Typeface.create(on?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
            }
            segments[i].setContentDescription(descriptions[i]+(details[i]==null?"":", "+details[i])+", "
                    +(on?"selected":"not selected"));
            if(changed&&on)segments[i].sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
    }

    int selected() { return selected; }

    /** The visible text of one choice (for example "Multi-window • Now"); its spoken name stays the label. */
    void setText(int index, CharSequence text) {
        if (index < 0 || index >= segments.length) return;
        if (segments[index] instanceof Segment tab) tab.setTitle(text);
        else segments[index].setText(text);
    }

    /** A smaller second line under a choice ("3 actions", or amber "Not saved"); null leaves just the label. */
    void setDetail(int index, String detail, int color) {
        if (index < 0 || index >= segments.length) return;
        TextView segment = segments[index];
        if (java.util.Objects.equals(details[index], detail) && detail == null) return;
        details[index] = detail;
        if (segment instanceof Segment tab) {
            tab.setDetail(detail, color);
        } else if (detail == null) {
            segment.setSingleLine(true);
            segment.setText(labels[index]);
        } else {
            segment.setSingleLine(false);
            segment.setMaxLines(2);
            android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(labels[index]).append('\n');
            int start = text.length();
            text.append(detail);
            text.setSpan(new android.text.style.RelativeSizeSpan(0.8f), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new android.text.style.ForegroundColorSpan(color), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new android.text.style.TypefaceSpan("sans-serif"), start, text.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            segment.setText(text);
        }
        select(selected);  // The spoken name includes the second line
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        for (TextView segment : segments) if (segment != null) segment.setEnabled(enabled);
    }

    /** A tab of the opt-in look: bold selected title, muted second line, short underline under the title. */
    private static final class Segment extends TextView {
        private static final float TITLE_DP=14f, MIN_TITLE_DP=10f, DETAIL_SCALE=.86f;
        private final Paint probe=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint indicator=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private CharSequence title;
        private String detail;
        private int detailColor=PodUi.SECONDARY;

        Segment(Context context,String label,int accent) {
            super(context);
            title=label;
            unit=PodUi.scale(context);
            indicator.setColor(accent);
            setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,TITLE_DP*unit);
            setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                    new int[]{PodUi.DISABLED_TEXT,PodUi.TEXT}));
            setIncludeFontPadding(false);
            setGravity(Gravity.CENTER);
            setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            setMinHeight(PodUi.dp(context,54));
            int padding=PodUi.dp(context,9);
            setBackground(segmentBackground(context,accent,true));
            setPadding(padding,padding,padding,padding);
            refresh();
        }

        void setTitle(CharSequence value) {
            title=value==null?"":value;
            refresh();
        }

        void setDetail(String value,int color) {
            detail=value;
            detailColor=color;
            refresh();
        }

        void refresh() {
            SpannableStringBuilder text=new SpannableStringBuilder(title);
            if (isSelected()) text.setSpan(new StyleSpan(Typeface.BOLD),0,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (detail!=null) {
                text.append('\n');
                int start=text.length();
                text.append(detail);
                int color=!isEnabled()?PodUi.DISABLED_TEXT
                        :detailColor!=PodUi.SECONDARY?detailColor
                        :isSelected()?ACTIVE_STATUS:PodUi.SECONDARY;
                text.setSpan(new TypefaceSpan("sans-serif"),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new RelativeSizeSpan(DETAIL_SCALE),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(color),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            setText(text);
        }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            refresh();
        }

        /** Shrinks the whole label (never abbreviates it) until its widest line fits; below the floor it wraps. */
        @Override protected void onMeasure(int width,int height) {
            if (View.MeasureSpec.getMode(width)!=View.MeasureSpec.UNSPECIFIED) {
                int room=View.MeasureSpec.getSize(width)-getPaddingLeft()-getPaddingRight();
                float size=TITLE_DP*unit, floor=MIN_TITLE_DP*unit;
                while (size>floor&&widest(size)>room) size=Math.max(floor,size-.5f*unit);
                if (getTextSize()!=size) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
            }
            super.onMeasure(width,height);
        }

        private float widest(float size) {
            probe.setTextSize(size);
            probe.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
            float widest=probe.measureText(title.toString());
            if (detail!=null) {
                probe.setTextSize(size*DETAIL_SCALE);
                probe.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
                widest=Math.max(widest,probe.measureText(detail));
            }
            return widest;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!isSelected()||!isEnabled()) return;
            float x=getWidth()/2f;
            canvas.drawRoundRect(x-13*unit,getHeight()-7*unit,x+13*unit,getHeight()-5*unit,unit,unit,indicator);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    private static InsetDrawable segment(Context c,int fill,int stroke,int weight) {
        return new InsetDrawable(PodUi.roundRect(fill,stroke,9,c,weight),PodUi.dp(c,3));
    }

    /** Automations and shortcut selectors share the translucent inset, border and focus treatment. */
    static StateListDrawable segmentBackground(Context c,int accent,boolean outlineFocus) {
        StateListDrawable states=new StateListDrawable();
        int fill=ColorUtils.setAlphaComponent(accent,40);
        int edge=ColorUtils.setAlphaComponent(accent,64);
        states.addState(new int[]{-android.R.attr.state_enabled,android.R.attr.state_selected},
                segment(c,GlassSurface.DISABLED_FILL,GlassSurface.DISABLED_EDGE,1));
        states.addState(new int[]{-android.R.attr.state_enabled},new ColorDrawable(Color.TRANSPARENT));
        states.addState(new int[]{android.R.attr.state_selected,android.R.attr.state_pressed},segment(c,edge,accent,2));
        states.addState(new int[]{android.R.attr.state_selected,android.R.attr.state_focused},segment(c,fill,accent,2));
        states.addState(new int[]{android.R.attr.state_selected,android.R.attr.state_hovered},segment(c,edge,edge,1));
        states.addState(new int[]{android.R.attr.state_selected},segment(c,fill,edge,1));
        states.addState(new int[]{android.R.attr.state_pressed},segment(c,PodUi.SOFT_PRESS_FILL,accent,2));
        states.addState(new int[]{android.R.attr.state_focused},segment(c,outlineFocus ? Color.TRANSPARENT : PodUi.HOVER_FILL,accent,2));
        states.addState(new int[]{android.R.attr.state_hovered},segment(c,PodUi.HOVER_FILL,PodUi.HOVER_EDGE,1));
        states.addState(new int[]{},new ColorDrawable(Color.TRANSPARENT));
        return states;
    }
}
