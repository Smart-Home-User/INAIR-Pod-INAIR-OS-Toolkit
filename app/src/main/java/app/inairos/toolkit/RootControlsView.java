package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Presentation only; actions and readiness stay in the existing Activity. */
final class RootControlsView extends LinearLayout {
    final TextView help,bootInfo,status,detail,bootStatus;
    /** A neutral X in the top bar like the Shizuku controls (color-only hover), Help beside it. */
    final ImageView close;
    final Button primary,bootRecovery,guide;
    /** Removes Toolkit's boot script and Magisk grant, then Toolkit leaves Root mode (MainActivity). */
    final Button turnOff;
    final ToolkitScrollView scroll;
    RootControlsView(Context context){
        super(context);setOrientation(VERTICAL);
        setBackground(PodUi.roundRect(PodUi.DIALOG_FILL,PodUi.PAGE_CARD_BORDER, 20,context));
        LinearLayout header=new LinearLayout(context);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(d(18),d(6),d(4),0);
        TextView title=PodUi.readingText(context,"Manage root access",19,PodUi.TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        title.setAccessibilityHeading(true);
        // Wraps beside Help in a narrow popup; the 44 minimum keeps the normal one-line header unchanged.
        title.setMaxLines(2);title.setMinHeight(d(44));
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        help=link("Help","Root access help",13);help.setPadding(d(8),0,d(8),0);
        help.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));  // Toolkit's link color, as in the Shizuku controls
        help.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        header.addView(help,new LinearLayout.LayoutParams(-2,d(44)));
        close=new ImageView(context);close.setImageResource(R.drawable.ic_close);
        close.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));close.setScaleType(ImageView.ScaleType.FIT_CENTER);
        close.setPadding(d(11),d(11),d(11),d(11));close.setClickable(true);close.setFocusable(true);
        close.setDefaultFocusHighlightEnabled(false);close.setContentDescription("Close Manage root access");close.setTooltipText("Close");
        header.addView(close,new LinearLayout.LayoutParams(d(44),d(44)));addView(header);

        scroll=new ToolkitScrollView(context);scroll.setAdaptiveRailGutter(true);scroll.setFillViewport(false);
        scroll.setPalette(PodUi.SURFACE_RAISED,PodUi.BORDER,PodUi.BLUE);
        LinearLayout content=new LinearLayout(context);content.setOrientation(VERTICAL);content.setPadding(d(18),d(2),d(18),d(16));  // Bottom gap matches the top
        scroll.addView(content,new android.widget.ScrollView.LayoutParams(-1,-2));

        // One flat inset group for the connection state; long statuses wrap inside it.
        // Status card: label/status at left, Remove root access (when offered) at right; own line if too narrow.
        status=PodUi.readingText(context,"Checking status…",15,PodUi.SECONDARY);
        turnOff=PodUi.button(context,"Remove root access",false);turnOff.setTag("root-turn-off");
        turnOff.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(14));turnOff.setMaxLines(2);
        turnOff.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
        turnOff.setBackground(null);turnOff.setStateListAnimator(null);turnOff.setDefaultFocusHighlightEnabled(false);
        turnOff.setMinWidth(0);turnOff.setMinimumWidth(0);turnOff.setMinHeight(d(48));turnOff.setMinimumHeight(d(48));
        turnOff.setPadding(d(10),0,d(10),0);
        PodUi.linkHover(turnOff);
        turnOff.setVisibility(GONE);
        LinearLayout textCol=new LinearLayout(context);textCol.setOrientation(VERTICAL);textCol.setPadding(0,d(6),0,d(6));
        textCol.addView(PodUi.readingText(context,"Direct Root",13,PodUi.SECONDARY),new LinearLayout.LayoutParams(-1,-2));
        textCol.addView(status,lp(-1,-2,4));
        Adaptive group=new Adaptive(context);group.setGravity(Gravity.CENTER_VERTICAL);group.setPadding(d(14),d(4),d(14),d(4));
        group.setBackground(PodUi.roundRect(PodUi.BG,PodUi.BORDER,14,context));
        group.addView(textCol);group.addView(turnOff);
        group.policy=new Adaptive.Policy(){
            public boolean stacked(int avail){
                if(turnOff.getVisibility()==GONE)return false;
                turnOff.measure(MeasureSpec.UNSPECIFIED,MeasureSpec.UNSPECIFIED);
                return turnOff.getMeasuredWidth()+d(8)+d(150)>avail;
            }
            public void apply(boolean s){
                group.setOrientation(s?VERTICAL:HORIZONTAL);
                textCol.setLayoutParams(s?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
                LinearLayout.LayoutParams t=new LinearLayout.LayoutParams(-2,-2);
                if(s){t.gravity=Gravity.END;}else{t.leftMargin=d(8);t.gravity=Gravity.CENTER_VERTICAL;}
                turnOff.setLayoutParams(t);
            }
        };
        group.policy.apply(false);
        content.addView(group,lp(-1,-2,4));
        detail=PodUi.readingText(context,"",13,PodUi.SECONDARY);content.addView(detail,lp(-1,-2,8));
        primary=PodUi.button(context,"Check / Request access",true);styleAction(primary,true);primary.setEnabled(false);
        actions=new LinearLayout(context);actions.addView(primary,lp(-1,48,0));
        content.addView(actions,lp(-1,-2,12));

        content.addView(divider(),lp(-1,1,14));
        bootRecovery=PodUi.button(context,"Pod widget startup",false);styleAction(bootRecovery,false);
        bootInfo=link("ⓘ","About Pod widget startup",20);
        bootInfo.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));
        guide=PodUi.button(context,"How to root INAIR Pod",false);styleAction(guide,false);
        LinearLayout left=new LinearLayout(context);left.setGravity(Gravity.CENTER_VERTICAL);
        // One outline, with independent feedback, focus and clicks on either side of the rule.
        left.setBackground(PodUi.roundRect(PodUi.CONTROL_FILL,ShizukuControlsView.BUTTON_BORDER,13,context));
        bootRecovery.setBackground(PodUi.softHover(context,11,2,2));
        bootRecovery.setDefaultFocusHighlightEnabled(false);
        bootRecovery.setStateListAnimator(null);
        bootInfo.setBackground(PodUi.softHover(context,11,2,2));
        left.addView(bootRecovery,new LayoutParams(0,-2,1));
        View rule=divider();rule.setBackgroundColor(ShizukuControlsView.BUTTON_BORDER);
        int stroke=Math.max(1,d(1)), actionGap=d(10);
        left.addView(rule,new LayoutParams(stroke,d(24)));
        left.addView(bootInfo,new LayoutParams(d(48),d(48)));
        Adaptive row=new Adaptive(context);row.setGravity(Gravity.CENTER);
        row.addView(left);row.addView(guide);
        row.policy=new Adaptive.Policy(){
            public boolean stacked(int avail){
                bootRecovery.measure(MeasureSpec.UNSPECIFIED,MeasureSpec.UNSPECIFIED);
                guide.measure(MeasureSpec.UNSPECIFIED,MeasureSpec.UNSPECIFIED);
                int needed=Math.max(bootRecovery.getMeasuredWidth()+stroke+d(48),guide.getMeasuredWidth());
                return 2*needed+actionGap>avail;
            }
            public void apply(boolean s){
                row.setOrientation(s?VERTICAL:HORIZONTAL);
                left.setLayoutParams(new LinearLayout.LayoutParams(s?-1:0,-2,s?0:1));
                LinearLayout.LayoutParams g=new LinearLayout.LayoutParams(s?-1:0,-2,s?0:1);
                if(s)g.topMargin=d(8);else g.leftMargin=actionGap;
                guide.setLayoutParams(g);
            }
        };
        row.policy.apply(false);
        content.addView(row,lp(-1,-2,12));
        bootStatus=PodUi.readingText(context,"Checking…",13,PodUi.SECONDARY);content.addView(bootStatus,lp(-1,-2,6));
        addView(scroll,new LinearLayout.LayoutParams(-1,-2));
    }

    /** Check / Request / Checking / Retry fills this row while disconnected; hidden once connected. */
    private final LinearLayout actions;

    /** Switches between side-by-side and stacked once per width change, based on actual label widths. */
    private static final class Adaptive extends LinearLayout {
        interface Policy{boolean stacked(int avail);void apply(boolean stacked);}
        Policy policy;private boolean stacked;
        Adaptive(Context c){super(c);}
        @Override protected void onMeasure(int w,int h){
            if(policy!=null&&MeasureSpec.getMode(w)!=MeasureSpec.UNSPECIFIED){
                int avail=MeasureSpec.getSize(w)-getPaddingLeft()-getPaddingRight();
                boolean s=policy.stacked(avail);
                if(s!=stacked){stacked=s;policy.apply(s);}
            }
            super.onMeasure(w,h);
        }
    }

    void setConnectionState(boolean connected, boolean checking, String status, boolean rootSelected) {
        primary.setText(connected ? "Connected" : checking ? "Checking…"
                : "Not checked".equals(status) ? "Check / Request access" : "Retry root connection");
        primary.setEnabled(!connected && !checking);
        primary.setVisibility(connected ? GONE : VISIBLE);  // The status line says Connected
        primary.setTextColor(connected ? PodUi.SUCCESS : checking ? PodUi.SECONDARY : PodUi.WARNING);
        setTurnOffAvailable(connected && rootSelected);
        actions.setVisibility(connected ? GONE : VISIBLE);
    }

    void setBootSummary(String summary, boolean savedOff) {
        bootStatus.setText(summary);
        bootStatus.setVisibility(savedOff ? GONE : VISIBLE);
    }

    /** Turn off Root for Toolkit is offered only while Toolkit's own Root helper is connected. */
    void setTurnOffAvailable(boolean available){turnOff.setVisibility(available?VISIBLE:GONE);}
    private int d(float v){return PodUi.dp(getContext(),v);}
    private LinearLayout.LayoutParams lp(int w,int h,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w<0?w:d(w),h<0?h:Math.max(1,d(h)));p.topMargin=d(gap);return p;}
    private View divider(){View v=new View(getContext());v.setBackgroundColor(PodUi.SURFACE);v.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);return v;}
    private void styleAction(Button b,boolean filled){
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(14));b.setMaxLines(2);
        if(!filled){b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(d(12),0,d(12),0);}
        b.setMinHeight(d(48));b.setMinimumHeight(d(48));
        b.setBackground(PodUi.interactiveRect(filled?PodUi.PRIMARY_FILL:PodUi.CONTROL_FILL,
                filled?PodUi.BLUE:ShizukuControlsView.BUTTON_BORDER,13,getContext()));  // Visible border
    }
    /** Unboxed text control: color-only hover, press and focus feedback. */
    private TextView link(String text,String description,float size){
        TextView v=PodUi.text(getContext(),text,size,PodUi.SECONDARY);v.setGravity(Gravity.CENTER);
        v.setTextColor(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        v.setContentDescription(description);v.setFocusable(true);v.setClickable(true);v.setDefaultFocusHighlightEnabled(false);
        PodUi.linkHover(v);  // Hover
        return v;
    }
}
