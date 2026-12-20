package app.inairos.toolkit;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/** Pod drawing renderer with a clean canvas for the app editor. */
final class SketchpadLivePreview extends FrameLayout {
    private final PodWidgetDeckWindowView sketch;
    private boolean hasContent;
    SketchpadLivePreview(Context context){
        super(context);setSaveEnabled(false);setSaveFromParentEnabled(false);
        setBackgroundColor(PodUi.BG);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        sketch=new PodWidgetDeckWindowView(context,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public void onWidgetAction(int a){}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean erase){}
        });
        sketch.setSaveEnabled(false);sketch.setSaveFromParentEnabled(false);
        sketch.setSketchPracticePreview();
        sketch.setEnabledPages(new int[]{5});sketch.showPage(5);addView(sketch,new LayoutParams(-1,-1));
    }
    void style(int[] values, int tool) {
        sketch.setSketchSettings(values[0],values[1],values[2],values[3],values[4],tool == 1);
        sketch.setPracticeInk(tool == SketchpadSettingsView.TOOL_HIGHLIGHTER ? PodWidgetDeckWindowView.INK_HIGHLIGHTER
                : tool == SketchpadSettingsView.TOOL_FILL ? PodWidgetDeckWindowView.INK_FILL : PodWidgetDeckWindowView.INK_PEN);
    }
    void document(byte[] bytes) {
        sketch.clearPracticeSketch(false);
        sketch.setSketchDocument(bytes);
        hasContent = bytes != null;
    }
    /** 0 Brush, 1 Eraser, 2-11 a shape kind (SketchShape kind + 2), 12 Select, 13 Highlighter, 14 Fill. */
    void path(float[] points, int tool, boolean finished) {
        if (tool >= 2 && tool <= SketchpadSettingsView.TOOL_SELECT) sketch.practiceShapePath(points, tool - 2, finished);
        else sketch.practiceSketchPath(points, -1, finished);
        if (finished && points != null) hasContent = true;
    }
    SketchShape selectedShape() { return sketch.practiceSelectedShape(); }
    int[] recentColors() { return sketch.practiceRecentColors(); }
    boolean canBringFront() { return sketch.practiceCanBringFront(); }
    boolean canSendBack() { return sketch.practiceCanSendBack(); }
    int selectedIndex() { return sketch.practiceSelectedIndex(); }
    int shapeCount() { return sketch.practiceShapeCount(); }
    void clearSelection() { sketch.practiceClearSelection(); }
    void setSelectedShape(SketchShape next) { sketch.practiceSetSelectedShape(next); hasContent = true; }
    void shapeAction(int action) { sketch.practiceShapeAction(action); hasContent = true; }
    boolean hasContent() { return hasContent; }
    boolean canUndo() { return sketch.practiceCanUndo(); }
    boolean canRedo() { return sketch.practiceCanRedo(); }
    void history(boolean redo) {
        sketch.practiceSketchHistory(redo);
        hasContent = true;
    }
    void clear() {
        sketch.clearPracticeSketch(true);
        hasContent = false;
    }
    byte[] export() { return sketch.exportSketchDocument(); }
    void release(){sketch.release();}
    @Override public boolean dispatchTouchEvent(MotionEvent event){return false;}
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event){return false;}
}
