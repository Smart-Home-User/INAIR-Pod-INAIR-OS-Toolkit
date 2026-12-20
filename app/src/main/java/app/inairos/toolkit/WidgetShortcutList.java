package app.inairos.toolkit;

import java.util.Arrays;

/** Small, bounded launcher list. Drag ownership cannot turn back into a row tap. */
final class WidgetShortcutList {
    // Four compact rows, still at least 48 logical pixels high. The rail has
    // its own gutter instead of almost touching a shortcut's right edge.
    static final float LEFT = 66f, RIGHT = 318f, TOP = 118f, BOTTOM = 342f;
    static final float ROW_HEIGHT = 50f, STEP = 56f;
    static final float RAIL_LEFT = 331f, RAIL_RIGHT = 344f, RAIL_TOP = 109f, RAIL_BOTTOM = 353f;
    static final int NONE = -1, NEXT = -2, PREVIOUS = -3, DONE = -4,
            RESET = -5, RESET_CANCEL = -6, RESET_CONFIRM = -7;
    private boolean resetConfirm;
    private int downControl;
    private int[] deck = new int[0];
    private int[] pages = new int[0];
    private float offset, downX, downY, downOffset;
    private int downPage = NONE, axis;
    private boolean railGesture,railDragging;
    private int railArrow;
    private float railGrab;
    private boolean active, moved, holdConsumed, doneDown, blankDoneDown, arranging, pending, doneRequested;
    private int moving = NONE;
    boolean showPageNumbers=true;

    void setPages(int[] enabled) {
        if (Arrays.equals(deck, enabled)) return;
        int[] copy = WidgetPages.deckOrder(enabled);
        if (Arrays.equals(deck, copy)) return;
        cancel(); deck = copy; moving = NONE; pending = false; doneRequested = false; resetConfirm=false; rebuild();
    }
    boolean acknowledge(int[] enabled) {
        boolean finish = arranging && doneRequested;
        boolean wasPending=pending;
        int selected=arranging?moving:NONE;
        setPages(enabled); pending = false; doneRequested = false;if(wasPending)resetConfirm=false;
        if(wasPending&&!finish&&WidgetShortcutOrder.indexOf(deck,selected)>=0){
            moving=selected;keepSelectionVisible();
        }
        if (finish) done();
        return finish;
    }
    int[] deck() { return deck.clone(); }
    int pageNumber(int id) { return WidgetShortcutOrder.indexOf(deck, WidgetPages.deckPage(id)) + 1; }
    boolean arranging() { return arranging; }
    boolean pending() { return pending; }
    boolean resetConfirm(){return resetConfirm;}
    void askReset(){if(arranging&&!pending){cancel();resetConfirm=true;}}
    void cancelReset(){cancel();resetConfirm=false;}
    void awaitReset(){cancel();resetConfirm=false;moving=NONE;pending=true;}
    boolean doneRequested() { return doneRequested; }
    int moving() { return moving; }
    private void rebuild() {
        // The canonical deck is unique. Only the edit list includes its own shortcut.
        int directory = arranging ? NONE : WidgetShortcutOrder.indexOf(deck, WidgetPages.SHORTCUTS);
        if (directory < 0) {
            pages = deck.clone();
        } else {
            pages = new int[deck.length - 1];
            System.arraycopy(deck, 0, pages, 0, directory);
            System.arraycopy(deck, directory + 1, pages, directory, pages.length - directory);
        }
        offset = Math.min(offset, maxOffset());
    }
    private void anchorAt(int page, float top) {
        int index = WidgetShortcutOrder.indexOf(pages, page);
        if (index >= 0) offset = Math.max(0f, Math.min(maxOffset(), TOP + index * STEP - top));
    }
    private int visibleContentIndex() {
        // Prefer the selected row; the edit-only directory row cannot survive Done.
        int selected = WidgetShortcutOrder.indexOf(pages, moving);
        if (selected >= 0 && moving != WidgetPages.SHORTCUTS
                && rowTop(selected) < BOTTOM && rowTop(selected) + ROW_HEIGHT > TOP) return selected;
        for (int i = 0; i < pages.length; i++) if (pages[i] != WidgetPages.SHORTCUTS
                && rowTop(i) < BOTTOM && rowTop(i) + ROW_HEIGHT > TOP) return i;
        return NONE;
    }
    boolean canHold() { return active && !moved && !holdConsumed && !arranging && downPage >= 0; }
    boolean hold() {
        if (!canHold()) return false;
        float oldTop = rowTop(WidgetShortcutOrder.indexOf(pages, downPage));
        arranging = true; moving = downPage; holdConsumed = true;
        rebuild();
        anchorAt(moving, oldTop);
        return true;
    }
    int consumeHold(){if(!canHold())return NONE;holdConsumed=true;return downPage;}
    void arrange(int page){
        page=WidgetPages.deckPage(page);
        float top=rowTop(WidgetShortcutOrder.indexOf(pages,page));
        cancel();arranging=true;moving=WidgetShortcutOrder.indexOf(deck,page)>=0?page:NONE;
        rebuild();if(moving>=0)anchorAt(moving,top);
    }
    int[] choose(int page) {
        page=WidgetPages.deckPage(page);
        if (!arranging || pending || WidgetShortcutOrder.indexOf(deck, page) < 0) return null;
        if (moving < 0) { moving = page; return null; }
        int[] result = WidgetShortcutOrder.move(deck, moving, page);
        moving = NONE;
        if (result != null) { deck = result; pending = true; cancel(); rebuild(); }
        return result;
    }
    /** One adjacent move, never wrap. Keep the stable selection through ACK or rollback. */
    int[] stepSelected(int direction) {
        if(!arranging||pending||resetConfirm||doneRequested||active||direction==0)return null;
        int index=WidgetShortcutOrder.indexOf(deck,moving),next=index+(direction<0?-1:1);
        if(index<0||next<0||next>=deck.length)return null;
        int[] result=WidgetShortcutOrder.move(deck,moving,deck[next]);
        if(result!=null){deck=result;pending=true;cancel();rebuild();keepSelectionVisible();}
        return result;
    }
    private void keepSelectionVisible(){
        int index=WidgetShortcutOrder.indexOf(pages,moving);if(index<0)return;
        float top=rowTop(index);
        if(top<TOP)offset=Math.max(0f,offset+top-TOP);
        else if(top+ROW_HEIGHT>BOTTOM)offset=Math.min(maxOffset(),offset+top+ROW_HEIGHT-BOTTOM);
    }
    boolean requestDone() {
        if (!arranging) return false;
        if (pending) { doneRequested = true; return false; }
        done(); return true;
    }
    void done() {
        boolean leavingArrange = arranging;
        int index = leavingArrange ? visibleContentIndex() : NONE;
        int anchor = index >= 0 ? pages[index] : NONE;
        float top = index >= 0 ? rowTop(index) : TOP;
        cancel(); arranging = false; moving = NONE; doneRequested = false; resetConfirm=false;
        if (leavingArrange) rebuild();
        // Removing the edit-only row must not leave its extra scroll offset behind.
        if (anchor >= 0) anchorAt(anchor, top);
    }
    static boolean doneContains(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && x >= 224f && x <= 328f && y >= 344f && y <= 392f;
    }
    private int controlAt(float x,float y){
        if(resetConfirm){if(y>=257&&y<=313)return x>=80&&x<=198?RESET_CANCEL:x>=218&&x<=336?RESET_CONFIRM:NONE;return NONE;}
        if(doneContains(x,y))return DONE;
        return !pending&&x>=88&&x<=220&&y>=344&&y<=392?RESET:NONE;
    }
    private static boolean arrangeSurfaceContains(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && y >= 70f
                && Math.hypot(x - 208f, y - 208f) <= 208f
                && Math.hypot(x - 320f, y - 54f) >= 34f;
    }
    static boolean blankDoneContains(float x, float y) {
        // Small gaps between rows remain part of the scroll viewport, not exit targets.
        // The visible rail and its touch gutter never count as blank background.
        boolean rail = x >= RAIL_LEFT - 8f && x <= RAIL_RIGHT + 8f
                && y >= RAIL_TOP - 8f && y <= RAIL_BOTTOM + 8f;
        return arrangeSurfaceContains(x, y) && !contains(x, y)
                && !doneContains(x, y) && !(x>=88&&x<=220&&y>=344&&y<=392) && !rail;
    }
    int count() { return pages.length; }
    int pageAt(int index) { return pages[index]; }
    float offset() { return offset; }
    float maxOffset() { return Math.max(0f, pages.length * STEP - (BOTTOM - TOP)); }
    float rowTop(int index) { return TOP + index * STEP - offset; }
    boolean active() { return active; }
    int pressed() { return active && !moved ? downPage : NONE; }
    static boolean contains(float x, float y) {
        return Float.isFinite(x) && Float.isFinite(y) && x >= LEFT && x <= RIGHT
                && y >= TOP && y <= BOTTOM;
    }
    int pageAt(float x, float y) {
        if (!contains(x, y)) return NONE;
        float local = y - TOP + offset;
        int index = (int) (local / STEP);
        return index >= 0 && index < pages.length && local - index * STEP <= ROW_HEIGHT
                ? pages[index] : NONE;
    }
    boolean begin(float x, float y) {
        cancel();
        if(!resetConfirm&&maxOffset()>0&&railContains(x,y)){
            active=true;railGesture=true;holdConsumed=true;downX=x;downY=y;
            float height=railThumbHeight(),top=133f+(202f-height)*offset/maxOffset();
            railArrow=y<top?-1:y>top+height?1:0;
            railGrab=y>=top&&y<=top+height?y-top:height*.5f;
            railDragging=railArrow==0;
            return true;
        }
        if (!contains(x, y) && !(arranging && arrangeSurfaceContains(x, y))) return false;
        active = true; downX = x; downY = y; downOffset = offset;
        downControl=arranging?controlAt(x,y):NONE;
        doneDown = arranging && doneContains(x, y);
        blankDoneDown = arranging && !resetConfirm && downControl==NONE && blankDoneContains(x, y);
        downPage = pending||resetConfirm ? NONE : pageAt(x, y); return true;
    }
    void move(float x, float y) {
        if (!active) return;
        if (!Float.isFinite(x) || !Float.isFinite(y)) { cancel(); return; }
        if(railGesture){
            if(Math.hypot(x-downX,y-downY)>12f){moved=true;railDragging=true;}
            if(railDragging)railMove(y);
            return;
        }
        float dx = x - downX, dy = y - downY;
        if (Math.hypot(dx, dy) > 12f) moved = true;
        if (axis == 0 && moved) {
            if (Math.abs(dx) > Math.abs(dy) * 1.5f) axis = 1;
            else if (Math.abs(dy) > Math.abs(dx) * 1.2f) axis = 2;
        }
        if (axis == 2 && downControl==NONE && !resetConfirm && !holdConsumed) offset = Math.max(0f, Math.min(maxOffset(), downOffset - dy));
    }
    int finish(float x, float y) {
        if (!active) return NONE;
        move(x,y);
        if(!active)return NONE;
        if(railGesture){
            if(!moved&&!railDragging&&railContains(x,y)
                    &&railArrow!=0&&railDirection(y)==railArrow)
                offset=Math.max(0f,Math.min(maxOffset(),offset+railArrow*(BOTTOM-TOP)*2f/3f));
            cancel();return NONE;
        }
        if(resetConfirm){int control=!moved&&downControl==controlAt(x,y)?downControl:NONE;cancel();return control;}
        int selected = !moved && !holdConsumed && downPage >= 0 && downPage == pageAt(x, y) ? downPage : NONE;
        if (arranging && !pending && selected >= 0 && selected == moving) selected = DONE;
        if (!moved && !holdConsumed && doneDown && doneContains(x, y)) selected = DONE;
        if (!moved && !holdConsumed && downControl==RESET&&controlAt(x,y)==RESET)selected=RESET;
        if (!moved && !holdConsumed && blankDoneDown && blankDoneContains(x, y)) selected = DONE;
        if (!arranging && axis == 1 && Math.abs(x - downX) >= 52f)
            selected = x < downX ? NEXT : PREVIOUS;
        cancel(); return selected;
    }
    private static boolean railContains(float x,float y){
        return Float.isFinite(x)&&Float.isFinite(y)&&x>=RAIL_LEFT-8f&&x<=RAIL_RIGHT+8f
                &&y>=RAIL_TOP-8f&&y<=RAIL_BOTTOM+8f;
    }
    private float railThumbHeight(){return Math.max(28f,202f*(BOTTOM-TOP)/(pages.length*STEP));}
    private int railDirection(float y){
        float height=railThumbHeight(),top=133f+(202f-height)*offset/maxOffset();
        return y<top?-1:y>top+height?1:0;
    }
    private void railMove(float y){
        float progress=(y-133f-railGrab)/Math.max(1f,202f-railThumbHeight());
        offset=Math.max(0f,Math.min(1f,progress))*maxOffset();
    }
    void cancel() { active = false; moved = false; holdConsumed = false; doneDown = false; blankDoneDown = false; axis = 0; downPage = NONE;downControl=NONE;railGesture=false;railDragging=false;railArrow=0; }
    static String label(int id) {
        return switch (WidgetPages.deckPage(id)) {
            case 0 -> "Clock";
            case WidgetPages.REMOTE_CONTROLS -> WidgetPages.REMOTE_TITLE;
            case 2 -> WidgetPages.VOLUME_TITLE;
            case 3 -> "Utilities";
            case 4 -> "QR Card";
            case 5 -> "Sketchpad";
            case 6 -> "Android Widget";
            case 7 -> "Timer & Stopwatch";
            case WidgetPages.DEBUGGING -> "Wireless debugging";
            case WidgetPages.CONTROLS -> "Shizuku & Root";
            case WidgetPages.CAMERA -> WidgetPages.CAMERA_TITLE;
            case WidgetPages.POD_SETTINGS -> WidgetPages.POD_SETTINGS_TITLE;
            case WidgetPages.WALLPAPER -> WidgetPages.WALLPAPER_TITLE;
            default -> WidgetPages.NAVIGATION_TITLE;
        };
    }
}
