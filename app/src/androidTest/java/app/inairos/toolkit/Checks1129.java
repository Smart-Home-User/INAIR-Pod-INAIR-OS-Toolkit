package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** Local picker views only. No assignments, app launches, automation runs or IR dispatch. */
final class Checks1129 {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static String run(Instrumentation test) {
        var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        test.runOnMainSync(() -> {
            try { verify(test.getTargetContext()); }
            catch (Throwable problem) { failure.set(problem); }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
        return "independent mode offsets, rapid switches, jump to staged choice, follow-ups, save and cancel";
    }

    private static void layout(View card) {
        var display = card.getResources().getDisplayMetrics();
        card.measure(View.MeasureSpec.makeMeasureSpec(display.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(display.heightPixels-PodUi.dp(card.getContext(),36), View.MeasureSpec.AT_MOST));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
    }

    private static void tab(View card, int mode) {
        ViewGroup tabs = card.findViewWithTag("shortcut-menu-mode-tabs");
        ((ViewGroup)tabs.getChildAt(0)).getChildAt(mode == ExternalModeTabs.MODE_SINGLE ? 0 : 1).performClick();
    }

    private static void verify(Context app) throws Exception {
        String[] labels = new String[34];
        for (int i=0; i<labels.length; i++) labels[i]="Action "+i;
        var first = new ShortcutActionMenu.ModeList(labels, 25);
        var second = new ShortcutActionMenu.ModeList(labels, 0);
        int[] confirmed={0};
        int[] canceled={0};
        View card = ShortcutActionMenu.externalContent(app, "Right-center edge hold", 1, first, second,
                (a,b,c,d,m)->{
                    check(a==25 && b==32 && !c && d && m==0,"Wrong mode committed");
                    confirmed[0]++;
                },()->canceled[0]++);
        layout(card);
        ToolkitScrollView scroll = findScroll(card);
        check(scroll != null,"Scroll view missing");
        scroll.scrollTo(0,137);
        check(scroll.getScrollY()==137,"Fixture must scroll");
        tab(card,0);
        layout(card);
        check(scroll.getScrollY()==0,"First visit starts at the top");
        scroll.scrollTo(0,263);
        tab(card,1);
        layout(card);
        check(scroll.getScrollY()==137,"Single window lost its scroll position");
        tab(card,0);
        layout(card);
        check(scroll.getScrollY()==263,"Multi window lost its scroll position");
        tab(card,1);
        tab(card,0);
        layout(card);
        check(scroll.getScrollY()==263,"Fast tab change dropped position");
        View target = ((ViewGroup)scroll.getChildAt(0)).getChildAt(32);
        target.performClick();
        layout(card);
        check(target.isSelected() && confirmed[0]==0 && scroll.getScrollY()==263,"Staging changes position or saves");
        TextView jump=card.findViewWithTag("external-mode-tabs-caption");
        check(jump.isClickable() && jump.isFocusable() && jump.getText().toString().replace(LastWords.NO_BREAK, ' ').contains("Action 32"),"Staged choice missing");
        jump.performClick();
        layout(card);
        Rect bounds=new Rect();
        target.getDrawingRect(bounds);
        scroll.offsetDescendantRectToMyCoords(target,bounds);
        check(bounds.top>=scroll.getScrollY() && bounds.bottom<=scroll.getScrollY()+scroll.getHeight(),"Jump missed choice");
        check(confirmed[0]==0 && canceled[0]==0,"Jump changed assignment");
        tab(card,1);
        layout(card);
        check(jump.getText().toString().replace(LastWords.NO_BREAK, ' ').contains("Action 25") && scroll.getScrollY()==137,"Inactive mode changed");
        tab(card,0);
        layout(card);
        card.findViewWithTag("shortcut-menu-done").performClick();
        check(confirmed[0]==1,"Done count");

        for (int source : new int[]{1, 6, ShortcutActionChoices.DRAW}) {
            var single = ShortcutActionChoices.choices(true, 1, source);
            var multi = ShortcutActionChoices.choices(true, 0, source);
            var one = data(single, 1, source);
            var two = data(multi, 0, source);
            View grid = ShortcutActionMenu.externalContent(app, source==ShortcutActionChoices.DRAW
                    ? "What this gesture does" : source==6 ? "Right-center edge hold" : "Center touch + Home",
                    0, one, two, (a,b,c,d,m)->{throw new AssertionError("Unexpected save");},()->canceled[0]++);
            layout(grid);
            TextView action=grid.findViewWithTag("external-mode-tabs-caption");
            check(!action.isClickable() && !action.isFocusable(),"No jump without a choice");
            int next=0;
            for (int i=0; i<multi.size(); i++) {
                View row = grid.findViewWithTag("shortcut-menu-choice-"+i);
                check(row.isFocusable() && row.isClickable() && row.getHeight()>=PodUi.dp(app,48),"Row hit area "+i);
                if (row.getParent() instanceof AppRowGrid group && group.getChildCount()==1) {
                    check(row.getLeft()==group.getPaddingLeft(),"Lone choice aligned with first column");
                }
                boolean follow = switch(multi.get(i)){
                    case SYSTEM_ASSISTANT, RUN_AUTOMATION, LAUNCH_APP, SEND_IR -> true;
                    default -> false;
                };
                check((row.findViewWithTag("shortcut-menu-next-"+i)!=null)==follow,"Incorrect chooser marker "+i);
                if (follow) next++;
            }
            check(next==4,"All four destinations");
            int index = multi.indexOf(AppPreferences.ShortcutAction.RECENTER_VIEW);
            View picked=grid.findViewWithTag("shortcut-menu-choice-"+index);
            picked.performClick();
            layout(grid);
            action.performClick();
            layout(grid);
            var viewport=findScroll(grid);
            picked.getDrawingRect(bounds);
            viewport.offsetDescendantRectToMyCoords(picked,bounds);
            check(bounds.top>=viewport.getScrollY() && bounds.bottom<=viewport.getScrollY()+viewport.getHeight(),"Grid jump");
            check(picked.isSelected() && action.getText().toString().replace(LastWords.NO_BREAK, ' ').contains(two.labels[index].replace(LastWords.NO_BREAK, ' ')),"Jump changed staged choice");
            if (source==ShortcutActionChoices.DRAW) shot(app,grid);
            tab(grid,1);
            layout(grid);
            check(!action.isClickable() && grid.findViewWithTag("shortcut-menu-unsaved").getVisibility()==View.VISIBLE,"Other mode edit not signaled");
            ((ViewGroup)((ViewGroup)grid).getChildAt(((ViewGroup)grid).getChildCount()-1)).getChildAt(0).performClick();
        }
        check(canceled[0]==3,"Cancel count");
    }

    private static ShortcutActionMenu.ModeList data(List<AppPreferences.ShortcutAction> actions,int mode,int source) {
        String[] labels=new String[actions.size()];
        int[] sections=new int[actions.size()];
        String[] details=new String[actions.size()];
        for(int i=0;i<actions.size();i++){
            var action=actions.get(i);
            labels[i]=ShortcutActionChoices.label(action,source);
            sections[i]=ShortcutActionChoices.section(action);
            details[i]=ShortcutActionChoices.detail(action,source);
        }
        return new ShortcutActionMenu.ModeList(labels,-1,sections,details,mode).withDestinations(actions);
    }

    private static ToolkitScrollView findScroll(View card) {
        ViewGroup group=(ViewGroup)card;
        for(int i=0;i<group.getChildCount();i++) if(group.getChildAt(i) instanceof ToolkitScrollView scroll) return scroll;
        return null;
    }

    private static void shot(Context app,View view) throws Exception {
        Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
        File file=new File(app.getExternalFilesDir(null),"draw-picker-"+app.getResources().getDisplayMetrics().widthPixels+".png");
        try (FileOutputStream out=new FileOutputStream(file)){
            view.draw(new Canvas(bitmap));
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out),"Draw preview");
        } finally {bitmap.recycle();}
    }
}
