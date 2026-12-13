package dev.lqdfire.qqpotions.util;

import java.util.Locale;

/** Duration formatting used by lore lines and messages. */
public final class TimeUtil {

    private TimeUtil() {
    }

    /** Formats ticks as mm:ss (or hh:mm:ss when over an hour). */
    public static String formatDuration(final int ticks) {
        final int totalSeconds = Math.max(0, ticks) / 20;
        final int hours = totalSeconds / 3600;
        final int minutes = (totalSeconds % 3600) / 60;
        final int seconds = totalSeconds % 60;

        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    /** Formats a number of seconds for chat messages. */
    public static String formatSeconds(final long seconds) {
        return String.format(Locale.ROOT, "%d", Math.max(0L, seconds));
    }
}
