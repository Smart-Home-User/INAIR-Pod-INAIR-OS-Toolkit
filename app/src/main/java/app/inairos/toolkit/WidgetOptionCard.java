package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared card, title strip and content insets for the Widget Deck options pane. */
final class WidgetOptionCard {
    static LinearLayout attach(LinearLayout card,TextView heading,View help) {
        Context context=card.getContext();
        int side=PodUi.dp(context,16),vertical=PodUi.dp(context,12),target=PodUi.dp(context,48);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PodUi.pageCard(18,context));
        card.setClipToOutline(true);

        LinearLayout strip=new LinearLayout(context);
        strip.setTag("widget-option-strip");
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setMinimumHeight(target);
        // Match the painted circle to the heading inset, including the clear space in its tap target.
        int helpEdge=Math.round(side-target/2f+WidgetHelpIcon.OUTER_RADIUS_DP*PodUi.scale(context));
        strip.setPaddingRelative(side,0,help==null?side:helpEdge,0);
        strip.setBackgroundColor(AllSettingsActivity.STRIP_FILL);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_PX,14f*PodUi.scale(context));
        heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        heading.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        strip.addView(heading,new LinearLayout.LayoutParams(0,-2,1f));
        if(help!=null) {
            if(help instanceof WidgetHelpIcon icon) icon.setOnStrip(true);
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(target,target);
            params.setMarginStart(PodUi.dp(context,4));
            strip.addView(help,params);
        }
        card.addView(strip,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout body=new LinearLayout(context);
        body.setTag("widget-option-body");
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPaddingRelative(side,vertical,side,vertical);
        card.addView(body,new LinearLayout.LayoutParams(-1,-2));
        return body;
    }

    private WidgetOptionCard() {}
}
