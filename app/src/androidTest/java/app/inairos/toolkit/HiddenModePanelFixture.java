package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

/** Owned emulator Canvas and fake capabilities/backend only. Never attaches a window. */
final class HiddenModePanelFixture {
    private final Context context;
    private DisplayModePanel panel;
    private int[] size;
    HiddenModePanelFixture(Context context) {this.context=context;}
    private static void check(boolean value) {if(!value)throw new AssertionError("Hidden panel fixture failed");}
    private static Display.Mode mode(int id,int width,int height,float rate) throws Exception {
        // Construct a synthetic immutable Mode, not a connected display or native change.
        return (Display.Mode)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(
                Display.Mode.class,id,width,height,rate);
    }
    private static DisplayModePanel.DisplayCapabilities caps(boolean xr,boolean known,Display.Mode active,
            Display.Mode... modes) {
        return new DisplayModePanel.DisplayCapabilities(42,xr?"Synthetic XR":"Synthetic HDMI",active,modes,xr,known);
    }
    private void set(String name,Object value) throws Exception {
        Field field=DisplayModePanel.class.getDeclaredField(name);field.setAccessible(true);field.set(panel,value);
    }
    private Object get(String name) throws Exception {
        Field field=DisplayModePanel.class.getDeclaredField(name);field.setAccessible(true);return field.get(panel);
    }
    private Object invoke(String name,Class<?>[] types,Object... args) throws Exception {
        Method method=DisplayModePanel.class.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(panel,args);
    }
    /** Lines the Hidden note's steps take at the panel's design size (card 760, note insets 32 + 15). */
    private int noteLines() {
        float width=760f-64f-30f;int lines=1;StringBuilder line=new StringBuilder();
        for(String word:DisplayModePanel.HIDDEN_NOTE_STEPS.split("\\s+")){
            String candidate=line.length()==0?word:line+" "+word;
            if(line.length()>0&&panel.measureTextWidth(candidate,15f,false)>width){lines++;line.setLength(0);line.append(word);}
            else{if(line.length()>0)line.append(' ');line.append(word);}
        }
        return lines;
    }
    private int[] choices() throws Exception {return (int[])invoke("secretChoices",new Class<?>[0]);}
    private DisplayModePanel.ModeState draft() throws Exception {return (DisplayModePanel.ModeState)get("draft");}
    private void reset(DisplayModePanel.DisplayCapabilities capabilities,boolean advanced,String resolution) throws Exception {
        var state=new DisplayModePanel.ModeState(0,false,false,resolution,advanced);
        set("actual",state);set("draft",state.copy());set("capabilities",capabilities);set("pendingCapabilities",null);
        set("page",2);set("focus",1);set("visible",true);set("applying",false);set("pointerActive",false);
        set("closeFocused",false);set("inputToggleFocused",false);set("dpadNavigationEnabled",false);
        set("panelWidth",size[0]);set("panelHeight",size[1]);set("panelDisplayId",23);set("actionDisplayId",25);
    }
    private void pointer(int slot,int count,int row,boolean click) {
        float scale=PopupSizing.controls(size[0],size[1]);
        float left=(size[0]-760f*scale)/2f,top=(size[1]-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2f;
        float contentLeft=left+32f*scale,cell=696f*scale/count;
        // The middle of the row's track, from the (compact) layout rather than 978's literals.
        float middle=PopupControlLayout.secretRowTop(row)
                +(PopupControlLayout.ROW_TRACK_TOP+PopupControlLayout.HIDDEN_TRACK_BOTTOM)/2f;
        panel.handlePointer(contentLeft+(slot+0.5f)*cell,top+middle*scale,click);
    }
    private void draw(String capture) throws Exception {
        Bitmap bitmap=(Bitmap)invoke("drawPanel",new Class<?>[]{int.class,int.class},size[0],size[1]);
        try {
            check(bitmap.getWidth()<=size[0]&&bitmap.getHeight()<=size[1]&&bitmap.getPixel(0,0)==0);
            if(capture!=null) {
                java.io.File directory = capture.equals("hidden-hdmi-1080-only.png")
                        ? context.getExternalFilesDir(null) : context.getCacheDir();
                java.io.File file=new java.io.File(directory,capture);
                try(var output=new java.io.FileOutputStream(file)) {check(bitmap.compress(Bitmap.CompressFormat.PNG,100,output));}
            }
        } finally {bitmap.recycle();}
    }
    void run() throws Exception {
        panel=new DisplayModePanel(context,new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo(){return new int[]{25,810,1080};}
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities(){throw new AssertionError("Native capability query");}
            public List<DisplayModePanel.WindowTarget> getAppWindows(){return List.of();}
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target){return 0;}
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target,int layout){throw new AssertionError("Layout mutation");}
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target){throw new AssertionError("App launch");}
            public boolean isDpadNavigationEnabled(){return false;}
            public void onDpadNavigationRequested(boolean enabled){throw new AssertionError("Input mutation");}
            public void onDismissRequested(DisplayModePanel.DismissReason reason){throw new AssertionError("Unexpected dismissal");}
            public void onHaptic(int type){}
            public void onDpadSelectArmed(){}
            public void onResultReady(String title,String detail){throw new AssertionError("Unexpected apply result");}
        },new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read(){throw new AssertionError("Native state read");}
            public void prepare(boolean reconnect){throw new AssertionError("Native preparation");}
            public boolean write(DisplayModePanel.ModeState state){throw new AssertionError("Settings mutation");}
            public void transition(boolean reconnect){throw new AssertionError("Display transition");}
        });
        panel.setNativePointerView(new View(context)); // invalidate only, never WM/layer attachment
        try {
            var hd=mode(1,1920,1080,60);var fourK=mode(2,3840,2160,30);var hd75=mode(3,1920,1080,75);
            for(int[] geometry:new int[][]{{810,1080},{1080,810},{1920,1080},{3840,2160},{3840,1080}}) {
                size=geometry;
                // Even a stale 4K state/mode list must not add HDMI buttons to XR rows.
                reset(caps(true,true,fourK,hd,fourK),true,"3840x2160x30");
                check(Arrays.equals(choices(),new int[]{0,1}));draw(size[0]==1920?"hidden-xr397.png":null);
                // The note's steps (now "about 20 times") still wrap to two lines in the note box.
                check(noteLines()<=2&&DisplayModePanel.HIDDEN_NOTE_STEPS.endsWith("about 20 times."));
                float scale=PopupSizing.controls(size[0],size[1]);
                float top=(size[1]-PopupControlLayout.MAX_CARD_HEIGHT*scale)/2f,left=(size[0]-760f*scale)/2f;
                float x=left+(32f+696f*.25f)*scale;
                for(int row=0;row<2;row++) {
                    // Just inside the track's top and bottom edges hovers its first choice; just below doesn't.
                    float trackTop=PopupControlLayout.secretRowTop(row)+PopupControlLayout.ROW_TRACK_TOP;
                    float trackBottom=PopupControlLayout.secretRowTop(row)+PopupControlLayout.HIDDEN_TRACK_BOTTOM;
                    for(float y:new float[]{trackTop+1f,trackBottom-1f}) {
                        panel.handlePointer(x,top+y*scale,false);
                        check((int)get("pointerHoverToken")==400+row*3);
                    }
                    panel.handlePointer(x,top+(trackBottom+1f)*scale,false);
                    check((int)get("pointerHoverToken")!=400+row*3);
                }
                for(int slot=0;slot<2;slot++) {
                    String before=draft().resolution;
                    pointer(slot,2,0,false);check(draft().resolution.equals(before));
                    check((int)get("pointerHoverToken")==400+slot);
                    pointer(slot,2,0,true);check(draft().resolution.equals(DisplayModePanel.secretResolution(slot)));
                    pointer(slot,2,1,true);check(draft().is3d&&draft().resolution.equals(DisplayModePanel.secretResolution(slot)));
                }
                set("focus",1);panel.navigate(RawPodInputController.MENU_RIGHT);check(draft().resolution.equals("1920x1080x60"));
                panel.navigate(RawPodInputController.MENU_LEFT);check(draft().resolution.equals("3840x1080x60"));
                reset(caps(false,true,hd,hd,fourK),true,"3840x1080x60");
                check(Arrays.equals(choices(),new int[]{0,2}));draw(size[0]==1920?"hidden-hdmi397.png":null);
                for(int slot=0;slot<2;slot++) {
                    pointer(slot,2,0,true);int choice=slot==0?0:2;
                    check(draft().resolution.equals(DisplayModePanel.secretResolution(choice))&&draft().dof==0);
                    check((int)get("pointerHoverToken")==400+choice);
                }
                set("focus",1);panel.navigate(RawPodInputController.MENU_LEFT);check(draft().resolution.equals("1920x1080x60"));
                panel.navigate(RawPodInputController.MENU_RIGHT);check(draft().resolution.equals("3840x2160x30"));
                reset(caps(false,true,hd,hd),false,"3840x2160x30");
                check(Arrays.equals(choices(),new int[]{0}));
                pointer(1,2,1,true);
                if (draft().is3d || !draft().resolution.equals("3840x2160x30"))
                    throw new AssertionError("Unavailable HDMI 4K slot changed the Hidden draft");
                for (int row = 0; row < 2; row++) {
                    pointer(1,2,row,false);
                    check((int)get("pointerHoverToken")==-1);
                    pointer(1,2,row,true);
                    check(!draft().is3d && draft().resolution.equals("3840x2160x30"));
                }
                pointer(0,2,0,true);
                check(draft().resolution.equals("1920x1080x60"));panel.navigate(RawPodInputController.MENU_RIGHT);
                check(draft().resolution.equals("1920x1080x60"));
                reset(caps(false,true,hd,hd),false,"1920x1080x60");
                set("statusMessage","Live hidden display mode");
                draw(size[0]==1920?"hidden-hdmi-1080-only.png":null);
                var xrByName = new DisplayModePanel.DisplayCapabilities(42, "XR glasses", hd,
                        new Display.Mode[]{hd}, true, true, false);
                reset(xrByName,false,"1920x1080x60");
                check(Arrays.equals(choices(),new int[]{0}));
                for (int row=0; row<2; row++) {
                    pointer(1,2,row,true);
                    check((int)get("pointerHoverToken")==-1 && !draft().is3d && draft().resolution.equals("1920x1080x60"));
                }
                set("focus",1);panel.navigate(RawPodInputController.MENU_RIGHT);
                check(draft().resolution.equals("1920x1080x60"));
                var dual = mode(4,3840,1080,60);
                var xrWithDual = new DisplayModePanel.DisplayCapabilities(42, "XR glasses", hd,
                        new Display.Mode[]{hd,dual}, true, true, false);
                reset(xrWithDual,false,"1920x1080x60");
                pointer(1,2,1,true);check(draft().is3d && draft().resolution.equals("3840x1080x60"));
                reset(caps(false,true,fourK,fourK),false,"1920x1080x60");
                check(Arrays.equals(choices(),new int[]{2}));draw(null);
                pointer(0,2,1,true);check(!draft().is3d && draft().resolution.equals("1920x1080x60"));
                pointer(1,2,0,true);
                check(draft().resolution.equals("3840x2160x30"));
                for(var unavailable:new DisplayModePanel.DisplayCapabilities[]{
                        DisplayModePanel.DisplayCapabilities.unavailable(),caps(false,false,hd,hd,fourK),
                        caps(false,true,hd75,hd75)}) {
                    reset(unavailable,true,"3840x1080x60");check(choices().length==0);draw(null);
                    pointer(0,1,0,true);check(draft().resolution.equals("3840x1080x60"));
                    set("focus",1);panel.navigate(RawPodInputController.MENU_RIGHT);
                    check(draft().resolution.equals("3840x1080x60"));panel.select();
                    check(draft().resolution.equals("3840x1080x60"));
                }
                reset(caps(true,true,hd,hd),true,"3840x2160x30");
                set("focus",1);panel.select();check(draft().resolution.equals("1920x1080x60"));
                set("draft",new DisplayModePanel.ModeState(3,false,false,"3840x2160x30",true));
                check(!(boolean)invoke("draftSupported",new Class<?>[0]));
                set("page",1);check(!(boolean)invoke("draftSupported",new Class<?>[0])); // stale HDMI 4K is not XR support
                set("page",2);set("selectionArmed",true);set("pointerHoverToken",401);
                var changed=caps(false,true,hd,hd);
                invoke("refreshCapabilities",new Class<?>[]{DisplayModePanel.DisplayCapabilities.class},changed);
                set("pendingCapabilitiesSince",SystemClock.uptimeMillis()-901);
                invoke("refreshCapabilities",new Class<?>[]{DisplayModePanel.DisplayCapabilities.class},changed);
                check(Arrays.equals(choices(),new int[]{0})&&!(boolean)get("selectionArmed")&&(int)get("pointerHoverToken")==-1);
            }
        } finally {panel.destroy();}
    }
}
