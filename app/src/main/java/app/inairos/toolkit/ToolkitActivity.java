package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** Keeps Air Mouse hover feedback reliable across Toolkit screens and dialogs. */
abstract class ToolkitActivity extends Activity {
    private View forcedHoveredView;
    private final HoverTrace hoverTrace = new HoverTrace();
    private AlertDialog discardDialog;
    private DrawerKeypad dismissibleKeypad;
    private Bundle pendingScroll;
    private int restoreAttempts;
    private Object toolkitBackCallback;
    private final Runnable restoreScroll = new Runnable() {
        @Override public void run() {
            if(pendingScroll==null||isFinishing()||isDestroyed())return;
            View decor=getWindow().getDecorView();
            if(ToolkitNavigation.restoreScroll(decor,pendingScroll)||++restoreAttempts>=16)pendingScroll=null;
            else decor.postDelayed(this,100);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null)pendingScroll=state.getBundle("toolkit_navigation_scroll");
        if(android.os.Build.VERSION.SDK_INT>=33){
            android.window.OnBackInvokedCallback callback=this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback);
            toolkitBackCallback=callback;
        }
    }
    @Override protected void onPostCreate(Bundle state) {
        super.onPostCreate(state);
        if(pendingScroll!=null)getWindow().getDecorView().post(restoreScroll);
        // Opened from the main page's settings search: scroll to the setting and outline it.
        if(state==null)SettingsSearch.revealOnOpen(this);
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBundle("toolkit_navigation_scroll",pendingScroll!=null?pendingScroll:ToolkitNavigation.captureScroll(getWindow().getDecorView()));
        super.onSaveInstanceState(state);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN)cancelScrollRestore();
        DrawerKeypad keypad = dismissibleKeypad;
        boolean dismiss = keypad != null && keypad.outsideTap(event);
        boolean handled = super.dispatchTouchEvent(event);
        // Let the original target receive UP with the same layout it received DOWN in.
        if (dismiss && keypad == dismissibleKeypad && keypad.isShown()) keypad.dismiss();
        return handled || dismiss;
    }
    final void dismissKeypadOnOutsideTap(DrawerKeypad keypad, View searchRow, View sideKeys) {
        dismissibleKeypad = keypad;
        keypad.setEditingControls(searchRow, sideKeys);
    }
    private void cancelScrollRestore(){pendingScroll=null;if(getWindow()!=null)getWindow().getDecorView().removeCallbacks(restoreScroll);}

    protected boolean closeNavigationMenus(){return getWindow()!=null&&ToolkitNavigation.closeSelectors(getWindow().getDecorView());}
    protected boolean hasUnsavedChanges(){return false;}
    protected boolean navigationBusy(){return false;}

    /** Both the header chevron and Android Back use this path. */
    @Override public void onBackPressed() {
        if(isFinishing()||isDestroyed())return;
        if(closeNavigationMenus())return;
        if(SearchKeyboard.dismissIn(getWindow()))return;
        if(navigationBusy()){
            android.widget.Toast.makeText(this,"Wait for saving to finish",android.widget.Toast.LENGTH_SHORT).show();return;
        }
        if(hasUnsavedChanges()){
            if(discardDialog!=null&&discardDialog.isShowing())return;
            AlertDialog.Builder prompt=ToolkitDialog.builder(this).setTitle("Unsaved changes")
                    .setNegativeButton("Keep editing",null);
            if(canSaveFromPrompt()){
                // Save (blue) at the far right, Keep
                // editing beside it, Discard changes (red) at the far left. Save goes back once it has saved; a save
                // that fails or asks something first leaves you on the page with your changes.
                prompt.setMessage("Your changes have not been saved.")
                        .setNeutralButton("Discard changes",(dialog,which)->finishToolkitNavigation())
                        .setPositiveButton("Save",(dialog,which)->{if(saveFromPrompt())leaveAfterSave(0);});
            }else{
                prompt.setMessage("Your changes have not been saved. Discard them and go back?")
                        .setPositiveButton("Discard changes",(dialog,which)->finishToolkitNavigation());
            }
            discardDialog=prompt.create();
            discardDialog.setOnDismissListener(dialog->discardDialog=null);discardDialog.show();return;
        }
        finishToolkitNavigation();
    }

    /** Whether the Unsaved changes prompt offers Save (pages with a Save of their own). */
    protected boolean canSaveFromPrompt(){return false;}

    /**
     * Saves the page's changes for the Unsaved changes prompt. True: go back once the save has finished (the page
     * isn't busy and nothing is unsaved); false: the page's own save already goes back (the Automations editor).
     */
    protected boolean saveFromPrompt(){return false;}

    private void leaveAfterSave(int tries){
        View decor=getWindow()==null?null:getWindow().getDecorView();
        if(decor==null)return;
        decor.postDelayed(()->{
            if(isFinishing()||isDestroyed())return;
            if(navigationBusy()&&tries<100){leaveAfterSave(tries+1);return;}
            if(!hasUnsavedChanges())finishToolkitNavigation();
        },100L);
    }
    protected void finishToolkitNavigation() {
        if(isFinishing()||isDestroyed())return;
        if(navigationBusy()){
            android.widget.Toast.makeText(this,"Wait for saving to finish",android.widget.Toast.LENGTH_SHORT).show();return;
        }
        Intent parent=ToolkitNavigation.parentIntent(this);
        if(parent==null){super.onBackPressed();return;}
        if(isTaskRoot()&&parent!=null){
            try{startActivity(parent);}catch(RuntimeException unavailable){
                android.widget.Toast.makeText(this,"Could not open the previous page",android.widget.Toast.LENGTH_SHORT).show();return;
            }
        }
        finish();
    }

    protected boolean suppressToolkitHover() {
        return false;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_SCROLL
                ||event.getActionMasked()==MotionEvent.ACTION_BUTTON_PRESS)cancelScrollRestore();
        // Let Android route the event first, then enforce the hover target. Some INAIR
        // pointer streams clear View.isHovered during framework dispatch, which made the
        // first pass over a control appear to do nothing until the cursor left and returned.
        // Window coordinates, matching getGlobalVisibleRect. Raw (display) coordinates differ
        // whenever the window does not start at the display's top-left corner.
        float x = event.getX(), y = event.getY();
        boolean handled = super.dispatchGenericMotionEvent(event);
        int action = event.getActionMasked();
        boolean suppressed = suppressToolkitHover();
        if (action == MotionEvent.ACTION_HOVER_ENTER
                || action == MotionEvent.ACTION_HOVER_MOVE) {
            if (suppressed) {
                clearForcedHover();
            } else {
                updateForcedHover(x, y);
            }
        } else if (action == MotionEvent.ACTION_HOVER_EXIT) {
            clearForcedHover();
        }
        if (BuildConfig.DIAGNOSTICS && event.isFromSource(android.view.InputDevice.SOURCE_CLASS_POINTER))
            hoverTrace.record(this, event, x, y, suppressed, forcedHoveredView);
        return handled;
    }

    @Override
    protected void onDestroy() {
        if(android.os.Build.VERSION.SDK_INT>=33&&toolkitBackCallback instanceof android.window.OnBackInvokedCallback callback){getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);toolkitBackCallback=null;}
        cancelScrollRestore();
        if(discardDialog!=null)discardDialog.dismiss();
        clearForcedHover();
        super.onDestroy();
    }

    private void updateForcedHover(float x, float y) {
        View decor = getWindow() == null ? null : getWindow().getDecorView();
        View target = findInteractiveTarget(decor, Math.round(x), Math.round(y));
        if (forcedHoveredView == target) {
            if (target != null && !target.isHovered()) {
                target.setHovered(true);
                target.refreshDrawableState();
                target.invalidate();
            }
            return;
        }
        if (forcedHoveredView != null) {
            forcedHoveredView.setHovered(false);
            forcedHoveredView.refreshDrawableState();
            forcedHoveredView.invalidate();
        }
        forcedHoveredView = target;
        if (target != null) {
            target.setHovered(true);
            target.refreshDrawableState();
            target.invalidate();
        }
    }

    private void clearForcedHover() {
        if (forcedHoveredView == null) return;
        forcedHoveredView.setHovered(false);
        forcedHoveredView.refreshDrawableState();
        forcedHoveredView.invalidate();
        forcedHoveredView = null;
    }

    /** Deepest enabled, visible interactive view under a point in window coordinates. */
    static View findInteractiveTarget(View view, int x, int y) {
        View control = findInteractiveControl(view, x, y);
        if (control == null) return null;
        // A row or card whose only click flips its toggle passes its hover to the toggle (the halo),
        // and a toggle shows its own hover, also on a card that opens a page.
        View toggle = PodUi.hoverToggleOf(control);
        if (toggle != null && toggle.isShown() && toggle.isEnabled()) return toggle;
        if (PodUi.isToggle(control)) return control;
        // A slider inside a row that lights up passes its hover to the row (one highlight).
        View row = PodUi.hoverRowOf(control);
        return row != null && row.isShown() && row.isEnabled() ? row : control;
    }

    /** The deepest enabled, visible interactive view itself (before handing its hover to its row). */
    static View findInteractiveControl(View view, int x, int y) {
        if (view == null || view.getVisibility() != View.VISIBLE || !view.isEnabled()) return null;
        Rect bounds = new Rect();
        if (!view.getGlobalVisibleRect(bounds) || !bounds.contains(x, y)) return null;
        if (view instanceof ViewGroup group) {
            for (int index = group.getChildCount() - 1; index >= 0; index--) {
                View child = findInteractiveControl(group.getChildAt(index), x, y);
                if (child != null) return child;
            }
        }
        return view.isClickable() || view.isLongClickable() || view.isFocusable() ? view : null;
    }
}
