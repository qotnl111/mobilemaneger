package app.gamelog.tracker;

import java.util.Calendar;

/** Stamina estimation, moved out of MainActivity without behavior changes. */
final class StaminaCalc {
    private StaminaCalc() {}

    /** First daily refill moment after the anchor, or 0 when the game has none. */
    static long nextDaily(MainActivity.Item it) {
        if (it.daily < 0) return 0L;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(it.aTime);
        c.set(Calendar.HOUR_OF_DAY, it.daily);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= it.aTime) c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    static int stamNow(MainActivity.Item it) {
        if (it.cap <= 0 || it.aTime <= 0 || (it.regen <= 0 && it.daily < 0)) return -1;
        long now = System.currentTimeMillis();
        long nd = StaminaCalc.nextDaily(it);
        if (nd > 0 && now >= nd) return it.cap;
        long v = it.aVal;
        if (it.regen > 0) v += Math.max(0L, (long) ((now - it.aTime) / (it.regen * 60000.0)));
        return (int) Math.max(0L, Math.min((long) it.cap, v));
    }

    static long fullAt(MainActivity.Item it) {
        long best = Long.MAX_VALUE;
        if (it.regen > 0) {
            best = it.aTime + (long) (Math.max(0, it.cap - it.aVal) * it.regen * 60000.0);
        }
        long nd = StaminaCalc.nextDaily(it);
        if (nd > 0) best = Math.min(best, nd);
        return best;
    }

    /** Time left until stamina is full; games without stamina data sort last. */
    static long untilFull(MainActivity.Item it, long now) {
        int v = StaminaCalc.stamNow(it);
        if (v < 0) return Long.MAX_VALUE;
        if (v >= it.cap) return 0L;
        return Math.max(0L, StaminaCalc.fullAt(it) - now);
    }

    static double fill(MainActivity.Item it) {
        int v = StaminaCalc.stamNow(it);
        return v < 0 ? -1.0 : (double) v / (double) it.cap;
    }
}
