package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Some IR profiles reuse volume or channel keys for navigating an open menu. */
final class IrDpad {
    private IrDpad() {}
    static final List<String> KEYS = List.of("left", "right", "up", "down", "ok");
    private static final List<String> CONTROLS = List.of("vol_down", "vol_up", "ch_down", "ch_up", "mute");

    private static boolean same(IrTvMatches.Signal a, IrTvMatches.Signal b) {
        return a != null && b != null && (a.equals(b)
                || (a.address() < 0 || b.address() < 0) && IrCodec.store(a.pulses()).equals(IrCodec.store(b.pulses())));
    }

    private static IrTvMatches.Signal saved(IrRemotes.Remote r, String key) {
        if (!r.has(key)) return null;
        int[] times = r.code(key);
        return times == null ? null : IrTvMatches.Signal.from(times);
    }

    static String conflict(IrRemotes.Remote r, String key, IrTvMatches.Signal signal,
                           Map<String, IrTvMatches.Signal> buttons) {
        if (!KEYS.contains(key) || signal == null || r.kind == IrRemotes.Kind.CUSTOM) return null;
        for (String control : CONTROLS) {
            if (same(signal, buttons.get(control)) || same(signal, saved(r, control))) return control;
        }
        return null;
    }

    static boolean shared(IrRemotes.Remote r, IrTvMatches.Profile profile) {
        for (String key : KEYS) {
            if (conflict(r, key, profile.buttons().get(key), profile.buttons()) != null) return true;
        }
        return false;
    }

    /** Only suggest reviewing imported directions. User recordings and separate holds stay untouched. */
    static Map<String, String> review(IrRemotes.Remote r) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : KEYS) {
            if (!r.matched.contains(key)) continue;
            String duplicate = conflict(r, key, saved(r, key), Map.of());
            if (duplicate != null) result.put(key, duplicate);
        }
        return result;
    }

    /** Prefer profiles sharing the most independent controls. The owner still tests each replacement. */
    static IrBrandGroups.Command alternatives(IrRemotes.Remote r, String key, List<IrTvMatches.Profile> profiles) {
        var known = new LinkedHashMap<String, IrTvMatches.Signal>();
        for (String anchor : List.of("power", "vol_down", "vol_up", "mute", "input")) {
            var value = saved(r, anchor);
            if (value != null) known.put(anchor, value);
        }
        var ranked = new ArrayList<IrBrandGroups.Model>();
        for (var p : profiles) {
            var signal = p.buttons().get(key);
            if (signal == null || conflict(r, key, signal, p.buttons()) != null) continue;
            int score = 0;
            for (var anchor : known.entrySet()) {
                if (same(anchor.getValue(), p.buttons().get(anchor.getKey()))) score++;
            }
            if (score > 0) ranked.add(new IrBrandGroups.Model(p, p.source().label(), score));
        }
        ranked.sort(Comparator.comparingInt(IrBrandGroups.Model::score).reversed());
        var variants = new LinkedHashMap<IrTvMatches.Signal, IrBrandGroups.Variant>();
        for (var model : ranked) {
            var signal = model.profile().buttons().get(key);
            variants.computeIfAbsent(signal, s -> new IrBrandGroups.Variant(s, new ArrayList<>())).models().add(model.name());
        }
        return new IrBrandGroups.Command(key, List.copyOf(variants.values()));
    }
}
