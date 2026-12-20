package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The app drawer's smart folders: folders that fill themselves. Unlike the user's own folders
 * ({@link DrawerFolders}) they never move an app; the app stays in All apps too.
 * <p>
 * Each app goes in at most one category folder, decided in this order: the user's own choice
 * for that app (an override, which can also be "none"), then a built-in list of well-known
 * apps, then the category the app declares to Android ({@code android:appCategory}, or the old
 * "is a game" flag). Android has no Smart home, AI or Browsers category, and many apps declare
 * nothing, so the built-in list covers those; anything still unplaced the user can place from
 * the app's menu. "Recently installed" is separate: apps installed in the last
 * {@link #RECENT_DAYS} days, whatever their category.
 * <p>
 * Pure logic (no Android types) so it can be tested off the device.
 */
final class DrawerSmartFolders {
    /** {@code ApplicationInfo.CATEGORY_*} values (Android 8+). */
    static final int CATEGORY_UNDEFINED = -1, CATEGORY_GAME = 0, CATEGORY_AUDIO = 1,
            CATEGORY_VIDEO = 2, CATEGORY_IMAGE = 3, CATEGORY_SOCIAL = 4, CATEGORY_NEWS = 5,
            CATEGORY_MAPS = 6, CATEGORY_PRODUCTIVITY = 7, CATEGORY_ACCESSIBILITY = 8;
    static final int RECENT_DAYS = 14;
    /** A category folder shows once it holds this many apps (Recently installed: one). */
    static final int MIN_APPS = 2;
    /** Override value: keep the app out of every category folder. */
    static final String NONE = "none";
    static final String ID_PREFIX = "smart:";
    static final int MAX_OVERRIDES = 512;

    enum Kind {
        RECENT("recent", "Recently installed", "Apps installed in the last " + RECENT_DAYS + " days"),
        GAMES("games", "Games", "Games and game streaming"),
        VIDEO("video", "Video & TV", "Streaming, video players and TV"),
        MUSIC("music", "Music & audio", "Music, podcasts and audio"),
        PHOTOS("photos", "Photos & camera", "Galleries and cameras"),
        SOCIAL("social", "Social & chat", "Messaging and social apps"),
        NEWS("news", "News & reading", "News, books and readers"),
        MAPS("maps", "Maps & travel", "Maps, navigation and travel"),
        BROWSERS("browsers", "Browsers", "Web browsers"),
        AI("ai", "AI assistants", "Chat and AI assistant apps"),
        SMART_HOME("home", "Smart home", "Smart home and device control"),
        TOOLS("tools", "Tools", "Utilities, tools and productivity apps"),
        ACCESSIBILITY("access", "Accessibility", "Accessibility apps");

        final String id, title, description;

        Kind(String id, String title, String description) {
            this.id = id;
            this.title = title;
            this.description = description;
        }

        /** The folder id the drawer uses for this smart folder. */
        String folderId() { return ID_PREFIX + id; }

        static Kind byId(String id) {
            for (Kind kind : values()) if (kind.id.equals(id)) return kind;
            return null;
        }

        static Kind byFolderId(String folderId) {
            return folderId != null && folderId.startsWith(ID_PREFIX)
                    ? byId(folderId.substring(ID_PREFIX.length())) : null;
        }
    }

    /** The category folders an app can be put in by hand (every kind but Recently installed),
     *  A-Z by title: the order they show in the drawer and in every menu. */
    static List<Kind> categories() {
        List<Kind> out = new ArrayList<>();
        for (Kind kind : Kind.values()) if (kind != Kind.RECENT) out.add(kind);
        out.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.title, b.title));
        return out;
    }

    /** Well-known apps, by package, for categories Android lacks or apps that declare none. */
    private static final Map<String, Kind> KNOWN = new LinkedHashMap<>();

    private static void known(Kind kind, String... packages) {
        for (String pkg : packages) KNOWN.put(pkg, kind);
    }

    static {
        known(Kind.GAMES, "com.valvesoftware.android.steam.community", "com.valvesoftware.steamlink",
                "com.limelight", "com.limelight.noir", "com.nvidia.geforcenow", "com.gamepass",
                "com.microsoft.xcloud", "com.playstation.remoteplay", "com.retroarch",
                "com.retroarch.aarch64", "com.epicgames.portal");
        known(Kind.VIDEO, "com.netflix.mediaclient", "com.peacocktv.peacockandroid", "com.stremio.one",
                "org.smarttube.stable", "org.smarttube.beta", "com.teamsmart.videomanager.tv",
                "com.cbs.app", "com.wbd.stream", "com.hbo.hbonow", "com.plexapp.android",
                "com.crunchyroll.crunchyroid", "tv.twitch.android.app", "com.tubitv",
                "tv.pluto.android", "com.google.android.apps.youtube.kids", "com.disney.disneyplus",
                "com.amazon.avod.thirdpartyclient", "com.hulu.plus", "com.google.android.youtube",
                "org.videolan.vlc", "org.xbmc.kodi", "com.mxtech.videoplayer.ad",
                "com.duoping.inairplayer", "tv.emby.embyatv", "com.mb.android");
        known(Kind.MUSIC, "com.spotify.music", "com.pandora.android", "com.soundcloud.android",
                "com.google.android.apps.youtube.music", "com.amazon.mp3", "com.audible.application",
                "au.com.shiftyjelly.pocketcasts", "com.aspiro.tidal", "deezer.android.app",
                "com.apple.android.music", "com.shazam.android");
        known(Kind.PHOTOS, "com.google.android.apps.photos", "com.android.gallery3",
                "com.android.camera2", "com.simplemobiletools.gallery.pro",
                "net.sourceforge.opencamera", "com.caddish_hedgehog.hedgecam2");
        known(Kind.SOCIAL, "com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms",
                "com.facebook.orca", "com.instagram.android", "com.facebook.katana",
                "com.twitter.android", "com.snapchat.android", "com.zhiliaoapp.musically",
                "com.Slack", "jp.naver.line.android", "com.discord", "com.reddit.frontpage",
                "com.valvesoftware.android.steam.friendsui", "com.google.android.apps.messaging");
        known(Kind.NEWS, "com.google.android.apps.magazines", "flipboard.app", "com.duoping.reader",
                "com.amazon.kindle", "com.google.android.apps.books", "com.medium.reader",
                "com.microsoft.amp.apps.bingnews");
        known(Kind.MAPS, "com.google.android.apps.maps", "com.waze", "net.osmand",
                "com.here.app.maps", "com.ubercab", "com.airbnb.android");
        known(Kind.BROWSERS, "com.android.chrome", "org.mozilla.firefox", "com.microsoft.emmx",
                "com.brave.browser", "com.opera.browser", "com.sec.android.app.sbrowser",
                "com.vivaldi.browser", "com.duckduckgo.mobile.android", "net.quetta.browser",
                "com.kiwibrowser.browser", "org.chromium.chrome");
        known(Kind.AI, "com.openai.chatgpt", "ai.x.grok", "com.google.android.apps.bard",
                "com.anthropic.claude", "ai.perplexity.app.android", "com.microsoft.copilot",
                "com.deepseek.chat", "com.facebook.stella", "com.scaleup.chatai",
                "com.duoping.dpchatgpt");
        known(Kind.SMART_HOME, "com.theswitchbot.switchbot", "com.google.android.apps.chromecast.app",
                "com.amazon.dee.app", "com.samsung.android.oneconnect", "com.philips.lighting.hue2",
                "com.tuya.smartlife", "com.tuya.smart", "com.ifttt.ifttt",
                "io.homeassistant.companion.android", "io.homeassistant.companion.android.minimal",
                "com.ringapp", "com.tplink.kasa_android", "com.tplink.iot", "com.govee.home",
                "com.hualai", "com.nest.android", "com.ecobee.athenamobile",
                "com.eufylife.smarthome", "com.arlo.app", "com.xiaomi.smarthome", "com.lifx.lifx",
                "com.meross.meross", "com.lumiunited.aqarahome.play", "com.hubitat.mobile");
        known(Kind.TOOLS, "com.android.settings", "com.android.documentsui", "com.termux",
                "moe.shizuku.privileged.api", "io.github.muntashirakon.AppManager",
                "com.aistra.hail", "org.localsend.localsend_app", "com.machiav3lli.backup",
                "io.github.sds100.keymapper", "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid",
                "com.aurora.store", "com.zacharee1.systemuituner", "com.urbandroid.dontkillmyapp",
                "rikka.appops", "tk.zwander.rootactivitylauncher", "com.joaomgcd.join",
                "com.joaomgcd.autoinput", "com.joaomgcd.autoappshub", "com.legendsayantan.adbtools",
                "com.android.vending", "com.duoping.inairfile", "com.duoping.app.appstore",
                "com.duoping.update", "com.google.android.calculator", "com.google.android.deskclock",
                "com.google.android.apps.nbu.files", "app.inairos.toolkit",
                "com.myprorock.magneticsensorpro", "com.kevintresuelo.treble",
                "vegabobo.dsusideloader", "org.frknkrc44.hma_oss", "com.appcontrolx",
                "com.tailscale.ipn");
    }

    /** The built-in list's kind for {@code pkg}, or null. */
    static Kind knownKind(String pkg) { return KNOWN.get(pkg); }

    /** The kind Android's declared category (or the old game flag) suggests, or null. */
    static Kind fromCategory(int category, boolean gameFlag) {
        if (gameFlag) return Kind.GAMES;
        return switch (category) {
            case CATEGORY_GAME -> Kind.GAMES;
            case CATEGORY_AUDIO -> Kind.MUSIC;
            case CATEGORY_VIDEO -> Kind.VIDEO;
            case CATEGORY_IMAGE -> Kind.PHOTOS;
            case CATEGORY_SOCIAL -> Kind.SOCIAL;
            case CATEGORY_NEWS -> Kind.NEWS;
            case CATEGORY_MAPS -> Kind.MAPS;
            // Developers file tools and utilities under "productivity" (Android has no Tools).
            case CATEGORY_PRODUCTIVITY -> Kind.TOOLS;
            case CATEGORY_ACCESSIBILITY -> Kind.ACCESSIBILITY;
            default -> null;
        };
    }

    /** The automatic choice for an app, before any override: built-in list, then Android. */
    static Kind automatic(String pkg, int category, boolean gameFlag) {
        Kind known = knownKind(pkg);
        return known != null ? known : fromCategory(category, gameFlag);
    }

    /** The category folder an app is in: its override ({@link #NONE}: none), else automatic. */
    static Kind kindOf(String pkg, int category, boolean gameFlag, Map<String, String> overrides) {
        String override = overrides.get(pkg);
        if (override != null) return NONE.equals(override) ? null : Kind.byId(override);
        return automatic(pkg, category, gameFlag);
    }

    /** Whether an app installed at {@code installedAt} counts as recently installed at {@code now}.
     *  Unknown (0) and future times don't count. */
    static boolean recentlyInstalled(long installedAt, long now) {
        return installedAt > 0 && installedAt <= now && now - installedAt <= RECENT_DAYS * 86_400_000L;
    }

    /** What the drawer knows about one app. */
    record AppInfo(String pkg, int category, boolean gameFlag, long installedAt) {}

    /**
     * The smart folders to show, Recently installed first, then the categories A-Z (see
     * {@link #categories}), each with its apps' packages (in the
     * order given, except Recently installed: newest first). Kinds in {@code hidden} and folders
     * with too few apps are left out.
     */
    static Map<Kind, List<String>> build(List<AppInfo> apps, Map<String, String> overrides,
            Set<String> hidden, long now) {
        Map<Kind, List<String>> byKind = new LinkedHashMap<>();
        byKind.put(Kind.RECENT, new ArrayList<>());
        for (Kind kind : categories()) byKind.put(kind, new ArrayList<>());
        List<AppInfo> recent = new ArrayList<>();
        for (AppInfo app : apps) {
            Kind kind = kindOf(app.pkg(), app.category(), app.gameFlag(), overrides);
            if (kind != null && kind != Kind.RECENT) byKind.get(kind).add(app.pkg());
            if (recentlyInstalled(app.installedAt(), now)) recent.add(app);
        }
        recent.sort((a, b) -> Long.compare(b.installedAt(), a.installedAt()));
        for (AppInfo app : recent) byKind.get(Kind.RECENT).add(app.pkg());
        Map<Kind, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<Kind, List<String>> entry : byKind.entrySet()) {
            Kind kind = entry.getKey();
            int min = kind == Kind.RECENT ? 1 : MIN_APPS;
            if (!hidden.contains(kind.id) && entry.getValue().size() >= min)
                out.put(kind, Collections.unmodifiableList(entry.getValue()));
        }
        return out;
    }

    // ---- Saved choices ------------------------------------------------------------------

    private static final String FIELD = "\u001f";

    /** "package\u001fkindId" (or "package\u001fnone") per app. Throws when invalid. */
    static Map<String, String> decodeOverrides(Set<?> encoded) {
        if (encoded == null || encoded.size() > MAX_OVERRIDES) throw new IllegalArgumentException();
        Map<String, String> out = new LinkedHashMap<>();
        for (Object item : encoded) {
            if (!(item instanceof String value)) throw new IllegalArgumentException();
            String[] parts = value.split(FIELD, -1);
            if (parts.length != 2 || !DrawerFolders.validPackage(parts[0]) || out.containsKey(parts[0]))
                throw new IllegalArgumentException();
            Kind kind = Kind.byId(parts[1]);
            if (!NONE.equals(parts[1]) && (kind == null || kind == Kind.RECENT))
                throw new IllegalArgumentException();
            out.put(parts[0], parts[1]);
        }
        return out;
    }

    static Set<String> encodeOverrides(Map<String, String> overrides) {
        Set<String> out = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : overrides.entrySet())
            out.add(entry.getKey() + FIELD + entry.getValue());
        return out;
    }

    static boolean validOverrides(Set<?> encoded) {
        try { decodeOverrides(encoded); return true; } catch (RuntimeException invalid) { return false; }
    }

    /** The hidden smart folders: a set of kind ids. */
    static boolean validHidden(Set<?> encoded) {
        if (encoded == null || encoded.size() > Kind.values().length) return false;
        for (Object item : encoded) if (!(item instanceof String id) || Kind.byId(id) == null) return false;
        return true;
    }

    /** {@code overrides} with {@code pkg} set to {@code value}; null returns it to automatic. */
    static Map<String, String> withOverride(Map<String, String> overrides, String pkg, String value) {
        Map<String, String> out = new LinkedHashMap<>(overrides);
        if (value == null) out.remove(pkg);
        else out.put(pkg, value);
        return out;
    }

    private DrawerSmartFolders() {}
}
