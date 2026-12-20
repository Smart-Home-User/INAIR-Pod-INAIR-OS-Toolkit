package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Ordinary native, accessible controls fitted to the Pod's circular safe area. */
final class PodAccessView extends FrameLayout {
    // Logical 416x416 layout. Header targets sit at y=46..90 and footer targets at y=350..394 so every
    // 44-unit target stays inside the circle; page content lives between them at x=76..340.
    private static final int HOT=0xffa6d5ff,DIM=0xff9199a5;
    private final IntConsumer action;
    private final Paint background=new Paint(3);
    private final Paint chromePaint=new Paint(3);
    private PodStatusArtwork statusArtwork;
    private PodStatusArtwork.Snapshot statusSnapshot;
    private PodAccessState state;
    private String rendered="";
    private float scale=1;
    private int generation,contactGeneration;
    private final android.util.SparseArray<Button> targets=new android.util.SparseArray<>();
    private static final class Placement {
        final int x,y,w,h;final float font;final int fill,stroke;final GradientDrawable background;boolean hot,pressed;
        Placement(int x,int y,int w,int h,float font,int fill,int stroke){this.x=x;this.y=y;this.w=w;this.h=h;this.font=font;this.fill=fill;this.stroke=stroke;background=fill==0?null:new GradientDrawable();if(background!=null)background.setColor(fill);}
        /** Fills/edges only. Pressed brightens the role colour toward cyan and raises its alpha; hot keeps the pale-blue ring. */
        void style(float scale){if(background==null)return;background.setCornerRadius(12*scale);
            int shown=fill,edge=stroke;
            if(pressed){shown=androidx.core.graphics.ColorUtils.setAlphaComponent(androidx.core.graphics.ColorUtils.blendARGB(fill,0xff65e6ff,.28f),Math.max(0xCC,Color.alpha(fill)));
                edge=androidx.core.graphics.ColorUtils.setAlphaComponent(androidx.core.graphics.ColorUtils.blendARGB(stroke,Color.WHITE,.35f),0xFF);}
            background.setColor(shown);background.setStroke(Math.max(1,Math.round(hot||pressed?2*scale:scale)),hot?HOT:edge);}
    }
    PodAccessView(Context context,IntConsumer action){
        super(context);this.action=action;setWillNotDraw(false);setBackgroundColor(Color.BLACK);
        background.setShader(PodWidgetBackground.shader());
        setFocusable(false);setClipChildren(true);
    }
    PodAccessView(Context context){this(context,ignored->{});}
    void setState(PodAccessState next){
        if(next==null)return;
        // The ordinary recovery Activity already refreshes visible state. The
        // inline panel instead borrows the live deck row, without new revisions.
        if(!next.inline){
            if(statusArtwork==null)statusArtwork=new PodStatusArtwork(getContext());
            PodStatusArtwork.Snapshot status=PodStatusArtwork.read(getContext());
            if(!status.equals(statusSnapshot)){statusSnapshot=status;invalidate();}
        }
        String key=signature(next);state=next;
        if(key.equals(rendered))return;
        rendered=key;generation++;rebuild();requestLayout();invalidate();
    }
    static String signature(PodAccessState s){return s.page+"|"+s.root+"|"+s.ready+"|"+s.rootReady+"|"+s.rootChecking+"|"+s.running+"|"+s.authorized+"|"+s.keySaved+"|"+s.busy+"|"+s.stopping+"|"+s.recovery+"|"+s.controllerRequested+"|"+s.bootBusy+"|"+s.canEnableBoot+"|"+s.canDisableBoot+"|"+s.position+"|"+s.count+"|"+s.status+"|"+s.detail+"|"+s.bootStatus+"|"+s.bootDetail+"|"+s.returning+"|"+s.help+"|"+s.selected+"|"+s.widgetsReady+"|"+s.inline+"|"+s.preview+"|"+s.cannotStart+"|"+s.removeArmed+"|"+s.removing+"|"+s.startupHint+"|"+s.needsDisplay;}
    private void rebuild(){
        Object focused=findFocus()==null?null:findFocus().getContentDescription();removeAllViews();targets.clear();
        if(state==null)return;
        String title=state.page==PodAccessState.BOOT?"Widget startup":state.page==PodAccessState.HELP?"Help"
                :state.page==PodAccessState.MORE?(state.root?"Manage root access":"Manage Shizuku")
                :"Shizuku & Root";
        if(state.page==PodAccessState.HOME&&!state.inline)button("···",PodAccessState.MORE_OPTIONS,84,46,44,44,false,true);
        else button("‹",PodAccessState.BACK,84,46,44,44,false,true);
        // Ink centred on the ···/× buttons, on the same line as the other Pod page headings.
        TextView heading=label(title,124,60,168,24,WidgetPages.TITLE_SIZE,PodUi.TEXT,1,true);
        heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);heading.setAccessibilityHeading(true);
        button("×",PodAccessState.CLOSE,288,46,44,44,false,true);
        if(state.page==PodAccessState.HOME){
            int shift=state.inline?(state.ready&&!state.startupHint?70:25):20;
            button("Shizuku",PodAccessState.SHIZUKU,76,94+shift,128,44,!state.root,false);
            button("Root",PodAccessState.ROOT,212,94+shift,128,44,state.root,false);
            label(state.preview?"Selected mode · "+(state.root?"Root":"Shizuku"):state.selected?state.toolkitLine():"Not the selected mode",76,144+shift,264,18,13.5f,PodUi.SECONDARY,1,false);
            label(state.status,76,164+shift,264,36,15,state.ready?PodUi.SUCCESS:PodUi.WARNING,2,false);
            label(state.detail,76,202+shift,264,34,13.5f,PodUi.SECONDARY,2,false);
            // A connected status needs no duplicate disabled action. Keep this
            // entire group centered between title and footer in either state.
            if(!state.ready){
                boolean connection=state.root||state.running;
                String text=state.root?(state.rootChecking?"Checking…":state.ready?"Root connected":!state.selected?"Use Root":"Retry root access")
                        :state.running?(state.ready?"Toolkit connected":!state.selected?"Use Shizuku":state.authorized?"Reconnect Toolkit":"Authorize Toolkit"):state.serviceLabel();
                button(text,connection?PodAccessState.RECONNECT:PodAccessState.SERVICE,76,244+shift,264,44,true,false);
            }else if(state.startupHint){
                // Root granted again after Remove root access: one tap turns Pod widget startup back on.
                button(state.bootBusy?"Working…":"Turn on Pod widget startup",PodAccessState.BOOT_ENABLE,76,244+shift,264,44,true,false);
            }
        }else if(state.page==PodAccessState.MORE){
            if(state.root){
                // The first tap on Remove root access says what it does where the status was.
                if(state.removeArmed)label(PodAccessState.REMOVE_NOTE,76,96,264,62,13.5f,PodUi.WARNING,4,false);
                else label(state.status,76,104,264,52,14.5f,state.rootReady?PodUi.SUCCESS:PodUi.WARNING,3,false);
                button("Pod widget startup",PodAccessState.BOOT_CONTROLS,76,164,264,44,true,false);
                button("Root access help",PodAccessState.INFO,76,216,264,44,false,false);
                if(state.rootReady||state.removing)button(state.removing?"Removing root access…":state.removeArmed
                        ?"Tap again to remove root access":"Remove root access",PodAccessState.REMOVE_ROOT,76,268,264,44,false,false);
            }else{
                button("Restart Shizuku",PodAccessState.RESTART,76,104,264,44,false,false);
                button(state.inline?"Startup help":ShizukuApp.open(),PodAccessState.OPEN_MANAGER,76,156,264,44,false,false);
                button("Shizuku help",PodAccessState.INFO,76,208,264,44,false,false);
                // "auth key" as in the app; No Auth Key mode no longer claims a saved key; a build without intents says so.
                label(!state.keyNote.isEmpty()?state.keyNote:state.inline?"Restart may close widgets until Shizuku reconnects.":state.startLine(),76,266,264,48,13.5f,state.keyNote.isEmpty()?PodUi.SECONDARY:PodUi.WARNING,3,false);
            }
        }else if(state.page==PodAccessState.BOOT){
            label(state.bootStatus,76,104,212,44,15,PodUi.TEXT,2,false);
            button("ⓘ",PodAccessState.INFO,296,104,44,44,false,true);
            label(state.bootDetail,76,154,264,52,13.5f,PodUi.SECONDARY,3,false);
            button(state.bootBusy?"Working…":"Enable / update",PodAccessState.BOOT_ENABLE,76,212,264,44,true,false);
            button("Turn off / remove",PodAccessState.BOOT_OFF,76,264,264,44,false,false);
        }else{
            ToolkitScrollView scroll=new ToolkitScrollView(getContext());scroll.setAdaptiveRailGutter(true);scroll.setFillViewport(false);
            // Same surface/track basis as the other Pod rails (ScrollRailArtwork.POD); no backplate added here.
        scroll.setPalette(ScrollRailArtwork.POD);
            TextView copy=new TextView(getContext());copy.setTextColor(PodUi.SECONDARY);copy.setTextSize(TypedValue.COMPLEX_UNIT_PX,14*scale);
            copy.setLineSpacing(0,1.08f);
            copy.setText(!state.help.isEmpty()?state.help:state.root?RootBootPresentation.HELP
                    :state.cannotStart?PodAccessState.cannotStartHelp()
                    :"Start Shizuku, then authorize Toolkit. Reconnect Toolkit restores its connection without starting Toolkit's service.\n\nStart, Stop and Restart use the auth key already saved in the main Toolkit app. No key is displayed or edited here.\n\nIf INAIR blocks startup, open "+ShizukuApp.name()+". Wireless debugging may need setup again after sleep or reboot.\n\nRoot access must be granted in your root manager. Toolkit cannot root your Pod.");
            scroll.addView(copy,new ScrollView.LayoutParams(-1,-2));place(scroll,76,100,264,244,14,0,0);
        }
        if(state.inline&&state.page==PodAccessState.HOME){
            button("More controls",PodAccessState.MORE_OPTIONS,133,350,150,44,false,true);
        }else if(!state.inline&&!state.recovery&&state.count>1){
            button("‹",PodAccessState.PREVIOUS,133,350,44,44,false,true);
            label(state.position+" / "+state.count,177,359,62,26,14,PodUi.SECONDARY,1,true);
            button("›",PodAccessState.NEXT,239,350,44,44,false,true);
        }
        if(focused!=null)for(int i=0;i<getChildCount();i++)if(focused.equals(getChildAt(i).getContentDescription())&&getChildAt(i).isEnabled()){getChildAt(i).requestFocus();break;}
    }
    private TextView label(String value,int x,int y,int w,int h,float font,int color,int lines,boolean centered){
        TextView text=new TextView(getContext());text.setText(value);text.setTextColor(color);text.setMaxLines(lines);text.setEllipsize(TextUtils.TruncateAt.END);
        text.setGravity((centered?Gravity.CENTER_HORIZONTAL:Gravity.START)|(lines>1?Gravity.TOP:Gravity.CENTER_VERTICAL));
        text.setIncludeFontPadding(false);place(text,x,y,w,h,font,0,0);return text;
    }
    private void button(String text,int id,int x,int y,int w,int h,boolean selected,boolean plain){
        Button b=new Button(getContext()){
            @Override protected void drawableStateChanged(){
                super.drawableStateChanged();
                // Paint-only pressed look for the translucent drawable; no click/touch handling here.
                if(getTag() instanceof Placement p&&p.background!=null&&p.pressed!=isPressed()){p.pressed=isPressed();p.style(scale);}
            }
            @Override protected void onDraw(Canvas canvas){
                boolean pager=id==PodAccessState.PREVIOUS||id==PodAccessState.NEXT;
                if(id!=PodAccessState.BACK&&id!=PodAccessState.CLOSE&&!pager){super.onDraw(canvas);return;}
                Paint glyph=chromePaint;glyph.setColor(getCurrentTextColor());glyph.setStyle(Paint.Style.STROKE);
                glyph.setStrokeWidth(3);glyph.setStrokeCap(Paint.Cap.ROUND);glyph.setStrokeJoin(Paint.Join.ROUND);
                canvas.save();canvas.scale(scale,scale);
                if(pager){
                    // Drawn page chevrons like the other Pod lists, centred in the 44 px button (not a typed ‹ ›).
                    int direction=id==PodAccessState.NEXT?1:-1;float cx=22,cy=22;glyph.setStrokeWidth(2.8f);
                    canvas.drawLine(cx-direction*4,cy-6,cx+direction*3,cy,glyph);canvas.drawLine(cx+direction*3,cy,cx-direction*4,cy+6,glyph);
                    canvas.restore();return;
                }
                float cx=(id==PodAccessState.BACK?96:320)-x,cy=54-y;
                if(id==PodAccessState.BACK)WidgetNavigationGlyphs.drawBackChevron(canvas,glyph,cx,cy);
                else{canvas.drawLine(cx-6,cy-6,cx+6,cy+6,glyph);canvas.drawLine(cx+6,cy-6,cx-6,cy+6,glyph);}
                canvas.restore();
            }
        };b.setText(text);b.setAllCaps(false);b.setGravity(Gravity.CENTER);b.setPadding(0,0,0,0);
        b.setMinWidth(0);b.setMinHeight(0);b.setMinimumWidth(0);b.setMinimumHeight(0);b.setMaxLines(1);b.setEllipsize(TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);b.setDefaultFocusHighlightEnabled(false);b.setStateListAnimator(null);b.setElevation(0);
        if(!plain)b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        boolean enabled=state.actionEnabled(id);b.setEnabled(enabled);
        // Semantic roles: green ready, red destructive, violet Shizuku, blue Root/Boot.
        // Fills are translucent Pod control fills (shared palette); semantic hues stay in edges, text and tints.
        int fill=PodWidgetControlPalette.FILL,stroke=PodWidgetControlPalette.BORDER,color=PodUi.TEXT;
        final int sa=PodWidgetControlPalette.SEMANTIC_ALPHA;
        if(plain){fill=0;stroke=0;color=enabled?(id==PodAccessState.MORE_OPTIONS?0xff83ccd9:PodUi.SECONDARY):DIM;}
        else if(!enabled){fill=PodWidgetControlPalette.DISABLED_FILL;stroke=PodWidgetControlPalette.DISABLED_BORDER;color=DIM;}
        else if(id==PodAccessState.SERVICE&&state.running||id==PodAccessState.BOOT_OFF)color=PodUi.ERROR;
        else if(id==PodAccessState.REMOVE_ROOT){
            color=PodUi.ERROR;
            if(state.removeArmed){fill=PodWidgetControlPalette.tint(0x4A1C22,sa);stroke=PodUi.ERROR;}
        }
        else if(id==PodAccessState.SHIZUKU||id==PodAccessState.ROOT){
            // Chosen tab: violet for Shizuku, the selection blue for Root (it used to be darker than an unchosen tab).
            if(selected){boolean rootTab=id==PodAccessState.ROOT;
                fill=rootTab?PodWidgetControlPalette.SELECTED_FILL:PodWidgetControlPalette.tint(0x23223A,sa);
                stroke=rootTab?PodWidgetControlPalette.SELECTED_BORDER:PodUi.VIOLET;}
        }else if(selected){
            boolean green=id==PodAccessState.SERVICE,violet=id==PodAccessState.RECONNECT&&!state.root;
            fill=PodWidgetControlPalette.tint(green?0x19362D:violet?0x282542:0x1C3C49,sa);
            stroke=green?PodUi.SUCCESS:violet?PodUi.VIOLET:0xff47778b;color=PodUi.TEXT;
        }
        // Unboxed controls use color-only press/hover/focus feedback; boxed ones brighten their outline.
        if(plain&&enabled)b.setTextColor(PodUi.iconFeedbackTint(color));else b.setTextColor(color);
        // Boxed disabled controls dim through DISABLED_FILL/edge with opaque text; only unboxed glyphs keep the old dimming.
        b.setAlpha(enabled||!plain?1:.8f);
        String name=switch(id){case PodAccessState.CLOSE->"Close access controls";case PodAccessState.BACK->"Back";case PodAccessState.MORE_OPTIONS->"More controls";case PodAccessState.INFO->"Help";case PodAccessState.PREVIOUS->"Previous widget";case PodAccessState.NEXT->"Next widget";default->text;};
        b.setContentDescription(name);
        targets.put(id,b);
        b.setOnClickListener(v->{if(state!=null&&state.actionEnabled(id)){v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);action.accept(id);}});
        if(!plain){
            b.setOnHoverListener((view,e)->{if(enabled)setHot(b,e.getAction()!=MotionEvent.ACTION_HOVER_EXIT||b.isFocused());return false;});
            b.setOnFocusChangeListener((view,focus)->{if(enabled)setHot(b,focus||b.isHovered());});
        }
        place(b,x,y,w,h,plain?text.length()==1?26:state.inline&&id==PodAccessState.MORE_OPTIONS?14:23:14,fill,stroke);
    }
    private void setHot(View v,boolean hot){
        Placement p=(Placement)v.getTag();
        if(p==null||p.hot==hot)return;
        p.hot=hot;p.style(scale);v.invalidate();
    }
    private void place(View child,int x,int y,int w,int h,float font,int fill,int stroke){child.setTag(new Placement(x,y,w,h,font,fill,stroke));addView(child,new FrameLayout.LayoutParams(w,h));}
    int[] targetBounds(){
        int count=0;for(int i=0;i<targets.size();i++)if(targets.valueAt(i).isEnabled())count++;
        int[] result=new int[3+count*5];result[0]=1;result[1]=state.page==PodAccessState.HELP?1:0;result[2]=count;
        int at=3;for(int i=0;i<targets.size();i++){Button b=targets.valueAt(i);if(!b.isEnabled())continue;
            result[at++]=targets.keyAt(i);result[at++]=b.getLeft();result[at++]=b.getTop();result[at++]=b.getRight();result[at++]=b.getBottom();}
        return result;
    }
    void scrollHelp(int direction){for(int i=0;i<getChildCount();i++)if(getChildAt(i) instanceof ScrollView scroll)scroll.scrollBy(0,direction*130);}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int w=MeasureSpec.getSize(widthSpec),h=MeasureSpec.getSize(heightSpec);if(w==0)w=416;if(h==0)h=416;
        setMeasuredDimension(w,h);scale=Math.min(w,h)/416f;
        for(int i=0;i<getChildCount();i++){
            View v=getChildAt(i);Placement p=(Placement)v.getTag();
            if(v instanceof TextView t)t.setTextSize(TypedValue.COMPLEX_UNIT_PX,p.font*scale);
            else if(v instanceof ScrollView s&&s.getChildAt(0) instanceof TextView t)t.setTextSize(TypedValue.COMPLEX_UNIT_PX,p.font*scale);
            if(p.background!=null){p.style(scale);v.setBackground(p.background);}else v.setBackground(null);
            v.measure(MeasureSpec.makeMeasureSpec(Math.round(p.w*scale),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.round(p.h*scale),MeasureSpec.EXACTLY));
        }
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        float ox=(getWidth()-416*scale)/2f,oy=(getHeight()-416*scale)/2f;
        for(int i=0;i<getChildCount();i++){View v=getChildAt(i);Placement p=(Placement)v.getTag();int x=Math.round(ox+p.x*scale),y=Math.round(oy+p.y*scale);v.layout(x,y,x+v.getMeasuredWidth(),y+v.getMeasuredHeight());}
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float size=Math.min(getWidth(),getHeight());
        c.save();c.translate((getWidth()-size)/2f,(getHeight()-size)/2f);c.scale(size/416f,size/416f);
        c.drawCircle(208f,208f,208f,background);
        if(state!=null&&!state.inline&&statusSnapshot!=null)statusArtwork.draw(c,statusSnapshot);
        c.restore();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)contactGeneration=generation;
        if(e.getActionMasked()==MotionEvent.ACTION_UP&&contactGeneration!=generation){MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(cancel);cancel.recycle();return true;}
        return super.dispatchTouchEvent(e);
    }
}
