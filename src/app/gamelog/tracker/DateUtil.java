package app.gamelog.tracker;

import java.util.Calendar;

/** Pure date helpers, moved out of MainActivity without behavior changes. */
final class DateUtil {
    private DateUtil() {}

    static long todayMidnight() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static long daysUntil(long when) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(when);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return Math.round((c.getTimeInMillis() - DateUtil.todayMidnight()) / (double) MainActivity.DAY_MS);
    }

    /** The given moment, or its next repeat after now when the update repeats. */
    static long nextOccurrence(long t, int cycleDays, long now) {
        if (t > now || cycleDays <= 0) return t;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        int guard = 0;
        while (c.getTimeInMillis() <= now && guard++ < 5000) c.add(Calendar.DAY_OF_YEAR, cycleDays);
        return c.getTimeInMillis();
    }
}
