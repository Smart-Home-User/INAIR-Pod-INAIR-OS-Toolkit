package app.inairos.toolkit;

import android.content.Context;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * App drawer folders: a name and the apps (package names) inside. Each app is in at most one
 * folder; apps in a folder are not shown in the drawer's main grid. Folders are listed A-Z by
 * name and are not nested. Saved as one string per folder (id, name, packages) so settings
 * backup can validate them without trusting the file.
 */
final class DrawerFolders {
    static final String STORE = "toolkit_app_drawer", KEY = "folders";
    static final int MAX_FOLDERS = 64, MAX_APPS = 200, MAX_NAME = 30;
    private static final String FIELD = "\u001f", ITEM = "\u001e";
    private static final SecureRandom RANDOM = new SecureRandom();

    record Folder(String id, String name, List<String> packages) {
        Folder {
            packages = Collections.unmodifiableList(new ArrayList<>(packages));
        }
    }

    /** Folders A-Z by name (case-insensitive), ties by id so the order is stable. */
    static List<Folder> sorted(List<Folder> folders) {
        List<Folder> out = new ArrayList<>(folders);
        out.sort(Comparator.comparing((Folder f) -> f.name().toLowerCase(Locale.ROOT))
                .thenComparing(Folder::id));
        return out;
    }

    static Folder folderOf(List<Folder> folders, String packageName) {
        for (Folder folder : folders) if (folder.packages().contains(packageName)) return folder;
        return null;
    }

    static Folder find(List<Folder> folders, String id) {
        for (Folder folder : folders) if (folder.id().equals(id)) return folder;
        return null;
    }

    /** Trimmed name, or null when it is empty, too long or has control characters. */
    static String cleanName(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME) return null;
        for (int i = 0; i < trimmed.length(); i++) if (trimmed.charAt(i) < 0x20) return null;
        return trimmed;
    }

    /** "Folder", then "Folder 2", "Folder 3"... skipping names already used. */
    static String nextName(List<Folder> folders) {
        Set<String> used = new HashSet<>();
        for (Folder folder : folders) used.add(folder.name().toLowerCase(Locale.ROOT));
        if (!used.contains("folder")) return "Folder";
        for (int n = 2; ; n++) if (!used.contains("folder " + n)) return "Folder " + n;
    }

    /** A new folder (optionally holding one app, taken out of any other folder). */
    static List<Folder> create(List<Folder> folders, String name, String packageName) {
        String clean = cleanName(name);
        if (clean == null || folders.size() >= MAX_FOLDERS) return folders;
        List<Folder> out = packageName == null ? new ArrayList<>(folders)
                : removeApp(folders, packageName);
        out.add(new Folder(newId(out), clean,
                packageName == null ? List.of() : List.of(packageName)));
        return out;
    }

    static List<Folder> rename(List<Folder> folders, String id, String name) {
        String clean = cleanName(name);
        if (clean == null) return folders;
        List<Folder> out = new ArrayList<>();
        for (Folder folder : folders)
            out.add(folder.id().equals(id) ? new Folder(id, clean, folder.packages()) : folder);
        return out;
    }

    /** Removes the folder only; its apps go back to the main grid. */
    static List<Folder> delete(List<Folder> folders, String id) {
        List<Folder> out = new ArrayList<>();
        for (Folder folder : folders) if (!folder.id().equals(id)) out.add(folder);
        return out;
    }

    /** Puts the app in the folder, taking it out of any other folder first. */
    static List<Folder> moveApp(List<Folder> folders, String packageName, String id) {
        if (find(folders, id) == null) return folders;
        List<Folder> out = new ArrayList<>();
        for (Folder folder : removeApp(folders, packageName)) {
            if (folder.id().equals(id) && folder.packages().size() < MAX_APPS) {
                List<String> packages = new ArrayList<>(folder.packages());
                packages.add(packageName);
                folder = new Folder(id, folder.name(), packages);
            }
            out.add(folder);
        }
        return out;
    }

    /** Moves several apps into one folder (selection mode); a missing folder changes nothing. */
    static List<Folder> moveApps(List<Folder> folders, java.util.Collection<String> packages, String id) {
        if (find(folders, id) == null) return folders;
        List<Folder> out = folders;
        for (String pkg : packages) out = moveApp(out, pkg, id);
        return out;
    }

    /** A new folder holding {@code packages} (each taken out of any other folder). */
    static List<Folder> createWith(List<Folder> folders, String name, java.util.Collection<String> packages) {
        List<Folder> out = create(folders, name, null);
        if (out == folders) return folders;
        return moveApps(out, packages, out.get(out.size() - 1).id());
    }

    static List<Folder> removeApp(List<Folder> folders, String packageName) {
        List<Folder> out = new ArrayList<>();
        for (Folder folder : folders) {
            if (!folder.packages().contains(packageName)) { out.add(folder); continue; }
            List<String> packages = new ArrayList<>(folder.packages());
            packages.remove(packageName);
            out.add(new Folder(folder.id(), folder.name(), packages));
        }
        return out;
    }

    /** Drops apps that are no longer installed; empty folders stay until deleted. */
    static List<Folder> pruned(List<Folder> folders, Set<String> installed) {
        List<Folder> out = new ArrayList<>();
        for (Folder folder : folders) {
            List<String> packages = new ArrayList<>();
            for (String pkg : folder.packages()) if (installed.contains(pkg)) packages.add(pkg);
            out.add(packages.size() == folder.packages().size() ? folder
                    : new Folder(folder.id(), folder.name(), packages));
        }
        return out;
    }

    static Set<String> encode(List<Folder> folders) {
        Set<String> out = new LinkedHashSet<>();
        for (Folder folder : folders)
            out.add(folder.id() + FIELD + folder.name() + FIELD + String.join(ITEM, folder.packages()));
        return out;
    }

    static List<Folder> decode(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_FOLDERS) throw new IllegalArgumentException();
        List<Folder> out = new ArrayList<>();
        Set<String> ids = new HashSet<>(), apps = new HashSet<>();
        for (Object item : encoded) {
            if (!(item instanceof String value)) throw new IllegalArgumentException();
            String[] parts = value.split(FIELD, -1);
            if (parts.length != 3 || !validId(parts[0]) || !ids.add(parts[0]))
                throw new IllegalArgumentException();
            String name = cleanName(parts[1]);
            if (name == null || !name.equals(parts[1])) throw new IllegalArgumentException();
            List<String> packages = new ArrayList<>();
            if (!parts[2].isEmpty()) for (String pkg : parts[2].split(ITEM, -1)) {
                if (!validPackage(pkg) || !apps.add(pkg)) throw new IllegalArgumentException();
                packages.add(pkg);
            }
            if (packages.size() > MAX_APPS) throw new IllegalArgumentException();
            out.add(new Folder(parts[0], name, packages));
        }
        return out;
    }

    static boolean valid(Set<?> encoded) {
        try { decode(encoded); return true; } catch (RuntimeException invalid) { return false; }
    }

    static List<Folder> load(Context context) {
        try { return decode(context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
                .getStringSet(KEY, Collections.emptySet())); }
        catch (RuntimeException invalid) { return new ArrayList<>(); }
    }

    static boolean save(Context context, List<Folder> folders) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
                .putStringSet(KEY, encode(folders)).commit();
    }

    private static String newId(List<Folder> folders) {
        while (true) {
            String id = String.format(Locale.ROOT, "f%08x", RANDOM.nextInt());
            if (find(folders, id) == null) return id;
        }
    }

    /** One of your folders' ids ("f" and eight hex digits). */
    static boolean validId(String s) { return s != null && s.matches("f[0-9a-f]{8}"); }

    static boolean validPackage(String s) {
        return s != null && s.length() <= 250
                && s.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    private DrawerFolders() {}
}
