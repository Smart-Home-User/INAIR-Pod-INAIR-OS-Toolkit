package app.inairos.toolkit;

import java.util.List;

/**
 * One open IR remote on the Pod: sending (tap, hold for a second code, repeat while held) and learning (tap a button,
 * then press it on the real remote; an AC's settings by stepping the real remote's temperature). Main thread only. The
 * host draws the page from view() and gives presses back as button keys or IrFace actions.
 *
 * Each AC setting has its own learned code.
 */
final class IrSession {
    interface Host {
        IrRemotes.Remote remote();
        boolean save(IrRemotes.Remote expected, String key, IrCapture capture);
        void send(IrCapture capture);
        default void holdFeedback() {}
        void review(IrRemotes.Remote expected, String key, IrCapture capture, boolean suspect,
                java.util.function.Consumer<IrCapture> decision);
        /** Starts learning; the result comes back on the main thread. */
        void learn(IrBlaster.LearnResult result);
        void cancelLearn();
        boolean blasterReady();
        /** The blaster's own line when it isn't ready, else "". */
        String blasterStatus();
        void redraw();
        void postDelayed(Runnable r, long ms);
        void cancel(Runnable r);
        long now();
        /** The AC's last setting, or null for the defaults. */
        default AcCodes.State loadAc() { return null; }
        default void saveAc(AcCodes.State s) {}
        /** A button's code went out (a fan speed or light color is remembered and shown selected). */
        default void sent(String key) {}
        /** The fan speed or light color sent last, or "". */
        default String lastSent() { return ""; }
        /** The hub link for the page (IrFace.HUB_*), or IrFace.HUB_NONE when the remote doesn't send through the hub. */
        default int hubLink() { return IrFace.HUB_NONE; }
    }

    enum Phase { IDLE, WAIT, WAIT_HOLD, AC_PREP, AC_WALK }

    static final long HOLD_MS = 500, REPEAT_START_MS = 400, REPEAT_MIN_MS = 110, FEEDBACK_MS = 2500, AC_NOTE_MS = 3000;

    private final Host host;
    private boolean learning;
    private Phase phase = Phase.IDLE;
    private String waitingKey = "";
    private long deadline;
    private String feedback1 = "", feedback2 = "";
    private int feedbackColor;
    private long feedbackUntil;
    private AcCodes.State ac;
    private String acNote = "";
    private int acNoteColor;
    private long acNoteUntil;
    private int walkStep = 1, walkStart, walkLearned;
    private int learnToken;
    private boolean reviewing;
    boolean reviewing() { return reviewing; }
    // Holding a button.
    private String held = "";
    private boolean heldConsumed;
    private final Runnable holdFire = this::holdFired, repeatFire = this::repeatFired, tick = this::tick;

    IrSession(Host host) { this.host = host; }

    boolean learning() { return learning; }
    Phase phase() { return phase; }
    String acMode() { return ac().mode(); }
    int acTemp() { return ac().temp(); }

    /** The AC's setting, within what this AC has (its modes, its temperature range and unit). */
    AcCodes.State ac() {
        IrRemotes.Remote r = host.remote();
        boolean f = r != null && r.fahrenheit;
        if (ac == null) {
            AcCodes.State saved = host.loadAc();
            ac = saved != null ? saved : AcCodes.defaults(f);
        }
        if (ac.fahrenheit() != f) ac = ac.inUnit(f);
        if (r != null && r.kind == IrRemotes.Kind.AC) {
            int t = Math.max(r.minTemp(), Math.min(r.maxTemp(), ac.temp()));
            if (t != ac.temp()) ac = ac.withTemp(t);
            List<String> modes = r.acModeList();
            if (!modes.contains(ac.mode())) ac = ac.withMode(modes.get(0));
            if (AcCodes.fanIndex(ac.fan()) < 0) ac = ac.withFan(AcCodes.AUTO);
        }
        return ac;
    }

    private void setAc(AcCodes.State next) {
        ac = next;
        host.saveAc(next);
    }

    /** A setting in words: "Cool 24° fan Auto" (Fan mode has no temperature). */
    static String settingName(AcCodes.State s) {
        String mode = AcCodes.modeName(s.mode());
        return (AcCodes.FAN.equals(s.mode()) ? mode : mode + " " + s.temp() + "°") + " fan " + AcCodes.fanName(s.shownFan());
    }

    /** The page's header, marks and bottom line. */
    IrFace.View view() {
        IrRemotes.Remote r = host.remote();
        // Through the hub, connecting is shown as the hub's line (with its dot), not as a problem.
        int hub = host.hubLink();
        String note = host.blasterReady() || hub == IrFace.HUB_CONNECTING ? "" : host.blasterStatus();
        long now = host.now();
        AcCodes.State s = r != null && r.kind == IrRemotes.Kind.AC ? ac() : null;
        String panel = !note.isEmpty() ? note : now < acNoteUntil ? acNote : "";
        int panelColor = !note.isEmpty() ? PodUi.WARNING : acNoteColor;
        if (!learning) {
            String fb = now < feedbackUntil ? feedback1 : "";
            if (s != null && panel.isEmpty() && !fb.isEmpty()) { panel = fb; panelColor = feedbackColor; }
            // An AC shows the hub on its display's top line while it isn't connected.
            if (s != null && panel.isEmpty() && (hub == IrFace.HUB_CONNECTING || hub == IrFace.HUB_DISCONNECTED)) {
                panel = IrFace.hubLine(hub);
                panelColor = PodUi.SECONDARY;
            }
            return new IrFace.View(r, false, "", "", "", 0, 0, "Learn", s == null ? "" : s.mode(), s == null ? 0 : s.temp(),
                    note.isEmpty() || (!fb.isEmpty() && feedbackColor == PodUi.CYAN) ? fb : note, caption(r), s, panel, panelColor).withLast(host.lastSent()).withHub(hub);
        }
        String l1, l2, link;
        int c1 = PodUi.TEXT, c2 = PodUi.SECONDARY;
        int secs = (int) Math.max(0, (deadline - now + 999) / 1000);
        String label = IrRemotes.label(r, base(waitingKey));
        switch (phase) {
            case WAIT -> {
                l1 = IrRemotes.PLAY.equals(waitingKey) ? "Press Play or Play/Pause" : "Press " + label + " on your remote";
                l2 = "Point it at the blaster · " + secs + " s";
                c2 = PodUi.CYAN;
                link = "Cancel";
            }
            case WAIT_HOLD -> {
                if (IrRemotes.PLAY.equals(base(waitingKey))) {
                    l1 = "Press Pause if separate";
                    l2 = (r != null && r.has(waitingKey) ? "Skip keeps saved Pause" : "One button? Tap Skip") + " · " + secs + " s";
                } else {
                    l1 = "Now hold " + label + " on your remote";
                    l2 = "For its Off code · " + secs + " s";
                }
                c2 = PodUi.CYAN;
                link = "Skip";
            }
            case AC_PREP -> {
                boolean down = walkStep < 0;
                l1 = "Set your remote to " + settingName(s.withTemp(s.temp() - walkStep));
                l2 = "then tap Start and press Temp " + (down ? "down" : "up") + " on it";
                link = "Start";
            }
            case AC_WALK -> {
                l1 = (walkLearned == 0 ? "Press Temp " : "Press Temp ") + (walkStep < 0 ? "down" : "up")
                        + (walkLearned == 0 ? " on your remote" : " again");
                l2 = "Learning " + settingName(s) + " · " + secs + " s";
                c2 = PodUi.CYAN;
                link = "Stop";
            }
            default -> {
                if (now < feedbackUntil) {
                    l1 = feedback1;
                    l2 = feedback2;
                    c1 = feedbackColor;
                } else if (r != null && r.kind == IrRemotes.Kind.AC) {
                    l1 = "Tap the display to learn this";
                    l2 = "setting, or tap a button";
                } else {
                    l1 = "Tap a button here,";
                    l2 = "then press it on your remote";
                }
                link = "Done";
            }
        }
        return new IrFace.View(r, true, waitingKey, l1, l2, c1, c2, link, s == null ? "" : s.mode(),
                s == null ? 0 : s.temp(), note, "", s, panel, panelColor);
    }

    private static String caption(IrRemotes.Remote r) {
        if (r == null) return "";
        if (r.kind == IrRemotes.Kind.AC || r.kind == IrRemotes.Kind.LIGHT || r.kind == IrRemotes.Kind.FAN)
            return r.has(IrRemotes.POWER + IrRemotes.HOLD) ? "Power: tap for On · hold for Off" : "";
        return "";
    }

    static String modeName(String mode) { return AcCodes.modeName(mode); }

    private static String base(String key) {
        return key.endsWith(IrRemotes.HOLD) ? key.substring(0, key.length() - IrRemotes.HOLD.length()) : key;
    }

    // ----- Learn link -----

    /** The cyan link: Learn, Done, Cancel, Skip, Start or Stop. */
    void link() {
        if (reviewing) return;
        IrRemotes.Remote r = host.remote();
        if (r == null) return;
        if (!learning) {
            learning = true;
            phase = Phase.IDLE;
            feedbackUntil = 0;
            releaseHeld();
        } else switch (phase) {
            case IDLE -> {
                learning = false;
                feedbackUntil = 0;
            }
            case WAIT, AC_WALK -> stopWaiting(phase == Phase.AC_WALK && walkLearned > 0
                    ? walkDone() : new String[]{"Stopped", "Tap a button to learn it"}, PodUi.SECONDARY);
            case WAIT_HOLD -> stopWaiting(new String[]{IrRemotes.label(r, base(waitingKey)) + " learned",
                    "Tap any button to learn it"}, PodUi.SUCCESS);
            case AC_PREP -> startWalk();
        }
        host.redraw();
    }

    /** Leaving the page or closing the widgets: stops learning and holding. */
    void stop() {
        reviewing = false;
        if (waitingForRemote()) host.cancelLearn();
        learnToken++;
        phase = Phase.IDLE;
        waitingKey = "";
        learning = false;
        host.cancel(tick);
        releaseHeld();
    }

    private boolean waitingForRemote() {
        return phase == Phase.WAIT || phase == Phase.WAIT_HOLD || phase == Phase.AC_WALK;
    }

    private void note(String text, int color) {
        acNote = text;
        acNoteColor = color;
        acNoteUntil = host.now() + AC_NOTE_MS;
        host.redraw();
        host.postDelayed(host::redraw, AC_NOTE_MS + 50);
    }

    // ----- Presses -----

    /** A press on a learnable button (key) or an IrFace action. */
    void down(String key) {
        if (reviewing) return;
        IrRemotes.Remote r = host.remote();
        if (r == null || key == null) return;
        if (key.startsWith("@")) {
            action(r, key);
            return;
        }
        if (learning) {
            if (waitingForRemote()) host.cancelLearn();
            startWait(key, Phase.WAIT);
            return;
        }
        IrCapture code = r.signal(key);
        if (code == null) {
            feedback("Not learned yet · tap Learn", "", PodUi.WARNING);
            return;
        }
        releaseHeld();
        held = key;
        heldConsumed = false;
        if (IrRemotes.twoCode(r.kind, key) && r.has(key + IrRemotes.HOLD)) {
            host.postDelayed(holdFire, HOLD_MS);  // Tap code on release, hold code after HOLD_MS
            return;
        }
        host.send(code);
        host.sent(key);
        heldConsumed = true;
        if (IrRemotes.repeats(key)) host.postDelayed(repeatFire, REPEAT_START_MS);
    }

    void up(String key) {
        if (key == null || !key.equals(held)) return;
        IrRemotes.Remote r = host.remote();
        if (!heldConsumed && r != null) {
            IrCapture code = r.signal(key);
            if (code != null) {
                host.send(code);
                host.sent(key);
            }
        }
        releaseHeld();
    }

    /** The finger lifted from whatever button is held. */
    void release() { up(held); }

    /** A touch that wandered off or was cancelled: nothing more is sent. */
    void cancelHold() { releaseHeld(); }

    private boolean repeatFeedback;
    private void releaseHeld() {
        repeatFeedback = false;
        host.cancel(holdFire);
        host.cancel(repeatFire);
        held = "";
        heldConsumed = true;
    }

    private void holdFired() {
        IrRemotes.Remote r = host.remote();
        if (held.isEmpty() || r == null) return;
        IrCapture code = r.signal(held + IrRemotes.HOLD);
        if (code != null) {
            host.holdFeedback();
            host.send(code);
        }
        heldConsumed = true;
    }

    private void repeatFired() {
        IrRemotes.Remote r = host.remote();
        if (held.isEmpty() || r == null) return;
        IrCapture code = r.signal(held);
        if (code == null) return;
        if (!repeatFeedback) {
            repeatFeedback = true;
            host.holdFeedback();
        }
        host.send(code);
        long period = Math.max(REPEAT_MIN_MS, IrCodec.length(code.pulses()) / 1000 + 40);
        host.postDelayed(repeatFire, period);
    }

    /** The AC's Mode, Fan speed and Temp buttons, and its display. */
    private void action(IrRemotes.Remote r, String a) {
        if (r.kind != IrRemotes.Kind.AC) return;
        if (learning && phase != Phase.IDLE && phase != Phase.AC_PREP) return;  // Waiting for the real remote
        if (learning && phase == Phase.AC_PREP) phase = Phase.IDLE;  // Any other choice leaves Start
        AcCodes.State s = ac();
        if (IrFace.AC_PANEL.equals(a)) {
            if (learning) {
                walkStep = s.temp() <= r.minTemp() || AcCodes.FAN.equals(s.mode()) ? -1 : 1;
                if (AcCodes.FAN.equals(s.mode())) walkStep = 0;
                if (walkStep == 0) startWait(IrRemotes.ac(s.mode(), s.temp(), s.shownFan()), Phase.WAIT);
                else {
                    phase = Phase.AC_PREP;
                    host.redraw();
                }
            }
            return;
        }
        AcCodes.State next;
        if (IrFace.AC_MODE.equals(a)) {
            List<String> modes = r.acModeList();
            next = s.withMode(modes.get((modes.indexOf(s.mode()) + 1) % modes.size()));
        } else if (IrFace.AC_FAN.equals(a)) {
            if (AcCodes.AUTO.equals(s.mode()) || AcCodes.DRY.equals(s.mode())) {
                note(AcCodes.modeName(s.mode()) + " sets its own fan speed", PodUi.SECONDARY);
                return;
            }
            next = s.withFan(AcCodes.FANS[(Math.max(0, AcCodes.fanIndex(s.fan())) + 1) % AcCodes.FANS.length]);
        } else {
            int step = IrFace.AC_PLUS.equals(a) ? 1 : IrFace.AC_MINUS.equals(a) ? -1 : 0;
            if (step == 0) return;
            if (AcCodes.FAN.equals(s.mode())) {
                note("Fan mode has no temperature", PodUi.SECONDARY);
                return;
            }
            int t = s.temp() + step;
            if (t < r.minTemp() || t > r.maxTemp()) return;
            next = s.withTemp(t);
        }
        setAc(next);
        if (learning) {
            host.redraw();
            return;
        }
        sendAc(r);
    }

    /** Sends only the recording for the displayed setting. */
    private void sendAc(IrRemotes.Remote r) {
        AcCodes.State s = ac();
        IrCapture code = r.signal(IrRemotes.ac(s.mode(), s.temp(), s.shownFan()));
        if (code == null) {
            note(settingName(s) + " isn’t learned yet · tap Learn", PodUi.WARNING);
            return;
        }
        host.send(code);
        host.redraw();
    }

    // ----- Learning -----

    private void startWait(String key, Phase p) {
        phase = p;
        waitingKey = key;
        deadline = host.now() + IrBlaster.LEARN_MS;
        feedbackUntil = 0;
        IrRemotes.Remote expected = host.remote();
        int token = ++learnToken;
        host.learn(new IrBlaster.LearnResult() {
            @Override public void learned(int[] code, int hz) {
                if (token == learnToken) gotCode(expected, code, hz);
            }
            @Override public void failed(String reason) { if (token == learnToken) gotFailure(reason); }
        });
        host.cancel(tick);
        host.postDelayed(tick, 1000);
        host.redraw();
    }

    private void tick() {
        if (!waitingForRemote()) return;
        host.redraw();
        host.postDelayed(tick, 1000);
    }

    private void gotCode(IrRemotes.Remote expected, int[] code, int hz) {
        if (!IrRemotes.sameRecording(expected, host.remote())) {
            stopWaiting(new String[]{"Remote changed", "Record the button again"}, PodUi.WARNING);
            return;
        }
        IrCapture capture = IrCapture.recorded(code, hz);
        if (capture == null) { gotFailure("INCOMPLETE"); return; }
        boolean suspect = capture.questionable() || (hz != 0 && !IrCapture.measured(hz));
        String key = waitingKey;
        if (!expected.has(key) && !suspect) {
            accept(expected, key, capture);
            return;
        }
        // Other surfaces keep the saved signal until the user explicitly chooses a replacement.
        host.cancel(tick);
        int review = ++learnToken;
        reviewing = true;
        host.review(expected, key, capture, suspect, chosen -> {
            if (review != learnToken || !reviewing) return;
            reviewing = false;
            if (chosen == null) {
                stopWaiting(new String[]{expected.has(key) ? "Saved button kept" : "Recording discarded",
                        "Tap a button to learn it"}, PodUi.SECONDARY);
            } else {
                accept(expected, key, chosen);
            }
        });
    }

    private void accept(IrRemotes.Remote r, String key, IrCapture capture) {
        if (!host.save(r, key, capture)) {
            stopWaiting(new String[]{"Couldn’t save this recording", "Check the remote and try again"}, PodUi.WARNING);
            return;
        }
        if (phase == Phase.AC_WALK) {
            walkLearned++;
            AcCodes.State s = ac();
            int next = s.temp() + walkStep;
            if (walkStep > 0 && next <= r.maxTemp()) {
                setAc(s.withTemp(next));
                startWait(IrRemotes.ac(s.mode(), next, s.shownFan()), Phase.AC_WALK);
                return;
            }
            stopWaiting(walkDone(), PodUi.SUCCESS);
            return;
        }
        if (phase == Phase.WAIT && IrRemotes.asksHold(r, key)) {
            startWait(key + IrRemotes.HOLD, Phase.WAIT_HOLD);
            return;
        }
        stopWaiting(new String[]{IrRemotes.label(r, base(key)) + " learned", "Tap any button to learn it"}, PodUi.SUCCESS);
    }

    private String[] walkDone() {
        AcCodes.State s = ac();
        int first = walkStep > 0 ? walkStart : s.temp(), last = walkStep > 0 ? walkStart + walkLearned - 1 : s.temp();
        String range = first == last ? first + "°" : first + "° to " + last + "°";
        return new String[]{"Learned " + AcCodes.modeName(s.mode()) + " " + range, "Tap the display to learn more"};
    }

    private void gotFailure(String reason) {
        IrRemotes.Remote r = host.remote();
        if ("CANCELLED".equals(reason)) return;
        if (phase == Phase.WAIT_HOLD && ("INCOMPLETE".equals(reason) || "DAMAGED".equals(reason) || "HUB_LOST".equals(reason))) {
            stopWaiting(new String[]{"Tap saved · hold unchanged", "HUB_LOST".equals(reason)
                    ? "IR hub disconnected" : "Hold was incomplete · try again"}, PodUi.WARNING);
            return;
        }
        if (phase == Phase.WAIT_HOLD) {  // No separate hold code: the tap's code stands
            stopWaiting(new String[]{IrRemotes.label(r, base(waitingKey)) + " learned", "Tap any button to learn it"},
                    PodUi.SUCCESS);
            return;
        }
        if (phase == Phase.AC_WALK && walkLearned > 0) {
            stopWaiting(walkDone(), PodUi.SUCCESS);
            return;
        }
        String label = IrRemotes.label(r, base(waitingKey));
        String[] lines = "HUB_LOST".equals(reason)
                ? new String[]{"IR hub disconnected", "Reconnect and tap " + label + " again"}
                : "NOT_READY".equals(reason)
                ? new String[]{"IR device isn’t ready", host.blasterStatus()}
                : "INCOMPLETE".equals(reason)
                ? new String[]{"Only part of it was heard", "Tap " + label + " to try again"}
                : "DAMAGED".equals(reason)  // The hub's recording had a stray burst or a break: it wouldn't work
                ? new String[]{"That recording came out damaged", "Tap " + label + " and press it again"}
                : new String[]{"Nothing heard", phase == Phase.AC_WALK ? "Tap the display to try again"
                        : "Tap " + label + " to try again"};
        stopWaiting(lines, PodUi.WARNING);
    }

    private void startWalk() {
        walkLearned = 0;
        AcCodes.State s = ac();
        walkStart = s.temp();
        startWait(IrRemotes.ac(s.mode(), s.temp(), s.shownFan()), Phase.AC_WALK);
    }

    /** Stops listening without a message. */
    private void endWait() {
        if (waitingForRemote()) host.cancelLearn();
        learnToken++;
        phase = Phase.IDLE;
        waitingKey = "";
        host.cancel(tick);
    }

    private void stopWaiting(String[] lines, int color) {
        endWait();
        feedback(lines[0], lines.length > 1 ? lines[1] : "", color);
    }

    void addedButtons(int count) {
        feedback(count + (count == 1 ? " button added" : " buttons added"), "", PodUi.CYAN);
    }

    private void feedback(String l1, String l2, int color) {
        feedback1 = l1;
        feedback2 = l2;
        feedbackColor = color;
        feedbackUntil = host.now() + FEEDBACK_MS;
        host.redraw();
        host.postDelayed(host::redraw, FEEDBACK_MS + 50);
    }
}
