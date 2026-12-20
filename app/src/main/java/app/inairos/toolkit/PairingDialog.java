package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The look shared by the pairing popups: a title with an X, a short status, device rows or fields, and one main button. */
final class PairingDialog {
    final AlertDialog dialog;
    private final Activity owner;
    private final LinearLayout content;
    private LinearLayout links;
    private TextView status;

    PairingDialog(Activity owner,String title){
        this.owner=owner;
        content=new LinearLayout(owner);content.setOrientation(LinearLayout.VERTICAL);
        ToolkitScrollView scroll=PodUi.popupScrollView(owner);scroll.addView(content);
        LinearLayout header=new LinearLayout(owner);
        header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(20),dp(8),dp(5),0);
        TextView name=PodUi.readingText(owner,title,19,PodUi.TEXT);
        name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);name.setMaxLines(2);name.setAccessibilityHeading(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        ImageView close=new ImageView(owner);
        close.setImageResource(R.drawable.ic_close);close.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        close.setScaleType(ImageView.ScaleType.FIT_CENTER);close.setPadding(dp(11),dp(11),dp(11),dp(11));
        close.setFocusable(true);close.setDefaultFocusHighlightEnabled(false);
        close.setContentDescription("Close");close.setTooltipText("Close");
        header.addView(close,new LinearLayout.LayoutParams(dp(44),dp(44)));
        dialog=ToolkitDialog.builder(owner).setCustomTitle(header).setView(scroll).setPositiveButton("Pair",null).create();
        close.setOnClickListener(v->dialog.cancel());
    }
    private int dp(int value){return PodUi.dp(owner,value);}
    private static LinearLayout.LayoutParams size(int width,int height,int top){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(width,height);params.topMargin=top;return params;
    }
    /** Starts a step. The main button stays hidden until the step needs it. */
    void step(String message){
        if(!dialog.isShowing())dialog.show();
        content.removeAllViews();links=null;
        status=note(message);status.setTextColor(PodUi.TEXT);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        showMain(false);
    }
    /** Starts a step that looks for devices, with the seconds it has left. */
    void searching(long until){
        step("Searching");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
        tick(status,until);
    }
    private void tick(TextView line,long until){
        if(line!=status || !dialog.isShowing())return;
        long now=SystemClock.elapsedRealtime(),next=Countdown.next(until,now);
        line.setText(Countdown.text("Searching",until,now));
        if(next>0)line.postDelayed(()->tick(line,until),next);
    }
    private Button showMain(boolean shown){
        Button button=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        View bar=(View)button.getParent();
        bar.setVisibility(shown?View.VISIBLE:View.GONE);
        // The dialog styles its buttons once it is on screen. Line this one up with the fields above.
        bar.post(()->bar.setPadding(dp(20),dp(8),dp(20),dp(18)));
        content.setPadding(dp(20),dp(2),dp(20),dp(shown?8:20));
        return button;
    }
    TextView note(String message){
        TextView text=PodUi.readingText(owner,message,14,PodUi.SECONDARY);
        text.setLineSpacing(0,1.12f);
        content.addView(text,size(-1,-2,content.getChildCount()==0?0:dp(10)));
        return text;
    }
    void choice(String title,String detail,Runnable select){
        LinearLayout row=new LinearLayout(owner);
        row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(52));row.setPadding(dp(16),dp(9),dp(14),dp(9));
        row.setBackground(GlassSurface.control(owner,14));row.setFocusable(true);row.setOnClickListener(v->select.run());
        LinearLayout labels=new LinearLayout(owner);labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(PodUi.readingText(owner,title,15,PodUi.TEXT));
        if(!detail.isEmpty())labels.addView(PodUi.readingText(owner,detail,13,PodUi.SECONDARY),size(-1,-2,dp(2)));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        ImageView arrow=new ImageView(owner);
        arrow.setImageResource(R.drawable.ic_link_chevron);arrow.setColorFilter(PodUi.CYAN);
        LinearLayout.LayoutParams end=new LinearLayout.LayoutParams(dp(8),dp(12));end.setMarginStart(dp(12));
        row.addView(arrow,end);
        content.addView(row,size(-1,-2,dp(10)));
    }
    /** Any view, below what's there. */
    void add(View view,int topDp){content.addView(view,size(-1,-2,dp(topDp)));}
    /** A red text link (Delete) under the rows, sharing the links' line. */
    void dangerLink(String title,Runnable tap){
        link(title,tap);
        TextView link=(TextView)links.getChildAt(links.getChildCount()-1);
        link.setTextColor(PodUi.iconFeedbackTint(PodUi.ERROR));
        // It asks before deleting rather than opening a page, so no chevron.
        link.setCompoundDrawablesRelative(null,null,null,null);
    }
    /** A cyan text link under the rows. Links share one line. */
    void link(String title,Runnable tap){
        if(links==null){
            links=new LinearLayout(owner);
            LinearLayout.LayoutParams params=size(-1,-2,dp(8));params.setMarginStart(-dp(6));
            content.addView(links,params);
            content.setPadding(dp(20),dp(2),dp(20),dp(8));
        }
        TextView link=PodUi.textLink(owner,title,title);link.setOnClickListener(v->tap.run());
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,dp(44));
        if(links.getChildCount()>0)params.setMarginStart(dp(14));
        links.addView(link,params);
    }
    private EditText entry(int limit,int type){
        EditText field=new EditText(owner);
        field.setId(View.generateViewId());field.setSingleLine(true);field.setInputType(type);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        field.setTextColor(PodUi.TEXT);field.setHintTextColor(PodUi.DISABLED_TEXT);field.setIncludeFontPadding(false);
        field.setBackground(GlassSurface.field(owner,12));
        field.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener((view,action,event)->{
            Button main=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            return action==EditorInfo.IME_ACTION_DONE && main!=null && main.isEnabled() && main.isShown() && main.performClick();
        });
        return field;
    }
    EditText field(String label,String value,int limit,int type){
        TextView caption=PodUi.readingText(owner,label,13,PodUi.SECONDARY);
        content.addView(caption,size(-1,-2,dp(12)));
        EditText field=entry(limit,type);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX,dp(16));field.setPadding(dp(14),0,dp(14),0);
        field.setText(value);field.setSelectAllOnFocus(!value.isEmpty());
        caption.setLabelFor(field.getId());
        content.addView(field,size(-1,dp(48),dp(6)));
        return field;
    }
    /** One wide box for the characters shown on the TV. */
    EditText code(int length,int type){
        EditText field=entry(length,type);
        field.setSaveEnabled(false);field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setGravity(Gravity.CENTER);field.setTextSize(TypedValue.COMPLEX_UNIT_PX,dp(26));field.setLetterSpacing(.28f);
        field.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));field.setHint("•".repeat(length));
        field.setPadding(dp(14),0,dp(8),0);
        status.setLabelFor(field.getId());
        LinearLayout.LayoutParams params=size(dp(length*34+60),dp(60),dp(16));
        params.gravity=Gravity.CENTER_HORIZONTAL;params.bottomMargin=dp(8);
        content.addView(field,params);field.requestFocus();
        return field;
    }
    void main(String label,Runnable tap){
        Button button=showMain(true);
        button.setText(label);button.setEnabled(true);
        button.setOnClickListener(v->tap.run());
    }
    static final int TEXT=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, DIGITS=InputType.TYPE_CLASS_NUMBER,
            ADDRESS=InputType.TYPE_CLASS_PHONE;
}
