package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Confirmation is separate from provider discovery; only its explicit action runs the refresh. */
final class WidgetRefreshConfirmation {
    private WidgetRefreshConfirmation() { }

    static AlertDialog showRestore(Activity activity, String appName, Runnable restore) {
        return showAction(activity,"Check " + appName + " app state?",
                "A previous widget refresh did not confirm that this app returned to its original state. Toolkit will check it and restore the original default enabled state only if the app is still explicitly enabled. Do not continue if you intentionally changed this app's enabled state since the refresh.",
                "Check and restore",restore);
    }
    private static AlertDialog showAction(Activity activity,String title,String message,
            String action,Runnable confirmed) {
        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        LinearLayout card = new LinearLayout(activity);card.setOrientation(LinearLayout.VERTICAL);
        int pad=PodUi.dp(activity,20);
        card.setPadding(pad,pad,pad,PodUi.dp(activity,16));
        card.setBackground(PodUi.roundRect(PodUi.DIALOG_FILL,PodUi.PAGE_CARD_BORDER, 20,activity));
        TextView heading=PodUi.readingText(activity,title,19,PodUi.TEXT);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading,true);
        card.addView(heading);
        TextView detail=PodUi.readingText(activity,message,13,PodUi.SECONDARY);
        LinearLayout.LayoutParams detailParams=new LinearLayout.LayoutParams(-1,-2);
        detailParams.topMargin=PodUi.dp(activity,12);card.addView(detail,detailParams);
        LinearLayout actions=new LinearLayout(activity);actions.setGravity(Gravity.CENTER_VERTICAL);
        Button cancel=PodUi.button(activity,"Cancel",false);
        Button confirm=PodUi.button(activity,action,true);
        cancel.setMinHeight(PodUi.dp(activity,48));confirm.setMinHeight(PodUi.dp(activity,48));
        cancel.setOnClickListener(view->dialog.dismiss());
        boolean[] chosen={false};
        confirm.setOnClickListener(view->{
            if(chosen[0]||!dialog.isShowing())return;
            chosen[0]=true;dialog.dismiss();confirmed.run();
        });
        LinearLayout.LayoutParams cancelParams=new LinearLayout.LayoutParams(0,-2,1);
        cancelParams.setMarginEnd(PodUi.dp(activity,10));
        actions.addView(cancel,cancelParams);
        actions.addView(confirm,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams actionsParams=new LinearLayout.LayoutParams(-1,-2);
        actionsParams.topMargin=PodUi.dp(activity,20);card.addView(actions,actionsParams);
        dialog.setView(card);dialog.setCanceledOnTouchOutside(true);dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setTitle("Refresh missing widgets");
            int width=activity.getWindow().getDecorView().getWidth();
            if(width<=0)width=activity.getResources().getDisplayMetrics().widthPixels;
            dialog.getWindow().setLayout(Math.max(1,Math.min(PodUi.dp(activity,460),width-PodUi.dp(activity,32))),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            PodUi.immersive(dialog.getWindow().getDecorView());
        }
        return dialog;
    }
}
