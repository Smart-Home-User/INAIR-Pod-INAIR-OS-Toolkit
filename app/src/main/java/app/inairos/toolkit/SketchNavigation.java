package app.inairos.toolkit;

/** Shared widget footer geometry in logical Pod pixels, outside the sketch circle. */
final class SketchNavigation {
    static final float CENTER=208f, CANVAS_RADIUS=176f;
    // Center the row in the 32px strip below the canvas. Bring the chevrons
    // inward as the round screen narrows toward its bottom edge.
    static final float LEFT_X=174f, RIGHT_X=242f, Y=400f;
    static final float CHEVRON_HALF_WIDTH=5f, CHEVRON_HALF_HEIGHT=6f;
    static final float TEXT_SIZE=13f, TEXT_BASELINE=Y+TEXT_SIZE/2f;
    private SketchNavigation() {}

    static boolean contains(float x,float y) {
        if(!Float.isFinite(x) || !Float.isFinite(y) || y<364f)return false;
        double radius=Math.hypot(x-CENTER,y-CENTER);
        return radius>CANVAS_RADIUS && radius<=CENTER;
    }
    static int directionAt(float x,float y,int pageCount) {
        if(pageCount<2 || !contains(x,y))return 0;
        if(x>=110f && x<=184f)return -1;
        if(x>=232f && x<=306f)return 1;
        return 0;
    }
    static int tapDirection(float downX,float downY,float upX,float upY,int pageCount) {
        int direction=directionAt(downX,downY,pageCount);
        return direction!=0 && directionAt(upX,upY,pageCount)==direction
                && Math.hypot(upX-downX,upY-downY)<=22f?direction:0;
    }
    static int swipeDirection(float downX,float downY,float upX,float upY,int pageCount) {
        if(pageCount<2 || !contains(downX,downY) || !contains(upX,upY))return 0;
        float dx=upX-downX,dy=upY-downY;
        return Math.abs(dx)>=52f && Math.abs(dx)>Math.abs(dy)*1.5f ? (dx<0f?1:-1):0;
    }

    /** Owns the entire footer contact; leaving it can never become a drawing stroke. */
    static final class Contact {
        boolean active;
        private boolean cancelled,moved,swipes;
        private float downX,downY;
        void begin(float x,float y,boolean allowSwipes) {
            active=contains(x,y);cancelled=false;moved=false;swipes=allowSwipes;
            downX=x;downY=y;
        }
        void move(float x,float y) {
            if(!active)return;
            if(!contains(x,y))cancelled=true;
            if(Math.hypot(x-downX,y-downY)>22f)moved=true;
        }
        void invalidate() {cancelled=true;}
        void cancel() {active=false;}
        int finish(float x,float y,int pageCount,boolean valid) {
            if(!active)return 0;
            move(x,y);active=false;
            if(!valid || cancelled)return 0;
            if(!moved)return tapDirection(downX,downY,x,y,pageCount);
            return swipes?swipeDirection(downX,downY,x,y,pageCount):0;
        }
    }
    static String label(int position,int pageCount) {
        int count=Math.max(1,pageCount);
        return (Math.max(0,Math.min(count-1,position))+1)+" / "+count;
    }
    static int positionOf(int[] pages,int page) {
        page=WidgetPages.deckPage(page);
        for(int index=0;index<pages.length;index++)if(pages[index]==page)return index;
        return -1;
    }
    static int adjacentPage(int[] pages,int page,int direction) {
        if(pages.length==0)return page;
        int position=positionOf(pages,page);
        if(position<0)return pages[0];
        return pages[(position+(direction<0?pages.length-1:1))%pages.length];
    }
}
