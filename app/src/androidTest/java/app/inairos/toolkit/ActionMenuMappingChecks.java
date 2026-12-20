package app.inairos.toolkit;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Uses the Activity's real lists and metadata; no mapping click reaches a backend. */
final class ActionMenuMappingChecks {
    private static int checks;
    private static void check(boolean ok,String text){checks++;if(!ok)throw new AssertionError(text);}
    @SuppressWarnings("unchecked")
    static int verify(Activity activity) throws Exception {
        checks=0;
        for(int width:new int[]{280,320,440})for(int mode:new int[]{0,1})for(float font:new float[]{1f,1.3f}) {
            ExternalModeTabs tabs=new ExternalModeTabs(activity,mode,ignored->{});
            TextView single=text(tabs,"Single window"),multi=text(tabs,"Multi window");
            single.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,single.getTextSize()*font);
            multi.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,multi.getTextSize()*font);
            layout(activity,tabs,width,300);
            check(single.getTop()==multi.getTop()&&single.getHeight()==multi.getHeight(),"Equal mode pills for wrapped/larger labels");
            check(single.getBottom()<=((View)single.getParent()).getHeight(),"Mode pills stay inside row");
            fit(tabs);
        }
        Method choices=ButtonRemappingActivity.class.getDeclaredMethod("actionChoices",boolean.class,int.class,int.class);
        Method metadata=ButtonRemappingActivity.class.getDeclaredMethod("modeList",boolean.class,int.class,int.class,List.class);
        choices.setAccessible(true);metadata.setAccessible(true);
        for (boolean external : new boolean[]{false, true}) {
            for (int mode : new int[]{ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.MULTI}) {
                for (int source = 0; source < (external ? 7 : 3); source++) {
                    List<AppPreferences.ShortcutAction> actions =
                            (List<AppPreferences.ShortcutAction>) choices.invoke(activity, external, mode, source);
                    check(actions.stream().noneMatch(action -> action.code >= 13 && action.code <= 18),
                            "The remapping list omits Media and volume");
                }
            }
        }
        for (int code = 13; code <= 18; code++) {
            for (int source = 0; source < ExternalShortcutPolicy.COUNT; source++) {
                int fallback = source <= ExternalShortcutPolicy.CENTER_VOLUME ? 0 : 6;
                check(ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.SINGLE, source, code) == fallback
                                && ExternalShortcutPolicy.safeAction(ExternalShortcutPolicy.MULTI, source, code) == fallback,
                        "Retired wire codes fall back for every source and mode");
            }
        }
        // Reordering rows must retain code-based saved selection for launches, assistants and AI3D.
        android.content.SharedPreferences prefs=activity.getSharedPreferences("inair_os_toolkit",0);
        String[] bases={"home_external_action","center_home_external_action","center_volume_external_action",
                "bottom_hold_action","top_hold_action","left_hold_action","right_hold_action"};
        java.util.Map<String,String> saved=new java.util.LinkedHashMap<>();
        for(String base:bases)for(int mode=0;mode<2;mode++) {
            String key=base+ExternalShortcutPolicy.suffix(mode);saved.put(key,prefs.getString(key,null));
        }
        try {
            for(int mode=0;mode<2;mode++)for(int source=0;source<7;source++)for(int code:new int[]{5,3,11,2}) {
                AppPreferences.setExternalActionCode(activity,mode,source,code);
                List<AppPreferences.ShortcutAction> actions=(List<AppPreferences.ShortcutAction>)choices.invoke(activity,true,mode,source);
                ShortcutActionMenu.ModeList data=(ShortcutActionMenu.ModeList)metadata.invoke(activity,true,mode,source,actions);
                check(data.checked>=0&&actions.get(data.checked).code==code,"Saved action follows its code after reordering");
            }
        } finally {
            var restore=prefs.edit();for(var entry:saved.entrySet()) {
                if(entry.getValue()==null)restore.remove(entry.getKey());else restore.putString(entry.getKey(),entry.getValue());
            }
            check(restore.commit(),"Restore isolated emulator mapping keys");
        }
        for(boolean external:new boolean[]{false,true})for(int source=0;source<(external?7:3);source++) {
            ShortcutActionMenu.ModeList[] data=new ShortcutActionMenu.ModeList[2];
            int[] ai={-1,-1};
            for(int mode=0;mode<2;mode++) {
                List<AppPreferences.ShortcutAction> actions=(List<AppPreferences.ShortcutAction>)choices.invoke(activity,external,mode,source);
                data[mode]=(ShortcutActionMenu.ModeList)metadata.invoke(activity,external,mode,source,actions);
                int app=-1,assistant=-1,previous=-1;
                for(int i=0;i<actions.size();i++) {
                    var action=actions.get(i);
                    int rank=switch(data[mode].sections[i]) {
                        case ShortcutActionMenu.SECTION_DEFAULT -> 0;
                        case ShortcutActionMenu.SECTION_LAUNCH -> 1;
                        case ShortcutActionMenu.SECTION_CONTROLS -> 2;
                        case ShortcutActionMenu.SECTION_MULTI -> 3;
                        case ShortcutActionMenu.SECTION_BLOCK -> 4;
                        default -> -1;
                    };
                    check(external ? rank>=previous : rank>=previous || (previous==2 && action==AppPreferences.ShortcutAction.VOICE_COMMANDS && actions.get(i-1)==AppPreferences.ShortcutAction.PREFERRED_WIDGET),"Canonical section order, source="+source);
                    previous=rank;
                    check(ExternalShortcutPolicy.safeAction(mode,source,action.code)==action.code||!external,
                            "Offered external action accepted by policy");
                    if(action==AppPreferences.ShortcutAction.TOGGLE_AI3D)ai[mode]=i;
                    if(action==AppPreferences.ShortcutAction.LAUNCH_APP)app=i;
                    if(action==AppPreferences.ShortcutAction.SYSTEM_ASSISTANT)assistant=i;
                    if(action==AppPreferences.ShortcutAction.RECENTER_VIEW||action==AppPreferences.ShortcutAction.TOGGLE_APP_FULLSCREEN)
                        check(external&&mode==ExternalShortcutPolicy.MULTI,"Multi-only capability stays restricted");
                }
                if(external) {
                    check(ai[mode]>0&&actions.get(ai[mode]-1)==AppPreferences.ShortcutAction.WINDOW_CONTROLS,"AI3D next to display controls");
                    check(data[mode].labels[ai[mode]].equals("Toggle AI 3D")
                            &&data[mode].details[ai[mode]].endsWith("Requires: 3D display mode")
                            &&data[mode].details[ai[mode]].contains("adjust depth"),
                            "Compact title, prerequisite and title-bar depth help");
                    check(assistant==app+2&&actions.get(app+1)==AppPreferences.ShortcutAction.APP_DRAWER
                            &&app==(source<3?1:0)&&assistant<ai[mode],"Launch app, App drawer, Assistant after default, before controls");
                    check(data[mode].sections[app+1]==ShortcutActionMenu.SECTION_LAUNCH,"App drawer in the launch group");
                    check(actions.indexOf(AppPreferences.ShortcutAction.TOGGLE_GESTURES)
                            ==actions.indexOf(AppPreferences.ShortcutAction.RECENTER_CURSOR)+1,
                            "Toggle custom gestures directly follows Recenter cursor");
                    if(source==0||source>=3)check(actions.get(actions.size()-1)==AppPreferences.ShortcutAction.NONE,"Blocking last");
                    if(source<3)check(actions.get(0)==AppPreferences.ShortcutAction.NATIVE_DEFAULT,"Native default first");
                } else check(ai[mode]<0&&app<0&&assistant<0
                        &&!actions.contains(AppPreferences.ShortcutAction.APP_DRAWER),"Standalone capability limits retained");
            }
            if(!external)continue;
            for(int[] size:new int[][]{{320,720},{440,720},{440,340}}) {
                ArrayList<Integer> picked=new ArrayList<>();
                String title=source==0?"Long-press Home":source==1?"Center touch + Home tap":source==2?"Center touch + Volume tap":"Left-center edge hold";
                View menu=ShortcutActionMenu.externalContent(activity,title,0,data[1],data[0],
                        (s,m,st,mt,last)->{check(mt&&!st,"Only selected mode touched");picked.add(m);},()->{});
                layout(activity,menu,size[0],size[1]);
                View row=menu.findViewWithTag("shortcut-menu-choice-"+ai[0]);
                check(row!=null&&row.isFocusable()&&row.getHeight()>=PodUi.dp(activity,48),"AI3D full row target");
                check(row.getContentDescription().toString().contains("Requires: 3D display mode"),"Requirement accessible");
                check(hasText(menu,"Multi-window only"),"Mode-only heading retained");
                check(!hasText(menu,"Works in both modes"),"No redundant shared heading");
                check(!hasText(menu, "Media & volume"), "The actual picker omits the retired heading");
                validateGroups(menu);fit(menu);
                if((source==0||source==5)&&size[1]==720) {
                    save(activity,menu,"mapping-"+source+"-"+size[0]+"-top-695");
                    ScrollView scroll=scroll(menu);check(scroll!=null,"Scrollable rows");
                    scroll.scrollTo(0,scroll.getChildAt(0).getHeight());
                    save(activity,menu,"mapping-"+source+"-"+size[0]+"-bottom-695");
                }
                row.performClick();check(row.isSelected()&&picked.isEmpty(),"Metadata row stages without committing");
                click(menu,"Done");check(picked.size()==1&&picked.get(0)==ai[0],"Section rules preserve exact callback index");
                View single=ShortcutActionMenu.externalContent(activity,title,1,data[1],data[0],
                        (s,m,st,mt,last)->{throw new AssertionError("Cancelled metadata list committed");},()->{});
                layout(activity,single,size[0],size[1]);
                check(!hasText(single,"Multi-window only"),"Single hides unavailable group");
                validateGroups(single);fit(single);click(single,"Cancel");
                if(source==0&&size[0]==440&&size[1]==720)save(activity,single,"mapping-single-440-695");
            }
        }
        File dir=new File(activity.getExternalFilesDir(null),"shortcut-menu-fixture");
        java.util.Map<String,byte[]> assets=ControllerFeedbackAssets.render(activity);
        for(String key:new String[]{ControllerFeedbackAssets.AI3D_ON,ControllerFeedbackAssets.AI3D_OFF,
                ControllerFeedbackAssets.AI3D_REQUIRES_3D,ControllerFeedbackAssets.AI3D_BUSY,
                ControllerFeedbackAssets.AI3D_UNAVAILABLE,ControllerFeedbackAssets.AI3D_UNKNOWN}) {
            byte[] png=assets.get(key);check(png!=null&&png.length>100,"New feedback asset present");
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(png,0,png.length,bounds);
            for(int[] target:new int[][]{{416,416},{810,1080},{3840,2160}}) {
                float[] placement=PodWindowHost.modeChipPlacement(bounds.outWidth,bounds.outHeight,target[0],target[1]);
                float margin=Math.min(target[0],target[1])*.04f;
                check(placement[0]>0&&placement[1]>=margin-.01f&&placement[2]>=margin-.01f
                        &&placement[1]+bounds.outWidth*placement[0]<=target[0]-margin+.01f
                        &&placement[2]+bounds.outHeight*placement[0]<=target[1]-margin+.01f,"Actual feedback PNG stays inside screen");
            }
            try(FileOutputStream out=new FileOutputStream(new File(dir,key+"-695.png"))){out.write(png);}
        }
        return checks;
    }
    private static void validateGroups(View view) {
        if(!(view instanceof ViewGroup group))return;
        for(int i=0;i<group.getChildCount();i++) {
            View child=group.getChildAt(i);
            if("shortcut-menu-group-divider".equals(child.getTag())) {
                check(i>0&&i<group.getChildCount()-1,"No edge separator");
                check(!"shortcut-menu-group-divider".equals(group.getChildAt(i-1).getTag()),"No adjacent separators");
                check(!child.isFocusable()&&!child.isClickable(),"Decorative rules not interactive");
            }
            validateGroups(child);
        }
    }
    private static void layout(Activity a,View v,int w,int h){for(int i=0;i<2;i++){v.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(a,w),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(PodUi.dp(a,h),View.MeasureSpec.AT_MOST));v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());}}
    private static void fit(View v){if(v instanceof TextView t&&t.getLayout()!=null)check(t.getLayout().getHeight()<=t.getHeight()-t.getCompoundPaddingTop()-t.getCompoundPaddingBottom()+2,"Metadata text fits");if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)fit(g.getChildAt(i));}
    private static boolean hasText(View v,String s){if(v instanceof TextView t&&s.contentEquals(t.getText()))return true;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)if(hasText(g.getChildAt(i),s))return true;return false;}
    private static TextView text(View v,String s){if(v instanceof TextView t&&s.contentEquals(t.getText()))return t;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){TextView found=text(g.getChildAt(i),s);if(found!=null)return found;}return null;}
    private static void click(View v,String s){if(v instanceof TextView t&&s.contentEquals(t.getText())&&v.isClickable()){v.performClick();return;}if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)click(g.getChildAt(i),s);}
    private static ScrollView scroll(View v){if(v instanceof ScrollView s)return s;if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){ScrollView s=scroll(g.getChildAt(i));if(s!=null)return s;}return null;}
    private static void save(Activity a,View v,String name)throws Exception{File dir=new File(a.getExternalFilesDir(null),"shortcut-menu-fixture");check(dir.isDirectory()||dir.mkdirs(),"Render directory");Bitmap b=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){v.draw(new Canvas(b));check(b.compress(Bitmap.CompressFormat.PNG,100,out),"Render saved");}finally{b.recycle();}}
}
