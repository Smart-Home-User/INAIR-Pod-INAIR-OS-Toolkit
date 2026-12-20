package app.inairos.toolkit;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * The app drawer's time lines: "Opened 2 h ago" under apps in Recent, "Installed Oct 30" under
 * apps in the Recently installed smart folder. The short form (grid cells, where a name and the
 * time share two lines) drops the verb: "2 h ago", "Oct 30". Days are counted on the calendar
 * in {@code zone}; a time in the future (the clock was changed) reads as just now / today.
 */
final class DrawerTimes {
    private static final long MINUTE = 60_000L, HOUR = 60 * MINUTE, DAY = 24 * HOUR;

    static String opened(long now, long then, ZoneId zone, DateTimeFormatter date, boolean shortForm) {
        String text;
        long elapsed = Math.max(0, now - then);
        if (elapsed < MINUTE) text = shortForm ? "Just now" : "just now";
        else if (elapsed < HOUR) text = elapsed / MINUTE + " min ago";
        else if (elapsed < DAY) text = elapsed / HOUR + " h ago";
        else {
            long days = days(now, then, zone);
            if (days <= 1) text = shortForm ? "Yesterday" : "yesterday";
            else if (days < 7) text = days + " days ago";
            else text = date.format(Instant.ofEpochMilli(then).atZone(zone));
        }
        return shortForm ? text : "Opened " + text;
    }

    static String installed(long now, long then, ZoneId zone, DateTimeFormatter date, boolean shortForm) {
        long days = Math.max(0, days(now, then, zone));
        String text = days == 0 ? (shortForm ? "Today" : "today")
                : days == 1 ? (shortForm ? "Yesterday" : "yesterday")
                : date.format(Instant.ofEpochMilli(then).atZone(zone));
        return shortForm ? text : "Installed " + text;
    }

    /** Calendar days from {@code then} to {@code now} in {@code zone}. */
    private static long days(long now, long then, ZoneId zone) {
        return ChronoUnit.DAYS.between(Instant.ofEpochMilli(then).atZone(zone).toLocalDate(),
                Instant.ofEpochMilli(now).atZone(zone).toLocalDate());
    }

    private DrawerTimes() {}
}
