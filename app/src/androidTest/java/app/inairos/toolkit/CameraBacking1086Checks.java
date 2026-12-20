package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * The camera page's black layer, with stand-in layers and clock: put in before a camera frame shows, kept (not made
 * again) while the page shows, removed once another page's frame is up and when a frame doesn't show, removed together
 * with the Widget Deck layer, and not tried on every redraw after it couldn't be shown. The real layers' order on a
 * screen is checked by {@link CameraBacking1086Probe}, run as shell.
 */
final class CameraBacking1086Checks {
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    static String run() {
        checks = 0;
        List<String> log = new ArrayList<>();
        int[] made = {0};
        boolean[] broken = {false};
        long[] now = {1000L};
        PodCameraBacking backing = new PodCameraBacking(new PodCameraBacking.Layers() {
            @Override public Object show(Object existing) {
                log.add("try");
                if (broken[0]) throw new IllegalStateException("no layer");
                if (existing != null) { log.set(log.size() - 1, "keep " + existing); return existing; }
                made[0]++;
                log.set(log.size() - 1, "show layer" + made[0]);
                return "layer" + made[0];
            }
            @Override public void release(Object deck, Object layer) { log.add("release " + deck + " " + layer); }
        }, () -> now[0]);
        backing.beforeFrame(false);
        backing.afterFrame(false, true);
        require(!backing.shown() && log.isEmpty(), "Another page gets no black layer, and has none to remove");
        backing.beforeFrame(true);
        require(backing.shown() && log.equals(List.of("show layer1")), "The camera page gets it before its frame shows " + log);
        backing.afterFrame(true, true);
        require(backing.shown() && log.size() == 1, "...and keeps it while the page shows");
        backing.beforeFrame(true);
        backing.afterFrame(true, true);
        require(made[0] == 1 && log.get(1).equals("keep layer1"), "A new camera frame keeps the same layer " + log);
        backing.afterFrame(true, false);
        require(!backing.shown() && log.get(2).equals("release null layer1"), "A camera frame that didn't show leaves none " + log);
        backing.beforeFrame(true);
        backing.afterFrame(false, true);
        require(!backing.shown() && log.get(4).equals("release null layer2"), "Another page's frame, once up, removes it " + log);
        backing.beforeFrame(true);
        backing.releaseWith("deck");
        require(!backing.shown() && log.size() == 7 && log.get(6).equals("release deck layer3"),
                "Closing the Widget Deck removes both layers in one step " + log);
        backing.releaseWith("deck");
        require(log.get(7).equals("release deck null"), "...also the Widget Deck alone when there is no black layer " + log);

        // A black layer that can't be shown: the page still shows, and redraws don't try again for a while.
        log.clear();
        broken[0] = true;
        backing.beforeFrame(true);
        backing.afterFrame(true, true);
        require(!backing.shown() && log.equals(List.of("try")), "A black layer that can't be shown is none " + log);
        now[0] += PodCameraBacking.RETRY_MS - 1;
        backing.beforeFrame(true);
        backing.afterFrame(true, true);
        require(log.size() == 1, "Redraws don't try again at once " + log);
        broken[0] = false;
        now[0] += 1;
        backing.beforeFrame(true);
        require(backing.shown() && log.size() == 2 && log.get(1).equals("show layer4"), "...but do after a while " + log);
        backing.afterFrame(true, false);
        broken[0] = true;
        backing.beforeFrame(true);
        backing.afterFrame(true, false);
        int tries = log.size();
        backing.beforeFrame(true);
        require(log.size() == tries, "A camera frame that didn't show keeps the wait after a failure " + log);
        backing.afterFrame(false, true);
        log.clear();
        backing.beforeFrame(true);
        require(log.equals(List.of("try")) && !backing.shown(), "A failure while away from the page is tried again on return " + log);
        backing.afterFrame(false, true);
        backing.beforeFrame(true);
        require(log.size() == 2, "...and leaving the page lets the next visit try at once " + log);
        require(PodWindowHost.CAMERA_BACKING_Z == Integer.MAX_VALUE - 42,
                "It sits under the camera video (MAX-41) and the Widget Deck (MAX-40)");
        return checks + " checks: the camera page's black layer goes in before its frame, stays while the page shows, "
                + "goes with another page's frame and a frame that didn't show, leaves with the Widget Deck layer in one "
                + "step, and isn't tried on every redraw after it couldn't be shown";
    }
}
