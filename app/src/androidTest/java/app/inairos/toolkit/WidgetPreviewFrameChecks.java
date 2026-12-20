package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Display a real picker over a local activity, using synthetic providers with no bind path. */
final class WidgetPreviewFrameChecks {
    private Instrumentation test;
    private Activity host;
    private AndroidWidgetPicker picker;
    private int frame, lastFrame=-1, inFrame, peak, selected, closed;
    private final List<ColorDrawable> images=new ArrayList<>();
    private final Choreographer.FrameCallback clock=new Choreographer.FrameCallback(){
        @Override public void doFrame(long time){
            frame++;
            Choreographer.getInstance().postFrameCallback(this);
        }
    };
    private AndroidWidgetPicker.Item item(String name,int id){
        return new AndroidWidgetPicker.Item(name,"app."+name,"Widget "+id,"","","","",true,
                null,new ColorDrawable(0xff606060),()->{
                    if(lastFrame!=frame){lastFrame=frame;inFrame=0;}
                    peak=Math.max(peak,++inFrame);
                    ColorDrawable image=new ColorDrawable(0xff224466+id);
                    images.add(image);
                    if(id==3)throw new IllegalStateException("missing preview");
                    return image;
                },()->selected=id);
    }
    void run(Instrumentation instrumentation,Bundle result){
        test=instrumentation;
        host=test.startActivitySync(new Intent(test.getTargetContext(),OpenSourceLicensesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            ui(()->{
                List<AndroidWidgetPicker.Item> items=new ArrayList<>();
                for(int i=1;i<=12;i++)items.add(item("Alpha",i));
                items.add(item("Beta",99));
                picker=new AndroidWidgetPicker(host,items,()->closed++);
                picker.showWithin(host.getWindow().getDecorView());
                check(picker.isShowing()&&images.isEmpty(),"opened collapsed");
                Choreographer.getInstance().postFrameCallback(clock);
                picker.rows.groups.get(0).heading.performClick();
                result.putInt("duringClick",images.size());
                check(images.isEmpty(),"Preview burst: "+images.size());
            });
            await(()->picker.rows.opened.grid.cards.size()==12,"first grid");
            ui(()->{
                check(images.size()==12&&peak==1,"maximum calls per frame "+peak);
                result.putInt("maxPerFrame",peak);
                AndroidWidgetPicker.Group group=picker.rows.opened;
                AndroidWidgetPicker.Card fallback=(AndroidWidgetPicker.Card)group.grid.cards.get(2);
                check(fallback.preview.getDrawable()!=null,"bad preview loses fallback");
                View old=group.grid.cards.get(1);
                group.heading.performClick();
                old.performClick();
                check(group.grid.cards.isEmpty()&&selected==0,"released selection");
                released();
                group.heading.performClick();
                picker.search.setText("Al");
            });
            await(()->picker.rows.groups.size()==1&&picker.rows.opened!=null
                    &&picker.rows.opened.grid.cards.size()==12,"resume filtered group");
            ui(()->{
                check(images.size()==24,"duplicate or missing previews");
                picker.search.setText("Beta");
                picker.rows.opened.grid.cards.get(0).performClick();
                check(selected==0,"tap through pending filter");
            });
            await(()->picker.rows.opened!=null&&picker.rows.opened.grid.cards.size()==1,"switched group");
            ui(()->{
                check(images.size()==25,"unrequested preview");
                picker.rows.opened.grid.cards.get(0).performClick();
                check(selected==99&&closed==1&&!picker.isShowing(),"wrong action");
                released();
                List<AndroidWidgetPicker.Item> items=new ArrayList<>();
                for(int i=1;i<=12;i++)items.add(item("Alpha",i));
                items.add(item("Beta",99));
                picker=new AndroidWidgetPicker(host,items,()->closed++);
                picker.showWithin(host.getWindow().getDecorView());
                AndroidWidgetPicker.Group alpha=picker.rows.groups.get(0);
                alpha.heading.performClick();
                // The first supplier runs before this callback. Collapse it while there is partial work.
                Choreographer.getInstance().postFrameCallback(time->{
                    if(picker.isShowing()&&picker.rows.opened==alpha)alpha.heading.performClick();
                });
            });
            await(()->picker.rows.opened==null&&images.size()>=26,"partial collapse");
            ui(()->{
                check(images.size()==26,"cancelled work continued");
                released();
                picker.rows.groups.get(0).heading.performClick();
                picker.rows.groups.get(1).heading.performClick();
            });
            await(()->picker.rows.opened.grid.cards.size()==1,"quick switch");
            ui(()->{
                check(images.size()==27,"stale work after switch");
                picker.rows.groups.get(0).heading.performClick();
                picker.dismiss();
            });
            int[] stopped={0};
            ui(()->stopped[0]=frame);
            await(()->frame>=stopped[0]+3,"dismiss frames");
            ui(()->{
                check(images.size()==27&&closed==2&&peak==1,"late preview after dismiss");
                released();
                result.putInt("totalPreviews",images.size());
            });
        } finally {
            ui(()->{
                Choreographer.getInstance().removeFrameCallback(clock);
                if(picker!=null&&picker.isShowing())picker.dismiss();
                host.finish();
            });
        }
    }
    private void released(){
        for(ColorDrawable image:images)check(image.getCallback()==null,"preview callback retained");
    }
    private void ui(Runnable work){
        AtomicReference<Throwable> failure=new AtomicReference<>();
        test.runOnMainSync(()->{try{work.run();}catch(Throwable e){failure.set(e);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
    }
    private void await(BooleanSupplier condition,String message){
        long deadline=SystemClock.uptimeMillis()+8000;
        boolean[] done={false};
        while(SystemClock.uptimeMillis()<deadline){
            ui(()->done[0]=condition.getAsBoolean());
            if(done[0])return;
            SystemClock.sleep(12);
        }
        throw new AssertionError(message);
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
