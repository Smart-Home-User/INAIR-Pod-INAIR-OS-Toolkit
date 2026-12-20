package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Presentation only. Group the profiles that actually loaded, using names from the verified database. */
final class IrBrandGroups {
    private IrBrandGroups() {}

    record Model(IrTvMatches.Profile profile, String name, int score) {
        String rowName() {
            return name.matches("Profile [0-9]+") ? "#" + name.substring(8) : name;
        }
    }
    record Brand(String name, List<Model> models) {}

    record Variant(IrTvMatches.Signal signal, List<String> models) {
        String label() { return models.size() < 3 ? String.join(" · ", models) : models.get(0) + " + " + (models.size()-1) + " more"; }
    }
    record Command(String key, List<Variant> variants) {}

    /** Only list commands present in downloaded profiles. Equal waveforms need one test. */
    static List<Command> commands(Brand brand) {
        var result = new ArrayList<Command>();
        var keys = new java.util.LinkedHashSet<String>();
        for(String key : IrRemotes.buttons(IrRemotes.Kind.TV)) {
            keys.add(key);
            if (IrRemotes.twoCode(IrRemotes.Kind.TV,key)) keys.add(key+IrRemotes.HOLD);
        }
        for (var m : brand.models()) keys.addAll(m.profile().buttons().keySet());
        for (String key : keys) {
            Map<IrTvMatches.Signal, Variant> bySignal = new LinkedHashMap<>();
            for (var model : brand.models()) {
                var signal = model.profile().buttons().get(key);
                if (signal == null) continue;
                bySignal.computeIfAbsent(signal, s -> new Variant(s, new ArrayList<>())).models().add(model.name());
            }
            if (!bySignal.isEmpty()) result.add(new Command(key, new ArrayList<>(bySignal.values())));
        }
        return result;
    }

    /** Limit a bulk fill to one profile that supplied the tested signal, never a name match alone. */
    static Brand sharing(Brand brand, String key, IrTvMatches.Signal tested, IrRemotes.Remote remote) {
        var matches = new ArrayList<Model>();
        if (remote.kind == IrRemotes.Kind.AC || remote.kind == IrRemotes.Kind.CUSTOM
                || !IrRemotes.onlineKey(remote,key) || key.endsWith(IrRemotes.HOLD)) return new Brand(brand.name(), matches);
        for (Model model : brand.models()) {
            var profile = model.profile();
            if (!tested.equals(profile.buttons().get(key)) || IrDpad.conflict(remote, key, tested, profile.buttons()) != null) continue;
            if (remote.missing(profile).keySet().stream().noneMatch(k -> !k.equals(key))) continue;
            // A decoded command may be shared by profiles with slightly different timing.
            // Preserve the exact signal tested for a newly filled slot.
            if (profile.buttons().get(key) != tested) {
                var buttons = new LinkedHashMap<>(profile.buttons());
                buttons.put(key,tested);
                profile = new IrTvMatches.Profile(profile.source(), buttons);
            }
            matches.add(new Model(profile, model.name(), model.score()));
        }
        return new Brand(brand.name(), List.copyOf(matches));
    }

    /** Offer a non-power follow-up only if the result can actually narrow the set. */
    static Command followUp(Brand brand, IrRemotes.Remote remote) {
        if (brand.models().size() < 2) return null;
        var available = commands(brand);
        for (String key : List.of("vol_up","up","right","vol_down","left","down","ok","menu","back")) {
            if (!IrRemotes.onlineKey(remote,key)) continue;
            for (Command c : available) if (key.equals(c.key()) && c.variants().size() > 1) {
                var safe = new ArrayList<Variant>();
                for (var v : c.variants()) {
                    if (sharedControl(brand, remote, key, v.signal()) == null) safe.add(v);
                }
                if (safe.size() > 1) return new Command(key, safe);
            }
        }
        return null;
    }

    static String sharedControl(Brand brand, IrRemotes.Remote remote, String key, IrTvMatches.Signal signal) {
        if (!IrDpad.KEYS.contains(key)) return null;
        for (var model : brand.models()) {
            var buttons = model.profile().buttons();
            if (!signal.equals(buttons.get(key))) continue;
            String control = IrDpad.conflict(remote, key, signal, buttons);
            if (control != null) return control;
        }
        return null;
    }

    private static String key(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[ _-]", "");
    }

    static List<Brand> group(List<IrTvMatches.Profile> profiles, Map<String, IrTvMatches.Signal> recorded,
                             boolean browse) {
        Map<String, Brand> groups = new LinkedHashMap<>();
        for (var profile : profiles) {
            int score = profile.score(recorded);
            if (!browse && score == 0) continue;
            var src = profile.source();
            String label = src.label().trim();
            int slash = src.path().indexOf('/');
            String brand = slash > 0 ? src.path().substring(0, slash).replace("%20", " ").replace('_', ' ').trim() : label;
            String id = key(brand);
            String model = label;
            // Use the readable prefix of the reviewed label, including multi-word brands.
            for (int i = label.indexOf(' '); i > 0; i = label.indexOf(' ', i + 1)) {
                if (!key(label.substring(0, i)).equals(id)) continue;
                brand = label.substring(0, i);
                model = label.substring(i + 1).trim();
                break;
            }
            Brand group = groups.get(id);
            if (group == null) {
                group = new Brand(brand, new ArrayList<>());
                groups.put(id, group);
            }
            group.models().add(new Model(profile, model, score));
        }
        var result = new ArrayList<>(groups.values());
        var byModel = Comparator.comparing(Model::name, String.CASE_INSENSITIVE_ORDER);
        for (var group : result) {
            group.models().sort(Comparator.comparingInt(Model::score).reversed().thenComparing(byModel));
        }
        var byBrand = Comparator.comparing(Brand::name, String.CASE_INSENSITIVE_ORDER);
        result.sort(browse ? byBrand : Comparator.comparingInt((Brand b) -> b.models().get(0).score())
                .reversed().thenComparing(byBrand));
        return result;
    }
}
