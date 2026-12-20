package app.inairos.toolkit;

import android.app.Instrumentation;
import android.app.Presentation;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.ViewGroup;
import java.util.concurrent.atomic.AtomicInteger;

/** Own emulator-only surfaces, synthetic UI, no real privilege/backend/settings. */
public final class NativePopupInstrumentation extends Instrumentation {
    private ImageReader reader;
    private VirtualDisplay display;
    private Presentation presentation;
    private NativePopupSurface surface;
    private NativePopupHost rejected;
    private DisplayModePanel panel;
    private int actionDisplay;
    private final AtomicInteger frames = new AtomicInteger(), cancellations = new AtomicInteger();
    private int color, paintedColor, paintedWidth, paintedHeight, errors;
    private boolean temporaryDistanceOnly;
    private boolean gesturePickerOnly;
    private boolean feedbackRecoveryOnly;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        temporaryDistanceOnly = args != null && "temporary876".equals(args.getString("fixture"));
        gesturePickerOnly = args != null && "gesturepicker877".equals(args.getString("fixture"));
        feedbackRecoveryOnly = args != null && "feedbackRecovery884".equals(args.getString("fixture"));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties")
                    .getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),
                    "Isolated emulator is mandatory");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),
                    "No real privilege/controller session permitted");
            if (feedbackRecoveryOnly) {
                GestureTextFeedbackFixture.run(this);
                ReleaseHintFeedbackFixture.run(this);
                FeedbackRecoveryFixture.run(this);
                result.putString("result","PASS: retained press-and-hold, popup retry and text fallback checks");
                finish(-1,result);
                return;
            }
            if (gesturePickerOnly) {
                check(ShortcutActionChoices.offered(true,ExternalShortcutPolicy.MULTI,
                        ExternalShortcutPolicy.LONG_HOME,7),
                        "Long-press Home offers Open gesture picker");
                Throwable[] failure={null};
                runOnMainSync(()->{try{GesturePickerFixture.run(getTargetContext());}
                    catch(Throwable caught){failure[0]=caught;}});
                if (failure[0]!=null) throw new AssertionError(failure[0].toString(),failure[0]);
                result.putString("result","PASS: gesture picker mapping labels, visible order, input isolation and adaptive renders");
                finish(-1,result);
                return;
            }
            if (temporaryDistanceOnly) {
                Throwable[] failure={null};
                runOnMainSync(()->{try{DistanceRuleFixture.run(getTargetContext(), true);}
                    catch(Throwable caught){failure[0]=caught;}});
                if (failure[0]!=null) throw new AssertionError(failure[0].toString(),failure[0]);
                result.putString("result","PASS: temporary distance menu, pointer, D-pad, Done, Cancel and render");
                finish(-1,result);
                return;
            }
            GesturePrivilegeFixture.run(this);
            FeedbackObserverFixture.run(this);
            GesturePopupStyleFixture.run();
            RootFormatRecoveryFixture.run(this);
            GestureTextFeedbackFixture.run(this); // Legacy ABI/receiver guarded; current helper emits no text Toast.
            ReleaseHintFeedbackFixture.run(this);
            runOnMainSync(this::testAutomaticModeCache);
            Throwable[] recoveryFailure={null};
            runOnMainSync(()->{try{RendererCacheRecoveryFixture.run();}catch(Throwable failure){recoveryFailure[0]=failure;}});
            if(recoveryFailure[0]!=null)throw new AssertionError("Renderer cache recovery",recoveryFailure[0]);
            runOnMainSync(() -> {
                try { testCancelledPanelContact(); testCenteredOnlyFailurePaths();
                    PopupTaskReaderFixture.run(); PopupTaskReaderFixture.scene(); testActionValidation();
                    testNavigationBarActionValidation(); }
                catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            });
            PopupOutsideFixture.run(this,getTargetContext());
            Throwable[] distanceFailure={null};
            runOnMainSync(()->{try{DistanceRuleFixture.run(getTargetContext());}
                catch(Throwable caught){distanceFailure[0]=caught;}});
            if(distanceFailure[0]!=null)throw new AssertionError("Distance rule popup: "+distanceFailure[0],distanceFailure[0]);
            FeedbackRecoveryFixture.run(this);
            BatteryArtworkFixture.run(this);
            Throwable[] hiddenFailure={null};
            runOnMainSync(()->{try{new HiddenModePanelFixture(getTargetContext()).run();}
                catch(Throwable caught){hiddenFailure[0]=caught;}});
            if(hiddenFailure[0]!=null)throw new AssertionError("Compact Hidden geometry",hiddenFailure[0]);
            runOnMainSync(() -> {
                rejected = new NativePopupHost(getTargetContext(), () -> {
                    throw new AssertionError("Passive request reached modal permission/metadata work");
                });
                AtomicInteger passiveAnswers = new AtomicInteger();
                rejected.open(25, new NativePopupSurface.Content() {
                    public void draw(Canvas canvas,int width,int height) {
                        throw new AssertionError("Refused passive request drew a window");
                    }
                },false,() -> { throw new AssertionError("Refused passive request dispatched dismissal"); },
                        accepted -> { check(!accepted,"Passive native WM host was accepted"); passiveAnswers.incrementAndGet(); });
                check(passiveAnswers.get()==1&&rejected.displayInfo()==null,
                        "Refused passive request kept a lease or missed completion");
                rejected.destroy();
                rejected = new NativePopupHost(getTargetContext(), () -> true);
                AtomicInteger answers = new AtomicInteger();
                rejected.open(25, new NativePopupSurface.Content() {
                    public void draw(Canvas canvas,int width,int height) {
                        throw new AssertionError("Unprivileged open drew a host");
                    }
                },true,() -> { throw new AssertionError("Rejected open dispatched dismissal"); },
                        accepted -> { check(!accepted,"App UID acquired privileged WM host"); answers.incrementAndGet(); });
                check(answers.get()==1&&rejected.displayInfo()==null,"Rejected open kept a lease");
                rejected.destroy(); rejected.destroy();
            });
            for (int[] size : new int[][]{{866,752},{1732,1504},{1080,1920},{1920,1080}}) {
                frames.set(0); cancellations.set(0); errors=0;
                runOnMainSync(() -> create(size[0],size[1]));
                runOnMainSync(() -> {
                    try { testIndependentMetadataReaders(); }
                    catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
                });
                waitForFrame(0);
                runOnMainSync(() -> check(paintedWidth==size[0]&&paintedHeight==size[1]
                        && paintedColor==0xFF253340,"First frame/input geometry mismatch"));
                runOnMainSync(this::testLocalPopupEvidence);
                int before=frames.get();
                runOnMainSync(() -> { color=0xFF43BC85; surface.invalidate(); });
                waitForFrame(before);
                runOnMainSync(() -> check(paintedColor==0xFF43BC85,"Semantic redraw stayed stale"));
                before=frames.get();
                runOnMainSync(() -> { color=0xFF70A1C4; surface.requestFrame(); surface.requestFrame(); });
                waitForFrame(before);
                before=frames.get();
                runOnMainSync(() -> {
                    color=0xFF587C9B;
                    surface.cancelOwnedContact();
                    check(cancellations.get()==1,"Focus-loss contact cancellation missed content");
                });
                waitForFrame(before);
                runOnMainSync(() -> {
                    check(paintedColor==0xFF587C9B&&errors==0,"Contact cancellation did not redraw");
                    surface.closeSurface(); surface.closeSurface(); surface.requestFrame();
                    surface.cancelOwnedContact();
                    check(cancellations.get()==2,"Close/closed cancellation was not idempotent");
                    check(surface.diagnosticState().contains("stage=CLOSED")
                            && surface.diagnosticState().contains("last=NONE")
                            && surface.diagnosticState().contains("contact=NONE"),
                            "Closed surface retained local contact evidence");
                });
                before=frames.get(); SystemClock.sleep(120);
                check(frames.get()==before,"Closed surface continued rendering");
                runOnMainSync(this::cleanup);
            }
            frames.set(0); cancellations.set(0); errors=0;
            runOnMainSync(() -> create(1732,1504));
            waitForFrame(0);
            runOnMainSync(this::testIndependentPanelTarget);
            int before=frames.get();
            runOnMainSync(() -> { actionDisplay=26; check(panel.retarget(),"Source retarget failed"); });
            waitForFrame(before);
            runOnMainSync(() -> {
                check(panel.currentTargetDisplayInfo()[0]==23
                        && panel.currentActionDisplayId()==26,"App source replaced popup geometry");
                check(selectedDisplay()==26,"Retarget selected the host rather than source app");
                panel.hide();
                check(panel.currentActionDisplayId()==-1,"Dismissed panel retained action source");
            });
            runOnMainSync(this::cleanup);
            runOnMainSync(this::testPreviousWindowPrompt);
            result.putString("result","PASS: format receipt/reset/replay/privacy counters do not alter observer decisions; legacy text ABI/receiver/Off/deadline/current-Binder fences and current helper emits no text Toast; compact Hidden note/row edge geometry and XR/HDMI filtering; latest-only notice cancellation/fixed refusal stages; outside click consumed/deferred/lease-fenced; seven-size dirty-draft confirmation/Keep/Discard/D-pad/apply guards; owned cleanup; automatic packing/cache expiry; unprivileged/passive host refusal; independent targets and previous prompt. No real helper/backend/settings exercised.");
            finish(-1,result);
        } catch (Throwable failure) {
            runOnMainSync(this::cleanup);
            result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));
            finish(0,result);
        }
    }

    private void create(int width,int height) {
        reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
        reader.setOnImageAvailableListener(images -> {
            android.media.Image image=images.acquireLatestImage();
            if(image!=null)image.close();
        },new android.os.Handler(android.os.Looper.getMainLooper()));
        DisplayManager manager=getTargetContext().getSystemService(DisplayManager.class);
        display=manager.createVirtualDisplay("Toolkit isolated popup fixture",width,height,160,
                reader.getSurface(),DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        check(display!=null,"Own fixture display missing");
        presentation=new Presentation(getTargetContext(),display.getDisplay());
        presentation.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        color=0xFF253340;
        surface=new NativePopupSurface(presentation.getContext(),new NativePopupSurface.Content() {
            public void draw(Canvas canvas,int w,int h) {
                canvas.drawColor(color); paintedWidth=w; paintedHeight=h;
                paintedColor=color;frames.incrementAndGet();
            }
            public void cancelContact() { cancellations.incrementAndGet(); }
        },() -> errors++);
        presentation.setContentView(surface,new ViewGroup.LayoutParams(-1,-1));
        presentation.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        presentation.getWindow().getDecorView().setPadding(0,0,0,0);
        presentation.getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN,
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        presentation.getWindow().setLayout(width,height);
        presentation.show();
        presentation.getWindow().setLayout(width,height);
    }

    private void testLocalPopupEvidence() {
        String before=surface.diagnosticState();
        check(before.contains("ready=true")&&before.contains("valid=YES")
                &&before.contains("frameEverPosted=true")&&before.contains("contact=NONE"),
                "Own live surface diagnostic facts missing");
        long now=SystemClock.uptimeMillis();
        android.view.MotionEvent hover=android.view.MotionEvent.obtain(now,now,
                android.view.MotionEvent.ACTION_HOVER_MOVE,16,20,0);
        android.view.MotionEvent press=android.view.MotionEvent.obtain(now,now,
                android.view.MotionEvent.ACTION_DOWN,16,20,0);
        android.view.MotionEvent cancel=android.view.MotionEvent.obtain(now,now,
                android.view.MotionEvent.ACTION_CANCEL,16,20,0);
        try {
            check(surface.onHoverEvent(hover),"Local observation changed hover consumption");
            check(surface.diagnosticState().contains("last=HOVER")
                    &&surface.diagnosticState().contains("contact=NONE"),"Hover fabricated a contact");
            surface.observeDiagnosticPointer(press,NativePopupLocalEvidence.Origin.SOURCE_SHIELD);
            surface.onHoverEvent(hover);
            String after=surface.diagnosticState();
            check(after.contains("last=HOVER")&&after.contains("origin=CARD")
                    &&after.contains("contact=TOUCH_DOWN")&&after.contains("contactOrigin=SOURCE_SHIELD"),
                    "Own card/shield evidence was mixed");
            surface.onTouchEvent(cancel);
            check(surface.diagnosticState().contains("last=CANCEL")
                    &&surface.diagnosticState().contains("contact=TOUCH_DOWN"),"Cancellation became a click");
        } finally { hover.recycle();press.recycle();cancel.recycle(); }
        check(errors==0,"Diagnostics changed surface availability");
    }

    private void testCancelledPanelContact() throws ReflectiveOperationException {
        // Null-context helper: no raw input, native host, controller activation or settings.
        PrivilegedUserService helper=new PrivilegedUserService();
        java.lang.reflect.Method claim=PrivilegedUserService.class
                .getDeclaredMethod("claimDisplayModePointerClick",int.class);
        java.lang.reflect.Method cancel=PrivilegedUserService.class
                .getDeclaredMethod("cancelDisplayModePointerContact");
        java.lang.reflect.Field releaseAt=PrivilegedUserService.class
                .getDeclaredField("lastDisplayModePointerReleaseAt");
        claim.setAccessible(true);cancel.setAccessible(true);releaseAt.setAccessible(true);
        for(int down:new int[]{android.view.MotionEvent.ACTION_DOWN,
                android.view.MotionEvent.ACTION_BUTTON_PRESS}) {
            int up=down==android.view.MotionEvent.ACTION_DOWN?android.view.MotionEvent.ACTION_UP
                    :android.view.MotionEvent.ACTION_BUTTON_RELEASE;
            releaseAt.setLong(helper,0L);
            check(!(Boolean)claim.invoke(helper,down),"Press executed a click");
            cancel.invoke(helper);cancel.invoke(helper);
            check(!(Boolean)claim.invoke(helper,up),"Cancelled press executed a late release click");
            releaseAt.setLong(helper,0L);
            check(!(Boolean)claim.invoke(helper,down),"New press executed a click");
            check((Boolean)claim.invoke(helper,up),"New contact remained cancelled");
        }
        releaseAt.setLong(helper,0L);
        cancel.invoke(helper);
        check((Boolean)claim.invoke(helper,android.view.MotionEvent.ACTION_UP),
                "No-contact cancellation broke INAIR release-only compatibility");
    }

    private void waitForFrame(int before) {
        long end=SystemClock.uptimeMillis()+5000;
        while(frames.get()<=before&&SystemClock.uptimeMillis()<end)SystemClock.sleep(25);
        check(frames.get()>before,"Own SurfaceHolder frame did not arrive");
    }

    private void testIndependentMetadataReaders() throws ReflectiveOperationException {
        android.view.Display owned=display.getDisplay();
        NativeDisplayMetadata.prepare();
        int type=NativeDisplayMetadata.type(owned),uid=NativeDisplayMetadata.ownerUid(owned);
        String owner=NativeDisplayMetadata.ownerPackage(owned);
        check(type==5&&uid==getTargetContext().getApplicationInfo().uid
                &&getTargetContext().getPackageName().equals(owner),"Own metadata identity mismatch");
        for(String[] scopes:new String[][]{new String[0],
                {"Landroid/view/WindowManagerGlobal;"},
                {"Landroid/view/SurfaceControl;","Landroid/view/SurfaceControl$Transaction;"},
                {"Landroid/view/Display;"}}) {
            check(org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions(scopes),
                    "Isolated process scope setup failed");
            check(NativeDisplayMetadata.type(owned)==type&&NativeDisplayMetadata.ownerUid(owned)==uid
                    &&java.util.Objects.equals(owner,NativeDisplayMetadata.ownerPackage(owned)),
                    "Cached display getters depended on another helper's API scope");
        }
        // Emulator process only; no Pod/global permission or policy changes.
    }

    private void testCenteredOnlyFailurePaths() throws ReflectiveOperationException {
        // No context/privilege/raw input. Refusals must precede any window/layer work.
        PrivilegedUserService helper=new PrivilegedUserService();
        java.lang.reflect.Method pointer=PrivilegedUserService.class
                .getDeclaredMethod("showDisplayModePointerInput");
        java.lang.reflect.Method feedback=PrivilegedUserService.class
                .getDeclaredMethod("getFeedbackDisplayInfo",String.class);
        java.lang.reflect.Method render=PrivilegedUserService.class
                .getDeclaredMethod("renderFeedbackImage",android.graphics.Bitmap.class,int[].class);
        pointer.setAccessible(true);feedback.setAccessible(true);render.setAccessible(true);
        check(!(Boolean)pointer.invoke(helper),"Missing native modal attached an app-plane input window");
        check(((int[])feedback.invoke(helper,(String)null))[0]<0,"Missing output adopted an app feedback texture");
        boolean refused=false;
        try { render.invoke(helper,null,new int[]{25,1920,1080,25,1920,1080}); }
        catch(java.lang.reflect.InvocationTargetException failure) {
            refused=failure.getCause() instanceof IllegalStateException;
        }
        check(refused,"External logical feedback reached bitmap/layer creation");
    }

    private void testIndependentPanelTarget() {
        actionDisplay=25;
        DisplayModePanel.WindowTarget first=new DisplayModePanel.WindowTarget(26,102,
                "example.second","example.second.Main","Second",1920,1080,true,false);
        DisplayModePanel.WindowTarget second=new DisplayModePanel.WindowTarget(25,101,
                "example.first","example.first.Main","First",810,1080,true,false);
        panel=new DisplayModePanel(getTargetContext(),new DisplayModePanel.Host() {
            public int[] getTargetDisplayInfo() { return new int[]{actionDisplay,810,1080}; }
            public int[] getPopupDisplayInfo() { return new int[]{23,1732,1504}; }
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities() {
                return DisplayModePanel.DisplayCapabilities.unavailable();
            }
            public java.util.List<DisplayModePanel.WindowTarget> getAppWindows() {
                return java.util.List.of(first,second);
            }
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target) { return 1; }
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target,int layout) {
                throw new AssertionError("Synthetic rendering attempted a layout change");
            }
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target) {
                throw new AssertionError("Synthetic rendering attempted app launch");
            }
            public boolean isDpadNavigationEnabled() { return false; }
            public void onDpadNavigationRequested(boolean enabled) {}
            public void onDismissRequested(DisplayModePanel.DismissReason reason) {}
            public void onHaptic(int type) {}
            public void onDpadSelectArmed() {}
            public void onResultReady(String title,String detail) {}
        },new DisplayModePanel.ModeBackend() {
            public DisplayModePanel.ModeState read() {
                return new DisplayModePanel.ModeState(0,false,false,"1920x1080x60",false);
            }
            public void prepare(boolean reconnect) { throw new AssertionError("Platform preparation"); }
            public boolean write(DisplayModePanel.ModeState state) { throw new AssertionError("Platform write"); }
            public void transition(boolean reconnect) { throw new AssertionError("Platform transition"); }
        });
        NativePopupSurface old=surface;
        old.closeSurface();
        presentation.setContentView(new android.view.View(presentation.getContext()));
        surface=new NativePopupSurface(presentation.getContext(),new NativePopupSurface.Content() {
            public void draw(Canvas canvas,int w,int h) {
                panel.drawNativePointerPanel(canvas,w,h); frames.incrementAndGet();
            }
        },() -> errors++);
        panel.setNativePointerView(surface);
        presentation.setContentView(surface,new ViewGroup.LayoutParams(-1,-1));
        check(panel.show(),"Real panel did not show on its own drawing surface");
        check(panel.currentTargetDisplayInfo()[0]==23&&panel.currentActionDisplayId()==25,
                "Source focus and host geometry were coupled");
        check(selectedDisplay()==25,"Initial window selection used the auxiliary host");
    }

    private int selectedDisplay() {
        try {
            var selected=DisplayModePanel.class.getDeclaredMethod("selectedWindow");
            selected.setAccessible(true);
            DisplayModePanel.WindowTarget target=(DisplayModePanel.WindowTarget)selected.invoke(panel);
            return target==null?-1:target.displayId;
        } catch(ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private void testPreviousWindowPrompt() {
        DisplayModePanel renderer=new DisplayModePanel(getTargetContext(),null);
        AtomicInteger keep=new AtomicInteger(), close=new AtomicInteger(), redraws=new AtomicInteger();
        PreviousWindowPrompt prompt=new PreviousWindowPrompt(getTargetContext(),
                "Synthetic application with a long window name",getTargetContext().getPackageName(),
                keep::incrementAndGet,close::incrementAndGet,renderer);
        prompt.setRedraw(redraws::incrementAndGet);
        try {
            for(int[] size:new int[][]{{866,752},{1732,1504},{1080,1920},{1920,1080}}) {
                android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(size[0],size[1],
                        android.graphics.Bitmap.Config.ARGB_8888);
                try { prompt.drawPopup(new Canvas(bitmap),size[0],size[1]); }
                finally { bitmap.recycle(); }
                float scale=(float)promptField(prompt,"scale");
                float left=(float)promptField(prompt,"left"), top=(float)promptField(prompt,"top");
                android.graphics.RectF box=(android.graphics.RectF)promptField(prompt,"keepBox");
                float x=left+box.centerX()*scale,y=top+box.centerY()*scale;
                int before=keep.get(), repaint=redraws.get();
                sendPrompt(prompt,size,android.view.MotionEvent.ACTION_HOVER_MOVE,x,y);
                check(redraws.get()>repaint,"Prompt hover did not request the owned frame");
                sendPrompt(prompt,size,android.view.MotionEvent.ACTION_BUTTON_PRESS,x,y);
                sendPrompt(prompt,size,android.view.MotionEvent.ACTION_BUTTON_RELEASE,x,y);
                check(keep.get()==before+1&&close.get()==0,"Prompt keep click/mouse normalization failed");
                box=(android.graphics.RectF)promptField(prompt,"closeBox");
                x=left+box.centerX()*scale;y=top+box.centerY()*scale;
                sendPrompt(prompt,size,android.view.MotionEvent.ACTION_DOWN,x,y);
                prompt.cancelContact();
                sendPrompt(prompt,size,android.view.MotionEvent.ACTION_UP,x,y);
                check(close.get()==0,"Canceled prompt contact closed a window");
            }
            prompt.release();prompt.release();
            android.graphics.Bitmap icon=(android.graphics.Bitmap)promptField(prompt,"appIcon");
            check(icon!=null&&icon.isRecycled(),"Prompt kept its owned icon bitmap after removal");
            int before=redraws.get();prompt.invalidate();
            check(redraws.get()==before,"Released prompt retained the host callback");
        } finally { prompt.release();renderer.destroy(); }
    }

    private static Object promptField(PreviousWindowPrompt prompt,String name) {
        try {
            var field=PreviousWindowPrompt.class.getDeclaredField(name);field.setAccessible(true);
            return field.get(prompt);
        } catch(ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private static void sendPrompt(PreviousWindowPrompt prompt,int[] size,int action,float x,float y) {
        long now=SystemClock.uptimeMillis();
        android.view.MotionEvent event=android.view.MotionEvent.obtain(now,now,action,x,y,0);
        try { prompt.pointer(event,size[0],size[1]); }
        finally { event.recycle(); }
    }

    /** Synthetic stream/cache only: never starts logcat or reads/writes emulator settings. */
    private void testAutomaticModeCache() {
        AtomicInteger destroyed=new AtomicInteger();
        StartupChooserMonitor observer=new StartupChooserMonitor(
                new android.os.Handler(android.os.Looper.getMainLooper()),()->{});
        java.lang.Process fixture=new java.lang.Process() {
            public java.io.OutputStream getOutputStream(){return new java.io.ByteArrayOutputStream();}
            public java.io.InputStream getInputStream(){return new java.io.ByteArrayInputStream(new byte[0]);}
            public java.io.InputStream getErrorStream(){return new java.io.ByteArrayInputStream(new byte[0]);}
            public int waitFor(){return 0;}
            public int exitValue(){return 0;}
            public void destroy(){destroyed.incrementAndGet();}
        };
        try {
            check(observer.automaticLayout(42,0,1920,1080,2)==null
                    &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.NO_OBSERVER,
                    "Missing observer guessed a format");
            setObserverField(observer,"process",fixture);
            // No settings read here: without a Config the observer would also ask about the monitor's 3D support.
            setObserverField(observer,"lastSnapshotAttemptAt",SystemClock.elapsedRealtime());
            check(observer.automaticLayout(42,0,1920,1080,2)==null
                    &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION,
                    "Missing renderer record guessed a format");
            for(int category:new int[]{1,2}) for(int[] size:new int[][]{{1920,1080},{3840,1080},{3840,2160}}) {
                long now=SystemClock.elapsedRealtime(),epoch=System.currentTimeMillis();
                long boot=((RendererClockEpoch)observerField(observer,"rendererClock")).bootEpochMillis();
                InairFeedbackLayout evidence=new InairFeedbackLayout(boot);
                long configuredAt=epoch-1000;
                String record=(configuredAt/1000)+"."+String.format(java.util.Locale.ROOT,"%03d",configuredAt%1000)
                        +" 42 43 I Unity : Config params : ScreenWidth="+size[0]+",ScreenHeight="+size[1]
                        +",display_type="+category+",Is3dMode=True,";
                check(evidence.accept(record,epoch),"Synthetic renderer evidence rejected");
                setObserverField(observer,"rendererLayout",evidence);
                setObserverField(observer,"snapshotPhase",2);
                setObserverField(observer,"snapshot3d",1);
                setObserverField(observer,"snapshotVendorCategory",category);
                setObserverField(observer,"snapshotAt",now);
                setObserverField(observer,"lastSnapshotAttemptAt",now);
                PhysicalFeedbackPlacement.Layout expected=size[0]==1920?PhysicalFeedbackPlacement.Layout.HALF_SBS
                        :size[1]==1080?PhysicalFeedbackPlacement.Layout.FULL_SBS
                        :category==2?PhysicalFeedbackPlacement.Layout.HALF_SBS:null;
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==expected,
                        "Automatic monitor did not use supported packing or fallback");
                check(observer.automaticLayout(42,now-2000,size[0],size[1],3)==expected,
                        "Wireless transport was compared with INAIR vendor category");
                check(observer.automaticStatus()==(expected==null
                                ?StartupChooserMonitor.AutomaticStatus.UNSUPPORTED_STEREO_GEOMETRY
                                :StartupChooserMonitor.AutomaticStatus.READY),
                        "Unsupported stereo must remain distinct from conflicting evidence");
                for(String key:new String[]{"mode_dpad","release_DPAD_1"})
                    check(GestureNoticePolicy.eligible(key,observer.automaticStatus().name(),800,1600)==(expected==null),
                            "Verified unsupported stereo must reach native fallback without authorizing rich packing");
                check(observer.automaticLayout(43,now-2000,size[0],size[1],2)==null
                                &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.CONFIGURATION_MISMATCH
                                &&!GestureNoticePolicy.eligible("mode_dpad",observer.automaticStatus().name(),800,1600),
                        "Renderer mismatch must not inherit the unsupported-format fallback");
                check(observer.automaticLayout(42,now-2000,size[0]+1,size[1],2)==null
                                &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.CONFIGURATION_MISMATCH,
                        "Geometry disagreement must not become unsupported-format fallback");
                setObserverField(observer,"snapshotVendorCategory",-1);
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==null
                        &&observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.CATEGORY_UNKNOWN,
                        "Unknown vendor category authorized a physical notice");
                setObserverField(observer,"snapshotVendorCategory",3-category);
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==null,
                        "Changed category authorized an old renderer record");
                check(observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.CONFIGURATION_MISMATCH
                                &&!GestureNoticePolicy.eligible("mode_dpad",observer.automaticStatus().name(),800,1600),
                        "Changed category must not admit fallback");
                setObserverField(observer,"snapshotVendorCategory",category);
                observer.invalidateStartup();
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==expected,
                        "App/startup loss discarded independent renderer evidence");
                setObserverField(observer,"snapshotPhase",0);
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==null,
                        "Unresolved startup choice used a saved stereo mode");
                check(observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.PHASE_UNCONFIRMED,
                        "Unconfirmed startup phase was misdiagnosed");
                setObserverField(observer,"snapshotPhase",2);
                setObserverField(observer,"snapshotAt",now-2001);
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==null,"Expired cache authorized layout");
                check(observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.SNAPSHOT_STALE,
                        "Expired snapshot was misdiagnosed");
                check(!GestureNoticePolicy.eligible("mode_dpad",observer.automaticStatus().name(),800,1600),
                        "Stale snapshot must not reuse previous unsupported-format reason");
                setObserverField(observer,"snapshotAt",now);
                setObserverField(observer,"snapshot3d",0);
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==null,"Disagreeing preference authorized layout");
                check(observer.automaticStatus()==StartupChooserMonitor.AutomaticStatus.CONFIGURATION_MISMATCH
                                &&!GestureNoticePolicy.eligible("mode_dpad",observer.automaticStatus().name(),800,1600),
                        "Disagreeing 2D/3D preference must not admit fallback");
                observer.invalidate();
                check(observer.automaticLayout(42,now-2000,size[0],size[1],2)==null,"Full observer invalidation retained mode");
                check(!(boolean)observerField(observer,"snapshotInFlight"),"Synthetic test launched a native query");
                check((int)observerField(observer,"snapshotVendorCategory")==-1,
                        "Full observer invalidation retained vendor category evidence");
            }
        } finally { observer.stop(); observer.stop(); }
        check(destroyed.get()==1,"Observer did not clean its single owned process exactly once");
    }
    private static Object observerField(StartupChooserMonitor observer,String name) {
        try {var field=StartupChooserMonitor.class.getDeclaredField(name);field.setAccessible(true);return field.get(observer);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static void setObserverField(StartupChooserMonitor observer,String name,Object value) {
        try {var field=StartupChooserMonitor.class.getDeclaredField(name);field.setAccessible(true);field.set(observer,value);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }

    private void testActionValidation() {
        AtomicInteger validated=new AtomicInteger(), forwarded=new AtomicInteger(), canceled=new AtomicInteger();
        boolean[] owned={true}, allowed={false};
        NativePopupSurface.Content guarded=NativePopupHost.guardContent(new NativePopupSurface.Content() {
            public void draw(Canvas canvas,int width,int height) {}
            public boolean pointer(android.view.MotionEvent event) {forwarded.incrementAndGet();return true;}
            public void cancelContact() {canceled.incrementAndGet();}
        },()->owned[0],()->{validated.incrementAndGet();return allowed[0];});
        for(int action:new int[]{android.view.MotionEvent.ACTION_HOVER_MOVE,android.view.MotionEvent.ACTION_MOVE})
            guardedEvent(guarded,action);
        check(validated.get()==0&&forwarded.get()==2,"Hover/move performed task validation");
        int[] contacts={android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_BUTTON_PRESS,android.view.MotionEvent.ACTION_BUTTON_RELEASE};
        for(int action:contacts)guardedEvent(guarded,action);
        check(validated.get()==4&&forwarded.get()==2,"Invalid contact reached popup action");
        allowed[0]=true;for(int action:contacts)guardedEvent(guarded,action);
        check(validated.get()==8&&forwarded.get()==6,"Valid contact was rejected");
        owned[0]=false;guardedEvent(guarded,android.view.MotionEvent.ACTION_HOVER_MOVE);
        guardedEvent(guarded,android.view.MotionEvent.ACTION_UP);
        check(validated.get()==8&&forwarded.get()==6,"Old session dispatched input or queried a new lease");
        guarded.cancelContact();check(canceled.get()==1,"Owned cancellation was not forwarded");
    }
    private void testNavigationBarActionValidation() {
        var host=new NativePopupSession.Surface(23,"vitual_display_system_window",5,1732,1504,1);
        var output=new NativePopupSession.Surface(24,"synthetic-output",2,3840,2160,2);
        var source=new NativePopupSession.Surface(25,"vitual_display_main",5,810,2160,2);
        Object token=new Object();
        var identity=new NativePopupTask.Identity(token,25,40,"synthetic-app",new int[]{41});
        var session=new NativePopupSession(new NativePopupSession.Snapshot(host,output,source,25,true,true,true),identity);
        var snapshot=new NativePopupSession.Snapshot(host,output,source,27,true,true,false);
        var bar=new NativePopupSession.OverlayFocus(new NativePopupSession.Surface(
                27,"vitual_display_navigation_bar",5,1080,186,1),true);
        NativePopupTask.Observation[] task={new NativePopupTask.Observation(identity,NativePopupTask.ReadStatus.READY)};
        AtomicInteger validated=new AtomicInteger(),forwarded=new AtomicInteger();
        NativePopupSurface.Content guarded=NativePopupHost.guardContent(new NativePopupSurface.Content() {
            public void draw(Canvas canvas,int width,int height) {}
            public boolean pointer(android.view.MotionEvent event) {
                check(session.actionDisplay(snapshot,task[0],bar)==25,"Bar action targeted another app");
                forwarded.incrementAndGet();return true;
            }
        },()->!session.isClosed(),()->{
            validated.incrementAndGet();return session.stopReason(snapshot,task[0],bar)==NativePopupSession.StopReason.NONE;
        });
        for(int action:new int[]{android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_BUTTON_PRESS,android.view.MotionEvent.ACTION_BUTTON_RELEASE})
            guardedEvent(guarded,action);
        check(validated.get()==4&&forwarded.get()==4,"Verified bar contacts not forwarded");
        task[0]=new NativePopupTask.Observation(new NativePopupTask.Identity(token,25,40,"changed-app",new int[]{41}),
                NativePopupTask.ReadStatus.READY);
        guardedEvent(guarded,android.view.MotionEvent.ACTION_UP);
        check(validated.get()==5&&forwarded.get()==4,"Task changed after press but release executed");
        task[0]=new NativePopupTask.Observation(null,NativePopupTask.ReadStatus.API_UNAVAILABLE);
        guardedEvent(guarded,android.view.MotionEvent.ACTION_BUTTON_RELEASE);
        check(validated.get()==6&&forwarded.get()==4,"Unavailable task granted a bar action");
        session.close();guardedEvent(guarded,android.view.MotionEvent.ACTION_DOWN);
        check(validated.get()==6&&forwarded.get()==4,"Closed bar session continued dispatching");
    }

    private static void guardedEvent(NativePopupSurface.Content guarded,int action) {
        long now=SystemClock.uptimeMillis();
        android.view.MotionEvent event=android.view.MotionEvent.obtain(now,now,action,10,10,0);
        try {check(guarded.pointer(event),"Modal contact was not consumed");}
        finally {event.recycle();}
    }

    private void cleanup() {
        if(reader!=null)reader.setOnImageAvailableListener(null,null);
        if(surface!=null)surface.closeSurface();surface=null;
        if(presentation!=null)presentation.dismiss();presentation=null;
        if(display!=null)display.release();display=null;
        if(reader!=null)reader.close();reader=null;
        if(rejected!=null)rejected.destroy();rejected=null;
        if(panel!=null)panel.destroy();panel=null;
    }
    private static void check(boolean value,String message) {
        if(!value)throw new AssertionError(message);
    }
}
