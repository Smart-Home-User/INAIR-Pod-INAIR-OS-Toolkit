package app.inairos.toolkit;
record SketchpadSettingsState(int brushSize,int eraserSize,int brushColor,int backgroundColor,boolean shakeToClear,boolean dirty,boolean saving) {
    /** True when the draft already equals the values Reset settings would restore. */
    boolean atDefaults(){int[] d=AppPreferences.defaultSketchSettings();
        return brushSize==d[0]&&eraserSize==d[1]&&(brushColor|0xFF000000)==d[2]
                &&(backgroundColor|0xFF000000)==d[3]&&shakeToClear==(d[6]!=0);}
}
