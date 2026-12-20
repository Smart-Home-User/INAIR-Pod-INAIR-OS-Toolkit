package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Compact status and actions; long-form explanation is separate. */
final class BootRecoveryView extends LinearLayout {
    final TextView close,help,status,detail;
    final Button enable,off;
    final ToolkitScrollView scroll;
    BootRecoveryView(Context c){
        super(c);setOrientation(VERTICAL);
        setBackground(PodUi.roundRect(PodUi.DIALOG_FILL,PodUi.PAGE_CARD_BORDER, 20,c));
        LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(d(18),d(6),d(10),0);
        TextView title=PodUi.readingText(c,"Open Pod widgets at startup",17,PodUi.TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        title.setAccessibilityHeading(true);
        title.setMinHeight(d(44));header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        close=PodUi.text(c,"Close",13,PodUi.SECONDARY);close.setGravity(Gravity.CENTER);close.setContentDescription("Close widget startup controls");
        styleLink(close);header.addView(close,new LinearLayout.LayoutParams(d(64),d(44)));addView(header);

        scroll=new ToolkitScrollView(c);scroll.setAdaptiveRailGutter(true);scroll.setFillViewport(false);
        scroll.setPalette(PodUi.SURFACE_RAISED,PodUi.BORDER,PodUi.BLUE);
        LinearLayout content=new LinearLayout(c);content.setOrientation(VERTICAL);content.setPadding(d(18),d(2),d(18),d(8));
        scroll.addView(content,new android.widget.ScrollView.LayoutParams(-1,-2));
        content.addView(PodUi.readingText(c,"Root required · Opens widgets only without an external display. Also starts Toolkit’s service.",13,PodUi.SECONDARY),lp(-1,-2,4));

        LinearLayout group=new LinearLayout(c);group.setOrientation(VERTICAL);group.setPadding(d(14),d(10),d(14),d(10));
        group.setBackground(PodUi.roundRect(PodUi.BG,PodUi.BORDER,14,c));
        status=PodUi.readingText(c,"Checking helper…",15,PodUi.TEXT);group.addView(status,new LinearLayout.LayoutParams(-1,-2));
        detail=PodUi.readingText(c,"",13,PodUi.SECONDARY);group.addView(detail,lp(-1,-2,6));
        content.addView(group,lp(-1,-2,4));

        enable=PodUi.button(c,"Enable",true);off=PodUi.button(c,"Turn off",false);
        enable.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(14));off.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,d(14));
        enable.setMaxLines(2);off.setMaxLines(2);
        enable.setBackground(PodUi.interactiveRect(PodUi.BLUE,PodUi.BLUE,13,c));
        off.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL,PodUi.CONTROL_BORDER, 13,c));
        // Destructive action: red label while available, quiet gray when not.
        off.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{Color.rgb(119,123,132),PodUi.ERROR}));
        enable.setEnabled(false);off.setEnabled(false);content.addView(enable,lp(-1,48,14));content.addView(off,lp(-1,44,8));
        help=PodUi.text(c,"About the root startup script",13,PodUi.CYAN);help.setGravity(Gravity.CENTER);styleLink(help);
        help.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));  // A link: cyan (the close X keeps its grey)
        content.addView(help,lp(-1,44,6));
        addView(scroll,new LinearLayout.LayoutParams(-1,-2));
    }
    private int d(float v){return PodUi.dp(getContext(),v);}
    private LinearLayout.LayoutParams lp(int w,int h,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w<0?w:d(w),h<0?h:d(h));p.topMargin=d(gap);return p;}
    /** Unboxed text control: color-only hover, press and focus feedback. */
    private void styleLink(TextView v){v.setTextColor(PodUi.iconFeedbackTint(PodUi.SECONDARY));v.setFocusable(true);v.setClickable(true);v.setDefaultFocusHighlightEnabled(false);
        PodUi.linkHover(v);}  // Hover
}
