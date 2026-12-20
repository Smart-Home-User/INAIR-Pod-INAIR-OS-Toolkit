package app.inairos.toolkit;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;

/** Pixel-only privileged view; text is pre-rendered in the regular app process. */
final class PodWidgetDeckWindowView extends View {
    interface Host {
        default boolean isStandaloneSketchAllowed() { return false; }
        void onExit();
        void onMediaAction(String token,int action);
        default void onMediaSeek(String token,String identity,int fraction) {}
        void onVolume(int direction);
        void onWidgetAction(int action);
        /**
         * A tap on the Cancel place of the Android Widget or Wallpaper page, with the setup request that page showed when
         * the finger went down (0: no wait shown). A host without it gets the plain action, as before.
         */
        default void onSetupCancel(int page, long shownToken) {
            onWidgetAction(page == WidgetPages.WALLPAPER ? PodWallpaperLayout.ACTION_CANCEL_SETUP
                    : AndroidWidgetControls.SETUP_CANCEL);
        }
        /** The camera page's pinch zoom changed; {@code settled} once the fingers are up. */
        default void onCameraZoom(CameraZoom.View view, boolean settled) {}
        /** The Android Widget page's grab bars asked for this size (finger lifted). */
        default void onAndroidWidgetResize(int width, int height) {}
        default void onAccessAction(long revision,int action) {}
        default void onPodSettingsAction(int action,int value) {}
        /** The Wallpaper page's zoom and position after a pinch, drag or double-tap (to save). */
        default void onWallpaperFraming(float zoom,float panX,float panY) {}
        default void onTimeAdjust(int action,int mode,int selectedField) {}
        default void onBluetoothTouch(long pageEpoch,long hostEpoch,long revision,PodBluetoothTouchFrame frame) {}
        default void onBluetoothControl(long pageEpoch,long hostEpoch,long revision,int action) {}
        default boolean onWidgetOrderChanged(int[] expected, int[] ordered) { return false; }
        default boolean onWidgetOrderReset(int[] expected){return false;}
        default boolean onWidgetNavigationRequest(String expected,int action,int page,int[] ordered){return false;}
        void onHaptic();
        void onPageChanged();
        void onVisualChanged();
        void onSketchSettingsChanged(int brushSize, int eraserSize,
                int brushColor, int backgroundColor, int lastMenu,
                boolean eraserSelected);
    }

    private static final int SHEET_PAGE_COUNT = WidgetPages.COUNT;
    private long bluetoothPageEpoch,bluetoothHostEpoch,bluetoothRevision;
    private boolean bluetoothActive,bluetoothPadEnabled,bluetoothPickerOpen,bluetoothSettingsTouchMode;
    private int bluetoothRowCount,bluetoothPhysicalCount;
    private boolean bluetoothClaimed,bluetoothQuarantined,rawBluetoothConsumed;
    private long bluetoothContactPage,bluetoothContactHost,bluetoothContactRevision;
    private int bluetoothGeneration;
    private long bluetoothSequence,bluetoothEventTime,bluetoothContactStartSequence;
    private long bluetoothLocalSequence;
    private int bluetoothControlAction;
    private long bluetoothControlPage,bluetoothControlHost,bluetoothControlRevision;

    void configurePodBluetooth(long pageEpoch,long hostEpoch,long revision,boolean active,
            boolean padEnabled,boolean pickerOpen,int rowCount) {
        configurePodBluetooth(pageEpoch,hostEpoch,revision,active,padEnabled,pickerOpen,rowCount,false);
    }

    void configurePodBluetooth(long pageEpoch,long hostEpoch,long revision,boolean active,
            boolean padEnabled,boolean pickerOpen,int rowCount,boolean settingsTouchMode) {
        if(bluetoothSettingsTouchMode!=settingsTouchMode)cancelRemoteControlInput();
        boolean changed=bluetoothPageEpoch!=pageEpoch||bluetoothHostEpoch!=hostEpoch
                ||bluetoothActive!=active||bluetoothPadEnabled!=padEnabled||bluetoothPickerOpen!=pickerOpen
                ||bluetoothSettingsTouchMode!=settingsTouchMode;
        if(changed){cancelPodBluetoothInput();cancelRemoteControlInput();navigationContact.cancel();}
        // A delivered long press keeps the rest of its touch consumed (-1) through the menu redraw.
        if(changed||bluetoothRevision!=revision||bluetoothRowCount!=rowCount)
            bluetoothControlAction=bluetoothControlAction==-1&&!changed?-1:0;
        bluetoothPageEpoch=pageEpoch;bluetoothHostEpoch=hostEpoch;bluetoothRevision=revision;
        bluetoothActive=active;bluetoothPadEnabled=padEnabled;bluetoothPickerOpen=pickerOpen;bluetoothRowCount=rowCount;
        bluetoothSettingsTouchMode=settingsTouchMode;
    }

    /** Raw input calls this before the legacy pointer and completed-gesture routes. */
    boolean handleBluetoothFrame(int generation,long sequence,long eventTime,boolean valid,
            int[] ids,float[] xs,float[] ys) {
        int previous=bluetoothPhysicalCount;
        bluetoothPhysicalCount=ids==null?0:ids.length;
        if(getPage()!=WidgetPages.BLUETOOTH_MOUSE&&!bluetoothClaimed&&!bluetoothQuarantined)return false;
        PodBluetoothTouchFrame frame=PodBluetoothTouchFrame.copy(generation,sequence,eventTime,valid,false,ids,xs,ys);
        boolean eligible=bluetoothActive&&(bluetoothSettingsTouchMode||bluetoothPadEnabled&&!bluetoothPickerOpen)
                &&getPage()==WidgetPages.BLUETOOTH_MOUSE;
        if(bluetoothQuarantined) {
            if(bluetoothPhysicalCount==0){
                bluetoothQuarantined=false;
                if(frame!=null&&frame.fresh(SystemClock.uptimeMillis())){
                    // A host/page change cancelled the old contact, but this real lift also readies the current epoch.
                    if(eligible)host.onBluetoothTouch(bluetoothPageEpoch,bluetoothHostEpoch,bluetoothRevision,frame);
                    else host.onBluetoothTouch(bluetoothContactPage,bluetoothContactHost,bluetoothContactRevision,frame);
                }
            }
            return true;
        }
        if(frame==null||!frame.fresh(SystemClock.uptimeMillis())){
            boolean consumed=bluetoothClaimed||getPage()==WidgetPages.BLUETOOTH_MOUSE;
            cancelPodBluetoothInput();
            if(consumed){rawBluetoothConsumed=true;bluetoothQuarantined=bluetoothPhysicalCount>0;}
            return consumed;
        }
        if(!eligible){boolean consumed=bluetoothClaimed;if(consumed)cancelPodBluetoothInput();return consumed;}
        if(!bluetoothClaimed&&ids.length==0){
            // Readiness observes original fresh all-up samples without taking a control/navigation release.
            host.onBluetoothTouch(bluetoothPageEpoch,bluetoothHostEpoch,bluetoothRevision,frame);
            return false;
        }
        if(bluetoothClaimed&&(generation!=bluetoothGeneration||sequence<=bluetoothSequence
                    ||eventTime<bluetoothEventTime)) {
            boolean consumed=bluetoothClaimed;
            cancelPodBluetoothInput();return consumed;
        }
        boolean startsInPad=ids.length>0;
        if(previous==0)for(int i=0;i<ids.length;i++)startsInPad&=bluetoothSettingsTouchMode||BluetoothMouseLayout.padHit(xs[i],ys[i]);
        if(!bluetoothClaimed&&previous==0&&startsInPad) {
            bluetoothClaimed=true;rawBluetoothConsumed=true;bluetoothControlAction=0;
            bluetoothContactStartSequence=sequence;
            bluetoothContactPage=bluetoothPageEpoch;bluetoothContactHost=bluetoothHostEpoch;
            bluetoothContactRevision=bluetoothRevision;
        }
        if(!bluetoothClaimed)return false;
        bluetoothGeneration=generation;bluetoothSequence=sequence;bluetoothEventTime=eventTime;
        host.onBluetoothTouch(bluetoothContactPage,bluetoothContactHost,bluetoothContactRevision,frame);
        if(ids.length==0)bluetoothClaimed=false;
        return true;
    }

    void cancelPodBluetoothInput() {
        bluetoothControlAction=0;
        if(!bluetoothClaimed)return;
        bluetoothClaimed=false;bluetoothQuarantined=bluetoothPhysicalCount>0;rawBluetoothConsumed=true;
        host.onBluetoothTouch(bluetoothContactPage,bluetoothContactHost,bluetoothContactRevision,
                PodBluetoothTouchFrame.cancel(bluetoothGeneration,bluetoothSequence,SystemClock.uptimeMillis()));
    }

    void cancelPodBluetoothInput(long page,long host,int generation,long sequence) {
        if(bluetoothClaimed&&bluetoothContactPage==page&&bluetoothContactHost==host
                &&bluetoothGeneration==generation&&sequence>=bluetoothContactStartSequence)cancelPodBluetoothInput();
    }

    /** DEBUG trace of a Bluetooth page tap the helper does not deliver ("Use trackpad" did nothing). */
    private static void bluetoothTapTrace(String outcome,int target){
        if(BuildConfig.DIAGNOSTICS)android.util.Log.i("INAIRBtTap","pod "+outcome+" action="+target);
    }
    /** Holding a device row opens its menu (ROW_MENU_BASE + row), once, while still held. */
    private final Runnable bluetoothLongPress=this::bluetoothLongPress;
    private void bluetoothLongPress(){
        int target=bluetoothControlAction;
        if(!BluetoothMouseLayout.holdableRow(target,bluetoothRowCount))return;
        if(!bluetoothActive||!bluetoothPickerOpen||bluetoothSettingsTouchMode||getPage()!=WidgetPages.BLUETOOTH_MOUSE
                ||bluetoothControlPage!=bluetoothPageEpoch||bluetoothControlHost!=bluetoothHostEpoch
                ||bluetoothControlRevision!=bluetoothRevision){bluetoothControlAction=0;return;}
        bluetoothControlAction=-1; // The rest of this touch is consumed; its release is not a tap.
        int menu=target-BluetoothMouseLayout.ROW_BASE+BluetoothMouseLayout.ROW_MENU_BASE;
        bluetoothTapTrace("delivered long-press revision="+bluetoothControlRevision,menu);
        host.onHaptic();
        host.onBluetoothControl(bluetoothControlPage,bluetoothControlHost,bluetoothControlRevision,menu);
    }
    private boolean bluetoothControlPointer(int action,float x,float y) {
        if(bluetoothActive&&bluetoothSettingsTouchMode&&getPage()==WidgetPages.BLUETOOTH_MOUSE){
            if(action==MotionEvent.ACTION_DOWN)bluetoothTapTrace("settings-touch-mode",0);
            bluetoothControlAction=0;rawBluetoothConsumed=true;return true;
        }
        if(action==MotionEvent.ACTION_DOWN) {
            bluetoothControlAction=0;
            if(!bluetoothActive&&getPage()==WidgetPages.BLUETOOTH_MOUSE)bluetoothTapTrace("page-inactive",0);
            if(!bluetoothActive||getPage()!=WidgetPages.BLUETOOTH_MOUSE)return false;
            int target=BluetoothMouseLayout.actionAt(connectedBluetoothPad(),bluetoothPickerOpen,bluetoothRowCount,x,y);
            if(target==0&&!connectedBluetoothPad())bluetoothTapTrace("no-control picker="+bluetoothPickerOpen,0);
            if(target==0)return false;
            bluetoothControlAction=target;bluetoothControlPage=bluetoothPageEpoch;
            bluetoothControlHost=bluetoothHostEpoch;bluetoothControlRevision=bluetoothRevision;
            main.removeCallbacks(bluetoothLongPress);
            if(bluetoothPickerOpen&&BluetoothMouseLayout.holdableRow(target,bluetoothRowCount))
                main.postDelayed(bluetoothLongPress,BluetoothMouseLayout.LONG_PRESS_MS);
            rawBluetoothConsumed=true;return true;
        }
        if(bluetoothControlAction==-1){
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)bluetoothControlAction=0;
            return true;
        }
        if(bluetoothControlAction==0)return false;
        int target=bluetoothControlAction;
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                ||action==MotionEvent.ACTION_POINTER_UP){bluetoothControlAction=0;return true;}
        boolean current=bluetoothActive&&getPage()==WidgetPages.BLUETOOTH_MOUSE
                &&bluetoothControlPage==bluetoothPageEpoch&&bluetoothControlHost==bluetoothHostEpoch
                &&bluetoothControlRevision==bluetoothRevision
                &&BluetoothMouseLayout.actionAt(connectedBluetoothPad(),bluetoothPickerOpen,bluetoothRowCount,x,y)==target;
        if(!current){
            bluetoothTapTrace("stale active="+bluetoothActive+" page="+(bluetoothControlPage==bluetoothPageEpoch)
                    +" host="+(bluetoothControlHost==bluetoothHostEpoch)+" revision="+(bluetoothControlRevision==bluetoothRevision)
                    +" pad="+connectedBluetoothPad(),target);
            bluetoothControlAction=0;return true;
        }
        if(action==MotionEvent.ACTION_UP){
            bluetoothControlAction=0;
            bluetoothTapTrace("delivered revision="+bluetoothControlRevision,target);
            host.onBluetoothControl(bluetoothControlPage,bluetoothControlHost,bluetoothControlRevision,target);
        }
        return true;
    }
    private static final int PAGE_SKETCHPAD = 5;
    private static final float SWIPE_THRESHOLD = 52f;
    private static final long MEDIA_HOLD_MS = 600L;
    private static final long MEDIA_SEEK_REPEAT_MS = 280L;
    private static final long MEDIA_TRACK_REPEAT_MS = 780L;
    static final int ACTION_TIME_TIMER = 1;
    static final int ACTION_TIME_STOPWATCH = 2;
    static final int ACTION_TIME_CLOCK = 3;
    static final int ACTION_TIME_TOGGLE = 4;
    static final int ACTION_TIME_RESET = 5;
    static final int ACTION_TIME_MINUS = 6;
    static final int ACTION_TIME_PLUS = 7;
    static final int ACTION_SENSOR_OPEN_COMPASS = 8;
    static final int ACTION_SENSOR_CALIBRATE = 9;
    static final int ACTION_TIMER_SELECT_HOURS = 10;
    static final int ACTION_TIMER_SELECT_MINUTES = 11;
    static final int ACTION_TIMER_SELECT_SECONDS = 12;
    static final int ACTION_SENSOR_OPEN_LEVEL = 13;
    static final int ACTION_SENSOR_OPEN_SOUND = 14;
    static final int ACTION_SENSOR_OPEN_MAGNET = 15;
    static final int ACTION_SENSOR_BACK = 16;
    static final int ACTION_SOUND_RESET = 17;
    static final int ACTION_SOUND_FIX_PERMISSION = 18;
    static final int ACTION_SENSOR_SELECT_COMPASS = 19;
    static final int ACTION_SENSOR_SELECT_LEVEL = 20;
    static final int ACTION_SENSOR_SELECT_SOUND = 21;
    static final int ACTION_SENSOR_SELECT_MAGNET = 22;
    static final int ACTION_MAGNET_BASELINE = 23;
    static final int ACTION_METER_PAUSE_TOGGLE = 24;
    static final int ACTION_COMPASS_GUIDE = 25;
    // Compass north dropdown (open, choose magnetic, choose true, close without choosing).
    static final int ACTION_COMPASS_NORTH_MENU = 46, ACTION_COMPASS_MAGNETIC = 47, ACTION_COMPASS_TRUE = 48,
            ACTION_COMPASS_NORTH_CLOSE = 49;
    static final int ACTION_ANDROID_WIDGET_HELP = 26;
    /** The Sound Meter's right button switches A / C / Z weighting. */
    static final int ACTION_SOUND_WEIGHTING = 45;
    // Android Widget page screens and actions: AndroidWidgetControls (Menu, value, handles, remove).
    private int androidEditMode;
    private PodWifiStatus.Snapshot clockWifiStatus=new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,-1);
    void setWifiStatus(PodWifiStatus.Snapshot status){
        if(status==null||status.equals(clockWifiStatus))return;
        clockWifiStatus=status;invalidate();
    }
    private boolean clockWifiPanel;
    private int[] wifiShape;
    private int[] wifiDownShape;
    void setWifiBrowser(int[] shape,Bitmap image) {
        if(shape!=null)cancelClockShortcutPress();
        wifiShape=shape==null?null:shape.clone();clockWifiPanel=wifiShape!=null;
        setPageImage(image);
    }
    private void releaseFeedbackFrame() {
        if (feedbackCanvas != null) feedbackCanvas.setBitmap(null);
        feedbackCanvas = null;
        if (clockFeedbackFrame != null && !clockFeedbackFrame.isRecycled()) clockFeedbackFrame.recycle();
        clockFeedbackFrame = null;
    }

    /** Borrowed physical-layer frame. The caller must not recycle it. */
    Bitmap borrowPhysicalFrame(Bitmap pageOverride) {
        if(getPage()==WidgetPages.POD_SETTINGS||getPage()==WidgetPages.WIDGET_SETUP)return renderPodSettingsFrame(pageOverride);
        if(getPage()==WidgetPages.WALLPAPER)return renderWallpaperFrame(pageOverride);
        if(getPage()==WidgetPages.CONTROLS&&pageOverride!=null&&!pageOverride.isRecycled())return renderAccessFrame(pageOverride);
        if (getPage() == WidgetPages.SHORTCUTS) return renderShortcutFrame(pageOverride);
        if (getPage() == PAGE_SKETCHPAD) return renderSketchpadFrame();
        if (getPage() == 0 && clockWifiPanel && pageImage != null && !pageImage.isRecycled()) {
            return pageImage;
        }
        int page=getPage();
        int highlighted=clockShortcutPress.highlighted(SystemClock.uptimeMillis());
        int mediaHighlight=mediaControlPress.highlighted(SystemClock.uptimeMillis());
        boolean volumeFeedback=page==2 && volumeDrag.previewPercent()>=0;
        boolean mediaFeedback=page==1&&!mediaPickerOpen&&(mediaHighlight!=0||mediaSeek.active);
        boolean timeFeedback=page==7&&(timeToolPress.highlighted()!=0||timeToolRepeat.highlighted()!=0);
        int utilityHighlight=utilityHighlighted();
        boolean androidHandles=androidHandlesShown();
        boolean cameraLabel=page==WidgetPages.CAMERA&&cameraZoomLabelShowing();
        if(page==0&&!clockWifiPanel&&highlighted!=0 || volumeFeedback || mediaFeedback || timeFeedback || accuracyFeedback() || utilityHighlight!=0 || androidHandles || cameraLabel) {
            Bitmap base=pageOverride!=null&&!pageOverride.isRecycled()?pageOverride:sheet;
            if(base!=null&&!base.isRecycled()) {
                if (clockFeedbackFrame == null || clockFeedbackFrame.isRecycled()) {
                    releaseFeedbackFrame();
                    clockFeedbackFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
                    feedbackCanvas = new Canvas(clockFeedbackFrame);
                }
                Canvas canvas = feedbackCanvas;
                int save = canvas.save();
                try {
                    canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
                    paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.FILL);
                    int pageHeight=base==sheet?base.getHeight()/SHEET_PAGE_COUNT:base.getHeight();
                    int top=base==sheet?page*pageHeight:0;
                    feedbackSource.set(0, top, base.getWidth(), top + pageHeight);
                    canvas.drawBitmap(base, feedbackSource, feedbackDestination, paint);
                    if(volumeFeedback){
                        if(volumeBackdrop==null)volumeBackdrop=PodWidgetBackground.shader();
                        PodVolumeArcArtwork.drawPreview(getContext(),canvas,paint,volumeBackdrop,
                                volumeDrag.previewPercent(),volumeState.muted(),volumeDrag.active);
                    }
                    else if(androidHandles)drawAndroidHandles(canvas);
                    else if(cameraLabel)drawCameraZoom(canvas,0,0,416);
                    else if (accuracyFeedback()) {
                        SafeBitmapText font = SafeBitmapText.get(getContext());
                        if (accuracy.open()) {
                            // Replace the launcher, preserving the live status, close and navigation rows.
                            int body = canvas.save();
                            canvas.clipRect(0, 64, 416, 371);
                            paint.setShader(frameBackdrop());
                            canvas.drawCircle(208f, 208f, 208f, paint);
                            paint.setShader(null);
                            canvas.restoreToCount(body);
                            UtilityAccuracyArtwork.page(canvas, paint, font);
                        } else {
                            UtilityAccuracyArtwork.link(canvas, paint, font, true);
                        }
                    }
                    else if(utilityHighlight!=0)UtilityIconFeedback.apply(clockFeedbackFrame,utilityHighlight);
                    else if(timeFeedback)drawTimeToolFeedback(canvas);
                    else if(mediaFeedback) {
                        if(mediaHighlight!=0)MediaWidgetArtwork.pressed(canvas,MediaWidgetLayout.actions(mediaTimeline),mediaHighlight);
                        if(mediaSeek.active)MediaSeek.draw(getContext(),canvas,mediaTimeline,mediaSeek);
                    } else ClockShortcutArtwork.drawIcon(canvas,paint,highlighted,true,clockWifiStatus);
                } finally {
                    canvas.restoreToCount(save);
                }
                return clockFeedbackFrame;
            }
        }
        return pageOverride != null && !pageOverride.isRecycled() ? pageOverride : null;
    }
    void setPodSettingsState(PodSettingsState state) {
        podSettingsState=(state==null?PodSettingsState.initial():state).withClose(closeMode);
        podSettingsPress.updateAvailability(podSettingsState.brightnessAvailable(),podSettingsState.brightnessResetAvailable());
        if(getPage()==WidgetPages.POD_SETTINGS||getPage()==WidgetPages.WIDGET_SETUP){invalidate();host.onVisualChanged();}
    }

    private void releaseSettingsFrame() {
        if (settingsCanvas != null) settingsCanvas.setBitmap(null);
        settingsCanvas = null;
        settingsClip = null;
        settingsBackdrop = null;
        if (podSettingsFrame != null && !podSettingsFrame.isRecycled()) podSettingsFrame.recycle();
        podSettingsFrame = null;
    }

    private Bitmap renderPodSettingsFrame(Bitmap override) {
        Bitmap base = override != null && !override.isRecycled() ? override
                : pageImage != null && !pageImage.isRecycled() ? pageImage : sheet;
        if (base == null || base.isRecycled()) return null;
        if (podSettingsFrame == null || podSettingsFrame.isRecycled()) {
            releaseSettingsFrame();
            podSettingsFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            settingsCanvas = new Canvas(podSettingsFrame);
            settingsClip = new Path();
            settingsClip.addCircle(208f, 208f, 208f, Path.Direction.CW);
            settingsBackdrop = PodWidgetBackground.shader();
        }
        Canvas canvas = settingsCanvas;
        int saved = canvas.save();
        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            int pageHeight = base == sheet ? base.getHeight() / SHEET_PAGE_COUNT : base.getHeight();
            boolean setup = getPage() == WidgetPages.WIDGET_SETUP;
            int top = base == sheet ? (setup ? WidgetPages.WIDGET_SETUP : WidgetPages.POD_SETTINGS) * pageHeight : 0;
            paint.setShader(null);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
            feedbackSource.set(0, top, base.getWidth(), top + pageHeight);
            canvas.drawBitmap(base, feedbackSource, feedbackDestination, paint);
            canvas.clipPath(settingsClip);
            boolean capture = setup && podSettingsPress.captureOpen();
            SafeBitmapText text = SafeBitmapText.get(getContext());
            if (capture) {
                // Replace the setup title and first caption on the same page.
                paint.setShader(settingsBackdrop);
                canvas.drawRect(105, WidgetPages.TITLE_BASELINE - WidgetPages.TITLE_SIZE - 4,
                        311, WidgetPages.TITLE_BASELINE + 5, paint);
                canvas.drawRect(0, WidgetPages.TITLE_BASELINE + 5, 416, 90, paint);
                paint.setShader(null);
                text.draw(canvas, paint, PodWidgetSetupLayout.CAPTURE_TITLE, 208f, WidgetPages.TITLE_BASELINE,
                        PodWidgetSetupArtwork.captureTitleSize(text), PodUi.TEXT, Paint.Align.CENTER, true);
            }
            canvas.clipRect(0, 90, 416, 372);
            paint.setShader(settingsBackdrop);
            canvas.drawRect(0, 90, 416, 372, paint);
            paint.setShader(null);
            int highlighted = podSettingsPress.highlighted();
            if (capture) {
                PodWidgetSetupArtwork.drawCapture(canvas, paint, text, podSettingsState, highlighted);
            } else if (setup) {
                PodWidgetSetupArtwork.draw(canvas, paint, text, podSettingsState, highlighted);
            } else {
                int preview = podSettingsPress.displayPercent(podSettingsState.brightnessPercent);
                PodSettingsState shown = preview < 0 ? podSettingsState : podSettingsState.withBrightness(
                        podSettingsState.brightnessStatus, preview, podSettingsState.busy);
                PodSettingsArtwork.draw(canvas, paint, text, shown, highlighted);
            }
            return podSettingsFrame;
        } finally {
            paint.setShader(null);
            canvas.restoreToCount(saved);
        }
    }

    // Each Canvas belongs to exactly one existing 416px buffer. Keep their transforms independent.
    private static final class FrameTools {
        final Canvas canvas;
        final Rect crop = new Rect();

        FrameTools(Bitmap frame) {
            canvas = new Canvas(frame);
        }

        void detach() {
            canvas.setBitmap(null);
        }
    }

    private FrameTools accessTools, flipTools, maskTools, wallpaperTools, shortcutTools;
    private Path maskCircle;
    private android.graphics.Shader frameBackdrop;

    private android.graphics.Shader frameBackdrop() {
        if (frameBackdrop == null) frameBackdrop = PodWidgetBackground.shader();
        return frameBackdrop;
    }

    /** Status comes from the already-refreshed sheet, never from action revisions. */
    private Bitmap renderAccessFrame(Bitmap panel){
        if(panel==null||panel.isRecycled())return null;
        if (accessStatusFrame == null || accessStatusFrame.isRecycled()) {
            if (accessTools != null) accessTools.detach();
            accessStatusFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            accessTools = new FrameTools(accessStatusFrame);
        }
        Canvas canvas = accessTools.canvas;
        int checkpoint = canvas.save();
        try {
            canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
            paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
            canvas.drawBitmap(panel,null,feedbackDestination,paint);
            if(sheet!=null&&!sheet.isRecycled()&&sheet.getHeight()>=SHEET_PAGE_COUNT){
                Rect header=PodStatusArtwork.HEADER;int pageHeight=sheet.getHeight()/SHEET_PAGE_COUNT,top=WidgetPages.CONTROLS*pageHeight;
                Rect from = accessTools.crop;
                from.set(Math.round(header.left*sheet.getWidth()/416f),top+Math.round(header.top*pageHeight/416f),
                        Math.round(header.right*sheet.getWidth()/416f),top+Math.round(header.bottom*pageHeight/416f));
                canvas.drawBitmap(sheet,from,header,paint);
            }
            return accessStatusFrame;
        } finally {
            paint.setShader(null);
            canvas.restoreToCount(checkpoint);
        }
    }
    static final int MODE_COMPASS_GUIDE = 9;

    /** Sound Meter's Meter Settings page (the microphone keeps running there). */
    static final int MODE_SOUND_SETTINGS = SoundMeterLayout.MODE_SETTINGS;

    /** Magnetometer Settings (the magnetometer keeps running there). */
    static final int MODE_MAGNET_SETTINGS = MagnetLayout.MODE_SETTINGS;

    static boolean isLiveUtility(int mode) {
        return (mode >= 1 && mode <= 4) || mode == MODE_COMPASS_GUIDE || mode == MODE_SOUND_SETTINGS
                || mode == MODE_MAGNET_SETTINGS;
    }

    /** The Sound Meter page or its Meter Settings page. */
    static boolean isSoundUtility(int mode) {
        return mode == 3 || mode == MODE_SOUND_SETTINGS;
    }

    /** The Magnetometer page or its settings page. */
    static boolean isMagnetUtility(int mode) {
        return mode == 4 || mode == MODE_MAGNET_SETTINGS;
    }
    private static final float SKETCH_CENTER = SketchNavigation.CENTER;
    private static final float SKETCH_RADIUS = SketchNavigation.CANVAS_RADIUS;
    private static final float SKETCH_SAFE_RADIUS = 208f;
    private static final float SKETCH_TOOL_RADIUS = 184f;
    private static final float SKETCH_TOOL_VISUAL_RADIUS = 15f;
    private static final float SKETCH_TOOL_TOUCH_RADIUS = 38f;
    private static final float SKETCH_CONFIRM_TOUCH_RADIUS = 62f;
    private static final int SKETCH_OVERLAY_NONE = 0;
    private static final int SKETCH_OVERLAY_COLOR = 1;
    private static final int SKETCH_OVERLAY_SIZE = 2;
    private static final int SKETCH_OVERLAY_CLEAR = 3;
    private static final int SKETCH_OVERLAY_STYLE = 4;
    private static final int SKETCH_OVERLAY_SAVE = 5;
    private static final int TOOL_HIDE = 2;
    private static final int TOOL_EXIT = 3;
    private static final int TOOL_BRUSH = 4;
    private static final int TOOL_COLOR = 5;
    private static final int TOOL_SIZE = 6;
    private static final int TOOL_MORE = 7;
    private static final int TOOL_UNDO = 8;
    private static final int TOOL_REDO = 9;
    private static final int TOOL_BACKGROUND = 10;
    private static final int TOOL_MENU_BACK = 11;
    private static final int TOOL_ERASER = 12;
    private static final int TOOL_CLEAR = 16;
    private static final int TOOL_CUSTOM_COLOR = 17;
    private static final int TOOL_CUSTOM_BACKGROUND = 18;
    private static final int TOOL_EDIT = 19;
    private static final int TOOL_SHAPES = 20;
    private static final int TOOL_SELECT = 21;
    private static final int TOOL_SHAPE_BORDER = 22;
    private static final int TOOL_SHAPE_FILL = 23;
    private static final int TOOL_SHAPE_FRONT = 24;
    private static final int TOOL_SHAPE_BACK = 25;
    private static final int TOOL_SHAPE_COPY = 26;
    private static final int TOOL_SHAPE_DELETE = 27;
    private static final int TOOL_SHAPE_DONE = 28;
    private static final int TOOL_SAVE_IMAGE = 29;
    private static final int TOOL_HIGHLIGHTER = 30;
    private static final int TOOL_FILL_INK = 31;
    /** Recently used colours on the Colors ring: TOOL_RECENT_BASE + index (newest first). */
    private static final int TOOL_RECENT_BASE = 500;
    private static final int RECENT_COLORS = 4;
    private static final int TOOL_COLOR_BASE = 100;
    private static final int TOOL_BACKGROUND_BASE = 200;
    /** Shapes baked into the ink; now only the app's practice canvas draws these. */
    private static final int TOOL_SHAPE_BASE = 300;
    /** Shape objects: TOOL_OBJECT_BASE + SketchShape kind. */
    private static final int TOOL_OBJECT_BASE = 400;
    private static final int SKETCH_MENU_PRIMARY = 0;
    private static final int SKETCH_MENU_EDIT = 1;
    private static final int SKETCH_MENU_COLOR = 2;
    private static final int SKETCH_MENU_BACKGROUND = 3;
    private static final int SKETCH_MENU_DRAW = 4;
    private static final int SKETCH_MENU_SHAPES = 5;
    /** The selected shape's actions; never saved as the last menu. */
    private static final int SKETCH_MENU_SHAPE_EDIT = 6;
    private static final int[] SKETCH_COLORS = {
            Color.BLACK, Color.WHITE, Color.rgb(74, 207, 255),
            Color.rgb(255, 90, 95), Color.rgb(255, 211, 76),
            Color.rgb(84, 218, 141), Color.rgb(157, 111, 255),
            Color.rgb(255, 146, 72)
    };
    private static final int[] SKETCH_BACKGROUNDS = {
            Color.WHITE, Color.rgb(255, 235, 184),
            Color.rgb(30, 40, 50), Color.BLACK
    };
    private static final int[] SKETCH_PRIMARY_TOOLS = {
            TOOL_EXIT, TOOL_MORE, TOOL_SHAPES, TOOL_HIDE,
            TOOL_BACKGROUND, TOOL_EDIT, TOOL_SAVE_IMAGE
    };
    private static final int[] SKETCH_DRAW_TOOLS = {
            TOOL_MENU_BACK, TOOL_BRUSH, TOOL_HIGHLIGHTER, TOOL_FILL_INK, TOOL_COLOR
    };
    private static final int[] SKETCH_EDIT_TOOLS = {
            TOOL_MENU_BACK, TOOL_ERASER, TOOL_UNDO, TOOL_REDO, TOOL_CLEAR
    };
    private static final int[] SKETCH_BACKGROUND_TOOLS = {
            TOOL_MENU_BACK, TOOL_CUSTOM_BACKGROUND,
            TOOL_BACKGROUND_BASE, TOOL_BACKGROUND_BASE + 1,
            TOOL_BACKGROUND_BASE + 2, TOOL_BACKGROUND_BASE + 3
    };
    private static final int[] SKETCH_SHAPE_TOOLS = {
            TOOL_MENU_BACK, TOOL_SELECT,
            TOOL_OBJECT_BASE + SketchShape.LINE, TOOL_OBJECT_BASE + SketchShape.ARROW,
            TOOL_OBJECT_BASE + SketchShape.RECTANGLE, TOOL_OBJECT_BASE + SketchShape.ROUNDED,
            TOOL_OBJECT_BASE + SketchShape.ELLIPSE, TOOL_OBJECT_BASE + SketchShape.TRIANGLE,
            TOOL_OBJECT_BASE + SketchShape.STAR, TOOL_OBJECT_BASE + SketchShape.HEART,
            TOOL_OBJECT_BASE + SketchShape.BUBBLE, TOOL_OBJECT_BASE + SketchShape.HEXAGON
    };
    private static final int[] SKETCH_SELECTED_TOOLS = {
            TOOL_SHAPE_BORDER, TOOL_SHAPE_FILL, TOOL_SHAPE_FRONT, TOOL_SHAPE_BACK,
            TOOL_SHAPE_COPY, TOOL_SHAPE_DELETE, TOOL_SHAPE_DONE
    };
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect source = new Rect();
    private final Rect destination = new Rect();
    private Bitmap sheet;
    private Bitmap pageImage;
    private Bitmap clockFeedbackFrame;
    private Canvas feedbackCanvas;
    private final Rect feedbackSource = new Rect();
    private final Rect feedbackDestination = new Rect(0, 0, 416, 416);
    private Bitmap accessStatusFrame;
    // The existing single bounded feedback frame is shared with the media page.
    private final MediaControlPress mediaControlPress=new MediaControlPress();
    private final Runnable clearMediaControlPress=new Runnable(){
        @Override public void run(){mediaControlPress.cancel();invalidate();host.onVisualChanged();}
    };
    private long lastMediaSeekVisualAt;
    private final Runnable flushMediaSeekVisual = this::publishMediaSeekVisual;

    private void publishMediaSeekVisual() {
        if(getPage()!=1||mediaPickerOpen||!mediaSeek.active
                ||!mediaSeek.matches(mediaTimeline))return;
        lastMediaSeekVisualAt=SystemClock.uptimeMillis();
        invalidate();host.onVisualChanged();
    }

    private void mediaSeekVisual(boolean immediate) {
        invalidate();
        long now=SystemClock.uptimeMillis();
        if(immediate||now-lastMediaSeekVisualAt>=32L) {
            main.removeCallbacks(flushMediaSeekVisual);
            lastMediaSeekVisualAt=now;host.onVisualChanged();
        } else if(!main.hasCallbacks(flushMediaSeekVisual)) {
            main.postDelayed(flushMediaSeekVisual,32L-(now-lastMediaSeekVisualAt));
        }
    }

    private void cancelMediaSeekPreview() {
        main.removeCallbacks(flushMediaSeekVisual);
        mediaSeek.cancel();
    }
    private final ClockShortcutPress clockShortcutPress=new ClockShortcutPress();
    private final Runnable clearClockShortcutPress=new Runnable() {
        @Override public void run() {
            clockShortcutPress.cancel();invalidate();host.onVisualChanged();
        }
    };
    private int[] enabledPages = WidgetPages.defaultVisible();
    private int remoteChildPage=-1;
    private final WidgetCloseButton closeButton;
    private int closeMode=WidgetCloseButton.TOUCH;
    private boolean rawCloseConsumed;
    private final LgRemotePanel.Press tvPress=new LgRemotePanel.Press();
    private int[] tvKeys;
    void setTvRemoteKeys(int[] keys){tvKeys=keys.clone();tvPress.frame(tvKeys);}
    private int podSettingsChildPage=-1;
    private final PodSettingsPress podSettingsPress=new PodSettingsPress();
    private PodSettingsState podSettingsState=PodSettingsState.initial();
    private Bitmap podSettingsFrame;
    private Canvas settingsCanvas;
    private Path settingsClip;
    private android.graphics.Shader settingsBackdrop;
    private boolean rawPodSettingsConsumed;

    // ---- Wallpaper page (16) and the page indicator modes ---------------------------------------------------
    private final PodWallpaperRenderer wallpaperRenderer=new PodWallpaperRenderer();
    private final WallpaperFraming wallpaperFraming=new WallpaperFraming();
    /** {fit, surround, dim, menuOpen, removeArmed, applyFraming, hasPhoto} from the app. */
    private int[] wallpaperConfig={PodWallpaperLayout.FIT_FILL,PodWallpaperLayout.SURROUND_BLUR,0,0,0,0,0,0};
    /** The latest framing the app sent (used when the photo arrives). */
    private float[] wallpaperFramingIn={1f,0f,0f};
    private Bitmap wallpaperFrame,indicatorMaskFrame;
    private long wallpaperChromeUntil,wpLastTapAt,lastWallpaperVisualAt;
    private boolean rawWallpaperConsumed,wpDown,wpMoved,wpPanning,wpPinching,wpMulti,wpLongFired;
    private float wpDownX,wpDownY,wpLastTapX,wpLastTapY;
    private int wpPinchA=-1,wpPinchB=-1;
    private int indicatorMode=PageIndicator.ALWAYS;
    private long indicatorTouchAt;
    private int statusRowMode=StatusRowMode.ALWAYS;
    private boolean indicatorShownAtDown=true;
    private final Runnable flushWallpaperVisual=new Runnable(){
        @Override public void run(){lastWallpaperVisualAt=SystemClock.uptimeMillis();invalidate();host.onVisualChanged();}
    };
    private final Runnable wallpaperChromeEnd=new Runnable(){
        @Override public void run(){if(getPage()==WidgetPages.WALLPAPER){invalidate();host.onVisualChanged();}}
    };
    private final Runnable wallpaperSingleTap=new Runnable(){
        @Override public void run(){
            if(getPage()!=WidgetPages.WALLPAPER||!wallpaperHasPhoto())return;
            // A tap shows the status row and page indicator for a moment; another tap hides them.
            wallpaperChromeUntil=wallpaperChromeVisible()?0L:SystemClock.uptimeMillis()+PodWallpaperLayout.CHROME_MS;
            main.removeCallbacks(wallpaperChromeEnd);
            if(wallpaperChromeUntil>0L)main.postDelayed(wallpaperChromeEnd,PodWallpaperLayout.CHROME_MS+20L);
            invalidate();host.onVisualChanged();
        }
    };
    private final Runnable wallpaperLongPress=new Runnable(){
        @Override public void run(){
            if(getPage()!=WidgetPages.WALLPAPER||!wpDown||wpMoved||wpMulti||!wallpaperHasPhoto()||wallpaperConfig[3]==1)return;
            wpLongFired=true;main.removeCallbacks(wallpaperSingleTap);
            host.onWidgetAction(PodWallpaperLayout.ACTION_MENU);host.onHaptic();
        }
    };
    private final Runnable indicatorHide=new Runnable(){
        @Override public void run(){
            long now=SystemClock.uptimeMillis();
            long at=Math.max(PageIndicator.hideAt(indicatorMode,indicatorTouchAt,now),
                    StatusRowMode.hideAt(statusRowMode,indicatorTouchAt,now)); // The status row too
            if(at>now){main.postDelayed(this,at-now+20L);return;}
            invalidate();host.onVisualChanged();
        }
    };

    /** The photo for page 16 (null removes); the helper service owns it. Main thread. */
    void setWallpaperPhoto(Bitmap photo){
        wallpaperRenderer.setPhoto(photo);
        wallpaperFraming.set(wallpaperConfig[0],wallpaperRenderer.width(),wallpaperRenderer.height(),
                wallpaperFramingIn[0],wallpaperFramingIn[1],wallpaperFramingIn[2]);
        if(getPage()==WidgetPages.WALLPAPER){invalidate();host.onVisualChanged();}
    }

    /** Settings from the app; the framing is adopted only when the app asks (new photo, reset, fit change, connect). */
    void setWallpaperConfig(int[] given,float[] framing){
        int[] config=PodWallpaperLayout.normalizeConfig(given); // Eight values (changing appended)
        if(config==null||framing==null||framing.length!=3)return;
        boolean apply=config[5]==1||config[0]!=wallpaperConfig[0];
        wallpaperConfig=config;
        wallpaperFramingIn=framing.clone();
        if(apply&&!wpPanning&&!wpPinching)
            wallpaperFraming.set(config[0],wallpaperRenderer.width(),wallpaperRenderer.height(),framing[0],framing[1],framing[2]);
        if(getPage()==WidgetPages.WALLPAPER){invalidate();host.onVisualChanged();}
    }

    void setPageIndicatorMode(int mode){
        int next=PageIndicator.sanitize(mode);
        if(next==indicatorMode)return;
        indicatorMode=next;
        invalidate();host.onVisualChanged();
    }

    private boolean wallpaperHasPhoto(){ return wallpaperRenderer.hasPhoto()&&wallpaperConfig[PodWallpaperLayout.CONFIG_HAS_PHOTO]==1; }
    /** Change photo page (the app's choose-photo page with Keep current photo) while a new photo is being chosen. */
    private boolean wallpaperChanging(){ return !wallpaperHasPhoto()&&wallpaperConfig[PodWallpaperLayout.CONFIG_CHANGING]==1; }
    private boolean wallpaperChromeVisible(){ return wallpaperChromeUntil>SystemClock.uptimeMillis(); }

    /** A touch on any page: "When touched" shows the indicator; remembers whether it was showing before this touch. */
    private void noteIndicatorTouch(){
        long now=SystemClock.uptimeMillis();
        indicatorShownAtDown=PageIndicator.shown(indicatorMode,indicatorTouchAt,now);
        boolean statusShownAtDown=StatusRowMode.shown(statusRowMode,indicatorTouchAt,now);
        indicatorTouchAt=now;
        // "When touched" for the status row uses the same touch time and hide timer.
        if(indicatorMode==PageIndicator.TOUCH||statusRowMode==StatusRowMode.TOUCH){
            main.removeCallbacks(indicatorHide);
            main.postDelayed(indicatorHide,PageIndicator.SHOW_MS+20L);
            boolean revealed=indicatorMode==PageIndicator.TOUCH&&!indicatorShownAtDown
                    ||statusRowMode==StatusRowMode.TOUCH&&!statusShownAtDown;
            if(revealed){invalidate();host.onVisualChanged();}
        }
    }

    /**
     * The physical frame with the drawn page indicator and status row hidden while the Widget setup choice says
     * so ("On touch" after its 3 s, or Off). Every page, including those that present their own frames
     * (USB Camera, Bluetooth mouse, Wireless debugging, the Clock's Wi-Fi panel); only where they are actually drawn,
     * so nothing is painted over a keyboard, the Bluetooth trackpad or an open dialog. Over live camera video the hidden
     * rows take the camera's own (horizontally even) shading, so the video shows through. Wallpaper and Sketchpad
     * honour the choice in their own frames.
     */
    Bitmap applyIndicatorMask(Bitmap frame){ return applyIndicatorMask(frame,true); }

    /** The Remotes page turned upside down (a USB-C IR blaster at the Pod's bottom); the app decides when. */
    private volatile boolean tvFlipped;
    private Bitmap flippedFrame;

    /** True when it changed. */
    boolean setTvFlipped(boolean flipped){
        if(tvFlipped==flipped)return false;
        tvFlipped=flipped;
        if(tvPress!=null)tvPress.cancel();  // A touch begun the other way up doesn't finish this way up
        return true;
    }

    /** The page shown now is turned over: its picture, touches, hover and Volume keys. */
    boolean flipped(){ return tvFlipped && getPage()==WidgetPages.TV_REMOTE; }

    private Bitmap turnedOver(Bitmap frame){
        if(frame==null||frame.isRecycled())return frame;
        if (flippedFrame == null || flippedFrame.isRecycled()) {
            if (flipTools != null) flipTools.detach();
            flippedFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            flipTools = new FrameTools(flippedFrame);
        }
        Canvas canvas = flipTools.canvas;
        int checkpoint = canvas.save();
        try {
            canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
            canvas.rotate(180f,208f,208f);
            paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);paint.setColor(Color.WHITE);
            flipTools.crop.set(0, 0, frame.getWidth(), frame.getHeight());
            canvas.drawBitmap(frame, flipTools.crop, feedbackDestination, paint);
            return flippedFrame;
        } finally {
            paint.setShader(null);
            canvas.restoreToCount(checkpoint);
        }
    }

    /** Toolkit's app isn't connected to the helper: pages show the last pictures and their app controls don't work. */
    private volatile boolean appLinkLost;
    static final String APP_LINK_LOST = "Toolkit not connected";
    /** The band the notice takes over at the bottom of the circle (the page indicator's place). */
    static final int NOTICE_LEFT = 118, NOTICE_TOP = 384, NOTICE_RIGHT = 298, NOTICE_BOTTOM = 414;

    /** True when the notice changed; the caller redraws the frame. */
    boolean setAppLinkLost(boolean lost){
        if(appLinkLost==lost)return false;
        appLinkLost=lost;
        return true;
    }

    boolean appLinkLost(){ return appLinkLost; }

    /** The notice over the bottom band, in the helper's own bitmap font (no platform fonts in the helper). */
    private void drawAppLinkNotice(Canvas canvas){
        paint.setShader(PodWidgetBackground.shader());paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
        canvas.drawRect(NOTICE_LEFT,NOTICE_TOP,NOTICE_RIGHT,NOTICE_BOTTOM,paint);
        paint.setShader(null);
        SafeBitmapText.get(getContext()).draw(canvas,paint,APP_LINK_LOST,208f,401f,12f,PodUi.WARNING,Paint.Align.CENTER,true);
    }

    /** {@code footerPossible} false for frames known to have no page indicator (the Clock's Wi-Fi panel). */
    Bitmap applyIndicatorMask(Bitmap frame,boolean footerPossible){
        Bitmap masked=maskedFrame(frame,footerPossible,-1);
        return flipped()?turnedOver(masked):masked;
    }

    // Only for presentation of a plain sheet page. A masked page can go straight into the
    // existing view-owned buffer. Live camera row sampling requires a standalone page.
    Bitmap borrowMaskedSheetPage(Bitmap source, int page) {
        if (source == null || source != sheet || source.isRecycled() || page != getPage()
                || page < 0 || page >= SHEET_PAGE_COUNT || page == WidgetPages.CAMERA
                || source.getWidth() != 416 || source.getHeight() != WidgetPages.SHEET_HEIGHT) return null;
        Bitmap masked = maskedFrame(source, true, page * 416);
        if (masked == source) return null;
        return flipped() ? turnedOver(masked) : masked;
    }

    private Bitmap maskedFrame(Bitmap frame,boolean footerPossible,int sheetTop){
        int page=getPage();
        if(frame==null||frame.isRecycled()||(page==WidgetPages.WALLPAPER && wallpaperHasPhoto())||page==PAGE_SKETCHPAD)return frame;
        long now=SystemClock.uptimeMillis();
        boolean footer=footerPossible&&enabledPages.length>=2&&footerDrawn()&&!PageIndicator.shown(indicatorMode,indicatorTouchAt,now);
        boolean status=statusDrawn()&&!StatusRowMode.shown(statusRowMode,indicatorTouchAt,now);
        boolean hideClose=closeAvailable() && !closeButton.shown();
        boolean notice=appLinkLost;
        if(!footer&&!status&&!hideClose&&!notice)return frame;
        if (indicatorMaskFrame == null || indicatorMaskFrame.isRecycled()) {
            if (maskTools != null) maskTools.detach();
            indicatorMaskFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            maskTools = new FrameTools(indicatorMaskFrame);
        }
        Canvas canvas = maskTools.canvas;
        int checkpoint = canvas.save();
        try {
            canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
            paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
            if (sheetTop >= 0) maskTools.crop.set(0, sheetTop, 416, sheetTop + 416);
            else maskTools.crop.set(0, 0, frame.getWidth(), frame.getHeight());
            canvas.drawBitmap(frame, maskTools.crop, feedbackDestination, paint);
            if (maskCircle == null) {
                maskCircle = new Path();
                maskCircle.addCircle(208f, 208f, 208f, Path.Direction.CW);
            }
            canvas.clipPath(maskCircle);
            boolean video=page==WidgetPages.CAMERA&&(PodCameraWidget.live(cameraShape)||PodCameraWidget.testVideo(cameraShape))&&frame.getWidth()==416&&frame.getHeight()==416;
            if(video&&maskWithRowShade(canvas,frame,footer,status,hideClose)){
                if(notice)drawAppLinkNotice(canvas);
                return indicatorMaskFrame;
            }
            paint.setShader(frameBackdrop());
            if(hideClose)canvas.drawRect(309,43,331,65,paint);
            if(footer)canvas.drawRect(PageIndicator.MASK_LEFT,PageIndicator.MASK_TOP,PageIndicator.MASK_RIGHT,PageIndicator.MASK_BOTTOM,paint);
            if(status)canvas.drawRect(StatusRowMode.MASK_LEFT,StatusRowMode.MASK_TOP,StatusRowMode.MASK_RIGHT,StatusRowMode.MASK_BOTTOM,paint);
            paint.setShader(null);
            if(notice)drawAppLinkNotice(canvas);
            return indicatorMaskFrame;
        } finally {
            paint.setShader(null);
            canvas.restoreToCount(checkpoint);
        }
    }

    /**
     * Live camera: each hidden row is refilled with that row's colour at the frame's left edge (x 1, outside the
     * circle): the camera's top / bottom shading there, or clear when there is none, so the video shows through.
     */
    private boolean maskWithRowShade(Canvas canvas,Bitmap frame,boolean footer,boolean status,boolean hideClose){
        try{
            paint.setShader(null);paint.setStyle(Paint.Style.FILL);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
            if(hideClose)for(int y=43;y<65;y++){
                paint.setColor(frame.getPixel(1,y));canvas.drawRect(309,y,331,y+1,paint);
            }
            if(footer)for(int y=PageIndicator.MASK_TOP;y<PageIndicator.MASK_BOTTOM;y++){
                paint.setColor(frame.getPixel(1,y));canvas.drawRect(PageIndicator.MASK_LEFT,y,PageIndicator.MASK_RIGHT,y+1,paint);
            }
            if(status)for(int y=StatusRowMode.MASK_TOP;y<StatusRowMode.MASK_BOTTOM;y++){
                paint.setColor(frame.getPixel(1,y));canvas.drawRect(StatusRowMode.MASK_LEFT,y,StatusRowMode.MASK_RIGHT,y+1,paint);
            }
            return true;
        }catch(RuntimeException unreadable){
            return false; // e.g. a hardware bitmap: fall back to the page background
        }finally{
            paint.setXfermode(null);paint.setColor(Color.WHITE);
        }
    }

    /** The deck's page indicator is drawn on this page right now (before the Always / On touch / Off choice). */
    private boolean footerDrawn(){
        if(connectedBluetoothPad())return false;
        int page=getPage();
        if(page==WidgetPages.DEBUGGING&&PodDebuggingWidget.modal(debuggingShape))return false;
        if(page==WidgetPages.CAMERA&&PodCameraWidget.chromeHidden(cameraShape))return false;
        if(page==WidgetPages.SHORTCUTS&&shortcutUi.blocking())return false;
        return !(page==0&&clockWifiPanel)&&!(page==1&&mediaPickerOpen)
                &&!(page==AndroidWidgetStore.PAGE&&androidEditMode!=0);
    }

    /** The status row (battery, Wi-Fi) is drawn on this page right now. */
    private boolean statusDrawn(){
        if(connectedBluetoothPad())return false;
        int page=getPage();
        if(page==WidgetPages.DEBUGGING&&PodDebuggingWidget.modal(debuggingShape))return false;
        return !(page==WidgetPages.CAMERA&&PodCameraWidget.chromeHidden(cameraShape));
    }

    void setCloseMode(int mode){
        if(!WidgetCloseButton.valid(mode))return;
        closeMode=mode;podSettingsState=podSettingsState.withClose(mode);closeButton.mode(mode);
    }

    private boolean cameraStopAt(float x,float y){
        return getPage()==WidgetPages.CAMERA && PodCameraWidget.live(cameraShape)
                && PodCameraWidget.controls(cameraShape) && PodCameraWidget.reserveStop(x,y);
    }

    private boolean closeAvailable(){
        return getPage()!=PAGE_SKETCHPAD && statusDrawn();
    }

    private void closeDeck(){
        if(clockWifiPanel)host.onWidgetAction(ClockShortcuts.WIFI_CLOSE);
        if(mediaPickerOpen){mediaPickerOpen=false;host.onWidgetAction(81);}
        host.onExit();
    }

    /** Status row mode (always, when touched, off), from the app. */
    void setStatusRowMode(int mode){
        int next=StatusRowMode.sanitize(mode);
        if(next==statusRowMode)return;
        statusRowMode=next;
        invalidate();host.onVisualChanged();
    }

    /** Page 16: the photo, then the app's overlay (status row and indicator only with the chrome, menu, choose-photo page). */
    private Bitmap renderWallpaperFrame(Bitmap given){
        Bitmap base=given!=null&&!given.isRecycled()&&given!=sheet&&given.getWidth()==416&&given.getHeight()==416?given:sheet;
        if(base==null||base.isRecycled())return null;
        if (wallpaperFrame == null || wallpaperFrame.isRecycled()) {
            if (wallpaperTools != null) wallpaperTools.detach();
            wallpaperFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            wallpaperTools = new FrameTools(wallpaperFrame);
        }
        Canvas canvas = wallpaperTools.canvas;
        int checkpoint = canvas.save();
        try {
            canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
            int pageHeight=base==sheet?base.getHeight()/SHEET_PAGE_COUNT:base.getHeight();
            int top=base==sheet?WidgetPages.WALLPAPER*pageHeight:0;
            Rect from = wallpaperTools.crop, to = feedbackDestination;
            from.set(0,top,base.getWidth(),top+pageHeight);
            paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
            if(!wallpaperHasPhoto()){canvas.drawBitmap(base,from,to,paint);return wallpaperFrame;}
            wallpaperRenderer.draw(canvas,wallpaperConfig[0],wallpaperConfig[1],wallpaperConfig[2],
                    wallpaperFraming.zoom(),wallpaperFraming.panX(),wallpaperFraming.panY());
            boolean menu=wallpaperConfig[3]==1,chrome=menu||wallpaperChromeVisible();
            // The Widget setup choices (Always / On touch / Off) decide the status row and page indicator here too;
            // the tap chrome (back and close) still comes and goes with a tap.
            long now=SystemClock.uptimeMillis();
            boolean footer=!menu&&enabledPages.length>=2&&PageIndicator.shown(indicatorMode,indicatorTouchAt,now);
            boolean status=!menu&&StatusRowMode.shown(statusRowMode,indicatorTouchAt,now);
            // The chrome follows the photo (light photo: light scrim, dark glyphs). The shared composer, so the
            // app's previews draw exactly the same frame.
            if (wallpaperComposer==null) wallpaperComposer=new WallpaperChromeComposer();
            wallpaperComposer.compose(wallpaperFrame,canvas,base,from,to,menu,chrome,status,footer,closeButton.shown());
            return wallpaperFrame;
        } finally {
            paint.setShader(null);
            canvas.restoreToCount(checkpoint);
        }
    }

    private WallpaperChromeComposer wallpaperComposer;

    private void wallpaperVisual(){
        invalidate();
        long now=SystemClock.uptimeMillis();
        if(now-lastWallpaperVisualAt>=22L){main.removeCallbacks(flushWallpaperVisual);lastWallpaperVisualAt=now;host.onVisualChanged();}
        else if(!main.hasCallbacks(flushWallpaperVisual))main.postDelayed(flushWallpaperVisual,22L-(now-lastWallpaperVisualAt));
    }

    private void finishWallpaperGesture(){
        host.onWallpaperFraming(wallpaperFraming.zoom(),wallpaperFraming.panX(),wallpaperFraming.panY());
        wallpaperVisual();
    }

    private void cancelWallpaperContact(){
        main.removeCallbacks(wallpaperLongPress);
        boolean framing=wpPanning||wpPinching;
        wpDown=wpMoved=wpPanning=wpPinching=wpMulti=wpLongFired=false;
        wpPinchA=wpPinchB=-1;
        if(framing)finishWallpaperGesture();
    }

    /**
     * One finger on page 16 with a photo (true = handled here): a drag moves a zoomed photo, a swipe changes page, a
     * tap shows the chrome (or acts on the open menu), a double-tap resets the zoom, a long-press opens the menu.
     * Without a photo the ordinary page path handles the tap.
     */
    private boolean handleWallpaperPointer(int action,float x,float y){
        if(getPage()!=WidgetPages.WALLPAPER||!wallpaperHasPhoto()){if(wpDown||wpPinching)cancelWallpaperContact();return false;}
        long now=SystemClock.uptimeMillis();
        boolean menu=wallpaperConfig[3]==1;
        switch(action){
            case MotionEvent.ACTION_DOWN:
                cancelWallpaperContact();
                wpDown=true;wpDownX=x;wpDownY=y;
                if(!menu)main.postDelayed(wallpaperLongPress,PodWallpaperLayout.LONG_PRESS_MS);
                if(!menu&&wallpaperFraming.zoomed())wallpaperFraming.panStart(x,y);
                return true;
            case MotionEvent.ACTION_MOVE:
                if(!wpDown||wpMulti)return true;
                if(!wpMoved&&Math.hypot(x-wpDownX,y-wpDownY)>PodWallpaperLayout.TAP_SLOP){
                    wpMoved=true;main.removeCallbacks(wallpaperLongPress);
                    wpPanning=!menu&&!wpLongFired&&wallpaperFraming.zoomed();
                }
                if(wpPanning&&wallpaperFraming.pan(x,y))wallpaperVisual();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN: case MotionEvent.ACTION_POINTER_UP:
                wpMulti=true;main.removeCallbacks(wallpaperLongPress);
                if(wpPanning){wpPanning=false;finishWallpaperGesture();}
                return true;
            case MotionEvent.ACTION_CANCEL:
                if(wpDown&&!wpPinching)cancelWallpaperContact();
                return true;
            case MotionEvent.ACTION_UP:{
                main.removeCallbacks(wallpaperLongPress);
                if(!wpDown)return true;
                boolean multi=wpMulti,held=wpLongFired,panned=wpPanning;
                wpDown=wpMoved=wpPanning=wpMulti=wpLongFired=false;
                if(multi||held)return true;
                if(panned){finishWallpaperGesture();return true;}
                float dx=x-wpDownX,dy=y-wpDownY;
                if(!menu&&Math.abs(dx)>SWIPE_THRESHOLD&&Math.abs(dx)>Math.abs(dy)){cyclePage(dx<0f?1:-1);host.onHaptic();return true;}
                if(Math.hypot(dx,dy)>PodWallpaperLayout.TAP_SLOP)return true;
                if(menu){
                    int cell=PodWallpaperLayout.menuActionAt(x,y);
                    host.onWidgetAction(cell!=0?cell:PodWallpaperLayout.ACTION_MENU_CLOSE);
                    if(cell!=0)host.onHaptic();
                    return true;
                }
                if(now-wpLastTapAt<PodWallpaperLayout.DOUBLE_TAP_MS&&Math.hypot(x-wpLastTapX,y-wpLastTapY)<PodWallpaperLayout.DOUBLE_TAP_SLOP){
                    wpLastTapAt=0L;main.removeCallbacks(wallpaperSingleTap);
                    if(wallpaperFraming.reset())finishWallpaperGesture();
                    host.onHaptic();
                    return true;
                }
                wpLastTapAt=now;wpLastTapX=x;wpLastTapY=y;
                main.removeCallbacks(wallpaperSingleTap);
                main.postDelayed(wallpaperSingleTap,PodWallpaperLayout.DOUBLE_TAP_MS);
                return true;
            }
            default: return true;
        }
    }

    /** Two fingers on page 16 with a photo: pinch zoom around the midpoint. */
    private void handleWallpaperContacts(int count,int[] ids,float[] xs,float[] ys){
        if(!wallpaperHasPhoto()||wallpaperConfig[3]==1||count<2||ids==null||xs==null||ys==null
                ||ids.length<count||xs.length<count||ys.length<count){
            if(wpPinching){wpPinching=false;wpPinchA=wpPinchB=-1;finishWallpaperGesture();}
            return;
        }
        main.removeCallbacks(wallpaperLongPress);main.removeCallbacks(wallpaperSingleTap);
        wpMulti=true;rawWallpaperConsumed=true;
        int a=indexOf(ids,count,wpPinchA),b=indexOf(ids,count,wpPinchB);
        if(!wpPinching||a<0||b<0||a==b){
            wpPinchA=ids[0];wpPinchB=ids[1];a=0;b=1;wpPinching=true;
            wallpaperFraming.pinchStart((xs[a]+xs[b])/2f,(ys[a]+ys[b])/2f,(float)Math.hypot(xs[a]-xs[b],ys[a]-ys[b]));
            return;
        }
        if(wallpaperFraming.pinch((xs[a]+xs[b])/2f,(ys[a]+ys[b])/2f,(float)Math.hypot(xs[a]-xs[b],ys[a]-ys[b])))wallpaperVisual();
    }
    private final RemoteControlsControl.Press remotePress=new RemoteControlsControl.Press();
    private boolean rawRemoteConsumed;
    private final WidgetShortcutUi shortcutUi;
    private final WidgetShortcutList shortcuts;
    private Bitmap shortcutFrame;
    private int preferredPage;
    private boolean rawShortcutConsumed;
    private boolean rawDebuggingConsumed;
    private boolean rawAccessConsumed;
    private long accessRevision;
    private int[] accessTargets;
    private final PodAccessFrame.Press accessPress=new PodAccessFrame.Press();
    void setAccessPanel(long revision,int[] targets){accessRevision=revision;accessTargets=targets==null?null:targets.clone();}
    private boolean handleAccessPointer(int action,float x,float y){
        return (getPage()==WidgetPages.CONTROLS||accessPress.owned())&&accessPress.event(action,x,y,accessRevision,accessTargets,
                (revision,id)->{host.onAccessAction(revision,id);host.onHaptic();});
    }
    private int[] debuggingShape;
    private final PodDebuggingWidget.Press debuggingPress=new PodDebuggingWidget.Press();
    void setDebuggingShape(int[] shape){debuggingShape=shape==null?null:shape.clone();}
    // Android Widget page: the app's size and limits (sent with each page picture), and a grab-bar drag.
    private int[] androidShape;
    private int[] androidDragHandle;
    private final int[] androidDragSize = new int[2];
    private final android.graphics.RectF androidResizeBox = new android.graphics.RectF();
    private int androidDragWidth, androidDragHeight;
    private int androidDragStartWidth, androidDragStartHeight;
    private int androidSentWidth, androidSentHeight;
    private long lastAndroidResizeAt;
    private final Runnable flushAndroidResize = () -> {
        if (androidDragHandle != null) publishAndroidResize();
    };
    private void publishAndroidResize() {
        main.removeCallbacks(flushAndroidResize);
        if (androidDragWidth == androidSentWidth && androidDragHeight == androidSentHeight) return;
        androidSentWidth = androidDragWidth; androidSentHeight = androidDragHeight;
        lastAndroidResizeAt = SystemClock.uptimeMillis();
        host.onAndroidWidgetResize(androidDragWidth, androidDragHeight);
    }
    private void scheduleAndroidResize() {
        long wait = AndroidWidgetStore.RESIZE_UPDATE_MS - (SystemClock.uptimeMillis() - lastAndroidResizeAt);
        if (wait <= 0) publishAndroidResize();
        else if (!main.hasCallbacks(flushAndroidResize)) main.postDelayed(flushAndroidResize, wait);
    }
    private float androidDragScale = 1f;
    private boolean rawAndroidConsumed;
    private long lastAndroidVisualAt;
    private final Runnable flushAndroidVisual = new Runnable() {
        @Override public void run() { lastAndroidVisualAt = SystemClock.uptimeMillis(); invalidate(); host.onVisualChanged(); }
    };
    /** The app's page state; the screen it drew is what taps should hit, so its screen wins (not mid-drag). */
    void setAndroidWidgetShape(int[] shape) {
        if (!AndroidWidgetResize.valid(shape)) return;
        if (androidDragHandle != null && (shape[AndroidWidgetResize.MODE] != AndroidWidgetControls.MODE_HANDLES
                || !AndroidWidgetResize.handlesAllowed(shape))) cancelAndroidDrag();
        androidShape = shape.clone();
        if (androidDragHandle == null) androidEditMode = shape[AndroidWidgetResize.MODE];
        invalidate();
    }
    /** Grab bars show once the app has drawn the handles screen and the helper is on it too. */
    private boolean androidHandlesShown() {
        return getPage() == AndroidWidgetStore.PAGE && androidEditMode == AndroidWidgetControls.MODE_HANDLES
                && androidShape != null && androidShape[AndroidWidgetResize.MODE] == AndroidWidgetControls.MODE_HANDLES
                && AndroidWidgetResize.handlesAllowed(androidShape);
    }
    /** One finger on a grab bar resizes; true while it owns the touch (a second finger cancels). */
    private boolean handleAndroidResizePointer(int action, float x, float y) {
        if (!androidHandlesShown()) { cancelAndroidDrag(); return false; }
        if (action == MotionEvent.ACTION_DOWN) {
            cancelAndroidDrag();
            if (Math.hypot(x - 96, y - 54) < 30) return false; // Back wins over a nearby corner.
            int[] handle = AndroidWidgetResize.handleAt(androidShape, x, y);
            if (handle == null) return false;
            androidDragHandle = handle;
            androidDragWidth = androidShape[AndroidWidgetResize.WIDTH];
            androidDragHeight = androidShape[AndroidWidgetResize.HEIGHT];
            androidDragStartWidth = androidSentWidth = androidDragWidth;
            androidDragStartHeight = androidSentHeight = androidDragHeight;
            lastAndroidResizeAt = SystemClock.uptimeMillis() - AndroidWidgetStore.RESIZE_UPDATE_MS;
            androidDragScale = AndroidWidgetResize.fit(androidShape, androidDragWidth, androidDragHeight);
            host.onWidgetAction(AndroidWidgetControls.RESIZE_BEGIN);
            host.onHaptic();
            showAndroidDrag();
            return true;
        }
        if (androidDragHandle == null) return false;
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            // The lift position counts too, in case it moved after the last move event.
            AndroidWidgetResize.dragged(androidShape, androidDragHandle, androidDragScale,
                    androidDragStartWidth, androidDragStartHeight, x, y, androidDragSize);
            if (androidDragSize[0] != androidDragWidth || androidDragSize[1] != androidDragHeight) {
                androidDragWidth = androidDragSize[0]; androidDragHeight = androidDragSize[1];
                if (action == MotionEvent.ACTION_MOVE) { scheduleAndroidResize(); showAndroidDrag(); }
            }
            if (action == MotionEvent.ACTION_MOVE) return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            int width = androidDragWidth, height = androidDragHeight;
            publishAndroidResize(); // Final position bypasses the live-update rate limit.
            androidDragHandle = null;
            androidShape[AndroidWidgetResize.WIDTH] = width;
            androidShape[AndroidWidgetResize.HEIGHT] = height;
            host.onWidgetAction(AndroidWidgetControls.RESIZE_END);
            showAndroidDrag();
            return true;
        }
        cancelAndroidDrag();
        return true;
    }
    private void cancelAndroidDrag() {
        if (androidDragHandle == null) return;
        androidDragHandle = null;
        main.removeCallbacks(flushAndroidResize);
        androidShape[AndroidWidgetResize.WIDTH] = androidDragStartWidth;
        androidShape[AndroidWidgetResize.HEIGHT] = androidDragStartHeight;
        host.onWidgetAction(AndroidWidgetControls.RESIZE_CANCEL);
        main.removeCallbacks(flushAndroidVisual);
        invalidate();
        host.onVisualChanged();
    }
    /** Redraws the outline at most ~30 times a second while a finger drags; at once when it lifts. */
    private void showAndroidDrag() {
        long now = SystemClock.uptimeMillis(), wait = CAMERA_VISUAL_MS - (now - lastAndroidVisualAt);
        main.removeCallbacks(flushAndroidVisual);
        if (wait <= 0L || androidDragHandle == null) flushAndroidVisual.run(); else main.postDelayed(flushAndroidVisual, wait);
    }
    private Paint androidInk;
    /** The widget's outline and grab bars over the page picture (416-unit Pod coordinates). */
    private void drawAndroidHandles(Canvas canvas) {
        if (!androidHandlesShown()) return;
        boolean dragging = androidDragHandle != null;
        int width = dragging ? androidDragWidth : androidShape[AndroidWidgetResize.WIDTH];
        int height = dragging ? androidDragHeight : androidShape[AndroidWidgetResize.HEIGHT];
        android.graphics.RectF box = androidResizeBox;
        AndroidWidgetResize.setBox(androidShape, width, height, box);
        if (androidInk==null) androidInk=new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint ink = androidInk;
        ink.setShader(null); ink.setColorFilter(null); ink.setXfermode(null);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(dragging ? 3f : 2f);
        ink.setColor(PodUi.BLUE);
        canvas.drawRect(box, ink);
        // Sides before corners, including when the circles overlap on a small widget.
        int axes = androidShape[AndroidWidgetResize.FLAGS];
        if ((axes & 1) != 0) {
            drawAndroidHandle(canvas, -1, 0);
            drawAndroidHandle(canvas, 1, 0);
        }
        if ((axes & 2) != 0) {
            drawAndroidHandle(canvas, 0, -1);
            drawAndroidHandle(canvas, 0, 1);
        }
        if (axes == 3) {
            drawAndroidHandle(canvas, -1, -1);
            drawAndroidHandle(canvas, -1, 1);
            drawAndroidHandle(canvas, 1, -1);
            drawAndroidHandle(canvas, 1, 1);
        }
        if (!dragging) return;
        // The new size, over the page's hint while the finger is down.
        SafeBitmapText font = SafeBitmapText.get(getContext());
        String text = width + " × " + height;
        float half = font.bounds(text, 14f, true).width() / 2f + 14f;
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(Color.argb(220, 12, 16, 22));
        canvas.drawRoundRect(208f - half, 330f, 208f + half, 356f, 13f, 13f, ink);
        font.draw(canvas, ink, text, 208f, 348f, 14f, PodUi.TEXT, Paint.Align.CENTER, true);
    }

    private void drawAndroidHandle(Canvas canvas, int sx, int sy) {
        android.graphics.RectF box = androidResizeBox;
        float cx = box.centerX() + sx * box.width() / 2f, cy = box.centerY() + sy * box.height() / 2f;
        boolean held = androidDragHandle != null && sx == androidDragHandle[0] && sy == androidDragHandle[1];
        float radius = held ? 12f : 9f;
        androidInk.setStyle(Paint.Style.FILL);
        androidInk.setColor(held ? Color.WHITE : PodUi.BLUE);
        canvas.drawCircle(cx, cy, radius, androidInk);
        androidInk.setStyle(Paint.Style.STROKE);
        androidInk.setStrokeWidth(1.5f);
        androidInk.setColor(Color.argb(170, 0, 0, 0));
        canvas.drawCircle(cx, cy, radius, androidInk);
    }

    private int[] cameraShape;
    /** The camera page as it was when the current raw touch went down; a tap must land on that page. */
    private int[] cameraDownShape;
    void setCameraShape(int[] shape){
        cameraShape=PodCameraWidget.valid(shape)?shape.clone():null;
        if(!PodCameraWidget.live(cameraShape))resetCameraZoom();
    }
    // Camera page pinch zoom and pan: two fingers zoom for the whole touch; one finger pans a zoomed
    // picture (page swipes then start from the bottom strip); at 1x one finger works as before.
    private boolean cameraRail, cameraRailStep;
    private final CameraZoom cameraZoom = new CameraZoom();
    private final PodCameraSlider cameraSlider = new PodCameraSlider();
    private static final float CAMERA_PAN_SLOP = 12f, CAMERA_SWIPE_STRIP = 344f;
    private static final long CAMERA_ZOOM_LABEL_MS = 1200L, CAMERA_VISUAL_MS = 33L;
    private boolean cameraPinch, cameraPanArmed, cameraPan, rawCameraConsumed;
    private int cameraPinchA = -1, cameraPinchB = -1;
    private float cameraDownX, cameraDownY;
    private long cameraZoomLabelUntil, lastCameraVisualAt;
    private final Runnable cameraZoomLabelEnd = new Runnable() {
        @Override public void run() { invalidate(); host.onVisualChanged(); }
    };
    private final Runnable flushCameraVisual = new Runnable() {
        @Override public void run() { lastCameraVisualAt = SystemClock.uptimeMillis(); invalidate(); host.onVisualChanged(); }
    };

    /** Back to 1x (left the page, or the camera stopped); tells the host if that changed anything. */
    void resetCameraZoom() {
        cameraRail = false;
        cameraPinch = cameraPanArmed = cameraPan = false;
        cameraPinchA = cameraPinchB = -1;
        main.removeCallbacks(cameraZoomLabelEnd);
        main.removeCallbacks(flushCameraVisual);
        boolean labelled = cameraZoomLabelUntil != 0L;
        cameraZoomLabelUntil = 0L;
        if (cameraZoom.reset()) host.onCameraZoom(cameraZoom.view(), true);
        if (labelled) { invalidate(); host.onVisualChanged(); }
    }

    /** All contacts of a two-or-more-finger touch (count 0 ends it), in Pod screen units. */
    void handleRawContacts(int count, int[] ids, float[] xs, float[] ys) {
        if (count >= 2) { cancelAndroidDrag(); cameraSlider.cancel(); cameraRail = false; }
        if (getPage() == WidgetPages.WALLPAPER || wpPinching) { handleWallpaperContacts(count, ids, xs, ys); return; }
        if (getPage() == PAGE_SKETCHPAD || sketchPinch) { handleSketchContacts(count, ids, xs, ys); return; }
        boolean live = getPage() == WidgetPages.CAMERA && PodCameraWidget.live(cameraShape);
        if (!live || count < 2 || ids == null || xs == null || ys == null
                || ids.length < count || xs.length < count || ys.length < count) {
            // Ends a pinch, or a pan cut short by a cancelled (invalid-time) touch.
            boolean ending = cameraPinch || cameraPan;
            cameraPinch = cameraPan = cameraPanArmed = false;
            cameraPinchA = cameraPinchB = -1;
            if (ending) endCameraGesture();
            return;
        }
        int a = indexOf(ids, count, cameraPinchA), b = indexOf(ids, count, cameraPinchB);
        if (!cameraPinch || a < 0 || b < 0 || a == b) {
            // A new pinch (or one of its fingers lifted while others stay): start from these two.
            cameraPinchA = ids[0]; cameraPinchB = ids[1]; a = 0; b = 1;
            cameraPinch = true; cameraPan = cameraPanArmed = false; rawCameraConsumed = true;
            cameraZoom.pinchStart((xs[a] + xs[b]) / 2f, (ys[a] + ys[b]) / 2f,
                    (float) Math.hypot(xs[a] - xs[b], ys[a] - ys[b]));
            showCameraZoom();
            return;
        }
        if (cameraZoom.pinch((xs[a] + xs[b]) / 2f, (ys[a] + ys[b]) / 2f,
                (float) Math.hypot(xs[a] - xs[b], ys[a] - ys[b]))) {
            host.onCameraZoom(cameraZoom.view(), false);
            showCameraZoom();
        }
    }

    private static int indexOf(int[] ids, int count, int id) {
        for (int i = 0; i < count; i++) if (ids[i] == id) return i;
        return -1;
    }

    /** One finger on the live camera page: drags a zoomed picture; true while it is doing so. */
    private boolean handleCameraPointer(int action, float x, float y) {
        if (getPage() != WidgetPages.CAMERA || !PodCameraWidget.live(cameraShape)) {
            cameraPanArmed = cameraPan = false;
            cameraSlider.cancel();
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            cameraRail = PodCameraWidget.rail(cameraShape) && CameraZoom.railHit(x, y);
            cameraRailStep = x < 118f || x > 298f;
            if (cameraRail) {
                cameraPanArmed = cameraPinch = cameraPan = false;
                cameraSlider.cancel();
                host.onHaptic();
            }
        }
        if (cameraRail) {
            if (action == MotionEvent.ACTION_CANCEL || !PodCameraWidget.rail(cameraShape)) {
                cameraRail = false;
                endCameraGesture();
            } else {
                if ((!cameraRailStep || action == MotionEvent.ACTION_DOWN) && Float.isFinite(x)
                        && cameraZoom.adjust(x, cameraRailStep)) host.onCameraZoom(cameraZoom.view(), false);
                if (action == MotionEvent.ACTION_UP) {
                    cameraRail = false;
                    endCameraGesture();
                }
            }
            return true;
        }
        // A finger on the picture bar drags it (before the zoomed picture's pan, which would take it).
        boolean held = cameraSlider.active();
        if (cameraSlider.event(action, cameraShape, x, y,
                permille -> host.onWidgetAction(PodCameraWidget.PICTURE_SET + permille))) {
            if (action == MotionEvent.ACTION_DOWN || held && action == MotionEvent.ACTION_UP) host.onHaptic();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            cameraPinch = false;
            cameraPan = false;
            cameraPanArmed = cameraZoom.zoomed() && y < CAMERA_SWIPE_STRIP;
            cameraDownX = x; cameraDownY = y;
            cameraZoom.panStart(x, y);
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!cameraPanArmed) return false;
            if (!cameraPan && Math.hypot(x - cameraDownX, y - cameraDownY) > CAMERA_PAN_SLOP) cameraPan = true;
            if (cameraPan && cameraZoom.pan(x, y)) { host.onCameraZoom(cameraZoom.view(), false); showCameraZoom(); }
            return cameraPan;
        }
        boolean panned = cameraPan;
        cameraPanArmed = cameraPan = false;
        if (panned) endCameraGesture();
        return panned;
    }

    private void endCameraGesture() {
        cameraZoom.finish();
        host.onCameraZoom(cameraZoom.view(), true);
        showCameraZoom();
    }

    /** Shows the zoom label now and for a moment after the gesture; redraws at most ~30 times a second. */
    private void showCameraZoom() {
        cameraZoomLabelUntil = SystemClock.uptimeMillis() + CAMERA_ZOOM_LABEL_MS;
        main.removeCallbacks(cameraZoomLabelEnd);
        main.postDelayed(cameraZoomLabelEnd, CAMERA_ZOOM_LABEL_MS + 20L);
        long now = SystemClock.uptimeMillis(), wait = CAMERA_VISUAL_MS - (now - lastCameraVisualAt);
        main.removeCallbacks(flushCameraVisual);
        if (wait <= 0L) flushCameraVisual.run(); else main.postDelayed(flushCameraVisual, wait);
    }

    /** "2.5×" over the picture while zooming and briefly after. */
    private boolean cameraZoomLabelShowing() {
        return (cameraPinch || cameraPan || SystemClock.uptimeMillis() < cameraZoomLabelUntil)
                && PodCameraWidget.live(cameraShape) && !PodCameraWidget.controls(cameraShape);
    }
    private Paint zoomPill;
    private void drawCameraZoom(Canvas canvas, int left, int top, int size) {
        if (!cameraZoomLabelShowing()) return;
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(size / 416f, size / 416f);
        SafeBitmapText font = SafeBitmapText.get(getContext());
        String text = CameraZoom.label(cameraZoom.view().zoom());
        android.graphics.RectF ink = font.bounds(text, 15f, true);
        float half = ink.width() / 2f + 14f;
        if (zoomPill == null) zoomPill = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint pill = zoomPill;
        pill.setStyle(Paint.Style.FILL);
        pill.setColor(Color.argb(200, 12, 16, 22));
        canvas.drawRoundRect(208f - half, 132f, 208f + half, 160f, 14f, 14f, pill);
        font.draw(canvas, pill, text, 208f, 152f, 15f, PodUi.TEXT, Paint.Align.CENTER, true);
        canvas.restore();
    }
    private boolean handleDebuggingPointer(int action,float x,float y){
        return (getPage()==WidgetPages.DEBUGGING||debuggingPress.owned)&&debuggingPress.event(action,x,y,debuggingShape,host::onWidgetAction);
    }
    private long lastShortcutVisualAt;
    private final Runnable flushShortcutVisual = new Runnable() {
        @Override public void run() {
            lastShortcutVisualAt = SystemClock.uptimeMillis();
            if (!sketchReleased && getPage() == WidgetPages.SHORTCUTS) host.onVisualChanged();
        }
    };
    private int pagePosition;
    private final TimeToolPress timeToolPress=new TimeToolPress();
    private int timeToolMode;
    private int timeToolSelectedField=-1;
    private long timeToolValue=-1;
    private boolean timeToolRunning;
    private final TimeToolRepeat timeToolRepeat=new TimeToolRepeat(this::stepTimeTool);
    private final Runnable repeatTimeToolAction=this::repeatTimeTool;
    private boolean rawTimeToolConsumed;
    private int sensorToolMode;
    /** The compass north menu is open (taps go to its rows); mirrored by the app's own state. */
    private boolean compassNorthMenu;
    private float downX;
    private float downY;
    private int pressedMediaAction = -1;
    private String pressedMediaToken="",pressedMediaSource="";
    private boolean mediaPickerOpen;
    private int mediaConsentToken;
    private int[] lgRows,downLgRows;
    void setLgRows(int[] rows){lgRows=rows.clone();mediaConsentToken=0;mediaPickerOpen=true;invalidate();}
    private String[] mediaTimeline=new String[0];
    private final MediaSeek.Drag mediaSeek=new MediaSeek.Drag();
    private boolean rawSeekConsumed;
    // Ownership follows the contact, not the page that happens to be visible at
    // release. A sketch footer tap/swipe must not be replayed on its destination page.
    private boolean rawSketchConsumed;
    private boolean rawNavigationConsumed;
    private boolean rawVolumeConsumed;
    private boolean rawUtilityConsumed;
    private final UtilityAccuracy accuracy = new UtilityAccuracy();
    private final UtilityToolArc.Tap utilityTap=new UtilityToolArc.Tap();
    private final UtilitiesAwakeControl.Press utilitiesAwakePress=new UtilitiesAwakeControl.Press();
    private int utilityHoverTool;
    private boolean accuracyFeedback() {
        return getPage() == 3 && UtilityToolArc.launcher(sensorToolMode) && (accuracy.open() || accuracy.pressed());
    }
    private int utilityHighlighted(){return !accuracy.open() && getPage()==3&&UtilityToolArc.launcher(sensorToolMode)
            ?(utilityTap.highlighted()!=0?utilityTap.highlighted():utilityHoverTool):0;}
    private final PodVolumeArc.Drag volumeDrag=new PodVolumeArc.Drag();
    private final PodVolumeRepeat volumeRepeat;
    private PodVolumeController.State volumeState=new PodVolumeController.State(0,0,false);
    private android.graphics.Shader volumeBackdrop;
    private final Runnable drawVolumeFeedback=this::publishVolumeFeedback;
    private void publishVolumeFeedback(){
        if(getPage()==2){invalidate();host.onVisualChanged();}
    }
    private void volumeVisual(){
        if(getPage()==2 && !main.hasCallbacks(drawVolumeFeedback))
            main.postDelayed(drawVolumeFeedback,SLIDER_FRAME_MS);
    }
    void setVolumeState(PodVolumeController.State state){
        boolean changed = !java.util.Objects.equals(volumeState, state);
        volumeState = state;
        volumeRepeat.sync(); // Pending drags and repeat deadlines still need reconciliation.
        if (changed) invalidate();
    }
    private final SketchNavigation.Contact navigationContact=new SketchNavigation.Contact();
    private int[] navigationDownPages;
    void setMediaTimeline(String[] value){
        // Even a repeated timeline may be dismissing a picker or updating a consent prompt.
        if (lgRows == null && !mediaPickerOpen && mediaConsentToken == 0
                && (value == null ? mediaTimeline.length == 0 : java.util.Arrays.equals(mediaTimeline, value))) return;
        String[] next=value==null?new String[0]:value.clone();
        // Keep consuming the initiating contact; MediaSeek rejects its release against a new identity.
        if (mediaSeek.active && !mediaSeek.matches(next)) {
            // Do not re-arm an interrupted drag if the old session returns before finger-up.
            mediaSeek.invalidate();
            main.removeCallbacks(flushMediaSeekVisual);
        }
        if (!MediaWidgetLayout.sameSource(mediaTimeline, next)) {
            cancelMediaControlPress();
        }
        boolean hadLg=lgRows!=null;
        lgRows=null;
        if(hadLg)mediaPickerOpen=false;
        int previousConsent=mediaConsentToken;
        mediaConsentToken=0;
        if(next.length>10 && next[next.length-1]!=null && next[next.length-1].startsWith("yt-consent:")){
            try { mediaConsentToken=Integer.parseInt(next[next.length-1].substring(11)); }
            catch(NumberFormatException invalid){mediaConsentToken=0;}
        }
        if(mediaConsentToken!=0)mediaPickerOpen=true;
        else if(previousConsent!=0)mediaPickerOpen=false;
        mediaTimeline=next;invalidate();
    }
    private boolean mediaLongPressTriggered;
    private int rawHoldAction = -1;
    private boolean rawMediaContact,replayingRawMedia;
    private int rawMediaDownAction=-1;
    private String rawMediaToken="",rawMediaSource="";
    private long rawTrackLastAt;
    private final Paint sketchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sketchUiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sketchShapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayDeque<SketchState> sketchUndo = new ArrayDeque<>();
    private final ArrayDeque<SketchState> sketchRedo = new ArrayDeque<>();
    private Bitmap sketchBitmap;
    private Bitmap sketchFrame;
    private int sketchBackground = SKETCH_BACKGROUNDS[0];
    private int sketchColor = SKETCH_COLORS[0];
    private float sketchBrushSize = 8f;
    private float sketchEraserSize = 20f;
    private boolean sketchEraser;
    private boolean sketchPageOpen;
    private boolean sketchResumeEraser;
    private boolean shakeClearEnabled = true;
    private SensorManager shakeSensors;
    private boolean shakeListening;
    private boolean sketchReleased;
    private final SketchShakeDetector sketchShakeDetector = new SketchShakeDetector();
    private boolean emptyRingTouch;
    private float ringDownX, ringDownY;
    private long ringDownAt;
    private long ringTapAt;
    private final Runnable openToolsAfterRingTap = () -> {
        ringTapAt = 0;
        if (!sketchReleased && getPage() == PAGE_SKETCHPAD
                && this.sketchOverlay == SKETCH_OVERLAY_NONE && !this.sketchRingVisible) {
            showSketchTools();
        }
    };
    private final SensorEventListener shakeListener = new SensorEventListener() {
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
        @Override public void onSensorChanged(SensorEvent event) {
            if (!shakeListening || sketchReleased || getPage() != PAGE_SKETCHPAD) return;
            float x = event.values[0], y = event.values[1], z = event.values[2];
            float g = (float) Math.sqrt(x * x + y * y + z * z)
                    / SensorManager.GRAVITY_EARTH;
            if (!sketchShakeDetector.sample(g, SystemClock.uptimeMillis(),
                    !sketchDrawing && !sketchShapeDrawing && sketchGrab == SketchShape.GRAB_NONE
                            && sketchOverlay == SKETCH_OVERLAY_NONE)) return;
            if (!host.isStandaloneSketchAllowed()) {
                stopSketchShake();
                return;
            }
            main.removeCallbacks(openToolsAfterRingTap);
            emptyRingTouch = false;
            sketchPendingTool = 0;
            sketchOverlay = SKETCH_OVERLAY_CLEAR;
            host.onHaptic();
            requestSketchVisual(true);
        }
    };
    private boolean sketchDrawing;
    private boolean sketchShapeDrawing;
    private int sketchShapeTool;
    private float sketchShapeStartX;
    private float sketchShapeStartY;
    private float sketchShapeEndX;
    private float sketchShapeEndY;
    private boolean sketchRingVisible;
    private int sketchMenu = SKETCH_MENU_PRIMARY;
    private int sketchLastMenu = SKETCH_MENU_PRIMARY;
    private int sketchMenuParent = SKETCH_MENU_PRIMARY;
    private boolean sketchHintVisible;
    private boolean sketchClearArmed;
    private int sketchPendingTool;
    private int sketchOverlay = SKETCH_OVERLAY_NONE;
    private float sketchHue;
    private float sketchSaturation;
    private float sketchValue;
    private String sketchMenuLabel;
    private boolean sketchOverlayAwaitingRelease;
    private boolean sketchColorTargetsBackground;
    private boolean sketchSizeTargetsEraser;
    private boolean sketchPickerUndoCaptured;
    private float sketchLastX;
    private float sketchLastY;
    private long lastSketchVisualAt;
    private boolean sketchVisualPending;
    /** Shape objects under the ink, bottom first. */
    private final java.util.ArrayList<SketchShape> sketchShapes = new java.util.ArrayList<>();
    private final Paint sketchObjectPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int sketchSelectedShape = -1;
    /** Select was chosen: the next canvas touch picks a shape. */
    private boolean sketchSelectMode;
    private int sketchGrab = SketchShape.GRAB_NONE;
    private float sketchGrabX;
    private float sketchGrabY;
    private SketchShape sketchGrabStart;
    private boolean sketchGrabMoved;
    /** The style panel edits the fill (else the border). */
    private boolean sketchStyleFill;
    /** The colour picker edits the selected shape's border (1) or fill (2) instead of the brush or background. */
    private int sketchShapeColorTarget;

    private final Runnable hideSketchHint = () -> {
        if (!sketchHintVisible) return;
        sketchHintVisible = false;
        requestSketchVisual(true);
    };

    private final Runnable hideSketchMenuLabel = () -> {
        if (sketchMenuLabel == null) return;
        sketchMenuLabel = null;
        requestSketchVisual(true);
    };

    private final Runnable flushSketchSettings;

    private final Runnable mediaHoldAction = new Runnable() {
        @Override public void run() {
            int action = pressedMediaAction;
            if (action < 0 || getPage()!=1 || mediaPickerOpen
                    || !mediaCommandCurrent(pressedMediaToken,pressedMediaSource))return;
            mediaLongPressTriggered = true;
            host.onMediaAction(pressedMediaToken,MediaWidgetLayout.held(action,MediaWidgetLayout.actions(mediaTimeline)));
            if (MediaWidgetLayout.repeats(action, MediaWidgetLayout.actions(mediaTimeline))) {
                main.postDelayed(this, action == 2 || action == 3
                        ? MEDIA_TRACK_REPEAT_MS : MEDIA_SEEK_REPEAT_MS);
            }
        }
    };

    private final Runnable resetSketchClearArm = () -> {
        if (!sketchClearArmed) return;
        sketchClearArmed = false;
        if (sketchPendingTool == TOOL_CLEAR) sketchPendingTool = 0;
        requestSketchVisual(true);
    };

    private final Runnable flushSketchVisual = new Runnable() {
        @Override public void run() {
            sketchVisualPending = false;
            lastSketchVisualAt = SystemClock.uptimeMillis();
            host.onVisualChanged();
        }
    };

    PodWidgetDeckWindowView(Context context, Host host) {
        super(context);
        this.host = host;
        closeButton=new WidgetCloseButton(()->{invalidate();host.onVisualChanged();});
        closeButton.open();
        volumeRepeat=new PodVolumeRepeat(volumeDrag,()->volumeState,new PodVolumeArc.Commit(){
            public void setPercent(int percent){host.onWidgetAction(PodVolumeArc.ACTION_SET_BASE+percent);}
            public void toggleMute(){host.onWidgetAction(PodVolumeArc.ACTION_MUTE);}
            public void step(int direction){host.onWidgetAction(direction<0?PodVolumeArc.ACTION_DOWN:PodVolumeArc.ACTION_UP);}
        },this::volumeVisual);
        shortcutUi = new WidgetShortcutUi(context, new WidgetShortcutUi.Host() {
            public void open(int id) {
                int previous = getPage();
                if (showPage(id)) {
                    cameraEntry(previous);
                    host.onHaptic();
                }
            }
            public void navigate(int direction) { cyclePage(direction); host.onHaptic(); }
            public void reorder(int[] expected, int[] ordered) {
                // Optimistic artwork is bounded by an acknowledgement of the existing app-owned settings.
                updateShortcutOrder(ordered);
                if (!host.onWidgetOrderChanged(expected, ordered)) setEnabledPages(expected);
            }
            public void reset(int[] expected){if(!host.onWidgetOrderReset(expected))setEnabledPages(expected);}
            public void request(String expected,int action,int page,int[] ordered){
                if(!host.onWidgetNavigationRequest(expected,action,page,ordered)){
                    shortcutUi.navigation(expected);shortcutVisual(true);
                }
            }
            public void visual(boolean immediate) { shortcutVisual(immediate); }
            public void haptic() { host.onHaptic(); }
        });
        shortcuts = shortcutUi.list;
        flushSketchSettings = () -> this.host.onSketchSettingsChanged(
                Math.round(sketchBrushSize), Math.round(sketchEraserSize),
                sketchColor, sketchBackground, sketchLastMenu, sketchEraser);
        setBackgroundColor(Color.BLACK);
        syncSketchHsvFromColor();
    }

    /** The setup requests the frame on screen shows waiting (Android Widget, Wallpaper; 0 none), and the one under a finger. */
    private long setupWaitWidget, setupWaitWallpaper, downSetupWait;
    /** The Pod's raw taps are replayed when the finger lifts: what was shown when it landed, and on which page. */
    private long rawDownSetupWait = -1L;
    private int rawDownSetupPage = -1;

    /** From the helper whenever a new frame is installed. */
    void setSetupWait(long widget, long wallpaper) {
        setupWaitWidget = Math.max(0L, widget);
        setupWaitWallpaper = Math.max(0L, wallpaper);
    }

    /** The setup request that page shows (the touch-down copy decides a Cancel tap). */
    long setupWaitShown(int page) {
        return page == AndroidWidgetStore.PAGE ? setupWaitWidget : page == WidgetPages.WALLPAPER ? setupWaitWallpaper : 0L;
    }

    /** For a replayed raw tap: the request shown when the finger landed; -1 (nothing is sent) if it landed elsewhere. */
    private long rawSetupWaitAtDown(int page) {
        return rawDownSetupPage == page ? rawDownSetupWait : -1L;
    }

    void setSheet(Bitmap value) {
        cancelClockShortcutPress();
        clockWifiPanel=false;wifiShape=null;
        recyclePageImage();
        sheet = value;
        invalidate();
    }

    /** Supplies a single rendered page for the regular in-app external preview. */
    void setPageImage(Bitmap value) {
        Bitmap previous = pageImage;
        pageImage = value;
        if (previous != null && previous != value && !previous.isRecycled()) {
            previous.recycle();
        }
        invalidate();
    }

    /**
     * Toolkit's drawn Utilities screen and Timer/Stopwatch tab (sent after changes, when the widgets reappear and
     * every 2 s), so taps are read for the screen actually shown. Before, nothing sent them: after a Pod wake this view
     * started on the Utilities main screen while Toolkit still drew the compass calibration guide.
     */
    void syncToolModes(int timeMode, int sensorMode) {
        if (PodToolModeSync.adoptTimeMode(timeMode, timeToolMode)) {
            timeToolSelectedField = -1; timeToolValue = -1; cancelTimeToolInput(); timeToolPress.cancel();
            timeToolMode = timeMode;
        }
        int sensor = Math.max(0, Math.min(MODE_MAGNET_SETTINGS, sensorMode));
        if (sensor != sensorToolMode) {
            accuracy.leave();
            sensorToolMode = sensor;
            utilityTap.cancel(); utilityHoverTool = 0;
            if (sensor != 1) compassNorthMenu = false;
            invalidate();
        }
    }

    void setToolModes(int timeMode, int sensorMode) {
        if(timeToolMode!=Math.max(0,Math.min(2,timeMode))){timeToolSelectedField=-1;timeToolValue=-1;cancelTimeToolInput();}
        if(timeToolMode!=Math.max(0,Math.min(2,timeMode)))timeToolPress.cancel();
        timeToolMode = Math.max(0, Math.min(2, timeMode));
        sensorToolMode = Math.max(0, Math.min(MODE_MAGNET_SETTINGS, sensorMode)); // Up to Magnetometer Settings
        if (!UtilityToolArc.launcher(sensorToolMode)) accuracy.leave();
        if (sensorToolMode != 1) compassNorthMenu = false;
    }

    void setPreferredPage(int page) { preferredPage = page; invalidate(); }
    /** Observed Timer authority arrives through the current page/helper session. */
    void setTimeToolState(int mode,int selectedField,long value,boolean running) {
        if(mode<0||mode>2||selectedField<0||selectedField>2||value<0||value>TimeToolRepeat.MAX_VALUE_MS){
            timeToolSelectedField=-1;timeToolValue=-1;cancelTimeToolInput();return;
        }
        int before=timeToolRepeat.highlighted();
        timeToolMode=mode;timeToolSelectedField=selectedField;timeToolValue=value;timeToolRunning=running;
        timeToolRepeat.sync(getPage(),mode,selectedField,value,running,SystemClock.uptimeMillis());
        scheduleTimeToolRepeat();
        if(before!=timeToolRepeat.highlighted()){invalidate();host.onVisualChanged();}
    }

    private void stepTimeTool(int action) {
        host.onTimeAdjust(action,timeToolMode,timeToolSelectedField);host.onHaptic();invalidate();host.onVisualChanged();
    }

    private boolean timeToolRepeatPointer(int action,float x,float y) {
        int before=timeToolRepeat.highlighted();
        boolean consumed=timeToolRepeat.event(action,getPage(),timeToolMode,timeToolSelectedField,
                timeToolValue,timeToolRunning,x,y,SystemClock.uptimeMillis());
        if(consumed){
            scheduleTimeToolRepeat();invalidate();
            if(before!=timeToolRepeat.highlighted())host.onVisualChanged();
        }
        return consumed;
    }

    private void repeatTimeTool() {
        timeToolRepeat.tick(getPage(),timeToolMode,timeToolSelectedField,timeToolValue,timeToolRunning,SystemClock.uptimeMillis());
        scheduleTimeToolRepeat();invalidate();
    }

    private void scheduleTimeToolRepeat() {
        main.removeCallbacks(repeatTimeToolAction);
        long delay=timeToolRepeat.delay(SystemClock.uptimeMillis());
        if(delay>=0)main.postDelayed(repeatTimeToolAction,delay);
    }

    void cancelTimeToolInput() {
        timeToolRepeat.cancel();main.removeCallbacks(repeatTimeToolAction);
    }

    private void drawTimeToolFeedback(Canvas canvas) {
        TimeToolTabs.drawPressed(canvas,paint,SafeBitmapText.get(getContext()),timeToolMode,timeToolPress.highlighted());
    }
    void setNavigationState(String state){shortcutUi.navigation(state);shortcutVisual(true);}
    /** Redraws helper-drawn text after the app's system-font image replaces the bundled one. */
    void textFontChanged(){shortcutVisual(true);}

    private Bitmap renderShortcutFrame(Bitmap override) {
        Bitmap base = override != null && !override.isRecycled() ? override
                : pageImage != null && !pageImage.isRecycled() ? pageImage : sheet;
        if (base == null || base.isRecycled()) return null;
        if (shortcutFrame == null || shortcutFrame.isRecycled()) {
            if (shortcutTools != null) shortcutTools.detach();
            shortcutFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            shortcutTools = new FrameTools(shortcutFrame);
        }
        Canvas canvas = shortcutTools.canvas;
        int checkpoint = canvas.save();
        try {
            canvas.drawColor(Color.BLACK);
            int top = base == sheet ? WidgetPages.SHORTCUTS * 416 : 0;
            shortcutTools.crop.set(0, top, 416, top + 416);
            canvas.drawBitmap(base, shortcutTools.crop, feedbackDestination, paint);
            shortcutUi.pages(enabledPages);
            WidgetShortcutArtwork.draw(getContext(), canvas, shortcutUi, preferredPage);
            int save = canvas.save(); canvas.clipRect(140f, 387f, 276f, 416f);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(frameBackdrop());
            canvas.drawCircle(208f,208f,208f,paint); paint.setShader(null); canvas.restoreToCount(save);
            if (!shortcutUi.blocking()) WidgetNavigationGlyphs.drawDeckFooter(getContext(), canvas, paint, pagePosition, enabledPages.length);
            return shortcutFrame;
        } finally {
            paint.setShader(null);
            canvas.restoreToCount(checkpoint);
        }
    }

    private void shortcutVisual(boolean immediate) {
        invalidate();
        long now = SystemClock.uptimeMillis();
        if (immediate || now - lastShortcutVisualAt >= 32L) {
            main.removeCallbacks(flushShortcutVisual); lastShortcutVisualAt = now; host.onVisualChanged();
        } else if (!main.hasCallbacks(flushShortcutVisual))
            main.postDelayed(flushShortcutVisual, 32L - (now - lastShortcutVisualAt));
    }

    private boolean handleShortcutPointer(int action, float x, float y) {
        if (getPage() != WidgetPages.SHORTCUTS) return false;
        if (action == MotionEvent.ACTION_DOWN) shortcutUi.pages(enabledPages);
        return shortcutUi.event(action,x,y);
    }

    void setSketchSettings(int brushSize, int eraserSize, int brushColor,
            int backgroundColor, int lastMenu, boolean eraserSelected) {
        sketchLastMenu = lastMenu >= SKETCH_MENU_EDIT
                && lastMenu <= SKETCH_MENU_SHAPES
                ? lastMenu : SKETCH_MENU_PRIMARY;
        sketchMenu = sketchLastMenu;
        sketchEraser = eraserSelected;
        setSketchAppearance(brushSize, eraserSize, brushColor, backgroundColor);
    }

    /** Appearance can refresh while the Pod canvas is open and a tool is in use. */
    void setSketchAppearance(int brushSize, int eraserSize, int brushColor, int backgroundColor) {
        sketchBrushSize = Math.max(1f, Math.min(40f, brushSize));
        sketchEraserSize = Math.max(4f, Math.min(64f, eraserSize));
        sketchColor = 0xFF000000 | (brushColor & 0xFFFFFF);
        sketchBackground = 0xFF000000 | (backgroundColor & 0xFFFFFF);
        syncSketchHsvFromColor();
        invalidate();
    }

    void setSketchDocument(byte[] imagePng) {
        if (imagePng == null || imagePng.length == 0) return;
        Bitmap restored = android.graphics.BitmapFactory.decodeByteArray(
                imagePng, 0, imagePng.length);
        if (restored == null || restored.getWidth() != 416 || restored.getHeight() != 416) {
            if (restored != null) restored.recycle();
            return;
        }
        ensureSketchBitmaps();
        Canvas canvas = new Canvas(sketchBitmap);
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        canvas.drawBitmap(restored, 0f, 0f, paint);
        restored.recycle();
        sketchShapes.clear();
        java.util.List<SketchShape> shapes = SketchShape.fromPng(imagePng);
        if (shapes != null) sketchShapes.addAll(shapes);
        int[] recent = SketchShape.decodeColors(SketchShape.textChunk(imagePng, RECENT_CHUNK_KEY), RECENT_COLORS);
        sketchRecentCount = recent.length;
        System.arraycopy(recent, 0, sketchRecent, 0, recent.length);
        resetSketchZoom();
        clearShapeSelection();
        sketchDocumentDirty = false;
        recycleSketchStack(sketchUndo);
        recycleSketchStack(sketchRedo);
        requestSketchVisual(true);
    }

    byte[] exportSketchDocument() {
        ensureSketchBitmaps();
        ByteArrayOutputStream output = new ByteArrayOutputStream(64 * 1024);
        if (!sketchBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) return null;
        byte[] image = SketchShape.withShapes(output.toByteArray(), sketchShapes);
        if (sketchRecentCount > 0) image = SketchShape.withText(image, RECENT_CHUNK_KEY,
                SketchShape.encodeColors(sketchRecentColors()));
        return image.length > 0 && image.length <= 900_000 ? image : null;
    }

    boolean hasSketchDocumentChanges() { return sketchDocumentDirty; }
    boolean hasFinishedSketchEdit() {
        return sketchDocumentDirty && !sketchDrawing && !sketchShapeDrawing && sketchGrab == SketchShape.GRAB_NONE;
    }
    void acknowledgeSketchDocument() { sketchDocumentDirty = false; }

    // These composited frames always cover one logical Pod page. Reset both
    // rectangles here because a prior draw may have used a slice of the sheet.
    private void drawPodFrame(Canvas canvas, Bitmap frame) {
        int size = Math.min(getWidth(), getHeight());
        int left = (getWidth() - size) / 2, top = (getHeight() - size) / 2;
        source.set(0, 0, 416, 416);
        destination.set(left, top, left + size, top + size);
        canvas.drawBitmap(frame, source, destination, paint);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int page = getPage();
        boolean skipGlyph=closeAvailable() && !closeButton.shown()
                && !(page==WidgetPages.WALLPAPER && wallpaperHasPhoto());
        int saved=canvas.save();
        if(skipGlyph){
            float size=Math.min(getWidth(),getHeight()),scale=size/416f;
            float left=(getWidth()-size)/2f,top=(getHeight()-size)/2f;
            if(page!=WidgetPages.CAMERA || !PodCameraWidget.live(cameraShape)){
                int fill=canvas.save();
                canvas.translate(left,top);canvas.scale(scale,scale);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);paint.setShader(PodWidgetBackground.shader());
                canvas.drawRect(309,43,331,65,paint);
                paint.setShader(null);canvas.restoreToCount(fill);
            }
            canvas.clipOutRect(left+309*scale,top+43*scale,left+331*scale,top+65*scale);
        }
        try {
            if (page == PAGE_SKETCHPAD) {
                Bitmap frame = renderSketchpadFrame();
                source.set(0, 0, frame.getWidth(), frame.getHeight());
                int size = Math.min(getWidth(), getHeight());
                int left = (getWidth() - size) / 2;
                int top = (getHeight() - size) / 2;
                destination.set(left, top, left + size, top + size);
                canvas.drawBitmap(frame, source, destination, paint);
                return;
            }
            Bitmap image = pageImage != null && !pageImage.isRecycled() ? pageImage : sheet;
            if (page==WidgetPages.POD_SETTINGS || page==WidgetPages.WIDGET_SETUP || page==WidgetPages.WALLPAPER) {
                image = page==WidgetPages.WALLPAPER ? renderWallpaperFrame(image) : renderPodSettingsFrame(image);
                if (image != null) drawPodFrame(canvas, image);
                return;
            }
            if (page==WidgetPages.CONTROLS && pageImage!=null && !pageImage.isRecycled() && image==pageImage) {
                drawPodFrame(canvas, renderAccessFrame(pageImage));
                return;
            }
            if (page == WidgetPages.SHORTCUTS) {
                image = renderShortcutFrame(pageImage);
                if (image != null) drawPodFrame(canvas, image);
                return;
            }
            if (image == null || image.isRecycled()) return;
            if((page==2 && volumeDrag.previewPercent()>=0) || accuracyFeedback() || utilityHighlighted()!=0 || androidHandlesShown()){
                image=borrowPhysicalFrame(image);
                if(image==null)return;
                source.set(0,0,416,416);
            }else if (image == pageImage) {
                source.set(0, 0, image.getWidth(), image.getHeight());
            } else {
                int pageHeight = Math.max(1, image.getHeight() / SHEET_PAGE_COUNT);
                source.set(0, page * pageHeight, image.getWidth(), (page + 1) * pageHeight);
            }
            int size = Math.min(getWidth(), getHeight());
            int left = (getWidth() - size) / 2;
            int top = (getHeight() - size) / 2;
            destination.set(left, top, left + size, top + size);
            canvas.drawBitmap(image, source, destination, paint);
            if(page==WidgetPages.TV_REMOTE && tvPress.heldArrow()!=0){
                int original=canvas.save();
                canvas.translate(left,top);canvas.scale(size/416f,size/416f);
                RemoteFace.drawHeldArrow(canvas,tvPress.heldArrow());canvas.restoreToCount(original);
            }
            if(page==WidgetPages.CAMERA)drawCameraZoom(canvas,left,top,size);
            int highlighted=page==0 ? clockShortcutPress.highlighted(SystemClock.uptimeMillis()) : 0;
            if(page==0&&!clockWifiPanel&&highlighted!=0){
                canvas.save();canvas.translate(left,top);canvas.scale(size/416f,size/416f);
                ClockShortcutArtwork.drawIcon(canvas,paint,highlighted,true,clockWifiStatus);canvas.restore();
            }
            if(page==1&&!mediaPickerOpen&&mediaSeek.active){
                canvas.save();canvas.translate(left,top);canvas.scale(size/416f,size/416f);
                MediaSeek.draw(getContext(),canvas,mediaTimeline,mediaSeek);canvas.restore();
            }
            int mediaHighlight=page==1 ? mediaControlPress.highlighted(SystemClock.uptimeMillis()) : 0;
            if(page==1&&!mediaPickerOpen&&mediaHighlight!=0) {
                canvas.save();canvas.translate(left,top);canvas.scale(size/416f,size/416f);
                MediaWidgetArtwork.pressed(canvas,MediaWidgetLayout.actions(mediaTimeline),mediaHighlight);
                canvas.restore();
            }
            if(page==7&&(timeToolPress.highlighted()!=0||timeToolRepeat.highlighted()!=0)){
                canvas.save();canvas.translate(left,top);canvas.scale(size/416f,size/416f);
                drawTimeToolFeedback(canvas);
                canvas.restore();
            }
        } finally { canvas.restoreToCount(saved); }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float size = Math.min(getWidth(), getHeight());
        float offsetX = (getWidth() - size) / 2f;
        float offsetY = (getHeight() - size) / 2f;
        boolean over = flipped() && !replayingRawMedia;  // Replayed raw touches were turned over already
        float x = flip(over, (event.getX() - offsetX) * 416f / Math.max(1f, size));
        float y = flip(over, (event.getY() - offsetY) * 416f / Math.max(1f, size));
        if(!replayingRawMedia && closeButton.pointer(event.getActionMasked(),x,y,closeAvailable()&&!cameraStopAt(x,y),this::closeDeck))return true;
        if(!replayingRawMedia&&(getPage()==WidgetPages.BLUETOOTH_MOUSE||bluetoothClaimed||bluetoothQuarantined)){
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_CANCEL){
                boolean consumed=bluetoothClaimed||bluetoothQuarantined;
                cancelPodBluetoothInput();bluetoothPhysicalCount=0;bluetoothQuarantined=false;
                if(consumed)return true;
            }else{
                int omitted=action==MotionEvent.ACTION_POINTER_UP?event.getActionIndex():-1;
                int count=action==MotionEvent.ACTION_UP?0:event.getPointerCount()-(omitted>=0?1:0);
                if(count>PodBluetoothTouchFrame.MAX_CONTACTS){cancelPodBluetoothInput();return true;}
                int[] ids=new int[count];float[] xs=new float[count],ys=new float[count];
                for(int i=0,at=0;i<event.getPointerCount()&&at<count;i++){
                    if(i==omitted)continue;
                    ids[at]=event.getPointerId(i);xs[at]=(event.getX(i)-offsetX)*416f/Math.max(1f,size);
                    ys[at]=(event.getY(i)-offsetY)*416f/Math.max(1f,size);at++;
                }
                if(handleBluetoothFrame(Integer.MAX_VALUE,++bluetoothLocalSequence,event.getEventTime(),true,ids,xs,ys))return true;
            }
        }
        // Completed raw gestures have no authority to invent a new Remote Controls finger-down.
        if(!replayingRawMedia&&bluetoothControlPointer(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y))return true;
        if(!replayingRawMedia&&connectedBluetoothPad())return true;
        if(!replayingRawMedia&&timeToolRepeatPointer(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),x,y))return true;
        if(!replayingRawMedia&&event.getActionMasked()==MotionEvent.ACTION_DOWN)noteIndicatorTouch();
        if(!replayingRawMedia&&handlePodSettingsPointer(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y))return true;
        if(!replayingRawMedia&&handleWallpaperPointer(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y))return true;
        if(!replayingRawMedia&&handleRemotePointer(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y))return true;
        timeToolPointer(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),x,y);
        mediaControlPointer(event.getActionMasked(),x,y);
        if(handleAndroidResizePointer(event.getPointerCount()>1?MotionEvent.ACTION_CANCEL:event.getActionMasked(),x,y))return true;
        if(handleAccessPointer(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y))return true;
        if(handleNavigationPointer(event.getActionMasked(),x,y)){rawNavigationConsumed=true;return true;}
        if(handleDebuggingPointer(event.getPointerCount()>1?MotionEvent.ACTION_POINTER_DOWN:event.getActionMasked(),x,y))return true;
        if (event.getPointerCount() > 1) shortcutUi.invalidateContact();
        if(handleShortcutPointer(event.getActionMasked(),x,y))return true;
        if(handleUtilityPointer(UtilitiesAwakeControl.pointerAction(event.getActionMasked(),event.getPointerCount()),x,y))return true;
        if(handleVolumePointer(event.getActionMasked(),x,y))return true;
        if (getPage() == PAGE_SKETCHPAD) {
            handleRawPointer(event.getActionMasked(), x, y);
            return true;
        }
        if(getPage()==1&&!mediaPickerOpen&&mediaSeek.event(event.getActionMasked(),x,y,mediaTimeline,host::onMediaSeek)){
            main.removeCallbacks(mediaHoldAction);pressedMediaAction=-1;invalidate();return true;
        }
        clockShortcutPointer(event.getActionMasked(),x,y);
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = x;
            downY = y;
            // The picture the finger landed on (a replayed raw tap landed before this replay).
            downSetupWait = replayingRawMedia ? rawSetupWaitAtDown(getPage()) : setupWaitShown(getPage());
            wifiDownShape=wifiShape==null?null:wifiShape.clone();
            downLgRows=lgRows;
            pressedMediaAction = getPage() == 1 && !mediaPickerOpen ? mediaActionAt(x, y) : -1;
            pressedMediaToken=replayingRawMedia?rawMediaToken:MediaCommandIdentity.token(mediaTimeline);
            pressedMediaSource=replayingRawMedia?rawMediaSource:MediaWidgetLayout.sourceIdentity(mediaTimeline);
            if(!mediaCommandCurrent(pressedMediaToken,pressedMediaSource))pressedMediaAction=-1;
            mediaLongPressTriggered = false;
            if (pressedMediaAction > 0) {
                main.removeCallbacks(mediaHoldAction);
                main.postDelayed(mediaHoldAction, MEDIA_HOLD_MS);
            }
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            if (pressedMediaAction > 0 && mediaActionAt(x, y) != pressedMediaAction) {
                main.removeCallbacks(mediaHoldAction);
                pressedMediaAction = -1;
            }
            return true;
        }
        if (event.getActionMasked() != MotionEvent.ACTION_UP
                && event.getActionMasked() != MotionEvent.ACTION_CANCEL) return true;
        int armedMediaAction = pressedMediaAction;
        String armedMediaToken=pressedMediaToken;
        boolean mediaCommandValid=mediaCommandCurrent(armedMediaToken,pressedMediaSource);
        pressedMediaToken="";pressedMediaSource="";
        boolean mediaWasHeld = mediaLongPressTriggered;
        main.removeCallbacks(mediaHoldAction);
        pressedMediaAction = -1;
        mediaLongPressTriggered = false;
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) return true;
        float dx = x - downX;
        float dy = y - downY;
        if(getPage()==1 && distance(x,y,320f,54f)>=34f){
            if(mediaConsentToken!=0){
                int consent=MediaSourcePicker.consentAction(x,y,dx,dy);
                if(consent>=0)host.onWidgetAction(consent==MediaSourcePicker.ALLOW?mediaConsentToken:consent);
                return true;
            }
            int pickerAction=MediaSourcePicker.actionAt(mediaPickerOpen,mediaTimeline,x,y,dx,dy);
            pickerAction=WebOsWidgetPicker.tapped(pickerAction,downLgRows,lgRows);
            if(pickerAction>=80){cancelMediaControlPress();cancelMediaSeekPreview();if(pickerAction!=87 && !WebOsWidgetPicker.token(pickerAction))mediaPickerOpen=pickerAction==80||pickerAction==82||pickerAction==83;host.onWidgetAction(pickerAction);return true;}
            if(mediaPickerOpen)return true;
        }
        boolean utilityDetail = getPage() == 3
                && isLiveUtility(sensorToolMode);
        boolean androidEditing = getPage() == AndroidWidgetStore.PAGE && androidEditMode != 0;
        // A sideways swipe that starts on or near a slider never turns the page.
        if (Math.abs(dx) > SWIPE_THRESHOLD && Math.abs(dx) > Math.abs(dy) && sliderGuards(downX, downY)) return true;
        if (!utilityDetail && !androidEditing && Math.abs(dx) > SWIPE_THRESHOLD
                && Math.abs(dx) > Math.abs(dy)) {
            if (getPage() == 3) { // Always back to the Utilities main screen (Toolkit may be drawing a tool)
                sensorToolMode = 0;
                host.onWidgetAction(ACTION_SENSOR_BACK);
            }
            remoteChildPage=-1;podSettingsChildPage=-1;
            pagePosition = (pagePosition
                    + (dx < 0f ? 1 : enabledPages.length - 1)) % enabledPages.length;
            activateCurrentPage();
            host.onHaptic();
            host.onPageChanged();
            invalidate();
            return true;
        }
        if (getPage() == WidgetPages.CAMERA) {
            // Live video: a tap toggles the controls or takes a photo; close and the footer still work.
            int cameraAction = PodCameraWidget.tapAction(cameraShape, downX, downY, x, y);
            if (cameraAction != 0) {
                host.onWidgetAction(cameraAction);
                if (cameraAction != PodCameraWidget.TOGGLE) host.onHaptic();
                return true;
            }
            if (PodCameraWidget.chromeHidden(cameraShape)) return true;
        }
        if (y > 350f) {
            if(getPage()==0 && clockWifiPanel){
                int action=PodWifiPanel.tapAction(wifiDownShape,downX,downY,x,y);
                if(action!=0){host.onWidgetAction(action);host.onHaptic();}
                return true;
            }
            // Empty footer taps are read-only, never a hidden direct-page selector.
            return true;
        }
        int page = getPage();
        if(page==WidgetPages.WALLPAPER){
            // No photo yet: the choose-photo target opens the photo picker on the external display.
            // Change photo page: the same target, plus Keep current photo below its hint.
            if(!wallpaperHasPhoto()&&distance(x,y,downX,downY)<22f){
                boolean changing=wallpaperChanging();
                if(PodWallpaperLayout.keepHit(downX,downY)&&PodWallpaperLayout.keepHit(x,y)){
                    // The same pill: Keep current photo while changing, Cancel while a first photo waits for a
                    // display (with the request it showed: only that one is cancelled).
                    if(changing)host.onWidgetAction(PodWallpaperLayout.ACTION_KEEP);
                    else if(downSetupWait>=0)host.onSetupCancel(WidgetPages.WALLPAPER,downSetupWait);
                    host.onHaptic();
                }else if(PodWallpaperLayout.chooseHit(downX,downY,changing)&&PodWallpaperLayout.chooseHit(x,y,changing)){
                    host.onWidgetAction(PodWallpaperLayout.ACTION_CHOOSE);host.onHaptic();
                }
            }
            return true;
        }
        if(page==WidgetPages.CONTROLS){
            int action=PodAccessEntry.actionAt(downX,downY);
            if(action!=0&&action==PodAccessEntry.actionAt(x,y)&&Math.hypot(x-downX,y-downY)<18){host.onWidgetAction(action);host.onHaptic();}
        }else if (page == 0) {
            int action = clockWifiPanel ? PodWifiPanel.tapAction(
                    wifiDownShape, downX, downY, x, y)
                    : ClockShortcuts.tapAction(downX, downY, x, y);
            if (action == ClockShortcuts.CAST) {
                host.onHaptic();
                host.onWidgetAction(action);
            } else if (action == ClockShortcuts.WIFI) {
                // Keep the visible Clock's targets until a browser frame is presented.
                host.onHaptic();
                host.onWidgetAction(action);
            } else if (action != 0) {
                host.onHaptic();
                host.onWidgetAction(action);
            }
        } else if (page == 7) {
            int action=TimeToolLayout.tapAction(timeToolMode,downX,downY,x,y);
            if(action != 0&&action!=ACTION_TIME_MINUS&&action!=ACTION_TIME_PLUS) {
                if(action==ACTION_TIME_TIMER || action==ACTION_TIME_STOPWATCH) timeToolMode=action;
                host.onWidgetAction(action);
                host.onHaptic();
            }
        } else if (page == 1) {
            int mediaAction = mediaActionAt(x, y);
            if (!mediaWasHeld && mediaAction > 0 && mediaAction == armedMediaAction
                    && distance(x, y, downX, downY) <= 22f && mediaCommandValid) {
                host.onMediaAction(armedMediaToken,mediaAction);
            }
        } else if (page == AndroidWidgetStore.PAGE) {
            if (distance(x, y, downX, downY) > 22f) return true;
            // Cancel under the waiting hint only on the "+ Add widget" page (no widget set up).
            int action = AndroidWidgetControls.actionAt(androidEditMode, x, y, !AndroidWidgetResize.canRemove(androidShape));
            if (!AndroidWidgetResize.allows(androidShape, action)) action = 0;
            if (action != 0) {
                int next = AndroidWidgetControls.nextMode(androidEditMode, action);
                boolean changed = next != androidEditMode;
                androidEditMode = next;
                // Cancel carries the setup request the page showed when the finger went down.
                if (action == AndroidWidgetControls.SETUP_CANCEL) { if (downSetupWait >= 0) host.onSetupCancel(AndroidWidgetStore.PAGE, downSetupWait); }
                else host.onWidgetAction(action);
                host.onHaptic();
                if (changed) { invalidate(); host.onVisualChanged(); }
            }
        } else if (page == 3) {
            if (sensorToolMode == 1 && compassNorthMenu) {
                // The open north menu owns the page: a row chooses, anything else (back included) closes it.
                compassNorthMenu = false;
                if (distance(x, y, downX, downY) < 22f) {
                    int row = CompassNorth.rowAt(x, y);
                    host.onWidgetAction(row == CompassNorth.ROW_MAGNETIC ? ACTION_COMPASS_MAGNETIC
                            : row == CompassNorth.ROW_TRUE ? ACTION_COMPASS_TRUE : ACTION_COMPASS_NORTH_CLOSE);
                    host.onHaptic();
                } else host.onWidgetAction(ACTION_COMPASS_NORTH_CLOSE);
            } else if (sensorToolMode == 1 && CompassNorth.boxHit(x, y) && CompassNorth.boxHit(downX, downY)
                    && distance(x, y, downX, downY) < 22f) {
                compassNorthMenu = true;
                host.onWidgetAction(ACTION_COMPASS_NORTH_MENU);
                host.onHaptic();
            } else if (sensorToolMode == MODE_COMPASS_GUIDE) {
                if (distance(x, y, 96f, 54f) < 34f
                        || (x >= 128f && x <= 288f && y >= 301f && y <= 349f)) {
                    sensorToolMode = 1;
                    host.onWidgetAction(ACTION_SENSOR_OPEN_COMPASS);
                    host.onHaptic();
                }
            } else if (sensorToolMode == MODE_SOUND_SETTINGS) {
                // Meter Settings: back returns to the meter (the microphone keeps running there).
                if (distance(x, y, 96f, 54f) < 34f) {
                    sensorToolMode = 3;
                    host.onWidgetAction(SoundMeterLayout.ACTION_SETTINGS_BACK);
                    host.onHaptic();
                } else {
                    int action = SoundMeterLayout.settingsTap(downX, downY, x, y);
                    if (action != 0) {
                        host.onWidgetAction(action);
                        host.onHaptic();
                    }
                }
            } else if (sensorToolMode == MODE_MAGNET_SETTINGS) {
                // Magnetometer Settings: back returns to the meter (the magnetometer keeps running there).
                if (distance(x, y, 96f, 54f) < 34f) {
                    sensorToolMode = 4;
                    host.onWidgetAction(MagnetLayout.ACTION_SETTINGS_BACK);
                    host.onHaptic();
                } else {
                    int action = MagnetLayout.settingsTap(downX, downY, x, y);
                    if (action != 0) {
                        host.onWidgetAction(action);
                        host.onHaptic();
                    }
                }
            } else if (sensorToolMode >= 1 && sensorToolMode <= 4
                    && distance(x, y, 96f, 54f) < 34f) {
                sensorToolMode = 0;
                host.onWidgetAction(ACTION_SENSOR_BACK);
                host.onHaptic();
            } else if (sensorToolMode == 0 || sensorToolMode >= 5) {
                // Launcher icon/label contacts are handled above, once, on release.
            } else if (sensorToolMode == 1 && distance(x, y, downX, downY) < 22f
                    && ((x >= 100f && x <= 316f && y >= 108f && y <= 350f)
                        || (CompassCalibrate.hit(x, y) && CompassCalibrate.hit(downX, downY)))) {
                // The dial or the fixed lower-right Calibrate button opens the calibration guide.
                sensorToolMode = MODE_COMPASS_GUIDE;
                host.onWidgetAction(ACTION_COMPASS_GUIDE);
                host.onHaptic();
            } else if (sensorToolMode == 2 && x >= 88f && x <= 328f
                    && y >= 294f && y <= 345f) {
                host.onWidgetAction(ACTION_SENSOR_CALIBRATE);
                host.onHaptic();
            } else if (sensorToolMode == 3 && x >= 146f && x <= 270f
                    && y >= 150f && y <= 244f) {
                host.onWidgetAction(ACTION_METER_PAUSE_TOGGLE);
                host.onHaptic();
            } else if (sensorToolMode == 3) {
                // Buttons below the arc with the settings gear between them; "Fix access" only on its
                // drawn button. Down and up must land on the same button.
                int button = SoundMeterLayout.tap(downX, downY, x, y);
                if (button == SoundMeterLayout.RESET) {
                    host.onWidgetAction(ACTION_SOUND_RESET);
                    host.onHaptic();
                } else if (button == SoundMeterLayout.WEIGHTING) {
                    host.onWidgetAction(ACTION_SOUND_WEIGHTING);
                    host.onHaptic();
                } else if (button == SoundMeterLayout.SETTINGS) {
                    sensorToolMode = MODE_SOUND_SETTINGS;
                    host.onWidgetAction(SoundMeterLayout.ACTION_SETTINGS);
                    host.onHaptic();
                } else if (button == SoundMeterLayout.FIX) {
                    host.onWidgetAction(ACTION_SOUND_FIX_PERMISSION);
                    host.onHaptic();
                }
            } else if (sensorToolMode == 4) {
                // Buttons below the arc like the Sound Meter: SET BASELINE, gear, ALERT; the gauge pauses.
                int button = MagnetLayout.tap(downX, downY, x, y);
                if (button == MagnetLayout.BASELINE) {
                    host.onWidgetAction(ACTION_MAGNET_BASELINE);
                    host.onHaptic();
                } else if (button == MagnetLayout.ALERT) {
                    host.onWidgetAction(MagnetLayout.ACTION_ALERT_TOGGLE);
                    host.onHaptic();
                } else if (button == MagnetLayout.SETTINGS) {
                    sensorToolMode = MODE_MAGNET_SETTINGS;
                    host.onWidgetAction(MagnetLayout.ACTION_SETTINGS);
                    host.onHaptic();
                } else if (MagnetLayout.pauseArea(x, y) && MagnetLayout.pauseArea(downX, downY)
                        && distance(x, y, downX, downY) < 22f) {
                    host.onWidgetAction(ACTION_METER_PAUSE_TOGGLE);
                    host.onHaptic();
                }
            }
        }
        return true;
    }

    /**
     * Whether a sideways swipe starting here stays on the page because it began on or near a slider: the camera's
     * open picture panel, the Pod brightness slider, the media seek bar, the volume arc.
     */
    boolean sliderGuards(float x, float y) {
        int page = getPage();
        if (page == WidgetPages.CAMERA) return PodCameraWidget.panelGuards(cameraShape, x, y);
        if (page == WidgetPages.POD_SETTINGS) return PodSettingsLayout.sliderGuards(x, y);
        if (page == 1) return !mediaPickerOpen && MediaSeek.available(mediaTimeline) && MediaSeek.guards(mediaTimeline, x, y);
        if (page == 2) return PodVolumeArc.guards(x, y);
        return false;
    }

    int getPage() {
        int page=enabledPages[Math.max(0, Math.min(pagePosition, enabledPages.length - 1))];
        if(page==WidgetPages.POD_SETTINGS&&(podSettingsChildPage==WidgetPages.DEBUGGING
                ||podSettingsChildPage==WidgetPages.CONTROLS||podSettingsChildPage==WidgetPages.WIDGET_SETUP))return podSettingsChildPage;
        return page==WidgetPages.REMOTE_CONTROLS&&(remoteChildPage==1||remoteChildPage==WidgetPages.BLUETOOTH_MOUSE||remoteChildPage==WidgetPages.TV_REMOTE)
                ?remoteChildPage:page;
    }

    private boolean handlePodSettingsPointer(int action,float x,float y) {
        int page=getPage();
        boolean childModal=page==WidgetPages.DEBUGGING&&debuggingShape!=null
                &&debuggingShape.length>0&&debuggingShape[0]!=0;
        boolean accessOwns=page==WidgetPages.CONTROLS&&PodAccessFrame.valid(accessTargets)
                &&(accessTargets[1]!=0||PodAccessFrame.hit(accessTargets,x,y)!=0);
        int pressPage=childModal||accessOwns?-1:page;
        int before=podSettingsPress.highlighted(),preview=podSettingsPress.previewPercent();
        boolean consumed=podSettingsPress.event(action,pressPage,x,y,podSettingsState.brightnessAvailable(),
                podSettingsState.brightnessResetAvailable(),podSettingsState.standbyChangeable,(accepted,value)->{
            int target=accepted==PodSettingsLayout.OPEN_DEBUGGING?WidgetPages.DEBUGGING
                    :accepted==PodSettingsLayout.OPEN_ACCESS?WidgetPages.CONTROLS
                    :accepted==PodSettingsLayout.OPEN_SETUP||accepted==PodSettingsLayout.OPEN_CAPTURE?WidgetPages.WIDGET_SETUP
                    :accepted==PodSettingsLayout.BACK?WidgetPages.POD_SETTINGS:-1;
            if(target>=0){
                podSettingsChildPage=target==WidgetPages.POD_SETTINGS?-1:target;
                activateCurrentPage();
                // Screenshot & camera styles is drawn on the Widget setup child page; Back returns to the hub.
                if(accepted==PodSettingsLayout.OPEN_CAPTURE)podSettingsPress.openCapture();
                host.onPageChanged();invalidate();
            }else host.onPodSettingsAction(accepted,value);
            host.onHaptic();
        });
        boolean sliding=podSettingsPress.highlighted()==PodSettingsLayout.BRIGHTNESS;
        if(sliding&&action==MotionEvent.ACTION_DOWN)sliderStats.start(SystemClock.uptimeMillis());
        if(sliding&&action==MotionEvent.ACTION_MOVE)sliderStats.moves++;
        if(before!=podSettingsPress.highlighted()||preview!=podSettingsPress.previewPercent()){
            // While the slider moves, redraw at most once per frame with the latest position.
            if(sliding&&action==MotionEvent.ACTION_MOVE)podSettingsSliderVisual();
            else{main.removeCallbacks(flushPodSettingsSliderVisual);invalidate();podSettingsVisual();}
        }
        if(before==PodSettingsLayout.BRIGHTNESS&&!sliding)sliderStats.finish(SystemClock.uptimeMillis());
        return consumed;
    }

    /** One slider redraw per display frame (the Pod panel runs at 45 Hz). */
    private static final long SLIDER_FRAME_MS = 22L;
    private long lastPodSettingsSliderVisualAt;
    private final Runnable flushPodSettingsSliderVisual = () -> {
        if(podSettingsPress.highlighted()!=PodSettingsLayout.BRIGHTNESS)return;
        invalidate();podSettingsVisual();
    };
    private void podSettingsSliderVisual() {
        long now=SystemClock.uptimeMillis();
        if(now-lastPodSettingsSliderVisualAt>=SLIDER_FRAME_MS){
            main.removeCallbacks(flushPodSettingsSliderVisual);
            invalidate();podSettingsVisual();
        } else if(!main.hasCallbacks(flushPodSettingsSliderVisual)) {
            main.postDelayed(flushPodSettingsSliderVisual,SLIDER_FRAME_MS-(now-lastPodSettingsSliderVisualAt));
        }
    }
    private void podSettingsVisual() {
        long started=SystemClock.uptimeMillis();
        lastPodSettingsSliderVisualAt=started;
        host.onVisualChanged();
        sliderStats.redraw(SystemClock.uptimeMillis()-started);
    }
    /** DEBUG summary of one slider drag: touch moves, redraws and how long the redraws took. */
    private final SliderStats sliderStats=new SliderStats();
    private static final class SliderStats {
        long startedAt=-1,redrawTotal,redrawMax; int moves,redraws;
        void start(long now){startedAt=now;moves=redraws=0;redrawTotal=redrawMax=0;}
        void redraw(long ms){if(startedAt<0)return;redraws++;redrawTotal+=ms;redrawMax=Math.max(redrawMax,ms);}
        void finish(long now){
            if(startedAt<0)return;
            if(BuildConfig.DIAGNOSTICS)android.util.Log.i("INAIRSlider","drag moves="+moves+" redraws="+redraws
                    +" avgRedrawMs="+(redraws==0?0:redrawTotal/redraws)+" maxRedrawMs="+redrawMax
                    +" durationMs="+(now-startedAt));
            startedAt=-1;
        }
    }

    /** Turns to Remote Controls or one of its pages from another of them. */
    void openRemotePage(int page){
        if(!WidgetPages.isRemotePage(getPage()))return;
        remoteChildPage=page==WidgetPages.REMOTE_CONTROLS?-1:page;
        activateCurrentPage();host.onPageChanged();invalidate();
    }

    private boolean handleRemotePointer(int action,float x,float y){
        if(bluetoothSettingsTouchMode)return false;
        if(getPage()==WidgetPages.TV_REMOTE && tvPress.event(action,x,y,tvKeys,host::onWidgetAction)){invalidate();return true;}
        int before=remotePress.highlighted();
        boolean consumed=remotePress.event(action,getPage(),x,y,accepted->{
            if(accepted==RemoteControlsLayout.MENU&&getPage()==1&&mediaPickerOpen){
                cancelMediaControlPress();cancelMediaSeekPreview();mediaPickerOpen=false;
                host.onWidgetAction(81);host.onHaptic();invalidate();return;
            }
            int target=RemoteControlsControl.destination(accepted);
            if(target>=0)openRemotePage(target);
            else if(accepted==1903&&getPage()==WidgetPages.REMOTE_CONTROLS)host.onWidgetAction(accepted);
            host.onHaptic();
        });
        if(before!=remotePress.highlighted()){invalidate();host.onVisualChanged();}
        return consumed;
    }

    void cancelRemoteControlInput(){remotePress.cancel();tvPress.cancel();}

    private int mediaActionAt(float x, float y) {
        long flags=MediaWidgetLayout.actions(mediaTimeline);
        int action=MediaWidgetLayout.actionAt(x,y,flags);
        return MediaWidgetLayout.enabled(action,flags)?action:-1;
    }

    private static int openAction(int tool) {
        return switch (tool) {
            case 1 -> ACTION_SENSOR_OPEN_COMPASS;
            case 2 -> ACTION_SENSOR_OPEN_LEVEL;
            case 3 -> ACTION_SENSOR_OPEN_SOUND;
            default -> ACTION_SENSOR_OPEN_MAGNET;
        };
    }

    void volumeKey(int direction){
        if(flipped())direction=-direction;  // Turned over, the Volume buttons are the other way round
        if(getPage()==WidgetPages.SHORTCUTS&&shortcutUi.volumeKey(direction))return;
        cyclePage(direction);
    }

    // Page restoration, page-list changes and waking also call onPageChanged. Only user navigation comes here.
    private void cameraEntry(int previous) {
        if (previous != WidgetPages.CAMERA && getPage() == WidgetPages.CAMERA)
            host.onWidgetAction(PodCameraWidget.ENTER_CAMERA);
    }

    void cyclePage(int direction) {
        if(getPage()==WidgetPages.SHORTCUTS&&shortcutUi.blocking())return;
        int previous = getPage();
        if (getPage() == 3) { // Always back to the Utilities main screen (Toolkit may be drawing a tool)
            sensorToolMode = 0;
            host.onWidgetAction(ACTION_SENSOR_BACK);
        }
        remoteChildPage=-1;podSettingsChildPage=-1;
        pagePosition = (pagePosition
                + (direction >= 0 ? 1 : enabledPages.length - 1)) % enabledPages.length;
        activateCurrentPage();
        host.onPageChanged();
        cameraEntry(previous);
        invalidate();
    }

    /** A held Volume button may jump (not while Arrange or the options menu owns the keys, or with one page). */
    boolean canJumpToEdge(){
        return enabledPages.length>1&&!(getPage()==WidgetPages.SHORTCUTS&&shortcutUi.blocking());
    }

    /** Volume Up held = first page, Volume Down held = last page (closes a child page like a page change). */
    void jumpToEdge(boolean first){
        if(!canJumpToEdge())return;
        int previous = getPage();
        if (getPage() == 3) { // Always back to the Utilities main screen (Toolkit may be drawing a tool)
            sensorToolMode = 0;
            host.onWidgetAction(ACTION_SENSOR_BACK);
        }
        remoteChildPage=-1;podSettingsChildPage=-1;
        pagePosition=first?0:enabledPages.length-1;
        activateCurrentPage();
        host.onPageChanged();
        cameraEntry(previous);
        invalidate();
    }

    boolean showPage(int pageId) {
        pageId=WidgetPages.deckPage(pageId);
        for (int index = 0; index < enabledPages.length; index++) {
            if (enabledPages[index] != pageId) continue;
            if (getPage() == 3) { // Always back to the Utilities main screen (Toolkit may be drawing a tool)
                sensorToolMode = 0;
                host.onWidgetAction(ACTION_SENSOR_BACK);
            }
            remoteChildPage=-1;podSettingsChildPage=-1;pagePosition = index;
            activateCurrentPage();
            host.onPageChanged();
            invalidate();
            return true;
        }
        return false;
    }

    void setEnabledPages(int[] pageIds) {
        // Repeated host snapshots are already canonical. Still complete pending shortcut acknowledgements.
        if (java.util.Arrays.equals(enabledPages,pageIds)) { shortcutUi.acknowledge(enabledPages); return; }
        int current = getPage();
        int[] sanitized = sanitizePages(pageIds);
        if (java.util.Arrays.equals(enabledPages, sanitized)) { shortcutUi.acknowledge(sanitized); return; }
        navigationContact.cancel();
        enabledPages = sanitized;
        pagePosition = 0;
        for (int index = 0; index < enabledPages.length; index++) {
            if (enabledPages[index] == WidgetPages.deckPage(current)) {
                pagePosition = index;
                break;
            }
        }
        if(!WidgetPages.isRemotePage(getPage()))remoteChildPage=-1;
        if(!WidgetPages.isPodSettingsPage(getPage()))podSettingsChildPage=-1;
        if (current != getPage()) activateCurrentPage();
        shortcutUi.acknowledge(enabledPages);
        invalidate();
    }

    private void updateShortcutOrder(int[] ordered) {
        int current = getPage(); enabledPages = ordered.clone();
        pagePosition = Math.max(0, WidgetShortcutOrder.indexOf(enabledPages, WidgetPages.deckPage(current)));
        shortcutVisual(true);
    }

    private static int[] sanitizePages(int[] values) {
        int[] pages=WidgetPages.deckOrder(values);
        return pages.length==0?new int[]{0}:pages;
    }

    void handleRawHold(float x, float y, long durationMs) {
        if(rawCloseConsumed||rawRemoteConsumed||rawPodSettingsConsumed||rawTimeToolConsumed)return;
        if(rawAccessConsumed || rawDebuggingConsumed || rawShortcutConsumed || rawSeekConsumed || rawSketchConsumed || rawNavigationConsumed || rawVolumeConsumed || rawUtilityConsumed)return;
        if (getPage() != 1 || mediaPickerOpen || !rawMediaContact
                || !mediaCommandCurrent(rawMediaToken,rawMediaSource)) return;
        int action = mediaActionAt(x, y);
        if (action < 0 || action!=rawMediaDownAction) return;
        if (action != rawHoldAction) {
            rawHoldAction = action;
            rawTrackLastAt = 0L;
        }
        if (action == 1) {
            if (rawTrackLastAt == 0L) {
                rawTrackLastAt = durationMs;
                host.onMediaAction(rawMediaToken,MediaWidgetLayout.held(1,MediaWidgetLayout.actions(mediaTimeline)));
            }
            return;
        }
        if(rawTrackLastAt>0 && !MediaWidgetLayout.repeats(action,MediaWidgetLayout.actions(mediaTimeline)))return;
        if ((action == 2 || action == 3) && rawTrackLastAt > 0L
                && durationMs - rawTrackLastAt < MEDIA_TRACK_REPEAT_MS) return;
        rawTrackLastAt = durationMs;
        host.onMediaAction(rawMediaToken,action);
    }

    void handleRawGesture(float startX, float startY, float endX, float endY,
            long durationMs) {
        try {
            if(rawCloseConsumed){rawCloseConsumed=false;return;}
            if(rawTimeToolConsumed){rawTimeToolConsumed=false;return;}
            if(rawPodSettingsConsumed){rawPodSettingsConsumed=false;return;}
            if(rawWallpaperConsumed){rawWallpaperConsumed=false;return;}
            if(rawRemoteConsumed){rawRemoteConsumed=false;return;}
            if(rawBluetoothConsumed){rawBluetoothConsumed=false;return;}
            if(getPage()==WidgetPages.BLUETOOTH_MOUSE&&bluetoothActive
                    &&(bluetoothSettingsTouchMode||connectedBluetoothPad()||BluetoothMouseLayout.actionAt(
                    bluetoothPickerOpen,bluetoothRowCount,startX,startY)!=0))return;
            if(rawAccessConsumed){rawAccessConsumed=false;return;}
            if(rawCameraConsumed){rawCameraConsumed=false;return;}
            if(rawAndroidConsumed){rawAndroidConsumed=false;return;}
            // A tap that began before the camera page changed (for example before the Allow prompt
            // appeared) is not a tap on the new page.
            if(getPage()==WidgetPages.CAMERA&&Math.hypot(endX-startX,endY-startY)<=12f
                    &&!java.util.Arrays.equals(cameraDownShape,cameraShape))return;
            if(rawDebuggingConsumed){rawDebuggingConsumed=false;return;}
            if(rawShortcutConsumed){rawShortcutConsumed=false;return;}
            if(rawUtilityConsumed){rawUtilityConsumed=false;return;}
            if(rawVolumeConsumed){rawVolumeConsumed=false;return;}
            if(rawNavigationConsumed){rawNavigationConsumed=false;rawSketchConsumed=false;return;}
            if(rawSketchConsumed){rawSketchConsumed=false;return;}
            if(rawSeekConsumed){rawSeekConsumed=false;return;}
            if (getPage() == PAGE_SKETCHPAD) return;
            int startAction = getPage() == 1 ? mediaActionAt(startX, startY) : -1;
            int endAction = getPage() == 1 ? mediaActionAt(endX, endY) : -1;
            if(getPage()==1&&startAction>0&&(!rawMediaContact
                    ||rawMediaDownAction!=startAction||!mediaCommandCurrent(rawMediaToken,rawMediaSource)))return;
            // A hold that already sent its command never taps as well, however short the release says it was.
            boolean completedMediaHold = !mediaPickerOpen && startAction > 0 && startAction == endAction
                    && (durationMs >= MEDIA_HOLD_MS || rawHoldAction == startAction);
            rawHoldAction = -1;
            rawTrackLastAt = 0L;
            if (completedMediaHold) return;
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN,
                    startX, startY, 0);
            MotionEvent up = MotionEvent.obtain(now, now + 16L, MotionEvent.ACTION_UP,
                    endX, endY, 0);
            replayingRawMedia=true;
            try{onTouchEvent(down);onTouchEvent(up);}
            finally{replayingRawMedia=false;down.recycle();up.recycle();}
        } finally {rawMediaContact=false;rawHoldAction=-1;rawTrackLastAt=0L;}
    }

    private static float flip(boolean over, float v){ return over ? 416f - v : v; }

    void handleRawPointer(int action, float x, float y) {
        if(flipped()){x=416f-x;y=416f-y;}
        if(action==MotionEvent.ACTION_DOWN){
            rawCloseConsumed=false;rawBluetoothConsumed=false;rawRemoteConsumed=false;
            rawPodSettingsConsumed=false;rawTimeToolConsumed=false;rawWallpaperConsumed=false;
            rawAccessConsumed=false;
            rawDebuggingConsumed=false;
            rawShortcutConsumed=false;
            rawSeekConsumed=false;
            rawSketchConsumed=getPage()==PAGE_SKETCHPAD;
            rawNavigationConsumed=false;
            rawVolumeConsumed=false;
            rawUtilityConsumed=false;
            rawCameraConsumed=false;
            rawAndroidConsumed=false;
            rawDownSetupPage=getPage();
            rawDownSetupWait=setupWaitShown(rawDownSetupPage);
            noteIndicatorTouch();
        }
        if(closeButton.pointer(action,x,y,closeAvailable()&&!cameraStopAt(x,y),this::closeDeck)){rawCloseConsumed=true;return;}
        if(bluetoothControlPointer(action,x,y))return;
        if(connectedBluetoothPad())return;
        if(timeToolRepeatPointer(action,x,y)){rawTimeToolConsumed=true;return;}
        if(handlePodSettingsPointer(action,x,y)){rawPodSettingsConsumed=true;return;}
        if(handleRemotePointer(action,x,y)){rawRemoteConsumed=true;return;}
        if(action==MotionEvent.ACTION_DOWN){
            rawMediaContact=getPage()==1&&!mediaPickerOpen;
            rawMediaDownAction=rawMediaContact?mediaActionAt(x,y):-1;
            rawMediaToken=MediaCommandIdentity.token(mediaTimeline);
            rawMediaSource=MediaWidgetLayout.sourceIdentity(mediaTimeline);
            rawHoldAction=-1;rawTrackLastAt=0L;
        } else if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                ||action==MotionEvent.ACTION_POINTER_UP
                ||(action==MotionEvent.ACTION_MOVE&&rawMediaDownAction>0
                    &&mediaActionAt(x,y)!=rawMediaDownAction)) {
            rawMediaContact=false;rawHoldAction=-1;rawTrackLastAt=0L;
        }
        if(action==MotionEvent.ACTION_DOWN){
            cameraDownShape=cameraShape==null?null:cameraShape.clone();
        }
        if(handleAndroidResizePointer(action,x,y)){rawAndroidConsumed=true;return;}
        if(handleCameraPointer(action,x,y)){rawCameraConsumed=true;return;}
        if(handleAccessPointer(action,x,y)){rawAccessConsumed=true;return;}
        if(handleNavigationPointer(action,x,y)){rawNavigationConsumed=true;return;}
        if(handleWallpaperPointer(action,x,y)){rawWallpaperConsumed=true;return;}
        if(handleDebuggingPointer(action,x,y)){rawDebuggingConsumed=true;return;}
        if(handleShortcutPointer(action,x,y)){rawShortcutConsumed=true;return;}
        if(handleUtilityPointer(action,x,y)){rawUtilityConsumed=true;return;}
        if(handleVolumePointer(action,x,y)){rawVolumeConsumed=true;return;}
        if(getPage()==0 && clockWifiPanel){
            // Process actual down/up, not the later synthesized completed gesture.
            // This preserves the list revision from finger-down through release.
            rawSeekConsumed=true;
            long now=SystemClock.uptimeMillis();
            MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
            try{onTouchEvent(event);}finally{event.recycle();}
            return;
        }
        if(getPage()==7)timeToolPointer(action,x,y);
        if(getPage()==0)clockShortcutPointer(action,x,y);
        if(getPage()==1)mediaControlPointer(action,x,y);
        if(getPage()==1&&!mediaPickerOpen){
            if(mediaSeek.event(action,x,y,mediaTimeline,host::onMediaSeek)){
                rawSeekConsumed=true;
                mediaSeekVisual(action!=MotionEvent.ACTION_MOVE);
                return;
            }
        }
        if (getPage() != PAGE_SKETCHPAD) return;
        ensureSketchBitmaps();
        // Drawing and shapes use canvas points; the ring, panels and the empty edge use screen points.
        final float px = sketchCanvasX(x), py = sketchCanvasY(y);
        if (action == MotionEvent.ACTION_CANCEL) {
            if (sketchDrawing || sketchShapeDrawing) {
                sketchCancelledAt = SystemClock.uptimeMillis(); // a second finger may make it a pinch
                sketchCancelledLength = sketchDrawing ? sketchStrokeLength : 0f;
            }
            endInkStroke();
            navigationContact.cancel();
            emptyRingTouch = false;
            ringTapAt = 0;
            main.removeCallbacks(openToolsAfterRingTap);
            if (sketchDrawing) finishShapeCuts();
            sketchDrawing = false;
            sketchShapeDrawing = false;
            sketchOverlayAwaitingRelease = false;
            if (sketchGrab != SketchShape.GRAB_NONE && sketchGrabStart != null && validShapeSelection()) {
                sketchShapes.set(sketchSelectedShape, sketchGrabStart); // a cancelled drag puts the shape back
                requestSketchVisual(true);
            }
            sketchGrab = SketchShape.GRAB_NONE;
            sketchGrabStart = null;
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_NONE && action == MotionEvent.ACTION_DOWN
                && distance(x, y, SKETCH_CENTER, SKETCH_CENTER) > SKETCH_RADIUS
                && (!sketchRingVisible || sketchToolAt(x, y) == 0)
                && selectedShapeGrab(px, py) == SketchShape.GRAB_NONE) {
            emptyRingTouch = true;
            ringDownX = x;
            ringDownY = y;
            ringDownAt = SystemClock.uptimeMillis();
            return;
        }
        if (emptyRingTouch) {
            if (distance(x, y, ringDownX, ringDownY) > 20f) {
                ringTapAt = 0;
                main.removeCallbacks(openToolsAfterRingTap);
                if (action == MotionEvent.ACTION_UP) {
                    emptyRingTouch = false;
                }
            } else if (action == MotionEvent.ACTION_UP) {
                emptyRingTouch = false;
                long now = SystemClock.uptimeMillis();
                if (now - ringDownAt <= 250L) {
                    if (ringTapAt != 0 && now - ringTapAt <= 320L) {
                        main.removeCallbacks(openToolsAfterRingTap);
                        ringTapAt = 0;
                        activateSketchBrush();
                    } else {
                        ringTapAt = now;
                        main.removeCallbacks(openToolsAfterRingTap);
                        main.postDelayed(openToolsAfterRingTap, 340L);
                    }
                }
            }
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_COLOR
                || sketchOverlay == SKETCH_OVERLAY_SIZE) {
            if (sketchOverlayAwaitingRelease) {
                if (action == MotionEvent.ACTION_UP) {
                    sketchOverlayAwaitingRelease = false;
                }
                return;
            }
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                if (sketchOverlay == SKETCH_OVERLAY_COLOR) {
                    handleSketchColorPickerPointer(x, y);
                } else {
                    handleSketchSizePointer(action, x, y);
                }
            }
            return;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            ringTapAt = 0;
            main.removeCallbacks(openToolsAfterRingTap);
            if (sketchOverlay != SKETCH_OVERLAY_NONE) {
                handleSketchOverlayTap(x, y);
                return;
            }
            if (sketchRingVisible) {
                int tool = sketchToolAt(x, y);
                if (tool != 0) {
                    if ((tool == TOOL_UNDO && sketchUndo.isEmpty())
                            || (tool == TOOL_REDO && sketchRedo.isEmpty())) {
                        sketchPendingTool = 0;
                        sketchMenuLabel = tool == TOOL_UNDO
                                ? "NOTHING TO UNDO" : "NOTHING TO REDO";
                        main.removeCallbacks(hideSketchMenuLabel);
                        main.postDelayed(hideSketchMenuLabel, 1100L);
                        requestSketchVisual(true);
                        return;
                    }
                    if (tool == TOOL_MENU_BACK || tool == TOOL_SHAPE_DONE) {
                        sketchPendingTool = 0;
                        activateSketchTool(tool);
                    } else if (tool == sketchPendingTool) {
                        confirmPendingSketchTool();
                    } else {
                        selectSketchTool(tool);
                    }
                    return;
                }
                if (sketchPendingTool != 0 && distance(x, y,
                        SKETCH_CENTER, SKETCH_CENTER) <= SKETCH_CONFIRM_TOUCH_RADIUS) {
                    confirmPendingSketchTool();
                    return;
                }
                // A selected shape: touches on the canvas move, resize or rotate it, pick another shape,
                // or let go of it.
                if (sketchMenu == SKETCH_MENU_SHAPE_EDIT) {
                    if (sketchPendingTool == 0) beginShapeTouch(px, py);
                    return;
                }
                // Brush/Eraser categories activate the tool immediately. A fresh
                // touch in the clear canvas starts a stroke and hides the ring;
                // the whole outer icon band remains protected from missed taps.
                boolean drawingCategory = sketchMenu == SKETCH_MENU_DRAW
                        || sketchMenu == SKETCH_MENU_EDIT;
                if (!drawingCategory || sketchPendingTool != 0
                        || distance(x, y, SKETCH_CENTER, SKETCH_CENTER)
                        >= SKETCH_TOOL_RADIUS - SKETCH_TOOL_TOUCH_RADIUS) return;
                closeSketchToolsAfterChoice();
            }
            if (validShapeSelection() || sketchSelectMode) {
                beginShapeTouch(px, py);
                return;
            }
            if (distance(x, y, SKETCH_CENTER, SKETCH_CENTER) > SKETCH_RADIUS) {
                showSketchTools();
                return;
            }
            if (sketchShapeTool >= TOOL_SHAPE_BASE) {
                float[] point = clampSketchPoint(px, py);
                pushSketchUndo();
                sketchShapeDrawing = true;
                sketchShapeStartX = point[0];
                sketchShapeStartY = point[1];
                sketchShapeEndX = point[0];
                sketchShapeEndY = point[1];
                sketchMenuLabel = null;
                main.removeCallbacks(hideSketchMenuLabel);
                requestSketchVisual(false);
                return;
            }
            if (!sketchEraser && sketchInk == INK_FILL) {
                float[] point = clampSketchPoint(px, py);
                fillInkAt(point[0], point[1]);
                return;
            }
            float[] start = clampSketchPoint(px, py);
            pushSketchUndo();
            sketchDrawing = true;
            sketchRingVisible = false;
            sketchMenuLabel = null;
            main.removeCallbacks(hideSketchMenuLabel);
            sketchLastX = start[0];
            sketchLastY = start[1];
            beginInkStroke(start[0], start[1]);
            if (inkStrokeRedraws()) redrawInkStroke(); else drawSketchSegment(start[0], start[1], start[0], start[1]);
            beginShapeCuts();
            if (sketchEraser) cutShapesAlong(start[0], start[1], start[0], start[1]);
            requestSketchVisual(false);
            return;
        }
        if (action == MotionEvent.ACTION_MOVE && sketchGrab != SketchShape.GRAB_NONE) {
            dragSelectedShape(px, py);
            return;
        }
        if (action == MotionEvent.ACTION_MOVE && sketchDrawing) {
            float[] point = clampSketchPoint(px, py);
            float fromX = sketchLastX, fromY = sketchLastY;
            extendInkStroke(point[0], point[1]);
            sketchLastX = point[0];
            sketchLastY = point[1];
            if (inkStrokeRedraws()) redrawInkStroke();
            else drawSketchSegment(fromX, fromY, point[0], point[1]);
            if (sketchEraser) cutShapesAlong(fromX, fromY, point[0], point[1]);
            requestSketchVisual(false);
            return;
        }
        if (action == MotionEvent.ACTION_MOVE && sketchShapeDrawing) {
            float[] point = clampSketchPoint(px, py);
            sketchShapeEndX = point[0];
            sketchShapeEndY = point[1];
            requestSketchVisual(false);
            return;
        }
        if (action == MotionEvent.ACTION_UP) {
            if (sketchGrab != SketchShape.GRAB_NONE) {
                if (sketchGrabMoved) dragSelectedShape(px, py);
                sketchGrab = SketchShape.GRAB_NONE;
                sketchGrabStart = null;
                requestSketchVisual(true);
                return;
            }
            if (sketchShapeDrawing && sketchShapeTool >= TOOL_OBJECT_BASE) {
                float[] point = clampSketchPoint(px, py);
                sketchShapeEndX = point[0];
                sketchShapeEndY = point[1];
                sketchShapeDrawing = false;
                addDrawnShape();
                host.onHaptic();
                requestSketchVisual(true);
                return;
            }
            if (sketchShapeDrawing) {
                float[] point = clampSketchPoint(px, py);
                sketchShapeEndX = point[0];
                sketchShapeEndY = point[1];
                commitSketchShape();
                sketchShapeDrawing = false;
                sketchShapeTool = 0;
                sketchEraser = sketchResumeEraser;
                showDrawingToolLabel();
                notifySketchSettingsChanged();
                host.onHaptic();
                requestSketchVisual(true);
                return;
            }
            if (sketchDrawing) {
                if (inkStrokeRedraws()) redrawInkStroke();
                if (!sketchEraser) rememberRecentColor(sketchColor);
                endInkStroke();
                sketchDrawing = false;
                finishShapeCuts();
                requestSketchVisual(true);
            }
        }
    }

    // ----- Ink tools: highlighter, fill, hold to straighten -----

    static final int INK_PEN = 0, INK_HIGHLIGHTER = 1, INK_FILL = 2;
    /** Holding the finger still this long while drawing turns the stroke into a straight line. */
    static final long STRAIGHTEN_HOLD_MS = 600L;
    static final float STRAIGHTEN_SLOP = 6f, STRAIGHTEN_MIN_LENGTH = 24f;
    /** The highlighter's opacity (of 255) and width (from the brush size). */
    static final int HIGHLIGHTER_ALPHA = 102;
    static float highlighterWidth(float brushSize) { return Math.max(12f, Math.min(60f, brushSize * 2.5f)); }

    private int sketchInk = INK_PEN;
    private Path sketchStrokePath;
    private float sketchStrokeStartX, sketchStrokeStartY, sketchStrokeLength, sketchHoldX, sketchHoldY;
    private boolean sketchStraight;
    private long sketchCancelledAt;
    private float sketchCancelledLength;
    private final Runnable straightenStroke = this::straightenHeldStroke;

    /** The highlighter and a straightened stroke redraw the whole stroke over the canvas as it was before it. */
    private boolean inkStrokeRedraws() {
        return sketchDrawing && !sketchEraser && (sketchStraight || sketchInk == INK_HIGHLIGHTER);
    }

    private void beginInkStroke(float x, float y) {
        sketchStrokePath = new Path();
        sketchStrokePath.moveTo(x, y);
        sketchStrokeStartX = sketchHoldX = x;
        sketchStrokeStartY = sketchHoldY = y;
        sketchStrokeLength = 0f;
        sketchStraight = false;
        main.removeCallbacks(straightenStroke);
        if (!sketchEraser) main.postDelayed(straightenStroke, STRAIGHTEN_HOLD_MS);
    }

    private void extendInkStroke(float x, float y) {
        if (sketchStrokePath == null) return;
        sketchStrokeLength += distance(sketchLastX, sketchLastY, x, y);
        if (!sketchStraight) sketchStrokePath.lineTo(x, y);
        if (sketchEraser || sketchStraight) return;
        if (distance(x, y, sketchHoldX, sketchHoldY) > STRAIGHTEN_SLOP) {
            sketchHoldX = x;
            sketchHoldY = y;
            main.removeCallbacks(straightenStroke);
            main.postDelayed(straightenStroke, STRAIGHTEN_HOLD_MS);
        }
    }

    private void endInkStroke() {
        main.removeCallbacks(straightenStroke);
        sketchStrokePath = null;
        sketchStraight = false;
    }

    /** The finger stayed still: the stroke becomes a straight line from where it began, following the finger. */
    private void straightenHeldStroke() {
        if (!sketchDrawing || sketchEraser || sketchStraight || sketchStrokePath == null
                || distance(sketchStrokeStartX, sketchStrokeStartY, sketchLastX, sketchLastY) < STRAIGHTEN_MIN_LENGTH) return;
        sketchStraight = true;
        redrawInkStroke();
        showSketchLabel("STRAIGHT LINE", 900L);
        host.onHaptic();
        requestSketchVisual(true);
    }

    /** The canvas as it was when the stroke began (the newest undo step), then the stroke drawn again. */
    private void redrawInkStroke() {
        SketchState base = sketchUndo.peekLast();
        if (base == null || base.bitmap == null || base.bitmap.isRecycled() || sketchStrokePath == null) return;
        Canvas canvas = new Canvas(sketchBitmap);
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        canvas.drawBitmap(base.bitmap, 0f, 0f, null);
        configureSketchInkPaint();
        if (sketchStraight) {
            canvas.drawLine(sketchStrokeStartX, sketchStrokeStartY, sketchLastX, sketchLastY, sketchPaint);
        } else if (sketchStrokeLength <= 0f) {
            sketchPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(sketchStrokeStartX, sketchStrokeStartY, sketchPaint.getStrokeWidth() / 2f, sketchPaint);
        } else canvas.drawPath(sketchStrokePath, sketchPaint);
        sketchPaint.setXfermode(null);
    }

    /** The brush, or the highlighter: wider and see-through, without darkening where one stroke crosses itself. */
    private void configureSketchInkPaint() {
        configureSketchStrokePaint();
        if (sketchInk == INK_HIGHLIGHTER && !sketchEraser) {
            sketchPaint.setStrokeWidth(highlighterWidth(sketchBrushSize));
            sketchPaint.setColor(Color.argb(HIGHLIGHTER_ALPHA, Color.red(sketchColor), Color.green(sketchColor),
                    Color.blue(sketchColor)));
        }
    }

    /** Fills the area of ink (or empty canvas) under (x, y) with the brush colour; one undo step if anything changed. */
    private void fillInkAt(float x, float y) {
        ensureSketchBitmaps();
        int width = sketchBitmap.getWidth(), height = sketchBitmap.getHeight();
        int[] pixels = new int[width * height];
        sketchBitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        int changed = SketchFill.fill(pixels, width, height, Math.round(x), Math.round(y), sketchColor,
                SKETCH_CENTER, SKETCH_CENTER, SKETCH_RADIUS - 2f);
        if (changed > 0) {
            pushSketchUndo();
            sketchBitmap.setPixels(pixels, 0, width, 0, 0, width, height);
            rememberRecentColor(sketchColor);
            host.onHaptic();
        } else showSketchLabel("ALREADY THIS COLOR", 900L);
        sketchRingVisible = false;
        requestSketchVisual(true);
    }

    // ----- Recent colours -----

    private final int[] sketchRecent = new int[RECENT_COLORS];
    private int sketchRecentCount;
    static final String RECENT_CHUNK_KEY = "ToolkitSketchRecent";

    /** A colour not among the presets goes to the front of the recent colours (kept with the drawing). */
    private void rememberRecentColor(int color) {
        color |= 0xFF000000;
        for (int preset : SKETCH_COLORS) if (preset == color) return;
        if (sketchRecentCount > 0 && sketchRecent[0] == color) return;
        int at = -1;
        for (int index = 0; index < sketchRecentCount; index++) if (sketchRecent[index] == color) at = index;
        int last = at >= 0 ? at : Math.min(sketchRecentCount, RECENT_COLORS - 1);
        System.arraycopy(sketchRecent, 0, sketchRecent, 1, last);
        sketchRecent[0] = color;
        if (at < 0 && sketchRecentCount < RECENT_COLORS) sketchRecentCount++;
        sketchDocumentDirty = true;
    }

    int[] sketchRecentColors() { return java.util.Arrays.copyOf(sketchRecent, sketchRecentCount); }

    // ----- Two-finger zoom and move (the Pod's canvas) -----

    /** At most this much zoom; a pinch that ends near 1x goes back to the whole canvas. */
    static final float SKETCH_MAX_ZOOM = 4f;
    private float sketchZoom = 1f, sketchFocusX = SKETCH_CENTER, sketchFocusY = SKETCH_CENTER;
    private boolean sketchPinch;
    private int sketchPinchA = -1, sketchPinchB = -1;
    private float pinchStartDistance, pinchStartZoom, pinchCanvasX, pinchCanvasY;

    private float sketchCanvasX(float x) { return sketchFocusX + (x - SKETCH_CENTER) / sketchZoom; }
    private float sketchCanvasY(float y) { return sketchFocusY + (y - SKETCH_CENTER) / sketchZoom; }

    float sketchZoom() { return sketchZoom; }

    /** Back to the whole canvas. */
    void resetSketchZoom() {
        sketchZoom = 1f;
        sketchFocusX = sketchFocusY = SKETCH_CENTER;
        sketchPinch = false;
        sketchPinchA = sketchPinchB = -1;
    }

    /** Two fingers on the Sketchpad: pinch to zoom, move both to move around; count 0 ends it. */
    private void handleSketchContacts(int count, int[] ids, float[] xs, float[] ys) {
        boolean usable = count >= 2 && ids != null && xs != null && ys != null
                && ids.length >= count && xs.length >= count && ys.length >= count
                && !sketchPracticePreview && sketchOverlay == SKETCH_OVERLAY_NONE;
        if (!usable) {
            if (sketchPinch) {
                sketchPinch = false;
                sketchPinchA = sketchPinchB = -1;
                if (sketchZoom < 1.08f) resetSketchZoom();
                requestSketchVisual(true);
            }
            return;
        }
        int a = indexOf(ids, count, sketchPinchA), b = indexOf(ids, count, sketchPinchB);
        float midX, midY, apart;
        if (!sketchPinch || a < 0 || b < 0 || a == b) {
            boolean first = !sketchPinch;
            sketchPinchA = ids[0];
            sketchPinchB = ids[1];
            a = 0;
            b = 1;
            sketchPinch = true;
            if (first) {
                // The first finger's start of a stroke or shape (cancelled when the second landed) is taken back.
                if (SystemClock.uptimeMillis() - sketchCancelledAt < 600L && sketchCancelledLength < 40f
                        && !sketchUndo.isEmpty()) restoreSketchState(sketchUndo.removeLast());
                sketchCancelledAt = 0L;
                sketchRingVisible = false;
                sketchPendingTool = 0;
            }
            midX = (xs[a] + xs[b]) / 2f;
            midY = (ys[a] + ys[b]) / 2f;
            pinchStartDistance = Math.max(1f, (float) Math.hypot(xs[a] - xs[b], ys[a] - ys[b]));
            pinchStartZoom = sketchZoom;
            pinchCanvasX = sketchCanvasX(midX);
            pinchCanvasY = sketchCanvasY(midY);
            return;
        }
        midX = (xs[a] + xs[b]) / 2f;
        midY = (ys[a] + ys[b]) / 2f;
        apart = (float) Math.hypot(xs[a] - xs[b], ys[a] - ys[b]);
        float zoom = Math.max(1f, Math.min(SKETCH_MAX_ZOOM, pinchStartZoom * apart / pinchStartDistance));
        float[] focus = SketchFill.focusFor(pinchCanvasX, pinchCanvasY, midX, midY, zoom,
                SKETCH_CENTER, SKETCH_CENTER, SKETCH_RADIUS);
        if (zoom == sketchZoom && focus[0] == sketchFocusX && focus[1] == sketchFocusY) return;
        sketchZoom = zoom;
        sketchFocusX = focus[0];
        sketchFocusY = focus[1];
        sketchMenuLabel = String.format(java.util.Locale.ROOT, "ZOOM %.1fX", zoom);
        main.removeCallbacks(hideSketchMenuLabel);
        main.postDelayed(hideSketchMenuLabel, 1100L);
        requestSketchVisual(false);
    }

    private boolean sketchPracticePreview;
    private boolean sketchDocumentDirty;
    private int sketchPracticeShape = -1;
    private float[] sketchPracticePath;

    void setSketchPracticePreview() { sketchPracticePreview = true; }

    /** The app's Sketchpad page: Brush, Highlighter or Fill (INK_*). */
    void setPracticeInk(int ink) {
        sketchInk = ink == INK_HIGHLIGHTER || ink == INK_FILL ? ink : INK_PEN;
    }

    int[] practiceRecentColors() { return sketchRecentColors(); }

    private boolean practiceStraight;
    private float practiceHoldX = Float.NaN, practiceHoldY = Float.NaN;
    private float[] practiceStraightPoints;
    private final Runnable practiceStraighten = () -> {
        float[] path = practiceStraightPoints;
        if (path == null || practiceStraight || sketchEraser || path.length < 4) return;
        if (distance(path[0], path[1], path[path.length - 2], path[path.length - 1]) < STRAIGHTEN_MIN_LENGTH) return;
        practiceStraight = true;
        sketchPracticePath = new float[]{path[0], path[1], path[path.length - 2], path[path.length - 1]};
        invalidate();
    };

    /** A practice stroke whose finger stayed still: from then on only its start and the finger count. */
    private float[] practiceStraightened(float[] points, boolean finished) {
        int n = points.length;
        if (!finished && !sketchEraser && sketchInk != INK_FILL) {
            practiceStraightPoints = points;
            float x = points[n - 2], y = points[n - 1];
            if (Float.isNaN(practiceHoldX) || distance(x, y, practiceHoldX, practiceHoldY) > STRAIGHTEN_SLOP) {
                practiceHoldX = x;
                practiceHoldY = y;
                main.removeCallbacks(practiceStraighten);
                if (!practiceStraight) main.postDelayed(practiceStraighten, STRAIGHTEN_HOLD_MS);
            }
        }
        float[] out = practiceStraight && n >= 4 ? new float[]{points[0], points[1], points[n - 2], points[n - 1]} : points;
        if (finished) {
            main.removeCallbacks(practiceStraighten);
            practiceStraight = false;
            practiceStraightPoints = null;
            practiceHoldX = practiceHoldY = Float.NaN;
        }
        return out;
    }

    void practiceSketchPath(float[] points, int shape, boolean finished) {
        if (!sketchPracticePreview) return;
        sketchPracticePath = null;
        if (points != null && points.length >= 2 && points.length <= DrawStrokeCapture.MAX_POINTS * 2
                && points.length % 2 == 0) {
            for (float coordinate : points) if (!Float.isFinite(coordinate)) { invalidate(); return; }
            if (shape < 0 && !sketchEraser && sketchInk == INK_FILL) {
                // Fill: a tap (or the start of a touch) fills the area there once the finger lifts.
                if (validShapeSelection()) clearShapeSelection();
                if (finished) {
                    float[] at = clampSketchPoint(points[0], points[1]);
                    fillInkAt(at[0], at[1]);
                }
                invalidate();
                return;
            }
            if (shape < 0) points = practiceStraightened(points, finished);
            sketchPracticeShape = shape;
            // Drawing with the brush or eraser ends shape editing, as a tap on empty canvas does on the Pod.
            if (validShapeSelection()) clearShapeSelection();
            boolean cutting = sketchEraser && shape < 0 && !sketchShapes.isEmpty();
            if (cutting) {
                // The eraser cuts shapes along the whole path, from the shapes as they were when it began.
                if (practiceCutBase == null) practiceCutBase = new java.util.ArrayList<>(sketchShapes);
                sketchShapes.clear();
                sketchShapes.addAll(practiceCutBase);
            }
            if (finished) {
                pushSketchUndo();
                drawPracticePath(new Canvas(sketchBitmap), points, true);
                if (!sketchEraser && shape < 0) rememberRecentColor(sketchColor);
            } else sketchPracticePath = points.clone();
            if (cutting) {
                beginShapeCuts();
                float[] last = clampSketchPoint(points[0], points[1]);
                cutShapesAlong(last[0], last[1], last[0], last[1]);
                for (int i = 2; i < points.length; i += 2) {
                    float[] next = clampSketchPoint(points[i], points[i + 1]);
                    cutShapesAlong(last[0], last[1], next[0], next[1]);
                    last = next;
                }
                if (finished) finishShapeCuts();
            }
        }
        if (finished) practiceCutBase = null;
        invalidate();
    }

    private java.util.List<SketchShape> practiceCutBase;
    private int practiceObjectKind = -1;
    private float[] practiceObjectPoints;
    private boolean practiceGrabbing;
    private float practiceDownX, practiceDownY;

    /** Shape kinds 0-9 draw a shape object; PRACTICE_SELECT picks, moves, resizes and turns one. */
    static final int PRACTICE_SELECT = SketchShape.KINDS;

    /** The app's Sketchpad page: a streamed Pod touch path with a shape tool (a kind) or Select. */
    void practiceShapePath(float[] points, int tool, boolean finished) {
        if (!sketchPracticePreview || points == null || points.length < 2 || points.length % 2 != 0
                || points.length > DrawStrokeCapture.MAX_POINTS * 2) return;
        for (float coordinate : points) if (!Float.isFinite(coordinate)) return;
        sketchPracticePath = null;
        float[] first = clampSketchPoint(points[0], points[1]);
        float[] last = clampSketchPoint(points[points.length - 2], points[points.length - 1]);
        if (tool >= 0 && tool < SketchShape.KINDS) {
            practiceObjectKind = finished ? -1 : tool;
            practiceObjectPoints = finished ? null : new float[]{first[0], first[1], last[0], last[1]};
            if (finished && sketchShapes.size() < SketchShape.MAX_SHAPES) {
                pushSketchUndo();
                sketchShapes.add(SketchShape.fromDrag(tool, first[0], first[1], last[0], last[1], sketchColor)
                        .keptInside(SKETCH_CENTER, SKETCH_CENTER, SHAPE_KEEP_RADIUS));
                sketchSelectedShape = sketchShapes.size() - 1;
            }
            invalidate();
            return;
        }
        if (tool != PRACTICE_SELECT) return;
        boolean fresh = !practiceGrabbing || first[0] != practiceDownX || first[1] != practiceDownY;
        if (fresh) {
            practiceGrabbing = true;
            practiceDownX = first[0];
            practiceDownY = first[1];
            sketchGrab = SketchShape.GRAB_NONE;
            int grab = selectedShapeGrab(first[0], first[1]);
            if (grab == SketchShape.GRAB_NONE) {
                int hit = shapeAt(first[0], first[1]);
                sketchSelectedShape = hit;
                grab = hit < 0 ? SketchShape.GRAB_NONE : SketchShape.GRAB_MOVE;
            }
            if (grab != SketchShape.GRAB_NONE) {
                sketchGrab = grab;
                sketchGrabX = first[0];
                sketchGrabY = first[1];
                sketchGrabStart = sketchShapes.get(sketchSelectedShape);
                sketchGrabMoved = false;
            }
        }
        if (sketchGrab != SketchShape.GRAB_NONE && points.length > 2) dragSelectedShape(last[0], last[1]);
        if (finished) {
            sketchGrab = SketchShape.GRAB_NONE;
            sketchGrabStart = null;
            practiceGrabbing = false;
            sketchGuideX = Float.NaN;
            sketchGuideY = Float.NaN;
        }
        invalidate();
    }

    /** Whether Bring to front / Send to back would change anything for the selected shape. */
    boolean practiceCanBringFront() {
        if (!validShapeSelection()) return false;
        return !(sketchShapes.get(sketchSelectedShape).aboveInk && sketchSelectedShape == sketchShapes.size() - 1);
    }
    boolean practiceCanSendBack() {
        if (!validShapeSelection()) return false;
        return !(!sketchShapes.get(sketchSelectedShape).aboveInk && sketchSelectedShape == 0);
    }

    /** The selected shape on the app's Sketchpad page, or null. */
    SketchShape practiceSelectedShape() { return validShapeSelection() ? sketchShapes.get(sketchSelectedShape) : null; }
    int practiceSelectedIndex() { return validShapeSelection() ? sketchSelectedShape : -1; }
    int practiceShapeCount() { return sketchShapes.size(); }

    /** Lets go of the selected shape on the app's page (a drawing tool was chosen). */
    void practiceClearSelection() {
        if (!sketchPracticePreview) return;
        clearShapeSelection();
        invalidate();
    }

    /** A style change from the app's page (border, fill): one undo step. */
    void practiceSetSelectedShape(SketchShape next) {
        if (!sketchPracticePreview) return;
        setSelectedShape(next, true);
        invalidate();
    }

    static final int PRACTICE_FRONT = 0, PRACTICE_BACK = 1, PRACTICE_COPY = 2, PRACTICE_DELETE = 3, PRACTICE_DONE = 4;

    /** Bring to front, Send to back, Duplicate, Delete or Done from the app's page. */
    void practiceShapeAction(int action) {
        if (!sketchPracticePreview || !validShapeSelection()) return;
        int tool = switch (action) {
            case PRACTICE_FRONT -> TOOL_SHAPE_FRONT;
            case PRACTICE_BACK -> TOOL_SHAPE_BACK;
            case PRACTICE_COPY -> TOOL_SHAPE_COPY;
            case PRACTICE_DELETE -> TOOL_SHAPE_DELETE;
            default -> TOOL_SHAPE_DONE;
        };
        activateShapeAction(tool);
        sketchRingVisible = false; // the page shows its own controls
        invalidate();
    }

    boolean practiceCanUndo() { return sketchPracticePreview && !sketchUndo.isEmpty(); }
    boolean practiceCanRedo() { return sketchPracticePreview && !sketchRedo.isEmpty(); }

    void practiceSketchHistory(boolean redo) {
        if (!sketchPracticePreview) return;
        if (redo) redoSketch(); else undoSketch();
        invalidate();
    }

    void clearPracticeSketch(boolean undoable) {
        if (!sketchPracticePreview) return;
        ensureSketchBitmaps();
        if (undoable) pushSketchUndo();
        else {
            recycleSketchStack(sketchUndo);
            recycleSketchStack(sketchRedo);
        }
        sketchBitmap.eraseColor(Color.TRANSPARENT);
        sketchShapes.clear();
        clearShapeSelection();
        sketchPracticePath = null;
        invalidate();
    }

    private void drawPracticePath(Canvas canvas, float[] points, boolean finished) {
        if (sketchPracticeShape >= 0 && sketchPracticeShape < 6) {
            float[] first = clampSketchPoint(points[0], points[1]);
            float[] last = clampSketchPoint(points[points.length - 2], points[points.length - 1]);
            int tool = TOOL_SHAPE_BASE + sketchPracticeShape;
            if (finished) commitSketchShape(canvas, tool, first[0], first[1], last[0], last[1]);
            else {
                configureSketchShapePaint(true);
                drawSketchShape(canvas, tool, first[0], first[1], last[0], last[1], sketchShapePaint);
            }
            return;
        }
        float[] first = clampSketchPoint(points[0], points[1]);
        if (points.length == 2) {
            drawSketchSegment(canvas, first[0], first[1], first[0], first[1]);
            return;
        }
        Path path = new Path();
        path.moveTo(first[0], first[1]);
        for (int i = 2; i < points.length; i += 2) {
            float[] next = clampSketchPoint(points[i], points[i + 1]);
            path.lineTo(next[0], next[1]);
        }
        configureSketchInkPaint();
        canvas.drawPath(path, sketchPaint);
        sketchPaint.setXfermode(null);
    }

    Bitmap renderSketchpadFrame() {
        ensureSketchBitmaps();
        Canvas canvas = new Canvas(sketchFrame);
        canvas.drawColor(Color.rgb(6, 9, 13));
        Path clip = new Path();
        clip.addCircle(SKETCH_CENTER, SKETCH_CENTER, SKETCH_RADIUS,
                Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawColor(sketchBackground);
        applySketchZoom(canvas);
        for (SketchShape shape : sketchShapes) if (!shape.aboveInk) shape.draw(canvas, sketchObjectPaint);
        if (sketchPracticePreview && sketchPracticePath != null) {
            int overlay = canvas.saveLayer(0, 0, sketchFrame.getWidth(), sketchFrame.getHeight(), null);
            canvas.drawBitmap(sketchBitmap, 0f, 0f, paint);
            drawPracticePath(canvas, sketchPracticePath, false);
            canvas.restoreToCount(overlay);
        } else canvas.drawBitmap(sketchBitmap, 0f, 0f, paint);
        for (SketchShape shape : sketchShapes) if (shape.aboveInk) shape.draw(canvas, sketchObjectPaint);
        if (sketchPracticePreview && practiceObjectKind >= 0 && practiceObjectPoints != null) {
            SketchShape.fromDrag(practiceObjectKind, practiceObjectPoints[0], practiceObjectPoints[1],
                    practiceObjectPoints[2], practiceObjectPoints[3], sketchColor).draw(canvas, sketchObjectPaint);
        }
        if (sketchShapeDrawing && sketchShapeTool >= TOOL_OBJECT_BASE) {
            SketchShape.fromDrag(sketchShapeTool - TOOL_OBJECT_BASE, sketchShapeStartX, sketchShapeStartY,
                    sketchShapeEndX, sketchShapeEndY, sketchColor).draw(canvas, sketchObjectPaint);
        } else if (sketchShapeDrawing) {
            configureSketchShapePaint(true);
            drawSketchShape(canvas, sketchShapeTool, sketchShapeStartX,
                    sketchShapeStartY, sketchShapeEndX, sketchShapeEndY,
                    sketchShapePaint);
        }
        canvas.restore();

        if (validShapeSelection()) {
            canvas.save();
            applySketchZoom(canvas);
            sketchShapes.get(sketchSelectedShape).drawSelection(canvas, sketchUiPaint, SHAPE_ACCENT,
                    sketchGrab >= 0 && sketchGrab <= 7 && sketchGrabMoved);
            if (sketchGrab == SketchShape.GRAB_MOVE && sketchGrabMoved) drawSnapGuides(canvas);
            canvas.restore();
        }

        if (sketchPracticePreview) return sketchFrame;

        if (sketchRingVisible) drawSketchToolRing(canvas);
        else if (sketchHintVisible) drawSketchToolHint(canvas);
        if (sketchMenuLabel != null) drawSketchMenuLabel(canvas);
        if (sketchOverlay != SKETCH_OVERLAY_NONE) drawSketchOverlay(canvas);
        if(sketchNavigationVisible())drawSketchNavigation(canvas);
        return sketchFrame;
    }

    /** The canvas seen through the zoom: the focus point at the centre, {@code sketchZoom} times larger. */
    private void applySketchZoom(Canvas canvas) {
        if (sketchZoom == 1f && sketchFocusX == SKETCH_CENTER && sketchFocusY == SKETCH_CENTER) return;
        canvas.translate(SKETCH_CENTER, SKETCH_CENTER);
        canvas.scale(sketchZoom, sketchZoom);
        canvas.translate(-sketchFocusX, -sketchFocusY);
    }

    private boolean sketchNavigationVisible(){
        return getPage()==PAGE_SKETCHPAD && !sketchRingVisible
                && sketchOverlay==SKETCH_OVERLAY_NONE
                && PageIndicator.shown(indicatorMode,indicatorTouchAt,SystemClock.uptimeMillis());
    }

    private boolean navigationVisible(){
        if(connectedBluetoothPad())return false;
        if(indicatorMode==PageIndicator.OFF)return false;
        // Drawn whenever the Always / On touch choice shows it (not only with the tap chrome); never under the menu.
        if(getPage()==WidgetPages.WALLPAPER&&wallpaperHasPhoto())return wallpaperConfig[3]==0;
        if(getPage()==WidgetPages.DEBUGGING&&PodDebuggingWidget.modal(debuggingShape))return false;
        if(getPage()==WidgetPages.CAMERA&&PodCameraWidget.chromeHidden(cameraShape))return false;
        if(getPage()==WidgetPages.SHORTCUTS&&shortcutUi.blocking())return false;
        if(getPage()==PAGE_SKETCHPAD)return sketchNavigationVisible();
        return !(getPage()==0&&clockWifiPanel) && !(getPage()==1&&mediaPickerOpen)
                && !(getPage()==AndroidWidgetStore.PAGE&&androidEditMode!=0);
    }

    private boolean connectedBluetoothPad(){
        return getPage()==WidgetPages.BLUETOOTH_MOUSE&&bluetoothActive&&bluetoothPadEnabled
                &&!bluetoothPickerOpen&&!bluetoothSettingsTouchMode;
    }

    private boolean handleNavigationPointer(int action,float x,float y){
        if(action==MotionEvent.ACTION_DOWN){
            navigationContact.cancel();
            // A hidden indicator ("When touched") is only revealed by this touch, never tapped through.
            if(!navigationVisible()||!indicatorShownAtDown||!SketchNavigation.contains(x,y))return false;
            navigationContact.begin(x,y,getPage()==PAGE_SKETCHPAD);
            navigationDownPages=enabledPages.clone();
            ringTapAt=0;main.removeCallbacks(openToolsAfterRingTap);
            main.removeCallbacks(mediaHoldAction);pressedMediaAction=-1;
        }
        if(!navigationContact.active)return false;
        if(action==MotionEvent.ACTION_MOVE)navigationContact.move(x,y);
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP)
            navigationContact.invalidate();
        if(action==MotionEvent.ACTION_CANCEL)navigationContact.cancel();
        if(action==MotionEvent.ACTION_UP){
            int direction=navigationContact.finish(x,y,enabledPages.length,navigationVisible()
                    &&java.util.Arrays.equals(enabledPages,navigationDownPages));
            if(direction!=0){cyclePage(direction);host.onHaptic();}
        }
        // Own the entire contact, including cancelled drags and the read-only count.
        return true;
    }

    private void drawSketchNavigation(Canvas canvas){
        WidgetNavigationGlyphs.drawDeckFooter(getContext(),canvas,sketchUiPaint,pagePosition,enabledPages.length);
    }

    private boolean handleUtilityPointer(int action,float x,float y){
        if (getPage() == 3 && UtilityToolArc.launcher(sensorToolMode)) {
            boolean before = accuracy.pressed();
            int result = accuracy.pointer(action, x, y);
            if (result != UtilityAccuracy.PASS) {
                if (result == UtilityAccuracy.NEXT || result == UtilityAccuracy.PREVIOUS) {
                    cyclePage(result == UtilityAccuracy.NEXT ? 1 : -1);
                    host.onHaptic();
                } else if (result == UtilityAccuracy.CHANGE || before != accuracy.pressed()) {
                    if (result == UtilityAccuracy.CHANGE) host.onHaptic();
                    invalidate();
                    host.onVisualChanged();
                }
                return true;
            }
        }
        if(utilitiesAwakePress.event(action,getPage(),sensorToolMode,x,y,()->{host.onWidgetAction(UtilitiesAwakeControl.ACTION);host.onHaptic();})){
            utilityTap.cancel();return true;
        }
        if((getPage()!=3||!UtilityToolArc.launcher(sensorToolMode))&&!utilityTap.active)return false;
        int before=utilityHighlighted();
        boolean owned=utilityTap.event(action,x,y,new UtilityToolArc.Open(){
            public void tool(int tool){sensorToolMode=tool;host.onWidgetAction(openAction(tool));host.onHaptic();invalidate();}
            public void swipe(int direction){cyclePage(direction);host.onHaptic();}
        });
        if(before!=utilityHighlighted()){invalidate();host.onVisualChanged();}
        return owned;
    }

    private boolean handleVolumePointer(int action,float x,float y){
        if(getPage()!=2&&!volumeDrag.active)return false;
        int before=volumeDrag.previewPercent();
        boolean wasHeld=volumeDrag.active;
        boolean handled=volumeRepeat.event(action,x,y);
        if(before!=volumeDrag.previewPercent() || (before>=0 && wasHeld!=volumeDrag.active))
            volumeVisual();
        return handled;
    }

    private void ensureSketchBitmaps() {
        if (sketchBitmap == null || sketchBitmap.isRecycled()) {
            sketchBitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        }
        if (sketchFrame == null || sketchFrame.isRecycled()) {
            sketchFrame = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        }
    }

    private void activateCurrentPage() {
        accuracy.leave();
        closeButton.open();
        tvKeys=null;tvPress.cancel();
        compassNorthMenu = false; // A page change never leaves the north menu armed
        cancelWallpaperContact();main.removeCallbacks(wallpaperSingleTap);main.removeCallbacks(wallpaperChromeEnd);
        wallpaperChromeUntil=0L;wpLastTapAt=0L;
        timeToolSelectedField=-1;timeToolValue=-1;cancelTimeToolInput();
        podSettingsPress.leaveSetup();
        cameraSlider.cancel();
        remotePress.cancel();
        cancelPodBluetoothInput();
        utilitiesAwakePress.cancel();
        accessPress.cancel();if(getPage()!=WidgetPages.CONTROLS){accessTargets=null;accessRevision=0;}
        debuggingPress.cancel();if(getPage()!=WidgetPages.DEBUGGING)debuggingShape=null;
        if(getPage()!=WidgetPages.CAMERA){cameraShape=null;resetCameraZoom();}
        if(getPage()!=PAGE_SKETCHPAD){resetSketchZoom();endInkStroke();}
        // Finish any outgoing contact once, including when reopening the same directory.
        shortcutUi.visible(false);
        shortcutUi.pages(enabledPages);
        if (getPage() == WidgetPages.SHORTCUTS) shortcutUi.visible(true);
        main.removeCallbacks(flushShortcutVisual);
        cancelClockShortcutPress();
        cancelMediaControlPress();
        utilityTap.cancel();utilityHoverTool=0;
        navigationContact.cancel();
        volumeRepeat.cancel();
        if (clockWifiPanel) {
            host.onWidgetAction(ClockShortcuts.WIFI_CLOSE);
            recyclePageImage();
        }
        clockWifiPanel = false;wifiShape=null;
        cancelMediaSeekPreview();rawSeekConsumed=false;
        if(mediaPickerOpen){mediaPickerOpen=false;host.onWidgetAction(81);}
        cancelAndroidDrag();
        if (androidEditMode != 0) host.onWidgetAction(AndroidWidgetControls.EXIT);
        androidEditMode = 0;
        if (getPage() == 7 && timeToolMode == 0) {
            timeToolMode = 1;
            host.onWidgetAction(ACTION_TIME_TIMER);
        }
        main.removeCallbacks(openToolsAfterRingTap);
        emptyRingTouch = false;
        ringTapAt = 0;
        updateSketchShake();
        sketchDrawing = false;
        sketchShapeDrawing = false;
        sketchGrab = SketchShape.GRAB_NONE;
        sketchGrabStart = null;
        sketchSelectedShape = -1;
        sketchSelectMode = false;
        sketchShapeColorTarget = 0;
        sketchOverlay = SKETCH_OVERLAY_NONE;
        sketchOverlayAwaitingRelease = false;
        sketchMenuLabel = null;
        sketchPendingTool = 0;
        main.removeCallbacks(hideSketchMenuLabel);
        boolean sketchPage = getPage() == PAGE_SKETCHPAD;
        if (sketchPage && !sketchPageOpen) {
            sketchEraser = false;
            sketchResumeEraser = false;
            sketchShapeTool = 0;
        }
        sketchPageOpen = sketchPage;
        if (sketchPage) {
            sketchRingVisible = false;
            sketchMenu = sketchLastMenu;
            sketchHintVisible = true;
            main.removeCallbacks(hideSketchHint);
            main.postDelayed(hideSketchHint, 6000L);
        }
    }

    private void showSketchTools() {
        if (validShapeSelection()) {
            showShapeActions();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        sketchSelectMode = false;
        sketchRingVisible = true;
        sketchMenu = sketchLastMenu;
        sketchHintVisible = false;
        main.removeCallbacks(hideSketchHint);
        sketchOverlay = SKETCH_OVERLAY_NONE;
        sketchOverlayAwaitingRelease = false;
        sketchMenuLabel = null;
        main.removeCallbacks(hideSketchMenuLabel);
        sketchClearArmed = false;
        sketchPendingTool = 0;
        showSketchMenuLabel(sketchMenu);
        host.onHaptic();
        requestSketchVisual(true);
    }

    private void activateSketchTool(int tool) {
        if (tool != TOOL_CLEAR) {
            sketchClearArmed = false;
            main.removeCallbacks(resetSketchClearArm);
        }
        if (tool >= TOOL_COLOR_BASE
                && tool < TOOL_COLOR_BASE + SKETCH_COLORS.length) {
            sketchColorTargetsBackground = false;
            sketchColor = SKETCH_COLORS[tool - TOOL_COLOR_BASE];
            syncSketchHsvFromColor();
            notifySketchSettingsChanged();
            closeSketchToolsAfterChoice();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (tool >= TOOL_RECENT_BASE && tool < TOOL_RECENT_BASE + sketchRecentCount) {
            sketchColorTargetsBackground = false;
            sketchColor = sketchRecent[tool - TOOL_RECENT_BASE];
            rememberRecentColor(sketchColor);
            syncSketchHsvFromColor();
            notifySketchSettingsChanged();
            closeSketchToolsAfterChoice();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (tool >= TOOL_BACKGROUND_BASE
                && tool < TOOL_BACKGROUND_BASE + SKETCH_BACKGROUNDS.length) {
            int value = SKETCH_BACKGROUNDS[tool - TOOL_BACKGROUND_BASE];
            if (sketchBackground != value) {
                pushSketchUndo();
                sketchBackground = value;
            }
            notifySketchSettingsChanged();
            closeSketchToolsAfterChoice();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (tool >= TOOL_SHAPE_BASE && tool < TOOL_SHAPE_BASE + 6) {
            sketchResumeEraser = sketchEraser;
            sketchShapeTool = tool;
            sketchEraser = false;
            closeSketchToolsAfterChoice();
            sketchMenuLabel = "DRAG TO PLACE AND RESIZE";
            main.removeCallbacks(hideSketchMenuLabel);
            main.postDelayed(hideSketchMenuLabel, 1800L);
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (tool >= TOOL_OBJECT_BASE && tool < TOOL_OBJECT_BASE + SketchShape.KINDS) {
            sketchSelectMode = false;
            if (sketchShapes.size() >= SketchShape.MAX_SHAPES) {
                closeSketchToolsAfterChoice();
                showSketchLabel("SHAPE LIMIT REACHED", 1600L);
            } else {
                if (sketchShapeTool == 0) sketchResumeEraser = sketchEraser;
                sketchShapeTool = tool;
                sketchEraser = false;
                closeSketchToolsAfterChoice();
                showSketchLabel(SketchShape.line(tool - TOOL_OBJECT_BASE)
                        ? "DRAG FROM START TO END" : "DRAG CORNER TO CORNER", 1800L);
            }
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (activateShapeAction(tool)) {
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        switch (tool) {
            case TOOL_HIDE -> {
                closeSketchToolsAfterChoice();
                requestSketchVisual(true);
                host.onHaptic();
                return;
            }
            case TOOL_EXIT -> {
                host.onHaptic();
                host.onExit();
                return;
            }
            case TOOL_MORE -> openSketchSubmenu(SKETCH_MENU_DRAW, "DRAW TOOLS");
            case TOOL_SHAPES -> openSketchSubmenu(SKETCH_MENU_SHAPES, "SHAPES");
            case TOOL_COLOR -> openSketchSubmenu(SKETCH_MENU_COLOR, "COLORS");
            case TOOL_BACKGROUND -> openSketchSubmenu(
                    SKETCH_MENU_BACKGROUND, "BACKGROUNDS");
            case TOOL_EDIT -> openSketchSubmenu(SKETCH_MENU_EDIT, "EDIT TOOLS");
            case TOOL_SAVE_IMAGE -> {
                sketchRingVisible = false;
                sketchPendingTool = 0;
                sketchMenuLabel = null;
                sketchOverlay = SKETCH_OVERLAY_SAVE;
            }
            case TOOL_MENU_BACK -> {
                sketchMenu = sketchMenuParent;
                sketchLastMenu = sketchMenu;
                sketchMenuParent = SKETCH_MENU_PRIMARY;
                sketchMenuLabel = null;
                main.removeCallbacks(hideSketchMenuLabel);
                notifySketchSettingsChanged();
            }
            case TOOL_CUSTOM_COLOR -> {
                openSketchColorPicker(false);
            }
            case TOOL_CUSTOM_BACKGROUND -> {
                openSketchColorPicker(true);
            }
            case TOOL_BRUSH -> {
                sketchEraser = false;
                sketchShapeTool = 0;
                sketchInk = INK_PEN;
                openSketchSizePicker(false);
            }
            case TOOL_HIGHLIGHTER -> {
                sketchEraser = false;
                sketchShapeTool = 0;
                sketchInk = INK_HIGHLIGHTER;
                closeSketchToolsAfterChoice();
            }
            case TOOL_FILL_INK -> {
                sketchEraser = false;
                sketchShapeTool = 0;
                sketchInk = INK_FILL;
                closeSketchToolsAfterChoice();
            }
            case TOOL_ERASER -> {
                sketchEraser = true;
                sketchShapeTool = 0;
                openSketchSizePicker(true);
            }
            case TOOL_UNDO -> {
                undoSketch();
                closeSketchToolsAfterChoice();
            }
            case TOOL_REDO -> {
                redoSketch();
                closeSketchToolsAfterChoice();
            }
            case TOOL_CLEAR -> {
                if (!sketchClearArmed) {
                    sketchClearArmed = true;
                    main.removeCallbacks(resetSketchClearArm);
                    main.postDelayed(resetSketchClearArm, 1900L);
                } else {
                    pushSketchUndo();
                    clearSketchContent();
                    sketchClearArmed = false;
                    main.removeCallbacks(resetSketchClearArm);
                    closeSketchToolsAfterChoice();
                }
            }
            default -> { return; }
        }
        host.onHaptic();
        requestSketchVisual(true);
    }

    private void selectSketchTool(int tool) {
        sketchPendingTool = tool;
        sketchMenuLabel = null;
        main.removeCallbacks(hideSketchMenuLabel);
        sketchClearArmed = tool == TOOL_CLEAR;
        main.removeCallbacks(resetSketchClearArm);
        if (sketchClearArmed) main.postDelayed(resetSketchClearArm, 4000L);
        host.onHaptic();
        requestSketchVisual(true);
    }

    private void confirmPendingSketchTool() {
        int tool = sketchPendingTool;
        if (tool == 0) return;
        sketchPendingTool = 0;
        activateSketchTool(tool);
    }

    private void closeSketchToolsAfterChoice() {
        sketchRingVisible = false;
        sketchMenu = sketchLastMenu;
        sketchOverlay = SKETCH_OVERLAY_NONE;
        sketchOverlayAwaitingRelease = false;
        sketchMenuLabel = null;
        sketchPendingTool = 0;
        main.removeCallbacks(hideSketchMenuLabel);
        if (sketchShapeTool == 0) showDrawingToolLabel();
    }

    private void showDrawingToolLabel() {
        sketchMenuLabel = sketchEraser ? "Eraser active" : sketchInk == INK_HIGHLIGHTER ? "Highlighter active"
                : sketchInk == INK_FILL ? "Fill: tap an area" : "Brush active";
        main.removeCallbacks(hideSketchMenuLabel);
        main.postDelayed(hideSketchMenuLabel, 1200L);
    }

    private void activateSketchBrush() {
        clearShapeSelection();
        sketchDrawing = false;
        sketchShapeDrawing = false;
        sketchShapeTool = 0;
        sketchEraser = false;
        sketchInk = INK_PEN;
        sketchHintVisible = false;
        closeSketchToolsAfterChoice();
        notifySketchSettingsChanged();
        host.onHaptic();
        requestSketchVisual(true);
    }

    void setShakeClearEnabled(boolean enabled) {
        shakeClearEnabled = enabled;
        updateSketchShake();
    }

    private void updateSketchShake() {
        boolean shouldListen = !sketchReleased && shakeClearEnabled
                && getPage() == PAGE_SKETCHPAD && host.isStandaloneSketchAllowed();
        if (!shouldListen) { stopSketchShake(); return; }
        if (shakeListening) return;
        try {
            shakeSensors = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
            Sensor sensor = shakeSensors == null ? null
                    : shakeSensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (sensor != null) shakeListening = shakeSensors.registerListener(
                    shakeListener, sensor, SensorManager.SENSOR_DELAY_UI, main);
        } catch (RuntimeException exception) {
            android.util.Log.w("INAIRSketch", "Shake sensor unavailable", exception);
        }
    }

    private void stopSketchShake() {
        if (shakeSensors != null) shakeSensors.unregisterListener(shakeListener);
        shakeListening = false;
        sketchShakeDetector.resetPeaks();
    }

    private void openSketchSubmenu(int menu, String label) {
        if (menu == SKETCH_MENU_DRAW || menu == SKETCH_MENU_EDIT) {
            sketchEraser = menu == SKETCH_MENU_EDIT;
            sketchShapeTool = 0;
        }
        sketchPendingTool = 0;
        sketchMenuParent = sketchMenu;
        sketchMenu = menu;
        sketchLastMenu = menu;
        sketchMenuLabel = label;
        main.removeCallbacks(hideSketchMenuLabel);
        main.postDelayed(hideSketchMenuLabel, 1050L);
        notifySketchSettingsChanged();
    }

    private void showSketchMenuLabel(int menu) {
        String label = menu == SKETCH_MENU_EDIT ? "EDIT TOOLS"
                : menu == SKETCH_MENU_COLOR ? "COLORS"
                : menu == SKETCH_MENU_BACKGROUND ? "BACKGROUNDS"
                : menu == SKETCH_MENU_DRAW ? "DRAW TOOLS"
                : menu == SKETCH_MENU_SHAPES ? "SHAPES" : null;
        if (label == null) return;
        sketchMenuLabel = label;
        main.removeCallbacks(hideSketchMenuLabel);
        main.postDelayed(hideSketchMenuLabel, 1050L);
    }

    private void openSketchColorPicker(boolean background) {
        openSketchColorPicker(background, 0);
    }

    /** {@code shapeTarget}: 0 brush or background, 1 the selected shape's border, 2 its fill. */
    private void openSketchColorPicker(boolean background, int shapeTarget) {
        sketchPendingTool = 0;
        sketchShapeColorTarget = shapeTarget;
        sketchColorTargetsBackground = background;
        sketchPickerUndoCaptured = false;
        syncSketchHsvFromColor();
        sketchRingVisible = false;
        sketchMenuLabel = null;
        main.removeCallbacks(hideSketchMenuLabel);
        sketchOverlay = SKETCH_OVERLAY_COLOR;
        sketchOverlayAwaitingRelease = true;
    }

    private void openSketchSizePicker(boolean eraser) {
        sketchPendingTool = 0;
        sketchEraser = eraser;
        sketchSizeTargetsEraser = eraser;
        sketchRingVisible = false;
        sketchMenuLabel = null;
        main.removeCallbacks(hideSketchMenuLabel);
        sketchOverlay = SKETCH_OVERLAY_SIZE;
        sketchOverlayAwaitingRelease = true;
        notifySketchSettingsChanged();
    }

    private int[] currentSketchTools() {
        if (sketchMenu == SKETCH_MENU_EDIT) return SKETCH_EDIT_TOOLS;
        if (sketchMenu == SKETCH_MENU_DRAW) return SKETCH_DRAW_TOOLS;
        if (sketchMenu == SKETCH_MENU_SHAPES) return SKETCH_SHAPE_TOOLS;
        if (sketchMenu == SKETCH_MENU_SHAPE_EDIT) return SKETCH_SELECTED_TOOLS;
        if (sketchMenu == SKETCH_MENU_BACKGROUND) {
            return SKETCH_BACKGROUND_TOOLS;
        }
        if (sketchMenu == SKETCH_MENU_COLOR) {
            int[] tools = new int[SKETCH_COLORS.length + 2 + sketchRecentCount];
            tools[0] = TOOL_MENU_BACK;
            tools[1] = TOOL_CUSTOM_COLOR;
            for (int index = 0; index < sketchRecentCount; index++) tools[index + 2] = TOOL_RECENT_BASE + index;
            for (int index = 0; index < SKETCH_COLORS.length; index++) {
                tools[index + 2 + sketchRecentCount] = TOOL_COLOR_BASE + index;
            }
            return tools;
        }
        return SKETCH_PRIMARY_TOOLS;
    }

    private static float sketchToolAngle(int index, int count) {
        return -90f + index * (360f / Math.max(1, count));
    }

    private int sketchToolAt(float x, float y) {
        int[] tools = currentSketchTools();
        for (int index = 0; index < tools.length; index++) {
            float radians = (float) Math.toRadians(sketchToolAngle(index, tools.length));
            float cx = SKETCH_CENTER + (float) Math.cos(radians) * SKETCH_TOOL_RADIUS;
            float cy = SKETCH_CENTER + (float) Math.sin(radians) * SKETCH_TOOL_RADIUS;
            if (distance(x, y, cx, cy) <= SKETCH_TOOL_TOUCH_RADIUS) {
                return tools[index];
            }
        }
        return 0;
    }

    private void drawSketchToolRing(Canvas canvas) {
        int accent = sketchMenuAccent();
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.8f);
        sketchUiPaint.setColor(Color.argb(190, Color.red(accent),
                Color.green(accent), Color.blue(accent)));
        canvas.drawCircle(SKETCH_CENTER, SKETCH_CENTER, SKETCH_TOOL_RADIUS,
                sketchUiPaint);
        int[] tools = currentSketchTools();
        for (int index = 0; index < tools.length; index++) {
            float radians = (float) Math.toRadians(sketchToolAngle(index, tools.length));
            float cx = SKETCH_CENTER + (float) Math.cos(radians) * SKETCH_TOOL_RADIUS;
            float cy = SKETCH_CENTER + (float) Math.sin(radians) * SKETCH_TOOL_RADIUS;
            drawSketchTool(canvas, tools[index], cx, cy);
        }
        if (sketchPendingTool != 0) drawSketchPendingTool(canvas);
    }

    private void drawSketchTool(Canvas canvas, int tool, float cx, float cy) {
        int accent = sketchMenuAccent();
        boolean pending = tool == sketchPendingTool;
        // Back has its own neutral disc, so it reads as a button rather than a stray mark.
        boolean back = tool == TOOL_MENU_BACK;
        boolean navigation = tool == TOOL_EXIT;
        boolean lightPanel = cx == SKETCH_CENTER && cy == SKETCH_CENTER
                && sketchBackgroundLuminance() < 142f;
        int navigationInk = lightPanel ? Color.rgb(45, 55, 65)
                : pending ? PodUi.TEXT : PodUi.SECONDARY;
        boolean unavailable = tool == TOOL_UNDO && sketchUndo.isEmpty()
                || tool == TOOL_REDO && sketchRedo.isEmpty();
        boolean selected = pending || tool == TOOL_BRUSH && !sketchEraser && sketchInk == INK_PEN
                || tool == TOOL_HIGHLIGHTER && !sketchEraser && sketchInk == INK_HIGHLIGHTER
                || tool == TOOL_FILL_INK && !sketchEraser && sketchInk == INK_FILL
                || tool >= TOOL_RECENT_BASE && tool < TOOL_RECENT_BASE + sketchRecentCount
                && sketchRecent[tool - TOOL_RECENT_BASE] == sketchColor
                || tool == TOOL_ERASER && sketchEraser
                || tool >= TOOL_SHAPE_BASE && tool < TOOL_SHAPE_BASE + 6
                && tool == sketchShapeTool
                || tool >= TOOL_OBJECT_BASE && tool == sketchShapeTool
                || tool == TOOL_SELECT && sketchSelectMode
                || tool >= TOOL_COLOR_BASE && tool < TOOL_COLOR_BASE + SKETCH_COLORS.length
                && SKETCH_COLORS[tool - TOOL_COLOR_BASE] == sketchColor
                || tool >= TOOL_BACKGROUND_BASE
                && tool < TOOL_BACKGROUND_BASE + SKETCH_BACKGROUNDS.length
                && SKETCH_BACKGROUNDS[tool - TOOL_BACKGROUND_BASE] == sketchBackground;
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(tool == TOOL_EXIT && pending
                ? Color.rgb(62, 29, 35)
                : tool == TOOL_CLEAR && sketchClearArmed
                ? Color.rgb(101, 48, 41)
                : pending ? Color.rgb(38, 57, 70)
                : Color.argb(240, 27, 35, 44));
        if (!navigation) canvas.drawCircle(cx, cy, SKETCH_TOOL_VISUAL_RADIUS, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(pending ? 3f : selected ? 2.4f : 1.1f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setColor(unavailable ? Color.rgb(83, 91, 99)
                : tool == TOOL_EXIT && pending ? Color.rgb(225, 83, 94)
                : tool == TOOL_EXIT ? Color.rgb(197, 207, 216)
                : back ? Color.rgb(132, 146, 158)
                : selected ? accent
                : tool == TOOL_CLEAR && sketchClearArmed ? PodUi.WARNING
                : Color.argb(220, Color.red(accent), Color.green(accent),
                        Color.blue(accent)));
        if (!navigation) canvas.drawCircle(cx, cy, SKETCH_TOOL_VISUAL_RADIUS, sketchUiPaint);
        if (back) {
            sketchUiPaint.setColor(Color.rgb(214, 222, 230));
            sketchUiPaint.setStrokeWidth(2.2f);
        }
        if (navigation) {
            sketchUiPaint.setColor(navigationInk);
            sketchUiPaint.setStrokeWidth(2.5f);
        }
        canvas.save();
        canvas.scale(1.18f, 1.18f, cx, cy);
        if (tool == TOOL_EXIT) {
            canvas.drawLine(cx - 5f, cy - 5f, cx + 5f, cy + 5f, sketchUiPaint);
            canvas.drawLine(cx + 5f, cy - 5f, cx - 5f, cy + 5f, sketchUiPaint);
        } else if (tool == TOOL_BRUSH || tool == TOOL_MORE) {
            drawSketchBrushIcon(canvas, sketchUiPaint, cx, cy);
            if (tool == TOOL_MORE) {
                sketchUiPaint.setColor(Color.rgb(255, 103, 112));
                canvas.drawCircle(cx + 5.5f, cy + 5.5f, 1.7f, sketchUiPaint);
                sketchUiPaint.setColor(Color.rgb(255, 211, 76));
                canvas.drawCircle(cx + 8f, cy + 2.5f, 1.7f, sketchUiPaint);
                sketchUiPaint.setColor(Color.rgb(74, 207, 255));
                canvas.drawCircle(cx + 8.5f, cy + 6.5f, 1.7f, sketchUiPaint);
            }
        } else if (tool == TOOL_ERASER) {
            drawSketchEraserIcon(canvas, sketchUiPaint, cx, cy);
        } else if (tool == TOOL_HIGHLIGHTER) {
            drawSketchHighlighterIcon(canvas, sketchUiPaint, cx, cy, sketchColor);
        } else if (tool == TOOL_FILL_INK) {
            drawSketchBucketIcon(canvas, sketchUiPaint, cx, cy, sketchUiPaint.getColor(), sketchColor);
        } else if (tool >= TOOL_RECENT_BASE && tool < TOOL_RECENT_BASE + sketchRecentCount) {
            // A recent colour: its swatch with a small clock tick, so it reads apart from the presets.
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(sketchRecent[tool - TOOL_RECENT_BASE]);
            canvas.drawCircle(cx, cy, 7.5f, sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.1f);
            sketchUiPaint.setColor(Color.rgb(214, 222, 230));
            canvas.drawArc(new RectF(cx - 10.5f, cy - 10.5f, cx + 10.5f, cy + 10.5f), 200f, 280f, false, sketchUiPaint);
        } else if (tool == TOOL_EDIT) {
            drawSketchEraserIcon(canvas, sketchUiPaint, cx - 1.5f, cy + 1.5f);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.5f);
            sketchUiPaint.setColor(Color.rgb(255, 203, 112));
            canvas.drawArc(new RectF(cx + 1f, cy - 9f, cx + 10f, cy),
                    205f, 215f, false, sketchUiPaint);
            canvas.drawLine(cx + 1.5f, cy - 5.5f, cx + 1f, cy - 9f,
                    sketchUiPaint);
            canvas.drawLine(cx + 1.5f, cy - 5.5f, cx + 5f, cy - 6f,
                    sketchUiPaint);
        } else if (tool == TOOL_SHAPES) {
            drawSketchShapesGroupIcon(canvas, sketchUiPaint, cx, cy);
        } else if (tool == TOOL_COLOR) {
            // Palette: offset oval with three unmistakable paint wells.
            canvas.drawOval(new RectF(cx - 7f, cy - 6f, cx + 7f, cy + 6f),
                    sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(Color.rgb(255, 98, 104));
            canvas.drawCircle(cx - 3.5f, cy - 1.5f, 1.8f, sketchUiPaint);
            sketchUiPaint.setColor(Color.rgb(255, 211, 76));
            canvas.drawCircle(cx + 1f, cy - 3.5f, 1.8f, sketchUiPaint);
            sketchUiPaint.setColor(Color.rgb(74, 207, 255));
            canvas.drawCircle(cx + 4f, cy + 1f, 1.8f, sketchUiPaint);
        } else if (tool == TOOL_BACKGROUND) {
            boolean lightBackground = sketchBackgroundLuminance() >= 142f;
            int pageInk = lightBackground ? Color.rgb(31, 42, 52)
                    : Color.rgb(239, 244, 248);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.35f);
            sketchUiPaint.setColor(Color.argb(190, Color.red(pageInk),
                    Color.green(pageInk), Color.blue(pageInk)));
            canvas.drawRoundRect(new RectF(cx - 6f, cy - 9f,
                    cx + 9f, cy + 5f), 2.5f, 2.5f, sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(sketchBackground);
            RectF backgroundIcon = new RectF(cx - 9f, cy - 6f,
                    cx + 7f, cy + 8f);
            canvas.drawRoundRect(backgroundIcon, 2.5f, 2.5f, sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.7f);
            sketchUiPaint.setColor(pageInk);
            canvas.drawRoundRect(backgroundIcon, 2.5f, 2.5f, sketchUiPaint);
            canvas.drawCircle(cx + 2.5f, cy - 1.5f, 1.55f, sketchUiPaint);
            Path mountains = new Path();
            mountains.moveTo(cx - 7f, cy + 6f);
            mountains.lineTo(cx - 2.5f, cy + 1f);
            mountains.lineTo(cx + .5f, cy + 4f);
            mountains.lineTo(cx + 3f, cy + 2f);
            mountains.lineTo(cx + 6f, cy + 6f);
            canvas.drawPath(mountains, sketchUiPaint);
        } else if (tool == TOOL_MENU_BACK) {
            // A left arrow: back to the main tools.
            canvas.drawLine(cx + 6.5f, cy, cx - 6f, cy, sketchUiPaint);
            canvas.drawLine(cx - 6f, cy, cx - 1.5f, cy - 4.5f, sketchUiPaint);
            canvas.drawLine(cx - 6f, cy, cx - 1.5f, cy + 4.5f, sketchUiPaint);
        } else if (tool == TOOL_HIDE) {
            canvas.drawLine(cx - 7f, cy - 2f, cx, cy + 5f, sketchUiPaint);
            canvas.drawLine(cx, cy + 5f, cx + 7f, cy - 2f, sketchUiPaint);
        } else if (tool == TOOL_CLEAR) {
            drawSketchClearIcon(canvas, sketchUiPaint, cx, cy);
        } else if (tool == TOOL_CUSTOM_COLOR) {
            drawSketchColorWheelIcon(canvas, cx, cy, sketchColor);
        } else if (tool == TOOL_CUSTOM_BACKGROUND) {
            drawSketchColorWheelIcon(canvas, cx, cy, sketchBackground);
        } else if (tool >= TOOL_COLOR_BASE
                && tool < TOOL_COLOR_BASE + SKETCH_COLORS.length) {
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(SKETCH_COLORS[tool - TOOL_COLOR_BASE]);
            canvas.drawCircle(cx, cy, 7.5f, sketchUiPaint);
        } else if (tool >= TOOL_BACKGROUND_BASE
                && tool < TOOL_BACKGROUND_BASE + SKETCH_BACKGROUNDS.length) {
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(SKETCH_BACKGROUNDS[tool - TOOL_BACKGROUND_BASE]);
            canvas.drawRoundRect(new RectF(cx - 7f, cy - 6f, cx + 7f, cy + 6f),
                    2f, 2f, sketchUiPaint);
        } else if (tool == TOOL_UNDO || tool == TOOL_REDO) {
            drawSketchHistoryIcon(canvas, cx, cy, tool == TOOL_UNDO);
        } else if (tool >= TOOL_SHAPE_BASE && tool < TOOL_SHAPE_BASE + 6) {
            configureSketchShapePaint(false);
            drawSketchShape(canvas, tool, cx, cy, cx + 7f, cy + 7f,
                    sketchShapePaint);
        } else if (tool >= TOOL_OBJECT_BASE && tool < TOOL_OBJECT_BASE + SketchShape.KINDS) {
            sketchUiPaint.setStrokeWidth(1.6f);
            sketchUiPaint.setStrokeJoin(Paint.Join.ROUND);
            SketchShape.drawIcon(canvas, sketchUiPaint, tool - TOOL_OBJECT_BASE, cx, cy);
        } else if (tool >= TOOL_SELECT && tool <= TOOL_SHAPE_DONE) {
            drawShapeActionIcon(canvas, tool, cx, cy);
        } else if (tool == TOOL_SAVE_IMAGE) {
            // A picture with a down arrow: save the drawing as an image.
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.6f);
            sketchUiPaint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawRoundRect(cx - 7.5f, cy - 3f, cx + 7.5f, cy + 7.5f, 2f, 2f, sketchUiPaint);
            canvas.drawLine(cx, cy - 8.5f, cx, cy + 2.5f, sketchUiPaint);
            canvas.drawLine(cx - 3.5f, cy - 1f, cx, cy + 2.5f, sketchUiPaint);
            canvas.drawLine(cx + 3.5f, cy - 1f, cx, cy + 2.5f, sketchUiPaint);
        }
        canvas.restore();
    }

    private void drawSketchPendingTool(Canvas canvas) {
        int tool = sketchPendingTool;
        boolean lightCanvas = sketchBackgroundLuminance() >= 142f;
        int panelColor = lightCanvas ? Color.argb(240, 12, 18, 25)
                : Color.argb(242, 239, 243, 246);
        int panelText = lightCanvas ? Color.WHITE : Color.rgb(22, 29, 36);
        RectF panel = new RectF(128f, 128f, 288f, 312f);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(panelColor);
        canvas.drawRoundRect(panel, 34f, 34f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2.2f);
        sketchUiPaint.setColor(tool == TOOL_EXIT ? Color.rgb(225, 83, 94)
                : tool == TOOL_CLEAR ? PodUi.WARNING : sketchMenuAccent());
        canvas.drawRoundRect(panel, 34f, 34f, sketchUiPaint);
        canvas.save();
        canvas.scale(2.55f, 2.55f, SKETCH_CENTER, SKETCH_CENTER);
        drawSketchTool(canvas, tool, SKETCH_CENTER, SKETCH_CENTER);
        canvas.restore();
        drawSketchText(canvas, sketchToolLabel(tool), SKETCH_CENTER, 279f,
                11f, panelText, true);
        drawSketchText(canvas, sketchToolInstruction(tool),
                SKETCH_CENTER, 298f, 9f,
                tool == TOOL_EXIT ? Color.rgb(225, 83, 94)
                        : tool == TOOL_CLEAR ? PodUi.WARNING : sketchMenuAccent(), true);
    }

    private float sketchBackgroundLuminance() {
        return Color.red(sketchBackground) * .299f
                + Color.green(sketchBackground) * .587f
                + Color.blue(sketchBackground) * .114f;
    }

    private static String sketchToolLabel(int tool) {
        if (tool >= TOOL_COLOR_BASE && tool < TOOL_COLOR_BASE + SKETCH_COLORS.length) {
            return "SELECT COLOR";
        }
        if (tool >= TOOL_BACKGROUND_BASE
                && tool < TOOL_BACKGROUND_BASE + SKETCH_BACKGROUNDS.length) {
            return "SELECT BACKGROUND";
        }
        if (tool >= TOOL_RECENT_BASE && tool < TOOL_RECENT_BASE + RECENT_COLORS) return "RECENT COLOR";
        if (tool >= TOOL_OBJECT_BASE && tool < TOOL_OBJECT_BASE + SketchShape.KINDS) {
            return SketchShape.label(tool - TOOL_OBJECT_BASE);
        }
        if (tool >= TOOL_SHAPE_BASE && tool < TOOL_SHAPE_BASE + 6) {
            return switch (tool - TOOL_SHAPE_BASE) {
                case 0 -> "CIRCLE";
                case 1 -> "SQUARE";
                case 2 -> "RECTANGLE";
                case 3 -> "TRIANGLE";
                case 4 -> "STAR";
                default -> "HEART";
            };
        }
        return switch (tool) {
            case TOOL_HIDE -> "HIDE TOOLS";
            case TOOL_EXIT -> "EXIT SKETCHPAD";
            case TOOL_MORE -> "DRAW TOOLS";
            case TOOL_EDIT -> "EDIT TOOLS";
            case TOOL_SHAPES -> "SHAPES";
            case TOOL_COLOR -> "COLORS";
            case TOOL_BACKGROUND -> "BACKGROUNDS";
            case TOOL_CUSTOM_COLOR -> "CUSTOM COLOR";
            case TOOL_CUSTOM_BACKGROUND -> "CUSTOM BACKGROUND";
            case TOOL_BRUSH -> "BRUSH SIZE";
            case TOOL_HIGHLIGHTER -> "HIGHLIGHTER";
            case TOOL_FILL_INK -> "FILL AREA";
            case TOOL_ERASER -> "ERASER SIZE";
            case TOOL_UNDO -> "UNDO LAST STROKE";
            case TOOL_REDO -> "REDO LAST STROKE";
            case TOOL_CLEAR -> "CLEAR DRAWING";
            case TOOL_SELECT -> "SELECT A SHAPE";
            case TOOL_SAVE_IMAGE -> "SAVE AS IMAGE";
            case TOOL_SHAPE_BORDER -> "BORDER";
            case TOOL_SHAPE_FILL -> "FILL";
            case TOOL_SHAPE_FRONT -> "BRING TO FRONT";
            case TOOL_SHAPE_BACK -> "SEND TO BACK";
            case TOOL_SHAPE_COPY -> "DUPLICATE";
            case TOOL_SHAPE_DELETE -> "DELETE SHAPE";
            case TOOL_SHAPE_DONE -> "DONE";
            default -> "SELECT TOOL";
        };
    }

    private static String sketchToolInstruction(int tool) {
        if (tool == TOOL_CLEAR) return "TAP CENTER TO CLEAR";
        if (tool == TOOL_HIDE) return "TAP CENTER TO HIDE";
        if (tool == TOOL_EXIT) return "TAP CENTER TO EXIT";
        if (tool == TOOL_UNDO) return "TAP CENTER TO UNDO";
        if (tool == TOOL_REDO) return "TAP CENTER TO REDO";
        if (tool >= TOOL_SHAPE_BASE && tool < TOOL_SHAPE_BASE + 6
                || tool >= TOOL_OBJECT_BASE && tool < TOOL_OBJECT_BASE + SketchShape.KINDS
                || tool == TOOL_SELECT) {
            return "TAP CENTER TO SELECT";
        }
        if (tool == TOOL_SHAPE_FRONT || tool == TOOL_SHAPE_BACK) return "TAP CENTER TO MOVE";
        if (tool == TOOL_SHAPE_COPY) return "TAP CENTER TO COPY";
        if (tool == TOOL_SHAPE_DELETE) return "TAP CENTER TO DELETE";
        if (tool == TOOL_HIGHLIGHTER || tool == TOOL_FILL_INK) return "TAP CENTER TO USE";
        if (tool >= TOOL_COLOR_BASE || tool >= TOOL_BACKGROUND_BASE) {
            return "TAP CENTER TO APPLY";
        }
        return "TAP CENTER TO OPEN";
    }

    private static final int SHAPE_ACCENT = Color.rgb(92, 220, 164);

    private int sketchMenuAccent() {
        if (sketchMenu == SKETCH_MENU_EDIT) return Color.rgb(255, 126, 105);
        if (sketchMenu == SKETCH_MENU_COLOR) return Color.rgb(174, 126, 255);
        if (sketchMenu == SKETCH_MENU_BACKGROUND) return Color.rgb(246, 186, 76);
        if (sketchMenu == SKETCH_MENU_DRAW) return Color.rgb(74, 207, 255);
        if (sketchMenu == SKETCH_MENU_SHAPES || sketchMenu == SKETCH_MENU_SHAPE_EDIT) return SHAPE_ACCENT;
        return Color.rgb(111, 148, 178);
    }

    static void drawSketchBrushIcon(Canvas canvas, Paint ink, float cx, float cy) {
        canvas.drawLine(cx - 6f, cy + 6f, cx + 5f, cy - 5f, ink);
        ink.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx - 6f, cy + 6f, 2.7f, ink);
    }

    /** A chisel marker drawing a wide see-through stroke in the brush colour. */
    static void drawSketchHighlighterIcon(Canvas canvas, Paint ink, float cx, float cy, int color) {
        int line = ink.getColor();
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.BUTT);
        ink.setStrokeWidth(5f);
        ink.setColor(Color.argb(150, Color.red(color), Color.green(color), Color.blue(color)));
        canvas.drawLine(cx - 9f, cy + 7.5f, cx + 1f, cy + 7.5f, ink);
        canvas.save();
        canvas.rotate(-40f, cx, cy);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.6f);
        ink.setColor(line);
        canvas.drawRoundRect(cx - 2.5f, cy - 9f, cx + 3.5f, cy + 3f, 1.5f, 1.5f, ink);
        Path tip = new Path();
        tip.moveTo(cx - 2.5f, cy + 3f);
        tip.lineTo(cx - 1f, cy + 7.5f);
        tip.lineTo(cx + 2.5f, cy + 7.5f);
        tip.lineTo(cx + 3.5f, cy + 3f);
        canvas.drawPath(tip, ink);
        canvas.restore();
    }

    /** A paint bucket pouring a drop of {@code liquid}: fill an area. */
    static void drawSketchBucketIcon(Canvas canvas, Paint ink, float cx, float cy, int line, int liquid) {
        canvas.save();
        canvas.rotate(35f, cx - 2f, cy + .5f);
        Path bucket = new Path();
        bucket.moveTo(cx - 7.5f, cy - 3f);
        bucket.lineTo(cx + 3.5f, cy - 3f);
        bucket.lineTo(cx + 2f, cy + 7f);
        bucket.lineTo(cx - 6f, cy + 7f);
        bucket.close();
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(liquid);
        canvas.drawRect(cx - 7f, cy - 1f, cx + 3f, cy + 6.5f, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setColor(line);
        ink.setStrokeWidth(1.7f);
        canvas.drawPath(bucket, ink);
        canvas.restore();
        Path drop = new Path();
        drop.moveTo(cx + 7f, cy + .5f);
        drop.quadTo(cx + 9.6f, cy + 4.6f, cx + 9.4f, cy + 6.2f);
        drop.arcTo(new RectF(cx + 4.6f, cy + 3.8f, cx + 9.4f, cy + 8.6f), 0f, 180f);
        drop.quadTo(cx + 4.4f, cy + 4.6f, cx + 7f, cy + .5f);
        drop.close();
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(liquid);
        canvas.drawPath(drop, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(.9f);
        ink.setColor(line);
        canvas.drawPath(drop, ink);
        ink.setColor(line);
    }

    static void drawSketchEraserIcon(Canvas canvas, Paint ink, float cx, float cy) {
        canvas.save();
        canvas.rotate(-38f, cx, cy);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(Color.rgb(255, 112, 118));
        canvas.drawRoundRect(cx - 7f, cy - 4f, cx + 1f, cy + 4f, 2f, 2f, ink);
        ink.setColor(Color.rgb(222, 230, 237));
        canvas.drawRoundRect(cx + 1f, cy - 4f, cx + 7f, cy + 4f, 2f, 2f, ink);
        canvas.restore();
    }

    private void drawSketchHistoryIcon(Canvas canvas, float cx, float cy,
            boolean undo) {
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2.2f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        canvas.save();
        if (!undo) canvas.scale(-1f, 1f, cx, cy);
        WidgetNavigationGlyphs.drawReturn(canvas, sketchUiPaint, cx, cy);
        canvas.restore();
    }

    static void drawSketchShapesGroupIcon(Canvas canvas, Paint ink, float cx, float cy) {
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.8f);
        canvas.drawCircle(cx - 3.5f, cy - 2.5f, 5.2f, ink);
        canvas.drawRect(cx - .5f, cy - .5f, cx + 7.5f, cy + 7.5f, ink);
    }

    static void drawSketchClearIcon(Canvas canvas, Paint ink, float cx, float cy) {
        canvas.drawRect(cx - 5f, cy - 4f, cx + 5f, cy + 6f, ink);
        canvas.drawLine(cx - 7f, cy - 6f, cx + 7f, cy - 6f, ink);
        canvas.drawLine(cx - 2f, cy - 8f, cx + 2f, cy - 8f, ink);
    }

    private void configureSketchShapePaint(boolean preview) {
        sketchShapePaint.setStyle(Paint.Style.STROKE);
        sketchShapePaint.setStrokeJoin(Paint.Join.ROUND);
        sketchShapePaint.setStrokeCap(Paint.Cap.ROUND);
        sketchShapePaint.setStrokeWidth(preview
                ? Math.max(2f, sketchBrushSize) : 1.8f);
        int color = preview ? sketchColor : sketchMenuAccent();
        sketchShapePaint.setColor(preview
                ? Color.argb(220, Color.red(color), Color.green(color), Color.blue(color))
                : color);
    }

    private void commitSketchShape() {
        commitSketchShape(new Canvas(sketchBitmap), sketchShapeTool, sketchShapeStartX,
                sketchShapeStartY, sketchShapeEndX, sketchShapeEndY);
    }

    private void commitSketchShape(Canvas canvas, int tool, float x, float y, float endX, float endY) {
        if (Math.hypot(endX - x, endY - y) < 9f) {
            endX = x + 22f;
            endY = y + 22f;
        }
        Path clip = new Path();
        clip.addCircle(SKETCH_CENTER, SKETCH_CENTER, SKETCH_RADIUS - 2f,
                Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        configureSketchShapePaint(true);
        sketchShapePaint.setColor(sketchColor);
        drawSketchShape(canvas, tool, x, y, endX, endY, sketchShapePaint);
        canvas.restore();
    }

    private void drawSketchShape(Canvas canvas, int tool, float cx, float cy,
            float endX, float endY, Paint shapePaint) {
        drawSketchShapeOutline(canvas, tool - TOOL_SHAPE_BASE, cx, cy, endX, endY, shapePaint);
    }

    static void drawSketchShapeOutline(Canvas canvas, int shape, float cx, float cy,
            float endX, float endY, Paint shapePaint) {
        float halfX = Math.max(5f, Math.abs(endX - cx));
        float halfY = Math.max(5f, Math.abs(endY - cy));
        float radius = Math.max(6f, (float) Math.hypot(endX - cx, endY - cy));
        if (shape == 0) {
            canvas.drawCircle(cx, cy, radius, shapePaint);
            return;
        }
        if (shape == 1) {
            float half = Math.max(halfX, halfY);
            canvas.drawRect(cx - half, cy - half, cx + half, cy + half, shapePaint);
            return;
        }
        if (shape == 2) {
            canvas.drawRect(cx - halfX, cy - halfY, cx + halfX, cy + halfY,
                    shapePaint);
            return;
        }
        Path path = new Path();
        if (shape == 3) {
            path.moveTo(cx, cy - radius);
            path.lineTo(cx + radius * .87f, cy + radius * .55f);
            path.lineTo(cx - radius * .87f, cy + radius * .55f);
            path.close();
        } else if (shape == 4) {
            for (int index = 0; index < 10; index++) {
                double angle = Math.toRadians(-90f + index * 36f);
                float pointRadius = index % 2 == 0 ? radius : radius * .43f;
                float px = cx + (float) Math.cos(angle) * pointRadius;
                float py = cy + (float) Math.sin(angle) * pointRadius;
                if (index == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
        } else {
            float r = radius * .82f;
            path.moveTo(cx, cy + r * .78f);
            path.cubicTo(cx - r * 1.3f, cy, cx - r, cy - r * .88f,
                    cx - r * .45f, cy - r * .88f);
            path.cubicTo(cx - r * .12f, cy - r * .88f, cx, cy - r * .6f,
                    cx, cy - r * .38f);
            path.cubicTo(cx, cy - r * .6f, cx + r * .12f, cy - r * .88f,
                    cx + r * .45f, cy - r * .88f);
            path.cubicTo(cx + r, cy - r * .88f, cx + r * 1.3f, cy,
                    cx, cy + r * .78f);
            path.close();
        }
        canvas.drawPath(path, shapePaint);
    }

    // ----- Shape objects -----

    private static final float SHAPE_HANDLE_REACH = 22f;
    /** A shape's centre stays this far inside the canvas edge. */
    private static final float SHAPE_KEEP_RADIUS = SKETCH_RADIUS - 10f;
    private static final RectF STYLE_PANEL = new RectF(61f, 96f, 355f, 320f);
    private static final RectF STYLE_NO_FILL = new RectF(128f, 142f, 288f, 178f);
    private static final RectF STYLE_CUSTOM = new RectF(116f, 236f, 300f, 270f);

    private boolean validShapeSelection() {
        return sketchSelectedShape >= 0 && sketchSelectedShape < sketchShapes.size();
    }

    /** What a finger on the selected shape holds (a handle, the rotate dot, the shape), or GRAB_NONE. */
    private int selectedShapeGrab(float x, float y) {
        if (!validShapeSelection()) return SketchShape.GRAB_NONE;
        return sketchShapes.get(sketchSelectedShape).grabAt(x, y, SHAPE_HANDLE_REACH);
    }

    /** The topmost shape under the finger, or -1. */
    private int shapeAt(float x, float y) {
        for (int pass = 0; pass < 2; pass++) {
            for (int index = sketchShapes.size() - 1; index >= 0; index--) {
                SketchShape shape = sketchShapes.get(index);
                if (shape.aboveInk == (pass == 0) && shape.contains(x, y, 8f)) return index;
            }
        }
        return -1;
    }

    /** A touch while a shape is selected or Select is on: grab, pick another shape, or let go. */
    private void beginShapeTouch(float x, float y) {
        int grab = selectedShapeGrab(x, y);
        if (grab == SketchShape.GRAB_NONE) {
            int hit = shapeAt(x, y);
            if (hit < 0) {
                if (sketchSelectMode) {
                    showSketchLabel("TAP A SHAPE TO EDIT IT", 1500L);
                } else {
                    finishShapeEditing();
                }
                requestSketchVisual(true);
                return;
            }
            selectShape(hit);
            grab = SketchShape.GRAB_MOVE;
        }
        sketchGrab = grab;
        sketchGrabX = x;
        sketchGrabY = y;
        sketchGrabStart = sketchShapes.get(sketchSelectedShape);
        sketchGrabMoved = false;
        requestSketchVisual(true);
    }

    private void selectShape(int index) {
        sketchSelectedShape = index;
        sketchSelectMode = false;
        if (sketchShapeTool != 0) {
            sketchShapeTool = 0;
            sketchEraser = sketchResumeEraser;
        }
        sketchMenuLabel = null;
        main.removeCallbacks(hideSketchMenuLabel);
        showShapeActions();
        host.onHaptic();
    }

    /** The ring shows the selected shape's actions. */
    private void showShapeActions() {
        sketchRingVisible = true;
        sketchMenu = SKETCH_MENU_SHAPE_EDIT;
        sketchPendingTool = 0;
        sketchHintVisible = false;
        main.removeCallbacks(hideSketchHint);
        sketchOverlay = SKETCH_OVERLAY_NONE;
        sketchOverlayAwaitingRelease = false;
        sketchClearArmed = false;
    }

    /**
     * Done or a tap on empty canvas: back to what you were doing. A shape just drawn with a shape tool keeps that tool,
     * so the next drag draws another; a shape picked with Select goes back to the brush or eraser.
     */
    private void finishShapeEditing() {
        int resume = sketchPracticePreview ? 0 : sketchResumeShapeTool;
        clearShapeSelection();
        if (resume != 0 && sketchShapes.size() < SketchShape.MAX_SHAPES) {
            sketchResumeEraser = sketchEraser;
            sketchShapeTool = resume;
            sketchEraser = false;
            showSketchLabel(SketchShape.line(resume - TOOL_OBJECT_BASE)
                    ? "DRAG FROM START TO END" : "DRAG CORNER TO CORNER", 1800L);
            notifySketchSettingsChanged();
        } else {
            showDrawingToolLabel();
        }
        host.onHaptic();
    }

    /** The shape tool that drew the selected shape (0 when it was picked with Select). */
    private int sketchResumeShapeTool;

    /** Lets go of any selected shape and closes its ring, panel or colour picker. */
    private void clearShapeSelection() {
        sketchSelectedShape = -1;
        sketchResumeShapeTool = 0;
        sketchSelectMode = false;
        sketchGrab = SketchShape.GRAB_NONE;
        sketchGrabStart = null;
        if (sketchMenu == SKETCH_MENU_SHAPE_EDIT) {
            sketchRingVisible = false;
            sketchPendingTool = 0;
            sketchMenu = sketchLastMenu;
        }
        if (sketchOverlay == SKETCH_OVERLAY_STYLE
                || sketchShapeColorTarget != 0 && sketchOverlay == SKETCH_OVERLAY_COLOR) {
            sketchOverlay = SKETCH_OVERLAY_NONE;
        }
        sketchShapeColorTarget = 0;
    }

    private void dragSelectedShape(float x, float y) {
        if (!validShapeSelection() || sketchGrabStart == null) return;
        if (!sketchGrabMoved && distance(x, y, sketchGrabX, sketchGrabY) < 3f) return;
        if (!sketchGrabMoved) {
            pushSketchUndo();
            sketchGrabMoved = true;
        }
        SketchShape next = sketchGrabStart.dragged(sketchGrab, sketchGrabX, sketchGrabY, x, y, true);
        if (sketchGrab == SketchShape.GRAB_ROTATE) next = next.snappedRotation(4f);
        next = next.keptInside(SKETCH_CENTER, SKETCH_CENTER, SHAPE_KEEP_RADIUS);
        sketchGuideX = Float.NaN;
        sketchGuideY = Float.NaN;
        if (sketchGrab == SketchShape.GRAB_MOVE) next = snapMove(next);
        sketchShapes.set(sketchSelectedShape, next);
        requestSketchVisual(false);
    }

    /** Where a moved shape lines up (canvas centre, other shapes' edges and centres): a guide line, or NaN. */
    private float sketchGuideX = Float.NaN, sketchGuideY = Float.NaN;

    /** A moved shape within SketchShape.SNAP of a line-up snaps to it and shows the guide. */
    private SketchShape snapMove(SketchShape shape) {
        float[] b = shape.bounds();
        float[] xs = {b[0], (b[0] + b[2]) / 2f, b[2]}, ys = {b[1], (b[1] + b[3]) / 2f, b[3]};
        float bestX = SketchShape.SNAP + .01f, bestY = SketchShape.SNAP + .01f, dx = 0f, dy = 0f;
        java.util.List<float[]> targets = new java.util.ArrayList<>();
        targets.add(new float[]{SKETCH_CENTER, SKETCH_CENTER, SKETCH_CENTER, SKETCH_CENTER, 1f}); // centre only
        for (int index = 0; index < sketchShapes.size(); index++) {
            if (index == sketchSelectedShape) continue;
            float[] o = sketchShapes.get(index).bounds();
            targets.add(new float[]{o[0], o[1], o[2], o[3], 0f});
        }
        for (float[] t : targets) {
            float[] tx = t[4] == 1f ? new float[]{t[0]} : new float[]{t[0], (t[0] + t[2]) / 2f, t[2]};
            float[] ty = t[4] == 1f ? new float[]{t[1]} : new float[]{t[1], (t[1] + t[3]) / 2f, t[3]};
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < tx.length; j++) {
                    boolean centres = i == 1, targetCentre = t[4] == 1f || j == 1;
                    if (centres != targetCentre) continue; // centre to centre, edge to edge
                    float d = tx[j] - xs[i];
                    if (Math.abs(d) < bestX) { bestX = Math.abs(d); dx = d; sketchGuideX = tx[j]; }
                }
                for (int j = 0; j < ty.length; j++) {
                    boolean centres = i == 1, targetCentre = t[4] == 1f || j == 1;
                    if (centres != targetCentre) continue;
                    float d = ty[j] - ys[i];
                    if (Math.abs(d) < bestY) { bestY = Math.abs(d); dy = d; sketchGuideY = ty[j]; }
                }
            }
        }
        return dx == 0f && dy == 0f ? shape : shape.moved(dx, dy);
    }

    private void drawSnapGuides(Canvas canvas) {
        if (Float.isNaN(sketchGuideX) && Float.isNaN(sketchGuideY)) return;
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.2f);
        sketchUiPaint.setColor(Color.argb(210, 255, 92, 196));
        sketchUiPaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{5f, 4f}, 0f));
        if (!Float.isNaN(sketchGuideX)) {
            float half = (float) Math.sqrt(Math.max(0f, SKETCH_RADIUS * SKETCH_RADIUS
                    - (sketchGuideX - SKETCH_CENTER) * (sketchGuideX - SKETCH_CENTER)));
            canvas.drawLine(sketchGuideX, SKETCH_CENTER - half, sketchGuideX, SKETCH_CENTER + half, sketchUiPaint);
        }
        if (!Float.isNaN(sketchGuideY)) {
            float half = (float) Math.sqrt(Math.max(0f, SKETCH_RADIUS * SKETCH_RADIUS
                    - (sketchGuideY - SKETCH_CENTER) * (sketchGuideY - SKETCH_CENTER)));
            canvas.drawLine(SKETCH_CENTER - half, sketchGuideY, SKETCH_CENTER + half, sketchGuideY, sketchUiPaint);
        }
        sketchUiPaint.setPathEffect(null);
    }

    /** The shape just dragged out becomes an object under the ink and stays selected. */
    private void addDrawnShape() {
        int kind = sketchShapeTool - TOOL_OBJECT_BASE;
        int drawnWith = sketchShapeTool;
        sketchShapeTool = 0;
        sketchEraser = sketchResumeEraser;
        notifySketchSettingsChanged();
        if (sketchShapes.size() >= SketchShape.MAX_SHAPES) {
            showSketchLabel("SHAPE LIMIT REACHED", 1600L);
            return;
        }
        sketchShapes.add(SketchShape.fromDrag(kind, sketchShapeStartX, sketchShapeStartY,
                sketchShapeEndX, sketchShapeEndY, sketchColor)
                .keptInside(SKETCH_CENTER, SKETCH_CENTER, SHAPE_KEEP_RADIUS));
        selectShape(sketchShapes.size() - 1);
        sketchResumeShapeTool = drawnWith;
    }

    /** Clear removes the ink and every shape. */
    private void clearSketchContent() {
        ensureSketchBitmaps();
        resetSketchZoom();
        new Canvas(sketchBitmap).drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        sketchShapes.clear();
        clearShapeSelection();
    }

    /** Shapes an eraser stroke has started a cut in, and shapes it can't cut (too many cuts). */
    private final java.util.HashSet<SketchShape> sketchCutStarted = new java.util.HashSet<>();
    private final java.util.HashSet<SketchShape> sketchCutBlocked = new java.util.HashSet<>();
    private boolean sketchCutLimitShown;

    private void beginShapeCuts() {
        sketchCutStarted.clear();
        sketchCutBlocked.clear();
        sketchCutLimitShown = false;
    }

    /** The eraser cuts every shape it passes over; the cut moves, turns and stretches with the shape. */
    private void cutShapesAlong(float fromX, float fromY, float x, float y) {
        if (sketchShapes.isEmpty()) return;
        float reach = sketchEraserSize / 2f;
        int total = 0;
        for (SketchShape shape : sketchShapes) total += shape.cutPoints();
        for (int index = 0; index < sketchShapes.size(); index++) {
            SketchShape shape = sketchShapes.get(index);
            if (sketchCutBlocked.contains(shape)
                    || !shape.contains(x, y, reach) && !shape.contains(fromX, fromY, reach)) continue;
            if (total >= SketchShape.MAX_TOTAL_CUT_POINTS) {
                if (!sketchCutLimitShown) showSketchLabel("ERASER CAN CUT NO MORE SHAPES", 1800L);
                sketchCutLimitShown = true;
                return;
            }
            SketchShape next = shape;
            if (!sketchCutStarted.contains(shape)) {
                next = shape.withCutPoint(fromX, fromY, sketchEraserSize, true);
                if (next == null) {
                    sketchCutBlocked.add(shape);
                    continue;
                }
            }
            SketchShape more = next.withCutPoint(x, y, sketchEraserSize, false);
            if (more != null) next = more;
            if (next == shape) continue;
            total += next.cutPoints() - shape.cutPoints();
            sketchCutStarted.remove(shape);
            sketchCutStarted.add(next);
            sketchShapes.set(index, next);
        }
    }

    /** After an eraser stroke: a shape with nothing left is removed. */
    private void finishShapeCuts() {
        if (!sketchCutStarted.isEmpty()) {
            for (int index = sketchShapes.size() - 1; index >= 0; index--) {
                SketchShape shape = sketchShapes.get(index);
                if (sketchCutStarted.contains(shape) && !shape.anythingLeft()) sketchShapes.remove(index);
            }
        }
        beginShapeCuts();
    }

    private void showSketchLabel(String label, long millis) {
        sketchMenuLabel = label;
        main.removeCallbacks(hideSketchMenuLabel);
        main.postDelayed(hideSketchMenuLabel, millis);
    }

    /** Select and the selected shape's actions; false for any other tool. */
    private boolean activateShapeAction(int tool) {
        if (tool == TOOL_SELECT) {
            if (sketchShapeTool != 0) {
                sketchShapeTool = 0;
                sketchEraser = sketchResumeEraser;
            }
            closeSketchToolsAfterChoice();
            sketchSelectMode = !sketchShapes.isEmpty();
            showSketchLabel(sketchSelectMode ? "TAP A SHAPE TO EDIT IT" : "NO SHAPES YET", 1800L);
            return true;
        }
        if (tool == TOOL_SHAPE_DONE) {
            finishShapeEditing();
            return true;
        }
        if (tool < TOOL_SHAPE_BORDER || tool > TOOL_SHAPE_DELETE) return false;
        if (!validShapeSelection()) {
            clearShapeSelection();
            return true;
        }
        SketchShape shape = sketchShapes.get(sketchSelectedShape);
        int last = sketchShapes.size() - 1;
        switch (tool) {
            case TOOL_SHAPE_BORDER, TOOL_SHAPE_FILL -> {
                if (tool == TOOL_SHAPE_FILL && shape.line()) {
                    showSketchLabel("LINES HAVE NO FILL", 1400L);
                    return true;
                }
                sketchStyleFill = tool == TOOL_SHAPE_FILL;
                sketchRingVisible = false;
                sketchMenuLabel = null;
                sketchOverlay = SKETCH_OVERLAY_STYLE;
            }
            case TOOL_SHAPE_FRONT, TOOL_SHAPE_BACK -> {
                // Front lifts the shape above everything, the brush ink too; back puts it under all ink and shapes.
                boolean front = tool == TOOL_SHAPE_FRONT;
                int target = front ? last : 0;
                if (sketchSelectedShape == target && shape.aboveInk == front) {
                    showSketchLabel(front ? "ALREADY IN FRONT" : "ALREADY AT THE BACK", 1300L);
                } else {
                    pushSketchUndo();
                    sketchShapes.remove(sketchSelectedShape);
                    sketchShapes.add(target, shape.withAboveInk(front));
                    sketchSelectedShape = target;
                    sketchDocumentDirty = true;
                    showSketchLabel(front ? "MOVED TO FRONT" : "MOVED TO BACK", 1300L);
                }
            }
            case TOOL_SHAPE_COPY -> {
                if (sketchShapes.size() >= SketchShape.MAX_SHAPES) {
                    showSketchLabel("SHAPE LIMIT REACHED", 1600L);
                } else {
                    pushSketchUndo();
                    sketchShapes.add(shape.moved(18f, 18f)
                            .keptInside(SKETCH_CENTER, SKETCH_CENTER, SHAPE_KEEP_RADIUS));
                    sketchSelectedShape = sketchShapes.size() - 1;
                    showSketchLabel("COPY MADE", 1200L);
                }
            }
            default -> {
                // Still working with shapes: back to the Shapes ring, not straight into drawing.
                pushSketchUndo();
                sketchShapes.remove(sketchSelectedShape);
                clearShapeSelection();
                sketchRingVisible = true;
                sketchMenu = SKETCH_MENU_SHAPES;
                sketchLastMenu = SKETCH_MENU_SHAPES;
                sketchMenuParent = SKETCH_MENU_PRIMARY;
                sketchPendingTool = 0;
                showSketchLabel("SHAPE DELETED", 1200L);
                notifySketchSettingsChanged();
            }
        }
        return true;
    }

    /** The colour the picker shows: the shape's border or fill, or the brush or background. */
    private int pickerColorValue() {
        if (sketchShapeColorTarget != 0 && validShapeSelection()) {
            SketchShape shape = sketchShapes.get(sketchSelectedShape);
            int value = sketchShapeColorTarget == 2 ? shape.fill : shape.stroke;
            return value != 0 ? value : shape.stroke != 0 ? shape.stroke : sketchColor;
        }
        return sketchColorTargetsBackground ? sketchBackground : sketchColor;
    }

    /** A border colour on a shape with no border turns it on at Medium. */
    private void setShapeColor(boolean fill, int color, boolean undo) {
        if (!validShapeSelection()) return;
        SketchShape shape = sketchShapes.get(sketchSelectedShape);
        setSelectedShape(fill ? shape.withFill(color)
                : shape.withStroke(color, shape.width == 0 ? SketchShape.MEDIUM : shape.width), undo);
    }

    private void setSelectedShape(SketchShape next, boolean undo) {
        if (!validShapeSelection() || next == null || !next.visible()) return;
        SketchShape shape = sketchShapes.get(sketchSelectedShape);
        if (next.stroke == shape.stroke && next.fill == shape.fill && next.width == shape.width
                && next.style == shape.style && next.corner == shape.corner) return;
        if (undo) pushSketchUndo();
        sketchShapes.set(sketchSelectedShape, next);
        sketchDocumentDirty = true;
    }

    /** True when a colour shows on the ring's dark tool discs (else icons fall back to their normal ink). */
    static boolean visibleOnRing(int color) {
        return Color.alpha(color) > 160
                && .2126f * Color.red(color) + .7152f * Color.green(color) + .0722f * Color.blue(color) >= 70f;
    }

    private void drawShapeActionIcon(Canvas canvas, int tool, float cx, float cy) {
        Paint ink = sketchUiPaint;
        int line = ink.getColor();
        int behind = Color.rgb(27, 35, 44);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.6f);
        ink.setStrokeJoin(Paint.Join.ROUND);
        switch (tool) {
            case TOOL_SELECT -> drawSketchSelectIcon(canvas, ink, cx, cy);
            case TOOL_SHAPE_BORDER -> {
                // A square whose top and left sides are solid (in the shape's border colour) and whose right and
                // bottom sides are dotted: the outline and its style, not the inside.
                SketchShape shape = validShapeSelection() ? sketchShapes.get(sketchSelectedShape) : null;
                int solid = shape != null && shape.width > 0 && visibleOnRing(shape.stroke) ? shape.stroke : line;
                float s = 8f;
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeCap(Paint.Cap.ROUND);
                ink.setStrokeWidth(2.4f);
                ink.setColor(solid);
                canvas.drawLine(cx - s, cy + s, cx - s, cy - s, ink);
                canvas.drawLine(cx - s, cy - s, cx + s, cy - s, ink);
                ink.setColor(line);
                ink.setStyle(Paint.Style.FILL);
                for (int k = 0; k <= 4; k++) {
                    float along = -s + k * (2f * s / 4f);
                    canvas.drawCircle(cx + s, cy + along, 1.35f, ink);
                    canvas.drawCircle(cx + along, cy + s, 1.35f, ink);
                }
                ink.setStrokeCap(Paint.Cap.BUTT);
            }
            case TOOL_SHAPE_FILL -> {
                // A filled square (in the shape's fill colour): the inside, not the outline.
                SketchShape shape = validShapeSelection() ? sketchShapes.get(sketchSelectedShape) : null;
                int inside = shape != null && shape.fill != 0 && visibleOnRing(shape.fill)
                        ? shape.fill : Color.rgb(133, 183, 235);
                RectF square = new RectF(cx - 8f, cy - 8f, cx + 8f, cy + 8f);
                ink.setStyle(Paint.Style.FILL);
                ink.setColor(inside);
                canvas.drawRoundRect(square, 2f, 2f, ink);
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeWidth(1.6f);
                ink.setColor(line);
                canvas.drawRoundRect(square, 2f, 2f, ink);
            }
            case TOOL_SHAPE_FRONT, TOOL_SHAPE_BACK -> {
                // Two layers with the moving one lit, and an arrow up (to the front) or down (to the back).
                boolean front = tool == TOOL_SHAPE_FRONT;
                Path top = layer(cx - 3f, cy - 2.5f), bottom = layer(cx - 3f, cy + 2.5f);
                ink.setStrokeWidth(1.5f);
                if (front) {
                    ink.setStyle(Paint.Style.STROKE);
                    canvas.drawPath(bottom, ink);
                    ink.setStyle(Paint.Style.FILL);
                    canvas.drawPath(top, ink);
                } else {
                    ink.setStyle(Paint.Style.FILL);
                    canvas.drawPath(bottom, ink);
                    ink.setColor(behind);
                    canvas.drawPath(top, ink);
                    ink.setColor(line);
                    ink.setStyle(Paint.Style.STROKE);
                    canvas.drawPath(top, ink);
                }
                ink.setStyle(Paint.Style.STROKE);
                ink.setStrokeWidth(1.7f);
                ink.setStrokeCap(Paint.Cap.ROUND);
                float tipY = front ? cy - 7f : cy + 7f, tailY = front ? cy + 7f : cy - 7f;
                float barb = front ? 3.2f : -3.2f;
                canvas.drawLine(cx + 7f, tailY, cx + 7f, tipY, ink);
                canvas.drawLine(cx + 7f, tipY, cx + 4.6f, tipY + barb, ink);
                canvas.drawLine(cx + 7f, tipY, cx + 9.4f, tipY + barb, ink);
                ink.setStrokeCap(Paint.Cap.BUTT);
            }
            case TOOL_SHAPE_COPY -> {
                canvas.drawRect(cx - 7f, cy - 7f, cx + 2f, cy + 2f, ink);
                ink.setStyle(Paint.Style.FILL);
                ink.setColor(behind);
                canvas.drawRect(cx - 2f, cy - 2f, cx + 7f, cy + 7f, ink);
                ink.setStyle(Paint.Style.STROKE);
                ink.setColor(line);
                canvas.drawRect(cx - 2f, cy - 2f, cx + 7f, cy + 7f, ink);
                ink.setStrokeWidth(1.3f);
                canvas.drawLine(cx + 2.5f, cy + .5f, cx + 2.5f, cy + 4.5f, ink);
                canvas.drawLine(cx + .5f, cy + 2.5f, cx + 4.5f, cy + 2.5f, ink);
            }
            case TOOL_SHAPE_DELETE -> {
                ink.setColor(Color.rgb(240, 149, 149));
                canvas.drawLine(cx - 6f, cy - 4.5f, cx + 6f, cy - 4.5f, ink);
                canvas.drawLine(cx - 2f, cy - 6.5f, cx + 2f, cy - 6.5f, ink);
                canvas.drawRoundRect(cx - 4.5f, cy - 4.5f, cx + 4.5f, cy + 6.5f, 1.5f, 1.5f, ink);
            }
            case TOOL_SHAPE_DONE -> {
                ink.setColor(SHAPE_ACCENT);
                ink.setStrokeWidth(2.2f);
                ink.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(cx - 6f, cy, cx - 1.5f, cy + 4.5f, ink);
                canvas.drawLine(cx - 1.5f, cy + 4.5f, cx + 6.5f, cy - 4f, ink);
            }
            default -> { }
        }
        ink.setStyle(Paint.Style.STROKE);
        ink.setColor(line);
    }

    /** One flat layer (a diamond seen from above) for the order icons. */
    private static Path layer(float cx, float cy) {
        Path p = new Path();
        p.moveTo(cx - 6.5f, cy);
        p.lineTo(cx, cy - 3.2f);
        p.lineTo(cx + 6.5f, cy);
        p.lineTo(cx, cy + 3.2f);
        p.close();
        return p;
    }

    /** Select: a pointer arrow, centred on its outline (also on the app's Sketchpad page). */
    static void drawSketchSelectIcon(Canvas canvas, Paint ink, float cx, float cy) {
        Path arrow = new Path();
        arrow.moveTo(cx - 4.5f, cy - 7.75f);
        arrow.lineTo(cx - 4.5f, cy + 5.25f);
        arrow.lineTo(cx - 1.5f, cy + 2.25f);
        arrow.lineTo(cx + 1.1f, cy + 7.75f);
        arrow.lineTo(cx + 3.3f, cy + 6.75f);
        arrow.lineTo(cx + .7f, cy + 1.25f);
        arrow.lineTo(cx + 4.5f, cy + 1.25f);
        arrow.close();
        canvas.drawPath(arrow, ink);
    }

    /**
     * Where the Border panel's parts sit: the panel, title, close X, the width, style and corner rows (corners only
     * for shapes that have corners), the preset colours, Custom color and the hint. The Fill panel keeps its own.
     */
    private record BorderLayout(RectF panel, float titleY, float closeX, float closeY, float widthTop, float styleTop,
            float cornerTop, float colorY, RectF custom, float hintY) {
        static final BorderLayout CORNERS = new BorderLayout(new RectF(68f, 66f, 348f, 350f), 96f, 322f, 92f,
                108f, 148f, 188f, 240f, new RectF(116f, 262f, 300f, 294f), 322f);
        static final BorderLayout PLAIN = new BorderLayout(new RectF(61f, 84f, 355f, 334f), 114f, 326f, 110f,
                126f, 166f, -1f, 220f, new RectF(116f, 242f, 300f, 274f), 304f);
        static BorderLayout of(SketchShape shape) { return shape.corners() ? CORNERS : PLAIN; }
    }

    private static final float STYLE_ROW_HEIGHT = 32f;

    /** One button of a centred row of {@code count} buttons: 56 px wide for four, 76 px for three. */
    private static RectF styleRowBox(int index, int count, float top) {
        float width = count >= 4 ? 56f : 76f, pitch = width + 8f;
        float left = 208f - (count * pitch - 8f) / 2f + index * pitch;
        return new RectF(left, top, left + width, top + STYLE_ROW_HEIGHT);
    }

    /** The width buttons of a shape with corners: None (not for lines), Thin, Medium, Thick. */
    private static RectF styleWidthBox(int width, int first) { return styleWidthBox(width, first, BorderLayout.CORNERS); }

    private static RectF styleWidthBox(int width, int first, BorderLayout layout) {
        return styleRowBox(width - first, 4 - first, layout.widthTop());
    }

    private void drawStyleButton(Canvas canvas, RectF box, boolean on) {
        sketchUiPaint.setPathEffect(null);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(on ? Color.rgb(29, 58, 74) : Color.rgb(29, 38, 48));
        canvas.drawRoundRect(box, 10f, 10f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(on ? 1.8f : 1.2f);
        sketchUiPaint.setColor(on ? SHAPE_ACCENT : Color.rgb(47, 59, 71));
        canvas.drawRoundRect(box, 10f, 10f, sketchUiPaint);
    }

    /** A border style sample (solid, dashed or dotted line) across a button. */
    private void drawStyleSample(Canvas canvas, RectF box, int style, int ink) {
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setStrokeWidth(3f);
        sketchUiPaint.setColor(ink);
        sketchUiPaint.setPathEffect(SketchShape.dashes(style, 3f));
        Path line = new Path();
        line.moveTo(box.left + 14f, box.centerY());
        line.lineTo(box.right - 14f, box.centerY());
        canvas.drawPath(line, sketchUiPaint);
        sketchUiPaint.setPathEffect(null);
        sketchUiPaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /** A corner sample: the top-left corner of a box, rounded as much as the preset (scaled to the button). */
    private void drawCornerSample(Canvas canvas, RectF box, int radius, int ink) {
        float size = 15f, r = Math.min(size, radius * .7f);
        float left = box.centerX() - size / 2f - 2f, top = box.centerY() - size / 2f - 1f;
        Path corner = new Path();
        corner.moveTo(left, top + size + 2f);
        if (r <= .5f) corner.lineTo(left, top);
        else {
            corner.lineTo(left, top + r);
            corner.arcTo(new RectF(left, top, left + 2f * r, top + 2f * r), 180f, 90f);
        }
        corner.lineTo(left + size + 4f, top);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setStrokeJoin(Paint.Join.MITER);
        sketchUiPaint.setStrokeWidth(2.6f);
        sketchUiPaint.setColor(ink);
        canvas.drawPath(corner, sketchUiPaint);
        sketchUiPaint.setStrokeCap(Paint.Cap.BUTT);
        sketchUiPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    /** The selected shape's Border panel (width, style, corners, colours) or Fill panel (No fill, colours). */
    private void drawSketchStylePanel(Canvas canvas) {
        if (!validShapeSelection()) return;
        SketchShape shape = sketchShapes.get(sketchSelectedShape);
        BorderLayout border = sketchStyleFill ? null : BorderLayout.of(shape);
        RectF panel = border == null ? STYLE_PANEL : border.panel();
        int dim = Color.rgb(83, 91, 99);
        sketchUiPaint.setPathEffect(null);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(Color.argb(248, 19, 26, 34));
        canvas.drawRoundRect(panel, 24f, 24f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.8f);
        sketchUiPaint.setColor(SHAPE_ACCENT);
        canvas.drawRoundRect(panel, 24f, 24f, sketchUiPaint);
        drawSketchText(canvas, sketchStyleFill ? "FILL" : "BORDER", 208f, border == null ? 128f : border.titleY(),
                12f, Color.WHITE, true);
        drawPanelClose(canvas, border == null ? STYLE_CLOSE_X : border.closeX(),
                border == null ? STYLE_CLOSE_Y : border.closeY(), SHAPE_ACCENT);
        float colorY = border == null ? 208f : border.colorY();
        RectF custom = border == null ? STYLE_CUSTOM : border.custom();
        if (border != null) {
            int first = shape.line() ? 1 : 0;
            for (int width = first; width < 4; width++) {
                RectF box = styleWidthBox(width, first, border);
                boolean on = shape.width == width;
                boolean allowed = width > 0 || shape.fill != 0;
                drawStyleButton(canvas, box, on);
                int ink = !allowed ? dim : on ? Color.WHITE : PodUi.CYAN;
                if (width == 0) {
                    drawSketchText(canvas, "NONE", box.centerX(), box.centerY() + 4f, 8f, ink, true);
                } else {
                    sketchUiPaint.setStyle(Paint.Style.STROKE);
                    sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
                    sketchUiPaint.setStrokeWidth(Math.min(8f, SketchShape.WIDTHS[width]));
                    sketchUiPaint.setColor(ink);
                    canvas.drawLine(box.left + 14f, box.centerY(), box.right - 14f, box.centerY(), sketchUiPaint);
                    sketchUiPaint.setStrokeCap(Paint.Cap.BUTT);
                }
            }
            boolean bordered = shape.width > 0;
            for (int style = SketchShape.SOLID; style <= SketchShape.DOTTED; style++) {
                RectF box = styleRowBox(style, 3, border.styleTop());
                boolean on = shape.style == style;
                drawStyleButton(canvas, box, on && bordered);
                drawStyleSample(canvas, box, style, !bordered ? dim : on ? Color.WHITE : PodUi.CYAN);
            }
            if (border.cornerTop() >= 0f) {
                for (int index = 0; index < SketchShape.CORNER_RADII.length; index++) {
                    RectF box = styleRowBox(index, SketchShape.CORNER_RADII.length, border.cornerTop());
                    boolean on = shape.corner == SketchShape.CORNER_RADII[index];
                    int ink = on ? Color.WHITE : PodUi.CYAN;
                    drawStyleButton(canvas, box, on);
                    // A rounded box's first preset is its own rounding, not a sharp corner.
                    if (shape.kind == SketchShape.ROUNDED && SketchShape.CORNER_RADII[index] == 0) {
                        drawSketchText(canvas, "DEFAULT", box.centerX(), box.centerY() + 4f, 8f, ink, true);
                    } else {
                        drawCornerSample(canvas, box, SketchShape.CORNER_RADII[index], ink);
                    }
                }
            }
        } else {
            boolean allowed = shape.width > 0;
            boolean on = shape.fill == 0;
            drawStyleButton(canvas, STYLE_NO_FILL, on);
            drawSketchText(canvas, "NO FILL", 208f, 164f, 9f,
                    !allowed ? dim : on ? Color.WHITE : PodUi.CYAN, true);
        }
        int current = sketchStyleFill ? shape.fill : shape.width > 0 ? shape.stroke : 0;
        for (int index = 0; index < SKETCH_COLORS.length; index++) {
            float cx = 96f + index * 32f;
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(SKETCH_COLORS[index]);
            canvas.drawCircle(cx, colorY, 11f, sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1f);
            sketchUiPaint.setColor(Color.rgb(95, 107, 119));
            canvas.drawCircle(cx, colorY, 11f, sketchUiPaint);
            if (SKETCH_COLORS[index] == current) {
                sketchUiPaint.setStrokeWidth(2.2f);
                sketchUiPaint.setColor(SHAPE_ACCENT);
                canvas.drawCircle(cx, colorY, 15f, sketchUiPaint);
            }
        }
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(Color.rgb(40, 49, 58));
        canvas.drawRoundRect(custom, 16f, 16f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.4f);
        sketchUiPaint.setColor(Color.rgb(104, 122, 138));
        canvas.drawRoundRect(custom, 16f, 16f, sketchUiPaint);
        drawSketchColorWheelIcon(canvas, 146f, custom.centerY(), current != 0 ? current : shape.stroke);
        drawSketchText(canvas, "CUSTOM COLOR", 222f, custom.centerY() + 4f, 9f, PodUi.CYAN, true);
        String hint = !sketchStyleFill && shape.fill == 0 && !shape.line() ? "NONE NEEDS A FILL"
                : sketchStyleFill && shape.width == 0 ? "NO FILL NEEDS A BORDER" : "TAP OUTSIDE TO CLOSE";
        drawSketchText(canvas, hint, 208f, border == null ? 300f : border.hintY(), 8f, Color.rgb(155, 170, 183), false);
    }

    private void handleSketchStyleTap(float x, float y) {
        if (!validShapeSelection()) {
            sketchOverlay = SKETCH_OVERLAY_NONE;
            requestSketchVisual(true);
            return;
        }
        SketchShape shape = sketchShapes.get(sketchSelectedShape);
        BorderLayout border = sketchStyleFill ? null : BorderLayout.of(shape);
        RectF panel = border == null ? STYLE_PANEL : border.panel();
        float closeX = border == null ? STYLE_CLOSE_X : border.closeX(), closeY = border == null ? STYLE_CLOSE_Y : border.closeY();
        if (!panel.contains(x, y) || distance(x, y, closeX, closeY) <= 18f) {
            showShapeActions();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (border != null) {
            int first = shape.line() ? 1 : 0;
            for (int width = first; width < 4; width++) {
                if (!styleWidthBox(width, first, border).contains(x, y)) continue;
                if (width > 0 || shape.fill != 0) {
                    setSelectedShape(shape.withStroke(shape.stroke, width), true);
                    host.onHaptic();
                    requestSketchVisual(true);
                }
                return;
            }
            for (int style = SketchShape.SOLID; style <= SketchShape.DOTTED; style++) {
                if (!styleRowBox(style, 3, border.styleTop()).contains(x, y)) continue;
                if (shape.width > 0) {
                    setSelectedShape(shape.withStyle(style), true);
                    host.onHaptic();
                    requestSketchVisual(true);
                }
                return;
            }
            if (border.cornerTop() >= 0f) {
                for (int index = 0; index < SketchShape.CORNER_RADII.length; index++) {
                    if (!styleRowBox(index, SketchShape.CORNER_RADII.length, border.cornerTop()).contains(x, y)) continue;
                    setSelectedShape(shape.withCorner(SketchShape.CORNER_RADII[index]), true);
                    host.onHaptic();
                    requestSketchVisual(true);
                    return;
                }
            }
        } else if (STYLE_NO_FILL.contains(x, y)) {
            if (shape.width > 0) {
                setSelectedShape(shape.withFill(0), true);
                host.onHaptic();
                requestSketchVisual(true);
            }
            return;
        }
        float colorY = border == null ? 208f : border.colorY();
        for (int index = 0; index < SKETCH_COLORS.length; index++) {
            if (distance(x, y, 96f + index * 32f, colorY) <= 15f) {
                setShapeColor(sketchStyleFill, SKETCH_COLORS[index], true);
                host.onHaptic();
                requestSketchVisual(true);
                return;
            }
        }
        if ((border == null ? STYLE_CUSTOM : border.custom()).contains(x, y)) {
            openSketchColorPicker(false, sketchStyleFill ? 2 : 1);
            host.onHaptic();
            requestSketchVisual(true);
        }
    }

    private void drawSketchColorWheelIcon(Canvas canvas, float cx, float cy,
            int centerColor) {
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(4.2f);
        for (int index = 0; index < 12; index++) {
            sketchUiPaint.setColor(Color.HSVToColor(
                    new float[]{index * 30f, .86f, 1f}));
            canvas.drawArc(new RectF(cx - 6.5f, cy - 6.5f,
                            cx + 6.5f, cy + 6.5f),
                    index * 30f - 2f, 34f, false, sketchUiPaint);
        }
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(centerColor);
        canvas.drawCircle(cx, cy, 2.8f, sketchUiPaint);
    }

    private void drawSketchToolHint(Canvas canvas) {
        drawSketchArcText(canvas, "Tap the outer edge to open tools");
    }

    private void drawSketchMenuLabel(Canvas canvas) {
        float width = Math.max(92f, sketchMenuLabel.length() * 8f + 30f);
        RectF pill = new RectF(SKETCH_CENTER - width / 2f, 190f,
                SKETCH_CENTER + width / 2f, 226f);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(Color.argb(224, 18, 25, 32));
        canvas.drawRoundRect(pill, 18f, 18f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.4f);
        sketchUiPaint.setColor(sketchMenuAccent());
        canvas.drawRoundRect(pill, 18f, 18f, sketchUiPaint);
        drawSketchText(canvas, sketchMenuLabel, SKETCH_CENTER, 213f, 10f,
                Color.WHITE, true);
    }

    private void drawSketchArcText(Canvas canvas, String value) {
        if (value == null || value.isEmpty()) return;
        float start = -151f;
        float sweep = 122f;
        for (int index = 0; index < value.length(); index++) {
            float fraction = value.length() == 1 ? .5f
                    : index / (float) (value.length() - 1);
            float angle = start + sweep * fraction;
            float radians = (float) Math.toRadians(angle);
            float x = SKETCH_CENTER + (float) Math.cos(radians) * 184f;
            float y = SKETCH_CENTER + (float) Math.sin(radians) * 184f;
            canvas.save();
            canvas.rotate(angle + 90f, x, y);
            drawSketchText(canvas, String.valueOf(value.charAt(index)), x, y + 3f,
                    7f, Color.rgb(179, 193, 205), false);
            canvas.restore();
        }
    }

    private static final RectF SAVE_PANEL = new RectF(73f, 120f, 343f, 300f);
    private static final float STYLE_CLOSE_X = 328f, STYLE_CLOSE_Y = 122f;

    /** The X at a panel's top right, like the colour picker's. */
    private void drawPanelClose(Canvas canvas, float cx, float cy, int color) {
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setColor(color);
        canvas.drawLine(cx - 6f, cy - 6f, cx + 6f, cy + 6f, sketchUiPaint);
        canvas.drawLine(cx + 6f, cy - 6f, cx - 6f, cy + 6f, sketchUiPaint);
    }
    private static final RectF SAVE_WITH_BACKGROUND = new RectF(91f, 168f, 325f, 210f);
    private static final RectF SAVE_TRANSPARENT = new RectF(91f, 220f, 325f, 262f);

    /** Save as image: with the canvas background, or transparent around the drawing. */
    private void drawSketchSavePanel(Canvas canvas) {
        sketchUiPaint.setPathEffect(null);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(Color.argb(248, 19, 26, 34));
        canvas.drawRoundRect(SAVE_PANEL, 24f, 24f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.8f);
        sketchUiPaint.setColor(sketchMenuAccent());
        canvas.drawRoundRect(SAVE_PANEL, 24f, 24f, sketchUiPaint);
        drawSketchText(canvas, "SAVE AS IMAGE", 208f, 150f, 12f, Color.WHITE, true);
        drawPanelClose(canvas, 318f, 144f, sketchMenuAccent()); // any tap off the two buttons closes
        for (RectF button : new RectF[]{SAVE_WITH_BACKGROUND, SAVE_TRANSPARENT}) {
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(Color.rgb(40, 49, 58));
            canvas.drawRoundRect(button, 17f, 17f, sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.4f);
            sketchUiPaint.setColor(Color.rgb(104, 122, 138));
            canvas.drawRoundRect(button, 17f, 17f, sketchUiPaint);
        }
        drawSketchText(canvas, "WITH BACKGROUND", 208f, 194f, 10f, PodUi.CYAN, true);
        drawSketchText(canvas, "TRANSPARENT", 208f, 246f, 10f, PodUi.CYAN, true);
        drawSketchText(canvas, "SAVES TO PICTURES", 208f, 284f, 8f, Color.rgb(155, 170, 183), false);
    }

    private void handleSketchSaveTap(float x, float y) {
        boolean background = SAVE_WITH_BACKGROUND.contains(x, y), clear = SAVE_TRANSPARENT.contains(x, y);
        sketchOverlay = SKETCH_OVERLAY_NONE;
        if (background || clear) {
            host.onWidgetAction(background ? SketchImageExport.SAVE_WITH_BACKGROUND : SketchImageExport.SAVE_TRANSPARENT);
            showSketchLabel("SAVING TO PICTURES", 1600L);
            host.onHaptic();
        }
        requestSketchVisual(true);
    }

    private void drawSketchOverlay(Canvas canvas) {
        if (sketchOverlay == SKETCH_OVERLAY_SAVE) {
            drawSketchSavePanel(canvas);
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_STYLE) {
            drawSketchStylePanel(canvas);
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_CLEAR) {
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(Color.rgb(19, 26, 34));
            canvas.drawRoundRect(new RectF(63, 121, 353, 295), 22, 22, sketchUiPaint);
            drawSketchText(canvas, "Clear sketch?", 208, 158, 14, Color.WHITE, true);
            drawSketchText(canvas, "You can undo this", 208, 189, 10, PodUi.SECONDARY, false);
            sketchUiPaint.setColor(Color.rgb(40, 49, 58));
            canvas.drawRoundRect(new RectF(78, 217, 202, 273), 15, 15, sketchUiPaint);
            sketchUiPaint.setColor(Color.rgb(83, 49, 42));
            canvas.drawRoundRect(new RectF(214, 217, 338, 273), 15, 15, sketchUiPaint);
            drawSketchText(canvas, "Cancel", 140, 251, 12, PodUi.CYAN, true);
            drawSketchText(canvas, "Clear", 276, 251, 12, PodUi.WARNING, true);
            return;
        }
        RectF panel = sketchOverlay == SKETCH_OVERLAY_COLOR
                ? new RectF(61f, 86f, 355f, 336f)
                : sketchOverlay == SKETCH_OVERLAY_SIZE
                ? new RectF(61f, 96f, 355f, 320f)
                : new RectF(73f, 105f, 343f, 311f);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(Color.argb(248, 19, 26, 34));
        canvas.drawRoundRect(panel, 24f, 24f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.8f);
        sketchUiPaint.setColor(sketchOverlay == SKETCH_OVERLAY_SIZE
                ? sketchSizeTargetsEraser ? Color.rgb(255, 126, 105)
                        : Color.rgb(74, 207, 255)
                : sketchShapeColorTarget != 0 ? SHAPE_ACCENT
                : sketchColorTargetsBackground ? Color.rgb(246, 186, 76)
                        : Color.rgb(174, 126, 255));
        canvas.drawRoundRect(panel, 24f, 24f, sketchUiPaint);
        if (sketchOverlay == SKETCH_OVERLAY_COLOR) {
            drawSketchColorPicker(canvas);
        } else if (sketchOverlay == SKETCH_OVERLAY_SIZE) {
            drawSketchSizePicker(canvas);
        } else {
            drawSketchText(canvas, "BACKGROUND", 208f, 138f, 13f,
                    Color.WHITE, true);
            for (int index = 0; index < SKETCH_BACKGROUNDS.length; index++) {
                float cx = 121f + index * 58f;
                sketchUiPaint.setStyle(Paint.Style.FILL);
                sketchUiPaint.setColor(SKETCH_BACKGROUNDS[index]);
                canvas.drawCircle(cx, 177f, 16f, sketchUiPaint);
                if (SKETCH_BACKGROUNDS[index] == sketchBackground) {
                    sketchUiPaint.setStyle(Paint.Style.STROKE);
                    sketchUiPaint.setStrokeWidth(3f);
                    sketchUiPaint.setColor(PodUi.ACTIVE);
                    canvas.drawCircle(cx, 177f, 21f, sketchUiPaint);
                }
            }
            RectF clear = new RectF(116f, 218f, 300f, 270f);
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(sketchClearArmed
                    ? Color.rgb(83, 49, 42) : Color.rgb(40, 49, 58));
            canvas.drawRoundRect(clear, 18f, 18f, sketchUiPaint);
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(1.8f);
            sketchUiPaint.setColor(sketchClearArmed ? PodUi.WARNING : Color.rgb(104, 122, 138));
            canvas.drawRoundRect(clear, 18f, 18f, sketchUiPaint);
            drawSketchText(canvas, sketchClearArmed ? "TAP AGAIN TO CLEAR" : "CLEAR DRAWING",
                    208f, 250f, 11f, sketchClearArmed ? PodUi.WARNING : PodUi.ERROR, true);
            drawSketchText(canvas, "Tap outside to close", 208f, 294f, 10f,
                    Color.rgb(155, 170, 183), false);
        }
    }

    private void handleSketchOverlayTap(float x, float y) {
        if (sketchOverlay == SKETCH_OVERLAY_SAVE) {
            handleSketchSaveTap(x, y);
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_STYLE) {
            handleSketchStyleTap(x, y);
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_CLEAR) {
            boolean cancel = new RectF(78, 217, 202, 273).contains(x, y);
            boolean clear = new RectF(214, 217, 338, 273).contains(x, y);
            if (!cancel && !clear) return;
            if (clear) {
                pushSketchUndo();
                clearSketchContent();
            }
            sketchOverlay = SKETCH_OVERLAY_NONE;
            sketchShakeDetector.startCooldown(SystemClock.uptimeMillis());
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        RectF panel = new RectF(73f, 105f, 343f, 311f);
        if (!panel.contains(x, y)) {
            sketchOverlay = SKETCH_OVERLAY_NONE;
            sketchClearArmed = false;
            main.removeCallbacks(resetSketchClearArm);
            requestSketchVisual(true);
            return;
        }
        if (sketchOverlay == SKETCH_OVERLAY_COLOR) {
            for (int index = 0; index < SKETCH_COLORS.length; index++) {
                float cx = 121f + (index % 4) * 58f;
                float cy = index < 4 ? 183f : 239f;
                if (distance(x, y, cx, cy) <= 25f) {
                    sketchColor = SKETCH_COLORS[index];
                    sketchOverlay = SKETCH_OVERLAY_NONE;
                    host.onHaptic();
                    requestSketchVisual(true);
                    return;
                }
            }
        } else if (sketchOverlay == SKETCH_OVERLAY_SIZE) {
            handleSketchSizePointer(MotionEvent.ACTION_DOWN, x, y);
        } else {
            for (int index = 0; index < SKETCH_BACKGROUNDS.length; index++) {
                float cx = 121f + index * 58f;
                if (distance(x, y, cx, 177f) <= 24f) {
                    if (sketchBackground != SKETCH_BACKGROUNDS[index]) {
                        pushSketchUndo();
                        sketchBackground = SKETCH_BACKGROUNDS[index];
                    }
                    host.onHaptic();
                    requestSketchVisual(true);
                    return;
                }
            }
            if (new RectF(116f, 218f, 300f, 270f).contains(x, y)) {
                if (!sketchClearArmed) {
                    sketchClearArmed = true;
                    main.removeCallbacks(resetSketchClearArm);
                    main.postDelayed(resetSketchClearArm, 1900L);
                } else {
                    pushSketchUndo();
                    clearSketchContent();
                    sketchClearArmed = false;
                    sketchOverlay = SKETCH_OVERLAY_NONE;
                    main.removeCallbacks(resetSketchClearArm);
                }
                host.onHaptic();
                requestSketchVisual(true);
            }
        }
    }

    private void drawSketchSizePicker(Canvas canvas) {
        int accent = sketchSizeTargetsEraser ? Color.rgb(255, 126, 105)
                : Color.rgb(74, 207, 255);
        float size = sketchSizeTargetsEraser ? sketchEraserSize : sketchBrushSize;
        float minimum = sketchSizeTargetsEraser ? 4f : 1f;
        float maximum = sketchSizeTargetsEraser ? 64f : 40f;
        drawSketchText(canvas, sketchSizeTargetsEraser
                        ? "ERASER SIZE" : "BRUSH SIZE",
                208f, 133f, 13f, Color.WHITE, true);

        sketchUiPaint.setStyle(sketchSizeTargetsEraser
                ? Paint.Style.STROKE : Paint.Style.FILL);
        sketchUiPaint.setStrokeWidth(3f);
        sketchUiPaint.setColor(sketchSizeTargetsEraser
                ? accent : sketchColor);
        canvas.drawCircle(208f, 174f, Math.min(28f, Math.max(3f, size / 2f)),
                sketchUiPaint);

        float sliderLeft = 104f;
        float sliderRight = 312f;
        float sliderY = 224f;
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(5f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setColor(Color.rgb(65, 78, 90));
        canvas.drawLine(sliderLeft, sliderY, sliderRight, sliderY, sketchUiPaint);
        float fraction = (size - minimum) / (maximum - minimum);
        float thumbX = sliderLeft + fraction * (sliderRight - sliderLeft);
        sketchUiPaint.setColor(accent);
        canvas.drawLine(sliderLeft, sliderY, thumbX, sliderY, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(thumbX, sliderY, 10f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2f);
        sketchUiPaint.setColor(Color.WHITE);
        canvas.drawCircle(thumbX, sliderY, 10f, sketchUiPaint);

        drawSketchSizeStepButton(canvas, 105f, 273f, false, accent);
        drawSketchSizeStepButton(canvas, 311f, 273f, true, accent);
        drawSketchText(canvas, Math.round(size) + " PX", 208f, 279f,
                13f, Color.WHITE, true);

        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setColor(accent);
        canvas.drawLine(92f, 121f, 82f, 129f, sketchUiPaint);
        canvas.drawLine(82f, 129f, 92f, 137f, sketchUiPaint);
        canvas.drawLine(326f, 123f, 338f, 135f, sketchUiPaint);
        canvas.drawLine(338f, 123f, 326f, 135f, sketchUiPaint);
    }

    private void drawSketchSizeStepButton(Canvas canvas, float cx, float cy,
            boolean plus, int accent) {
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(Color.rgb(31, 40, 49));
        canvas.drawCircle(cx, cy, 19f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setColor(accent);
        canvas.drawCircle(cx, cy, 19f, sketchUiPaint);
        canvas.drawLine(cx - 7f, cy, cx + 7f, cy, sketchUiPaint);
        if (plus) canvas.drawLine(cx, cy - 7f, cx, cy + 7f, sketchUiPaint);
    }

    private void handleSketchSizePointer(int action, float x, float y) {
        if (action == MotionEvent.ACTION_DOWN && distance(x, y, 87f, 129f) <= 25f) {
            sketchOverlay = SKETCH_OVERLAY_NONE;
            sketchRingVisible = true;
            sketchMenu = sketchSizeTargetsEraser
                    ? SKETCH_MENU_EDIT : SKETCH_MENU_DRAW;
            sketchLastMenu = sketchMenu;
            sketchOverlayAwaitingRelease = false;
            showSketchMenuLabel(sketchMenu);
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (action == MotionEvent.ACTION_DOWN && distance(x, y, 332f, 129f) <= 25f) {
            closeSketchToolsAfterChoice();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        float minimum = sketchSizeTargetsEraser ? 4f : 1f;
        float maximum = sketchSizeTargetsEraser ? 64f : 40f;
        float value = sketchSizeTargetsEraser ? sketchEraserSize : sketchBrushSize;
        boolean changed = false;
        if (y >= 203f && y <= 246f && x >= 92f && x <= 324f) {
            float fraction = Math.max(0f, Math.min(1f, (x - 104f) / 208f));
            value = Math.round(minimum + fraction * (maximum - minimum));
            changed = true;
        } else if (action == MotionEvent.ACTION_DOWN
                && distance(x, y, 105f, 273f) <= 25f) {
            value = Math.max(minimum, value - 1f);
            changed = true;
            host.onHaptic();
        } else if (action == MotionEvent.ACTION_DOWN
                && distance(x, y, 311f, 273f) <= 25f) {
            value = Math.min(maximum, value + 1f);
            changed = true;
            host.onHaptic();
        }
        if (!changed) return;
        if (sketchSizeTargetsEraser) sketchEraserSize = value;
        else sketchBrushSize = value;
        notifySketchSettingsChanged();
        requestSketchVisual(false);
    }

    private void drawSketchColorPicker(Canvas canvas) {
        final float wheelX = 143f;
        final float wheelY = 194f; // clear of the title
        final float wheelRadius = 58f;
        boolean shape = sketchShapeColorTarget != 0;
        int pickerColor = pickerColorValue();
        int[] presets = sketchColorTargetsBackground && !shape
                ? SKETCH_BACKGROUNDS : SKETCH_COLORS;
        int accent = shape ? SHAPE_ACCENT : sketchColorTargetsBackground
                ? Color.rgb(246, 186, 76) : Color.rgb(174, 126, 255);
        drawSketchText(canvas, shape ? sketchShapeColorTarget == 2 ? "FILL COLOR" : "BORDER COLOR"
                        : sketchColorTargetsBackground ? "BACKGROUND COLOR" : "BRUSH COLOR",
                208f, 132f, 12f, Color.WHITE, true);

        for (int ring = 0; ring < 13; ring++) {
            float radius = (ring + .5f) * wheelRadius / 13f;
            float saturation = (ring + .5f) / 13f;
            sketchUiPaint.setStyle(Paint.Style.STROKE);
            sketchUiPaint.setStrokeWidth(wheelRadius / 13f + 1.2f);
            for (int segment = 0; segment < 48; segment++) {
                sketchUiPaint.setColor(Color.HSVToColor(new float[]{
                        segment * 7.5f, saturation, 1f}));
                canvas.drawArc(new RectF(wheelX - radius, wheelY - radius,
                                wheelX + radius, wheelY + radius),
                        segment * 7.5f - 1f, 9f, false, sketchUiPaint);
            }
        }
        float markerRadius = sketchSaturation * wheelRadius;
        float markerAngle = (float) Math.toRadians(sketchHue);
        float markerX = wheelX + (float) Math.cos(markerAngle) * markerRadius;
        float markerY = wheelY + (float) Math.sin(markerAngle) * markerRadius;
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2.2f);
        sketchUiPaint.setColor(Color.WHITE);
        canvas.drawCircle(markerX, markerY, 6f, sketchUiPaint);
        sketchUiPaint.setColor(Color.BLACK);
        sketchUiPaint.setStrokeWidth(1f);
        canvas.drawCircle(markerX, markerY, 7.5f, sketchUiPaint);

        RectF valueTrack = new RectF(226f, 146f, 248f, 239f); // below the title
        for (int index = 0; index < 20; index++) {
            float top = valueTrack.top + index * valueTrack.height() / 20f;
            float bottom = valueTrack.top + (index + 1) * valueTrack.height() / 20f + 1f;
            float value = 1f - index / 19f;
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(Color.HSVToColor(
                    new float[]{sketchHue, sketchSaturation, value}));
            canvas.drawRect(valueTrack.left, top, valueTrack.right, bottom,
                    sketchUiPaint);
        }
        float valueY = valueTrack.top + (1f - sketchValue) * valueTrack.height();
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2f);
        sketchUiPaint.setColor(Color.WHITE);
        canvas.drawRoundRect(new RectF(valueTrack.left - 4f, valueY - 3f,
                valueTrack.right + 4f, valueY + 3f), 3f, 3f, sketchUiPaint);

        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(pickerColor);
        canvas.drawCircle(294f, 158f, 18f, sketchUiPaint);
        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(1.5f);
        sketchUiPaint.setColor(Color.rgb(214, 225, 234));
        canvas.drawCircle(294f, 158f, 19f, sketchUiPaint);
        drawSketchText(canvas, String.format("#%06X", 0xFFFFFF & pickerColor),
                294f, 199f, 10f, Color.WHITE, true);
        drawSketchText(canvas, "R " + Color.red(pickerColor), 294f, 219f,
                9f, Color.rgb(255, 130, 134), true);
        drawSketchText(canvas, "G " + Color.green(pickerColor), 294f, 237f,
                9f, Color.rgb(111, 226, 158), true);
        drawSketchText(canvas, "B " + Color.blue(pickerColor), 294f, 255f,
                9f, Color.rgb(104, 207, 255), true);

        for (int index = 0; index < presets.length; index++) {
            float cx = sketchPickerPresetX(index, presets.length);
            float cy = 284f;
            sketchUiPaint.setStyle(Paint.Style.FILL);
            sketchUiPaint.setColor(presets[index]);
            canvas.drawCircle(cx, cy, 10f, sketchUiPaint);
            if (presets[index] == pickerColor) {
                sketchUiPaint.setStyle(Paint.Style.STROKE);
                sketchUiPaint.setStrokeWidth(2.2f);
                sketchUiPaint.setColor(accent);
                canvas.drawCircle(cx, cy, 14f, sketchUiPaint);
            }
        }
        drawSketchText(canvas, "PRESETS", 208f, 319f, 9f,
                Color.rgb(155, 170, 183), true);

        sketchUiPaint.setStyle(Paint.Style.STROKE);
        sketchUiPaint.setStrokeWidth(2f);
        sketchUiPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchUiPaint.setColor(accent);
        canvas.drawLine(92f, 121f, 82f, 129f, sketchUiPaint);
        canvas.drawLine(82f, 129f, 92f, 137f, sketchUiPaint);
        canvas.drawLine(326f, 123f, 338f, 135f, sketchUiPaint);
        canvas.drawLine(338f, 123f, 326f, 135f, sketchUiPaint);
    }

    private static float sketchPickerPresetX(int index, int count) {
        return count <= 4 ? 136f + index * 48f : 82f + index * 36f;
    }

    private void handleSketchColorPickerPointer(float x, float y) {
        final float wheelX = 143f;
        final float wheelY = 194f; // clear of the title
        final float wheelRadius = 58f;
        if (sketchShapeColorTarget != 0 && distance(x, y, 87f, 129f) <= 24f) {
            sketchShapeColorTarget = 0; // back to the Border or Fill panel
            sketchOverlay = validShapeSelection() ? SKETCH_OVERLAY_STYLE : SKETCH_OVERLAY_NONE;
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (sketchShapeColorTarget != 0 && distance(x, y, 332f, 129f) <= 24f) {
            sketchShapeColorTarget = 0;
            sketchOverlay = SKETCH_OVERLAY_NONE;
            if (validShapeSelection()) showShapeActions();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (distance(x, y, 87f, 129f) <= 24f) {
            sketchOverlay = SKETCH_OVERLAY_NONE;
            sketchRingVisible = true;
            sketchMenu = sketchColorTargetsBackground
                    ? SKETCH_MENU_BACKGROUND : SKETCH_MENU_COLOR;
            sketchLastMenu = sketchMenu;
            sketchOverlayAwaitingRelease = false;
            showSketchMenuLabel(sketchMenu);
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (distance(x, y, 332f, 129f) <= 24f) {
            closeSketchToolsAfterChoice();
            host.onHaptic();
            requestSketchVisual(true);
            return;
        }
        if (!new RectF(61f, 86f, 355f, 336f).contains(x, y)) {
            // The explicit Back and Close controls own dismissal. Ignoring empty
            // space prevents a slightly missed slider/wheel touch from closing it.
            return;
        }
        float dx = x - wheelX;
        float dy = y - wheelY;
        float radius = (float) Math.sqrt(dx * dx + dy * dy);
        if (radius <= wheelRadius + 8f) {
            sketchHue = ((float) Math.toDegrees(Math.atan2(dy, dx)) + 360f) % 360f;
            sketchSaturation = Math.min(1f, radius / wheelRadius);
            applySketchHsv();
            return;
        }
        RectF valueTouch = new RectF(215f, 128f, 259f, 250f);
        if (valueTouch.contains(x, y)) {
            sketchValue = Math.max(0f, Math.min(1f, 1f - (y - 146f) / 93f));
            applySketchHsv();
            return;
        }
        int[] presets = sketchColorTargetsBackground && sketchShapeColorTarget == 0
                ? SKETCH_BACKGROUNDS : SKETCH_COLORS;
        for (int index = 0; index < presets.length; index++) {
            float cx = sketchPickerPresetX(index, presets.length);
            if (distance(x, y, cx, 284f) <= 17f) {
                if (sketchShapeColorTarget != 0) {
                    setShapeColor(sketchShapeColorTarget == 2, presets[index], true);
                } else if (sketchColorTargetsBackground) {
                    captureSketchBackgroundPickerUndo();
                    sketchBackground = presets[index];
                } else {
                    sketchColor = presets[index];
                }
                syncSketchHsvFromColor();
                host.onHaptic();
                notifySketchSettingsChanged();
                requestSketchVisual(true);
                return;
            }
        }
    }

    private void applySketchHsv() {
        int color = Color.HSVToColor(new float[]{
                sketchHue, sketchSaturation, sketchValue});
        if (sketchShapeColorTarget != 0) {
            setShapeColor(sketchShapeColorTarget == 2, color, !sketchPickerUndoCaptured);
            sketchPickerUndoCaptured = true;
        } else if (sketchColorTargetsBackground) {
            captureSketchBackgroundPickerUndo();
            sketchBackground = color;
        } else {
            sketchColor = color;
        }
        notifySketchSettingsChanged();
        requestSketchVisual(false);
    }

    private void syncSketchHsvFromColor() {
        float[] hsv = new float[3];
        Color.colorToHSV(pickerColorValue(), hsv);
        sketchHue = hsv[0];
        sketchSaturation = hsv[1];
        sketchValue = hsv[2];
    }

    private void captureSketchBackgroundPickerUndo() {
        if (sketchPickerUndoCaptured) return;
        pushSketchUndo();
        sketchPickerUndoCaptured = true;
    }

    private void notifySketchSettingsChanged() {
        main.removeCallbacks(flushSketchSettings);
        main.postDelayed(flushSketchSettings, 140L);
    }

    private void drawSketchSegment(float fromX, float fromY, float toX, float toY) {
        ensureSketchBitmaps();
        drawSketchSegment(new Canvas(sketchBitmap), fromX, fromY, toX, toY);
    }

    private void configureSketchStrokePaint() {
        sketchPaint.setStyle(Paint.Style.STROKE);
        sketchPaint.setStrokeWidth(sketchEraser ? sketchEraserSize : sketchBrushSize);
        sketchPaint.setStrokeCap(Paint.Cap.ROUND);
        sketchPaint.setStrokeJoin(Paint.Join.ROUND);
        sketchPaint.setColor(sketchColor);
        sketchPaint.setXfermode(sketchEraser
                ? new PorterDuffXfermode(PorterDuff.Mode.CLEAR) : null);
    }

    private void drawSketchSegment(Canvas canvas, float fromX, float fromY, float toX, float toY) {
        configureSketchStrokePaint();
        canvas.drawLine(fromX, fromY, toX, toY, sketchPaint);
        if (fromX == toX && fromY == toY) {
            sketchPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(toX, toY, sketchPaint.getStrokeWidth() / 2f, sketchPaint);
        }
        sketchPaint.setXfermode(null);
    }

    private float[] clampSketchPoint(float x, float y) {
        float dx = x - SKETCH_CENTER;
        float dy = y - SKETCH_CENTER;
        float distance = (float) Math.hypot(dx, dy);
        if (distance <= SKETCH_RADIUS - 2f) return new float[]{x, y};
        float factor = (SKETCH_RADIUS - 2f) / Math.max(1f, distance);
        return new float[]{SKETCH_CENTER + dx * factor, SKETCH_CENTER + dy * factor};
    }

    private void pushSketchUndo() {
        ensureSketchBitmaps();
        sketchDocumentDirty = true;
        addSketchState(sketchUndo, captureSketchState());
        recycleSketchStack(sketchRedo);
    }

    private void undoSketch() {
        if (sketchUndo.isEmpty()) return;
        sketchDocumentDirty = true;
        addSketchState(sketchRedo, captureSketchState());
        restoreSketchState(sketchUndo.removeLast());
    }

    private void redoSketch() {
        if (sketchRedo.isEmpty()) return;
        sketchDocumentDirty = true;
        addSketchState(sketchUndo, captureSketchState());
        restoreSketchState(sketchRedo.removeLast());
    }

    private SketchState captureSketchState() {
        return new SketchState(sketchBitmap.copy(Bitmap.Config.ARGB_8888, true),
                sketchBackground, sketchShapes);
    }

    private void restoreSketchState(SketchState state) {
        if (state == null || state.bitmap == null) return;
        if (sketchBitmap != null && !sketchBitmap.isRecycled()) sketchBitmap.recycle();
        sketchBitmap = state.bitmap;
        state.bitmap = null;
        sketchBackground = state.background;
        sketchShapes.clear();
        sketchShapes.addAll(state.shapes);
        clearShapeSelection();
    }

    private static void addSketchState(ArrayDeque<SketchState> stack, SketchState value) {
        stack.addLast(value);
        while (stack.size() > 10) {
            SketchState removed = stack.removeFirst();
            removed.recycle();
        }
    }

    private static void recycleSketchStack(ArrayDeque<SketchState> stack) {
        while (!stack.isEmpty()) stack.removeFirst().recycle();
    }

    private void requestSketchVisual(boolean immediate) {
        invalidate();
        long now = SystemClock.uptimeMillis();
        long elapsed = now - lastSketchVisualAt;
        if (immediate || elapsed >= 24L) {
            main.removeCallbacks(flushSketchVisual);
            sketchVisualPending = false;
            lastSketchVisualAt = now;
            host.onVisualChanged();
        } else if (!sketchVisualPending) {
            sketchVisualPending = true;
            main.postDelayed(flushSketchVisual, 24L - elapsed);
        }
    }

    private void drawSketchText(Canvas canvas, String value, float x, float y,
            float size, int color, boolean bold) {
        if (value == null || value.isEmpty()) return;
        sketchUiPaint.setStyle(Paint.Style.FILL);
        sketchUiPaint.setColor(color);
        sketchUiPaint.setTypeface(null);
        sketchUiPaint.setFakeBoldText(false);

        // Never call Canvas.drawText from the Shizuku/root helper. INAIR's Android 14
        // build does not initialise HWUI's default Typeface for shell-hosted app code;
        // resolving it aborts the native process. This compact 5x7 alphabet is drawn
        // only with rectangles, so the same frame is safe in app, Shizuku, and root.
        String text = value.toUpperCase(java.util.Locale.ROOT);
        float scale = Math.max(1f, size / 7f);
        float advance = 6f * scale;
        float width = Math.max(0f, text.length() * advance - scale);
        float left = x - width / 2f;
        float top = y - 7f * scale;
        float weight = bold ? Math.max(.35f, scale * .24f) : 0f;
        for (int index = 0; index < text.length(); index++) {
            int[] rows = sketchGlyph(text.charAt(index));
            float glyphLeft = left + index * advance;
            for (int row = 0; row < 7; row++) {
                int bits = rows[row];
                for (int column = 0; column < 5; column++) {
                    if ((bits & (1 << (4 - column))) == 0) continue;
                    float pixelLeft = glyphLeft + column * scale;
                    float pixelTop = top + row * scale;
                    canvas.drawRect(pixelLeft, pixelTop,
                            pixelLeft + scale + weight,
                            pixelTop + scale + weight, sketchUiPaint);
                }
            }
        }
    }

    private static int[] sketchGlyph(char value) {
        return switch (value) {
            case 'A' -> new int[]{14, 17, 17, 31, 17, 17, 17};
            case 'B' -> new int[]{30, 17, 17, 30, 17, 17, 30};
            case 'C' -> new int[]{14, 17, 16, 16, 16, 17, 14};
            case 'D' -> new int[]{30, 17, 17, 17, 17, 17, 30};
            case 'E' -> new int[]{31, 16, 16, 30, 16, 16, 31};
            case 'F' -> new int[]{31, 16, 16, 30, 16, 16, 16};
            case 'G' -> new int[]{14, 17, 16, 23, 17, 17, 15};
            case 'H' -> new int[]{17, 17, 17, 31, 17, 17, 17};
            case 'I' -> new int[]{14, 4, 4, 4, 4, 4, 14};
            case 'J' -> new int[]{7, 2, 2, 2, 18, 18, 12};
            case 'K' -> new int[]{17, 18, 20, 24, 20, 18, 17};
            case 'L' -> new int[]{16, 16, 16, 16, 16, 16, 31};
            case 'M' -> new int[]{17, 27, 21, 21, 17, 17, 17};
            case 'N' -> new int[]{17, 25, 21, 19, 17, 17, 17};
            case 'O' -> new int[]{14, 17, 17, 17, 17, 17, 14};
            case 'P' -> new int[]{30, 17, 17, 30, 16, 16, 16};
            case 'Q' -> new int[]{14, 17, 17, 17, 21, 18, 13};
            case 'R' -> new int[]{30, 17, 17, 30, 20, 18, 17};
            case 'S' -> new int[]{15, 16, 16, 14, 1, 1, 30};
            case 'T' -> new int[]{31, 4, 4, 4, 4, 4, 4};
            case 'U' -> new int[]{17, 17, 17, 17, 17, 17, 14};
            case 'V' -> new int[]{17, 17, 17, 17, 17, 10, 4};
            case 'W' -> new int[]{17, 17, 17, 21, 21, 21, 10};
            case 'X' -> new int[]{17, 17, 10, 4, 10, 17, 17};
            case 'Y' -> new int[]{17, 17, 10, 4, 4, 4, 4};
            case 'Z' -> new int[]{31, 1, 2, 4, 8, 16, 31};
            case '0' -> new int[]{14, 17, 19, 21, 25, 17, 14};
            case '1' -> new int[]{4, 12, 4, 4, 4, 4, 14};
            case '2' -> new int[]{14, 17, 1, 2, 4, 8, 31};
            case '3' -> new int[]{30, 1, 1, 14, 1, 1, 30};
            case '4' -> new int[]{2, 6, 10, 18, 31, 2, 2};
            case '5' -> new int[]{31, 16, 16, 30, 1, 1, 30};
            case '6' -> new int[]{14, 16, 16, 30, 17, 17, 14};
            case '7' -> new int[]{31, 1, 2, 4, 8, 8, 8};
            case '8' -> new int[]{14, 17, 17, 14, 17, 17, 14};
            case '9' -> new int[]{14, 17, 17, 15, 1, 1, 14};
            case '#' -> new int[]{10, 31, 10, 10, 31, 10, 10};
            case ' ' -> new int[]{0, 0, 0, 0, 0, 0, 0};
            case '/' -> new int[]{1, 1, 2, 4, 8, 16, 16};
            default -> new int[]{14, 17, 1, 2, 4, 0, 4};
        };
    }

    private static final class SketchState {
        Bitmap bitmap;
        final int background;
        /** Shapes are immutable, so a copy of the list is a full snapshot. */
        final java.util.List<SketchShape> shapes;

        SketchState(Bitmap bitmap, int background, java.util.List<SketchShape> shapes) {
            this.bitmap = bitmap;
            this.background = background;
            this.shapes = new java.util.ArrayList<>(shapes);
        }

        void recycle() {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            bitmap = null;
        }
    }

    private static float distance(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    @Override protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }
    @Override protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if(closeButton!=null){if(visibility==VISIBLE)closeButton.open();else closeButton.stop();}
        if(visibility!=VISIBLE){cancelPodBluetoothInput();if(tvPress!=null)tvPress.cancel();}
        if(visibility!=VISIBLE&&timeToolRepeat!=null){timeToolSelectedField=-1;timeToolValue=-1;cancelTimeToolInput();}
        if(visibility!=VISIBLE&&podSettingsPress!=null)podSettingsPress.cancel();
        if(visibility!=VISIBLE&&cameraSlider!=null)cameraSlider.cancel();
        if(visibility!=VISIBLE&&volumeRepeat!=null){volumeRepeat.cancel();main.removeCallbacks(drawVolumeFeedback);}
        if(visibility!=VISIBLE&&utilityTap!=null){accuracy.leave();utilityTap.cancel();utilitiesAwakePress.cancel();utilityHoverTool=0;}
    }
    @Override public boolean onHoverEvent(MotionEvent event){
        float size=Math.min(getWidth(),getHeight());
        float x=flip(flipped(),(event.getX()-(getWidth()-size)/2f)*416f/Math.max(1f,size));
        float y=flip(flipped(),(event.getY()-(getHeight()-size)/2f)*416f/Math.max(1f,size));
        int next=event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT&&getPage()==3
                &&UtilityToolArc.launcher(sensorToolMode)?UtilityToolArc.at(x,y):0;
        if(next!=utilityHoverTool){utilityHoverTool=next;invalidate();host.onVisualChanged();}
        return super.onHoverEvent(event);
    }

    void release() {
        tvPress.cancel();closeButton.stop();
        timeToolSelectedField=-1;timeToolValue=-1;cancelTimeToolInput();rawTimeToolConsumed=false;
        podSettingsPress.cancel();rawPodSettingsConsumed=false;cameraSlider.cancel();
        releaseSettingsFrame();
        remotePress.cancel();
        cancelPodBluetoothInput();bluetoothActive=false;
        cancelAndroidDrag();
        main.removeCallbacks(flushAndroidResize); main.removeCallbacks(flushAndroidVisual);
        accessPress.cancel();accessTargets=null;accessRevision=0;rawAccessConsumed=false;
        shortcutUi.visible(false); rawShortcutConsumed = false;
        debuggingPress.cancel();debuggingShape=null;rawDebuggingConsumed=false;cameraShape=null;
        resetCameraZoom();rawCameraConsumed=false;resetSketchZoom();endInkStroke();
        main.removeCallbacks(flushShortcutVisual);
        if (accessTools != null) accessTools.detach();
        if (flipTools != null) flipTools.detach();
        if (maskTools != null) maskTools.detach();
        if (wallpaperTools != null) wallpaperTools.detach();
        if (shortcutTools != null) shortcutTools.detach();
        accessTools = flipTools = maskTools = wallpaperTools = shortcutTools = null;
        maskCircle = null;
        frameBackdrop = null;
        if (flippedFrame != null && !flippedFrame.isRecycled()) flippedFrame.recycle();
        flippedFrame = null;
        if (shortcutFrame != null && !shortcutFrame.isRecycled()) shortcutFrame.recycle();
        shortcutFrame = null;
        cancelClockShortcutPress();
        cancelMediaControlPress();
        releaseFeedbackFrame();
        if(accessStatusFrame!=null&&!accessStatusFrame.isRecycled())accessStatusFrame.recycle();
        accessStatusFrame=null;
        // The wallpaper page's drawing buffers (the photo itself belongs to the service).
        if(wallpaperFrame!=null&&!wallpaperFrame.isRecycled())wallpaperFrame.recycle();
        wallpaperFrame=null;
        if(indicatorMaskFrame!=null&&!indicatorMaskFrame.isRecycled())indicatorMaskFrame.recycle();
        indicatorMaskFrame=null;
        if (wallpaperComposer!=null) wallpaperComposer.release();
        wallpaperRenderer.release();
        accuracy.leave();utilityTap.cancel();utilitiesAwakePress.cancel();utilityHoverTool=0;rawUtilityConsumed=false;
        rawSketchConsumed=false;rawNavigationConsumed=false;navigationContact.cancel();
        volumeRepeat.cancel();main.removeCallbacks(drawVolumeFeedback);rawVolumeConsumed=false;
        cancelMediaSeekPreview();rawSeekConsumed=false;
        if (sketchReleased) return;
        sketchReleased = true;
        stopSketchShake();
        main.removeCallbacks(openToolsAfterRingTap);
        main.removeCallbacks(mediaHoldAction);
        main.removeCallbacks(hideSketchHint);
        main.removeCallbacks(hideSketchMenuLabel);
        main.removeCallbacks(flushSketchSettings);
        flushSketchSettings.run();
        main.removeCallbacks(resetSketchClearArm);
        main.removeCallbacks(flushSketchVisual);
        recycleSketchStack(sketchUndo);
        recycleSketchStack(sketchRedo);
        if (sketchBitmap != null && !sketchBitmap.isRecycled()) sketchBitmap.recycle();
        if (sketchFrame != null && !sketchFrame.isRecycled()) sketchFrame.recycle();
        sketchBitmap = null;
        sketchFrame = null;
        recyclePageImage();
    }

    private void recyclePageImage() {
        Bitmap previous = pageImage;
        pageImage = null;
        if (previous != null && !previous.isRecycled()) previous.recycle();
    }

    private void timeToolPointer(int action,float x,float y) {
        if(sketchReleased)return;
        int before=timeToolPress.highlighted();
        timeToolPress.pointer(action,x,y,getPage()==7);
        if(before!=timeToolPress.highlighted()){invalidate();host.onVisualChanged();}
    }

    private void clockShortcutPointer(int action,float x,float y) {
        if(sketchReleased)return;
        long now=SystemClock.uptimeMillis();
        int previous=clockShortcutPress.highlighted(now);
        clockShortcutPress.pointer(action,x,y,getPage()==0&&!clockWifiPanel,now);
        main.removeCallbacks(clearClockShortcutPress);
        if(clockShortcutPress.flashing(now))main.postDelayed(clearClockShortcutPress,ClockShortcutPress.FLASH_MS);
        if(previous!=clockShortcutPress.highlighted(now)){invalidate();host.onVisualChanged();}
    }

    private void cancelClockShortcutPress() {
        main.removeCallbacks(clearClockShortcutPress);clockShortcutPress.cancel();timeToolPress.cancel();
    }

    private boolean mediaCommandCurrent(String token,String source) {
        return !token.isEmpty()&&token.equals(MediaCommandIdentity.token(mediaTimeline))
                &&source.equals(MediaWidgetLayout.sourceIdentity(mediaTimeline));
    }
    private void mediaControlPointer(int action,float x,float y) {
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                ||action==MotionEvent.ACTION_POINTER_UP)cancelMediaControlPress();
        if(sketchReleased)return;
        long now=SystemClock.uptimeMillis();int before=mediaControlPress.highlighted(now);
        mediaControlPress.pointer(action,x,y,getPage()==1&&!mediaPickerOpen,
                MediaWidgetLayout.actions(mediaTimeline),now);
        main.removeCallbacks(clearMediaControlPress);
        if(mediaControlPress.flashing(now))main.postDelayed(clearMediaControlPress,MediaControlPress.FLASH_MS);
        if(before!=mediaControlPress.highlighted(now)){invalidate();host.onVisualChanged();}
    }
    private void cancelMediaControlPress() {
        main.removeCallbacks(clearMediaControlPress);mediaControlPress.cancel();
        main.removeCallbacks(mediaHoldAction);pressedMediaAction=-1;mediaLongPressTriggered=false;
        pressedMediaToken="";pressedMediaSource="";rawMediaContact=false;
        rawHoldAction=-1;rawTrackLastAt=0L;mediaSeek.invalidate();
        main.removeCallbacks(flushMediaSeekVisual);
    }
}
