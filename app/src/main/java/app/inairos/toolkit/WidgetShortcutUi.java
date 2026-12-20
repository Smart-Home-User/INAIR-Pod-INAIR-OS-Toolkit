package app.inairos.toolkit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Shared touch/hold ownership and visible-only animation; no idle polling. */
final class WidgetShortcutUi {
    interface Host {
        void open(int page);
        void navigate(int direction);
        void reorder(int[] expected, int[] desired);
        default void reset(int[] expected){}
        default void request(String expected,int action,int page,int[] ordered){}
        void visual(boolean immediate);
        void haptic();
    }
    final WidgetShortcutList list = new WidgetShortcutList();
    final WidgetNavigationMenu menu=new WidgetNavigationMenu();
    private WidgetNavigationState navigation;
    // Reuse the filtered order until the menu receives a different immutable snapshot.
    private int[] navigationButtons;
    private int preferredPage=-1;
    void preferred(int page){
        int next=WidgetPages.deckPage(page);
        if(next==preferredPage)return;
        preferredPage=next;
        menu.close();
    }
    private boolean openingRelease, optionsDown;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Host host;
    private final PowerManager power;
    private boolean visible, owned;
    private long animationStart;
    private final Runnable hold = this::holdNow;
    private final Runnable reconcile=this::reconcileOrder;
    private void reconcileOrder(){
        if(navigation!=null&&list.pending()){list.acknowledge(navigationButtons);restartAnimation();host.visual(true);}
    }
    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!animating()) return;
            host.visual(false); main.postDelayed(this, 40L);
        }
    };
    WidgetShortcutUi(Context context, Host host) {
        this.host = host; power = context.getSystemService(PowerManager.class);
    }
    void navigation(String wire) {
        navigationSnapshot(WidgetNavigationState.parse(wire));
    }
    // Local settings already produce a fresh snapshot. Helper messages still go through parse.
    void navigationSnapshot(WidgetNavigationState next) {
        main.removeCallbacks(reconcile);
        if (next == null) return;
        boolean changed = !next.sameAs(navigation);
        if (changed) navigationButtons = next.buttons();
        navigation=next;list.showPageNumbers=!next.independent;
        list.acknowledge(navigationButtons);
        if(changed)menu.close();restartAnimation();
    }
    void refreshLocal(Context context) {
        AppPreferences.WidgetPageInputs inputs=AppPreferences.widgetPageInputs(context);
        navigationSnapshot(WidgetNavigationSettings.snapshot(context,inputs));
        // acknowledge already set the buttons. Check for a concurrent edit before using them.
        AppPreferences.WidgetPageInputs current=AppPreferences.widgetPageInputs(context);
        if(!current.equals(inputs)) pages(current.enabledIds(current.pages()));
        else if(!list.canHold()) main.removeCallbacks(hold);
    }
    void pages(int[] pages) {
        if(navigation!=null){
            if(!java.util.Arrays.equals(navigation.enabled,pages)){cancelContact();menu.close();if(!list.pending())list.done();}
            else if(!list.pending())list.setPages(navigationButtons);
        }else list.setPages(pages);
        if (!list.canHold()) main.removeCallbacks(hold);
    }
    boolean modal(){return menu.open;}
    boolean blocking(){return list.arranging()||menu.open;}
    boolean optionsPressed(){return optionsDown&&owned;}
    /** The existing key arbiter supplies one released-key action and its tick. */
    boolean volumeKey(int direction){
        if(!visible||!blocking())return false;
        // Options/confirmations and active fingers cannot leak keys into page/volume actions.
        if(menu.open||openingRelease||owned)return true;
        int[] expected=list.deck(),desired=list.stepSelected(direction>0?-1:direction<0?1:0);
        if(desired!=null){
            if(navigation!=null)request(WidgetNavigationState.REORDER,-1,desired);
            else host.reorder(expected,desired);
            restartAnimation();host.visual(true);
        }
        return true;
    }
    private void request(int action,int page,int[] ordered){
        if(navigation!=null){if(list.pending()){main.removeCallbacks(reconcile);main.postDelayed(reconcile,2500L);}
            host.request(navigation.wire(),action,page,ordered);}
    }
    void acknowledge(int[] pages) {
        if(navigation!=null){pages(pages);return;}
        boolean finished = list.acknowledge(pages);
        restartAnimation();
        if (finished) host.haptic();
        host.visual(true);
    }
    void visible(boolean value) {
        visible = value;
        if (!value) { cancelContact(); list.done(); menu.close();openingRelease=false;main.removeCallbacks(frame);main.removeCallbacks(reconcile); }
        else restartAnimation();
    }
    boolean event(int action, float x, float y) {
        if (!visible && !owned) return false;
        if(openingRelease){if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){openingRelease=false;owned=false;}return true;}
        if(menu.open){
            WidgetNavigationMenu.Row row=menu.event(action,x,y);
            if(row!=null){
                if(row.action()==WidgetNavigationMenu.BACK){if(menu.hiddenView||menu.confirm)menu.show(navigation,menu.selected,preferredPage);else menu.close();}
                else if(row.action()==WidgetNavigationMenu.HIDDEN)menu.showHidden(navigation);
                else if(row.action()==WidgetNavigationMenu.CONFIRM_HIDE)menu.confirmHide(row.page());
                else if(row.action()==WidgetNavigationMenu.ARRANGE){menu.close();list.arrange(row.page());animationStart=SystemClock.uptimeMillis();restartAnimation();}
                else{menu.close();request(row.action(),row.page(),new int[0]);}
                host.haptic();
            }
            host.visual(action!=MotionEvent.ACTION_MOVE);return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if(navigation!=null&&!list.arranging()&&WidgetNavigationMenu.optionsAt(x,y)){cancelContact();optionsDown=true;owned=true;host.visual(true);return true;}
            cancelContact(); owned = list.begin(x, y);
            if (owned && list.canHold()) main.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
        }
        if (!owned) return false;
        if(optionsDown){
            if(action==MotionEvent.ACTION_UP){optionsDown=false;owned=false;if(WidgetNavigationMenu.optionsAt(x,y))menu.show(navigation,-1,preferredPage);host.visual(true);}
            else if(action==MotionEvent.ACTION_MOVE&&!WidgetNavigationMenu.optionsAt(x,y)||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){optionsDown=false;list.cancel();}
            host.visual(action!=MotionEvent.ACTION_MOVE);
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN
                || action == MotionEvent.ACTION_POINTER_UP) { main.removeCallbacks(hold); list.cancel(); }
        else if (action == MotionEvent.ACTION_MOVE) {
            list.move(x, y); if (!list.canHold()) main.removeCallbacks(hold);
        } else if (action == MotionEvent.ACTION_UP) {
            main.removeCallbacks(hold); int selected = list.finish(x, y); owned = false;
            if (selected == WidgetShortcutList.DONE) {
                if (list.requestDone()) host.haptic();
                main.removeCallbacks(frame);
            }
            else if(selected==WidgetShortcutList.RESET){list.askReset();main.removeCallbacks(frame);host.haptic();}
            else if(selected==WidgetShortcutList.RESET_CANCEL){list.cancelReset();restartAnimation();host.haptic();}
            else if(selected==WidgetShortcutList.RESET_CONFIRM){int[] expected=list.deck();list.awaitReset();if(navigation!=null)request(WidgetNavigationState.RESET,-1,new int[0]);else host.reset(expected);host.haptic();}
            else if (list.arranging()) {
                if (selected >= 0) {
                    int[] expected = list.deck(), desired = list.choose(selected);
                    if (desired != null){if(navigation!=null)request(WidgetNavigationState.REORDER,-1,desired);else host.reorder(expected, desired);}
                    host.haptic(); restartAnimation();
                }
            } else if (selected >= 0) host.open(selected);
            else if (selected == WidgetShortcutList.NEXT || selected == WidgetShortcutList.PREVIOUS)
                host.navigate(selected == WidgetShortcutList.NEXT ? 1 : -1);
        }
        if (action == MotionEvent.ACTION_CANCEL) owned = false;
        host.visual(action != MotionEvent.ACTION_MOVE); return true;
    }
    boolean holdNow() {
        if(navigation!=null){
            int page=visible?list.consumeHold():-1;if(page<0)return false;
            menu.show(navigation,page,preferredPage);openingRelease=true;host.haptic();host.visual(true);return true;
        }
        if (!visible || !list.hold()) return false;
        animationStart = SystemClock.uptimeMillis(); host.haptic(); host.visual(true); restartAnimation(); return true;
    }
    void cancelContact() { main.removeCallbacks(hold); owned = false; optionsDown=false;list.cancel();menu.cancelContact(); }
    void invalidateContact() { main.removeCallbacks(hold); optionsDown=false;list.cancel();menu.cancelContact(); }
    private boolean animating() {
        return visible && list.arranging() && !list.pending() && !list.resetConfirm() && ValueAnimator.areAnimatorsEnabled()
                && (power == null || power.isInteractive());
    }
    long animationTime() { return animating() ? SystemClock.uptimeMillis() - animationStart : -1L; }
    private void restartAnimation() { main.removeCallbacks(frame); if (animating()) main.postDelayed(frame, 40L); }
}
