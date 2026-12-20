package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/**
 * One tab of an automation card (Opens, Connects, Starts…): its actions, for the cyan count on the card and the
 * list that opens from it. Sections are a window mode each, or both. Waits are listed in their place but not counted.
 * Pure.
 */
record ActionList(String tab, List<Section> sections) {
    static final String SINGLE = "Single-window", MULTI = "Multi-window", BOTH = "Both window modes";

    record Item(String text, boolean pause) {}

    record Section(String title, List<Item> items) {}

    ActionList {
        sections = List.copyOf(sections);
    }

    /** The actions (waits not counted). */
    int count() {
        int count = 0;
        for (Section section : sections) for (Item item : section.items()) if (!item.pause()) count++;
        return count;
    }

    boolean empty() { return count() == 0; }

    /** "1 action", "3 actions". */
    String countLabel() {
        int count = count();
        return count == 1 ? "1 action" : count + " actions";
    }

    /** The whole list in words, for screen readers. */
    String spoken() {
        StringBuilder text = new StringBuilder(tab).append(": ").append(countLabel());
        for (Section section : sections) {
            text.append(". ").append(section.title()).append(": ");
            List<String> parts = new ArrayList<>();
            for (Item item : section.items()) parts.add(item.text());
            text.append(String.join(", ", parts));
        }
        return text.toString();
    }

    /** A card summary's parts ("App: Browser · Wait: 2 s · Gesture: Media"); a "Wait: …" part is a wait. */
    static List<Item> items(String summary) {
        List<Item> items = new ArrayList<>();
        if (summary == null || summary.isBlank()) return items;
        for (String part : summary.split(" · ")) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            items.add(new Item(text, text.startsWith("Wait: ")));
        }
        return items;
    }

    static List<Item> items(List<String> parts) {
        List<Item> items = new ArrayList<>();
        for (String part : parts) if (part != null && !part.isBlank()) items.add(new Item(part.trim(), part.startsWith("Wait: ")));
        return items;
    }

    /**
     * A tab with one list per window mode (either may be empty, or null when that mode isn't shown). The same list in
     * both is one "Both window modes" section; otherwise a fan mode set for both moves to its own section.
     */
    static ActionList of(String tab, List<Item> single, List<Item> multi) {
        List<Section> sections = new ArrayList<>();
        if (single != null && multi != null && !single.isEmpty() && single.equals(multi)) {
            sections.add(new Section(BOTH, single));
            return new ActionList(tab, sections);
        }
        List<Item> both = new ArrayList<>();
        if (single != null && multi != null) {
            for (Item item : single)
                if (item.text().startsWith("Fan: ") && multi.contains(item)) both.add(item);
        }
        add(sections, SINGLE, single, both);
        add(sections, MULTI, multi, both);
        if (!both.isEmpty()) sections.add(new Section(BOTH, both));
        return new ActionList(tab, sections);
    }

    /** A tab with no window modes (Disconnects). */
    static ActionList plain(String tab, String title, List<Item> items) {
        return new ActionList(tab, items.isEmpty() ? List.of() : List.of(new Section(title, items)));
    }

    private static void add(List<Section> sections, String title, List<Item> items, List<Item> skip) {
        if (items == null) return;
        List<Item> kept = new ArrayList<>(items);
        kept.removeAll(skip);
        // A mode with only waits left has nothing to show.
        boolean any = false;
        for (Item item : kept) any |= !item.pause();
        if (any) sections.add(new Section(title, kept));
    }
}
