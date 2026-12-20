package app.inairos.toolkit;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Voice search in Toolkit's search fields. A mic sits at the right end of the field; once the field has
 * text it becomes the clear (×). One tap listens with Android's speech recognition (the Pod's default recognizer),
 * shows the words in the field as you speak, and stops after a short pause; tapping again stops it. It waits up to
 * 10 seconds for you to start talking and listens for at most 30. Android picks the microphone (a connected headset's
 * usually wins over the Pod's own). It needs Toolkit's microphone permission: asked through Shizuku or Root when
 * connected, otherwise with Android's prompt. Without a speech recognizer there is no mic, only the clear.
 */
final class VoiceSearch {
    static final long START_TIMEOUT_MS = 10_000L, MAX_LISTEN_MS = 30_000L, NOTE_MS = 2_500L;
    static final String LISTENING_HINT = "Listening...";
    static final String MISSED_HINT = "Didn't catch that. Tap the mic to try again";
    static final String STOPPED_HINT = "Voice search stopped. Tap the mic to try again";
    static final String ASKING_HINT = "Turning on the microphone...";
    static final String PERMISSION_HINT = "Allow the microphone, then tap the mic again";
    private static final int PERMISSION_REQUEST = 987;

    /** What listens: Android's speech recognizer; tests use their own. */
    interface Engine {
        boolean available(Context context);
        void start(Context context, Callback callback);
        /** Whole sentences, with punctuation where the recognizer offers it. */
        default void dictate(Context context, Callback callback) { start(context, callback); }
        void stop();
        void cancel();
    }

    interface Callback {
        default void ready() {}
        /** Android's code for the failure that follows. */
        default void error(int code) {}
        void speechStarted();
        void partial(String text);
        void done(String text);
        void failed(boolean nothingHeard);
    }

    /** Which engine new fields get (tests swap it before building a page). */
    static Supplier<Engine> engines = AndroidEngine::new;
    /** Whether the microphone may be used (tests swap it). */
    static java.util.function.Predicate<Context> permission = context ->
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;

    private static final Map<EditText, VoiceSearch> ATTACHED = new WeakHashMap<>();

    static final int NONE = 0, MIC = 1, CLEAR = 2;

    private final EditText field;
    private final boolean clear;
    private final Engine engine;
    private final boolean available;
    private final Icon icon;
    private final Handler main = new Handler(Looper.getMainLooper());
    private CharSequence restingHint;
    private boolean listening, heard, downOnIcon, overIcon, ownHint;
    private long session;
    private final Runnable restoreHint = this::restoreHint;
    private final Runnable pulse = new Runnable() {
        @Override public void run() {
            if (!listening) return;
            icon.setPulse((SystemClock.uptimeMillis() % 1200L) / 1200f);
            main.postDelayed(this, 50L);
        }
    };

    /**
     * Adds the mic (and, with {@code clear}, the clear ×) to a search field. The field keeps its own start icon,
     * padding and listeners; the mic takes only taps on its own end of the field. Safe to call twice.
     */
    static VoiceSearch attach(EditText field, boolean clear) {
        VoiceSearch existing = ATTACHED.get(field);
        if (existing != null) return existing;
        VoiceSearch voice = new VoiceSearch(field, clear);
        ATTACHED.put(field, voice);
        return voice;
    }

    /** The voice search on a field, or null (tests). */
    static VoiceSearch of(EditText field) { return ATTACHED.get(field); }

    // The mic's tap is its own action: the field's click (which opens a keyboard) must not run for it.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private VoiceSearch(EditText field, boolean clear) {
        this.field = field;
        this.clear = clear;
        this.engine = engines.get();
        boolean recognizer;
        try {
            recognizer = engine.available(field.getContext());
        } catch (RuntimeException failure) {
            recognizer = false;
        }
        this.available = recognizer;
        this.icon = new Icon(field.getContext());
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) { refresh(); }
        });
        field.setOnTouchListener((view, event) -> touch(event));
        field.setOnHoverListener((view, event) -> {
            boolean over = mode() != NONE && event.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT
                    && onIcon(event.getX());
            if (over != overIcon) {
                overIcon = over;
                icon.setHover(over);
            }
            return false;
        });
        // Pages that set their own start icon later must not lose the mic.
        field.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> refresh());
        field.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { cancel(); }
        });
        ViewTreeObserver.OnWindowFocusChangeListener focus = hasFocus -> { if (!hasFocus) cancel(); };
        field.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
        refresh();
    }

    /** What the field's end shows now: nothing, the mic, or the clear. */
    int mode() {
        if (listening) return MIC;
        if (field.length() > 0) return clear ? CLEAR : NONE;
        return available ? MIC : NONE;
    }

    boolean listening() { return listening; }
    boolean available() { return available; }

    private void refresh() {
        int mode = mode();
        icon.setMode(mode);
        Drawable[] current = field.getCompoundDrawablesRelative();
        Drawable want = mode == NONE ? null : icon;
        if (current[2] != want) field.setCompoundDrawablesRelative(current[0], current[1], want, current[3]);
    }

    /** Whether x (in the field) is on the mic / clear at its end, with a little room around it. */
    boolean onIcon(float x) {
        int room = PodUi.dp(field.getContext(), 12), size = icon.getIntrinsicWidth();
        if (field.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL)
            return x <= field.getPaddingLeft() + size + room;
        return x >= field.getWidth() - field.getPaddingRight() - size - room;
    }

    private boolean touch(MotionEvent event) {
        if (mode() == NONE) { downOnIcon = false; return false; }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downOnIcon = onIcon(event.getX());
                return downOnIcon;  // a tap on the mic neither moves the cursor nor opens a keyboard
            case MotionEvent.ACTION_MOVE:
                return downOnIcon;
            case MotionEvent.ACTION_UP: {
                boolean was = downOnIcon;
                downOnIcon = false;
                if (was && onIcon(event.getX())) tap();
                return was;
            }
            case MotionEvent.ACTION_CANCEL: {
                boolean was = downOnIcon;
                downOnIcon = false;
                return was;
            }
            default:
                return downOnIcon;
        }
    }

    /** The mic or clear was tapped. */
    void tap() {
        if (listening) { engine.stop(); return; }  // finish with what was heard so far
        int mode = mode();
        if (mode == CLEAR) {
            field.setText("");
            HapticEngine.perform(field.getContext(), HapticEngine.KEY);
            return;
        }
        if (mode != MIC) return;
        if (!permission.test(field.getContext())) { askPermission(); return; }
        start();
    }

    private void start() {
        Context context = field.getContext();
        listening = true;
        heard = false;
        long ticket = ++session;
        main.removeCallbacks(restoreHint);
        if (!ownHint) restingHint = field.getHint();
        showHint(LISTENING_HINT);
        icon.setListening(true);
        refresh();
        HapticEngine.perform(context, HapticEngine.ACTION);
        main.post(pulse);
        main.postDelayed(() -> {
            if (ticket == session && listening && !heard) { engine.cancel(); finish(ticket, null, MISSED_HINT); }
        }, START_TIMEOUT_MS);
        main.postDelayed(() -> { if (ticket == session && listening) engine.stop(); }, MAX_LISTEN_MS);
        try {
            engine.start(context, new Callback() {
                @Override public void speechStarted() { main.post(() -> { if (ticket == session) heard = true; }); }
                @Override public void partial(String text) {
                    main.post(() -> {
                        if (ticket != session || !listening || text == null || text.trim().isEmpty()) return;
                        heard = true;
                        put(text);
                    });
                }
                @Override public void done(String text) {
                    main.post(() -> {
                        if (ticket != session) return;
                        boolean empty = text == null || text.trim().isEmpty();
                        finish(ticket, empty ? null : text, empty ? MISSED_HINT : null);
                    });
                }
                @Override public void failed(boolean nothingHeard) {
                    main.post(() -> { if (ticket == session) finish(ticket, null, nothingHeard ? MISSED_HINT : STOPPED_HINT); });
                }
            });
        } catch (RuntimeException failure) {
            finish(ticket, null, STOPPED_HINT);
        }
    }

    /** Stops listening and throws away what was heard (left the page, the window lost focus). */
    void cancel() {
        if (!listening) return;
        long ticket = session;
        try { engine.cancel(); } catch (RuntimeException ignored) {}
        finish(ticket, null, null);
    }

    private void finish(long ticket, String text, String note) {
        if (ticket != session || !listening) return;
        listening = false;
        session++;
        main.removeCallbacks(pulse);
        icon.setListening(false);
        if (text != null) put(text);
        if (note != null) {
            showHint(note);
            main.postDelayed(restoreHint, NOTE_MS);
        } else {
            restoreHint();
        }
        refresh();
    }

    private void put(String text) {
        String value = text.trim();
        if (value.length() > DrawerKeypad.MAX_LENGTH) value = value.substring(0, DrawerKeypad.MAX_LENGTH);
        field.setText(value);
        field.setSelection(field.length());
    }

    private void showHint(CharSequence hint) {
        ownHint = true;
        field.setHint(hint);
    }

    private void restoreHint() {
        if (!ownHint) return;
        ownHint = false;
        field.setHint(restingHint);
    }

    private void askPermission() {
        Context context = field.getContext();
        PrivilegeBridge bridge = PrivilegeBridge.get(context);
        if (!bridge.isConnected()) { askAndroid(); return; }
        if (!ownHint) restingHint = field.getHint();
        main.removeCallbacks(restoreHint);
        showHint(ASKING_HINT);
        long ticket = ++session;
        bridge.setToolkitRuntimePermission(Manifest.permission.RECORD_AUDIO, true, accepted -> main.post(() -> {
            if (ticket != session || listening) return;
            restoreHint();
            // A helper answer is not the permission: check the app's own.
            if (permission.test(field.getContext()) && field.isAttachedToWindow()) start(); else askAndroid();
        }));
    }

    private void askAndroid() {
        Activity activity = activity(field.getContext());
        if (!ownHint) restingHint = field.getHint();
        main.removeCallbacks(restoreHint);
        showHint(PERMISSION_HINT);
        main.postDelayed(restoreHint, NOTE_MS * 2);
        if (activity != null && !activity.isFinishing())
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, PERMISSION_REQUEST);
    }

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity found) return found;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    /** Android's speech recognizer (the device's default recognition service). */
    static final class AndroidEngine implements Engine, RecognitionListener {
        private SpeechRecognizer recognizer;
        private Callback callback;

        @Override public boolean available(Context context) { return SpeechRecognizer.isRecognitionAvailable(context); }

        @Override public void start(Context context, Callback callback) {
            listen(context, callback, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH);
        }
        @Override public void dictate(Context context, Callback callback) {
            listen(context, callback, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        }
        private void listen(Context context, Callback callback, String model) {
            this.callback = callback;
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context);
                recognizer.setRecognitionListener(this);
            }
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, model);
            if (android.os.Build.VERSION.SDK_INT >= 33 && RecognizerIntent.LANGUAGE_MODEL_FREE_FORM.equals(model))
                intent.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName());
            // Stop after a short pause (some recognizers ignore these and use their own).
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L);
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_000L);
            recognizer.startListening(intent);
        }

        @Override public void stop() { if (recognizer != null) recognizer.stopListening(); }

        @Override public void cancel() {
            if (recognizer == null) return;
            recognizer.cancel();
            recognizer.destroy();
            recognizer = null;
        }

        private static String first(Bundle results) {
            ArrayList<String> heard = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            return heard == null || heard.isEmpty() ? "" : heard.get(0);
        }

        @Override public void onReadyForSpeech(Bundle params) { if (callback != null) callback.ready(); }
        @Override public void onBeginningOfSpeech() { if (callback != null) callback.speechStarted(); }
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onError(int error) {
            if (callback == null) return;
            callback.error(error);
            callback.failed(error == SpeechRecognizer.ERROR_NO_MATCH
                    || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
        }
        @Override public void onResults(Bundle results) { if (callback != null) callback.done(first(results)); }
        @Override public void onPartialResults(Bundle partialResults) {
            if (callback != null) callback.partial(first(partialResults));
        }
        @Override public void onEvent(int eventType, Bundle params) {}
    }

    /** The mic or the clear (×) at the field's end: gray, cyan while hovered, blue while listening (pulsing). */
    static final class Icon extends Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final android.graphics.Path microphone = new android.graphics.Path();
        private final float unit;
        private int mode = MIC;
        private boolean hover, listening;
        private float pulse;

        Icon(Context context) {
            unit = PodUi.scale(context);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
            microphone.addRoundRect(-3.5f, -8f, 3.5f, 3f, 3.5f, 3.5f, android.graphics.Path.Direction.CW);
            microphone.arcTo(-6.5f, -4f, 6.5f, 6f, 0f, 180f, true);
            microphone.moveTo(0f, 6f);
            microphone.lineTo(0f, 9f);
            microphone.moveTo(-3.5f, 9f);
            microphone.lineTo(3.5f, 9f);
            int size = getIntrinsicWidth();
            setBounds(0, 0, size, size);
        }

        void setMode(int value) { if (mode != value) { mode = value; invalidateSelf(); } }
        void setHover(boolean value) { if (hover != value) { hover = value; invalidateSelf(); } }
        void setListening(boolean value) { if (listening != value) { listening = value; pulse = 0f; invalidateSelf(); } }
        void setPulse(float value) { pulse = value; invalidateSelf(); }
        int mode() { return mode; }
        boolean listeningLook() { return listening; }

        @Override public int getIntrinsicWidth() { return Math.round(22 * unit); }
        @Override public int getIntrinsicHeight() { return Math.round(22 * unit); }

        @Override public void draw(Canvas canvas) {
            if (mode == NONE) return;
            float cx = getBounds().exactCenterX(), cy = getBounds().exactCenterY(), u = unit;
            int color = listening ? PodUi.ACTIVE : hover ? PodUi.CYAN : PodUi.SECONDARY;
            int alpha = listening ? Math.round(255 * (0.55f + 0.45f * (float) Math.abs(Math.cos(Math.PI * pulse)))) : 255;
            ink.setColor(color);
            // Android's search magnifier is drawn at 60% opacity in the Pod's density assets.
            if (mode == MIC && !listening && !hover) alpha = 153;
            ink.setAlpha(alpha);
            ink.setStrokeWidth(2f * u);
            if (mode == CLEAR) {
                float h = 5.5f * u;
                canvas.drawLine(cx - h, cy - h, cx + h, cy + h, ink);
                canvas.drawLine(cx + h, cy - h, cx - h, cy + h, ink);
                return;
            }
            int save = canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(u, u);
            ink.setStrokeWidth(2f);
            if (listening) {
                ink.setStyle(Paint.Style.FILL);
                rect.set(-3.5f, -8f, 3.5f, 3f);
                canvas.drawRoundRect(rect, 3.5f, 3.5f, ink);
                ink.setStyle(Paint.Style.STROKE);
            }
            canvas.drawPath(microphone, ink);
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
