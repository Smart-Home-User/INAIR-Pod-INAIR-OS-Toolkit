package app.inairos.toolkit;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.Debug;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Same probe on the old and new APK. Exercise the actual app lists on the disposable emulator. */
final class Checks1137 {
    private final Instrumentation inst;
    private final String kind;
    private Activity page;
    private Dialog dialog;
    private Object owner;
    private View root;
    private String picked;
    private int total, visible, attached, bitmaps, bytes;
    private static final String PKG = "app.inairos.toolkit";

    Checks1137(Instrumentation inst, String kind) { this.inst=inst; this.kind=kind; }

    static String run(Instrumentation inst, String mode) throws Exception {
        String kind=mode.substring(mode.indexOf('-')+1);
        Checks1137 test=new Checks1137(inst,kind);
        long before=Debug.getPss();
        try {
            test.start();
            SystemClock.sleep(1500);
            long a=Debug.getPss();
            SystemClock.sleep(300);
            long b=Debug.getPss();
            SystemClock.sleep(300);
            long c=Debug.getPss();
            test.ui(() -> { test.inspect(); return null; });
            String data=kind+" PSS "+before+" "+a+" "+b+" "+c+" rows "+test.total
                    +" visible "+test.visible+" icons "+test.attached+" bitmaps "+test.bitmaps+" bytes "+test.bytes;
            if (!mode.startsWith("measure")) test.verify();
            return data;
        } finally {
            inst.runOnMainSync(()->{
                if (test.dialog!=null) test.dialog.dismiss();
                if (test.page!=null) test.page.finish();
            });
        }
    }
    private void start() throws Exception {
        var type=switch(kind) {
            case "layout" -> WindowLayoutAppsActivity.class;
            case "position" -> WindowPositionAppsActivity.class;
            case "ai3d" -> Ai3dAppsActivity.class;
            case "single","many","automation" -> MainActivity.class;
            default -> throw new IllegalArgumentException(kind);
        };
        page=inst.startActivitySync(new Intent(inst.getTargetContext(),type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ui(()->{
            if(type==MainActivity.class) open();
            else {
                owner=kind.equals("layout") ? page : field(page,"content");
                root=page.getWindow().getDecorView();
            }
            return null;
        });
        await(()->grid()!=null && grid().getChildCount()>0 && grid().getHeight()>0);
    }
    private void open() {
        switch(kind){
            case "single" -> dialog=LauncherAppPicker.show(page,"Choose app",PKG,0,pkg->picked=pkg);
            case "many" -> dialog=LauncherAppPicker.showMany(page,"Add apps",List.of(),Map.of(),items->picked=String.join(",",items));
            case "automation" -> {
                List<AutomationPicker.Row> apps=new ArrayList<>();
                for(var app:LauncherAppPicker.installedLaunchers(page.getPackageManager(),0))
                    apps.add(new AutomationPicker.Row(new AutomationRunner.Choice(app.packageName(),app.label(),false),null,true));
                dialog=AutomationPicker.show(page,"Choose automation",PKG,ExternalShortcutPolicy.MULTI,apps,pkg->picked=pkg);
            }
        }
        root=dialog.getWindow().getDecorView();
    }
    private AppRowGrid grid() throws Exception {
        if(owner!=null)return (AppRowGrid)field(owner,"rowsHost");
        return root.findViewWithTag(switch(kind){
            case "single" -> "launcher-app-grid";
            case "many" -> "group-app-grid";
            default -> "automation-picker-grid-apps";
        });
    }
    private static <T extends View> T first(View v,Class<T> type){
        if(type.isInstance(v))return type.cast(v);
        if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            T child=first(group.getChildAt(i),type);
            if(child!=null)return child;
        }
        return null;
    }
    private void inspect() throws Exception {
        total=visible=attached=bitmaps=bytes=0;
        AppRowGrid g=grid();
        if(g==null)return;
        Rect clip=new Rect();
        boolean shown=g.getLocalVisibleRect(clip);
        for(int i=0;i<g.getChildCount();i++){
            View row=g.getChildAt(i);
            ImageView icon=first(row,ImageView.class);
            if(icon==null)continue;
            total++;
            if(shown && row.getVisibility()==View.VISIBLE && row.getBottom()>clip.top && row.getTop()<clip.bottom)visible++;
            if(icon.getDrawable()!=null)attached++;
            if(icon.getDrawable() instanceof BitmapDrawable b){
                bitmaps++;
                bytes+=b.getBitmap().getAllocationByteCount();
            }
        }
    }
    private void settled() throws Exception {
        await(()->{inspect(); return visible>0 && attached==visible && bitmaps==visible;});
    }
    private void verify() throws Exception {
        check(total>visible && visible>0,"Need a scrollable "+kind+" list "+total+"/"+visible);
        check(attached==visible,"Offscreen icons retained "+kind+" "+attached+"/"+visible);
        settled();
        ScrollView scroll=ui(()->{
            View v=grid(); while(!(v instanceof ScrollView))v=(View)v.getParent();
            return (ScrollView)v;
        });
        ui(()->{scroll.scrollTo(0,1000000);return null;});
        await(()->scroll.getScrollY()>0);
        settled();
        ui(()->{scroll.scrollTo(0,0);scroll.scrollTo(0,1000000);scroll.scrollTo(0,0);return null;});
        settled();
        EditText search=ui(()->first(root,EditText.class));
        check(search!=null,"search");
        ui(()->{search.setText("zzzz_nomatch");return null;});
        await(()->{inspect();return attached==0 && visible==0;});
        ui(()->{search.setText("");return null;});
        settled();
        if(owner!=null){
            ui(()->{
                var g=grid();
                for(int i=0;i<g.getChildCount();i++){
                    View row=g.getChildAt(i);
                    var selector=(PodUi.Selector)field(row,kind.equals("layout")?"selector":"control");
                    if(selector==null)continue;
                    var listener=(PodUi.Selector.Listener)field(selector,"listener");
                    listener.onSelected(kind.equals("layout")?2:1);
                    var filter=field(owner,"filterSelector");
                    ((PodUi.Selector.Listener)field(filter,"listener")).onSelected(1);
                    check(row.getVisibility()==View.VISIBLE,"rule missing from filter");
                    return null;
                }
                throw new AssertionError("No editable app");
            });
            settled();
            ui(()->{
                var filter=field(owner,"filterSelector");
                ((PodUi.Selector.Listener)field(filter,"listener")).onSelected(0);
                search.setText("zzz");search.setText("");
                return null;
            });
            settled();
            check(ui(()->!((Map<?,?>)field(page,kind.equals("layout")?"draftRules":"draft")).isEmpty()),"lost edited rule");
        }else{
            String label=ui(()->page.getApplicationInfo().loadLabel(page.getPackageManager()).toString());
            ui(()->{search.setText(label);return null;});
            settled();
            ui(()->{
                View row=kind.equals("many")?root.findViewWithTag("group-app-"+PKG)
                        :kind.equals("automation")?root.findViewWithTag("automation-picker-row-"+PKG):grid().getChildAt(0);
                check(row!=null && row.performClick(),"choose row");
                if(kind.equals("many")){search.setText("zz");search.setText("");}
                return null;
            });
            if(kind.equals("many")){
                settled();
                ui(()->{
                    check(root.findViewWithTag("group-app-"+PKG).isSelected(),"selection lost");
                    root.findViewWithTag("group-app-done").performClick();
                    return null;
                });
            }
            await(()->PKG.equals(picked) && !dialog.isShowing());
            ui(()->{open();return null;});
            settled();
            ui(()->{dialog.dismiss();return null;});
            await(()->{inspect();return attached==0;});
        }
    }
    private void await(Callable<Boolean> check) throws Exception {
        long until=SystemClock.uptimeMillis()+6500;
        do {
            SystemClock.sleep(70);
            inst.waitForIdleSync();
            if(ui(check))return;
        }while(SystemClock.uptimeMillis()<until);
        throw new AssertionError(kind+" did not settle "+total+"/"+visible+"/"+attached+"/"+bitmaps);
    }
    private <T> T ui(Callable<T> action) throws Exception {
        FutureTask<T> task=new FutureTask<>(action);
        inst.runOnMainSync(task);
        return task.get();
    }
    private static Object field(Object target,String name) throws Exception {
        var f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }
    private static void check(boolean value,String why){
        if(!value)throw new AssertionError(why);
    }
}
