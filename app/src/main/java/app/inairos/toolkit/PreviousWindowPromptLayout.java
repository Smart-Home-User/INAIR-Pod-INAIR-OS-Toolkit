package app.inairos.toolkit;

final class PreviousWindowPromptLayout {
    static float scale(int width,int height,float cardHeight) {
        if(width<=0 || height<=0 || cardHeight<=0) return .01f;
        // INAIR window layouts commonly change width without changing height.
        // Use height for the preferred scale; width is only a safe-fit constraint.
        return Math.max(.01f,Math.min(height/864f,
                Math.min(width*.90f/560f,height*.85f/cardHeight)));
    }
}
