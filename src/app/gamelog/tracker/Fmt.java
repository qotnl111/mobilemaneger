package app.gamelog.tracker;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Pure text formatting helpers, moved out of MainActivity without behavior changes. */
final class Fmt {
    private Fmt() {}

    static String enc(String q) {
        try {
            return URLEncoder.encode(q, "UTF-8");
        } catch (Exception e) {
            return q;
        }
    }

    static String shortFmt(long ms) {
        long min = ms / 60000L;
        if (min < 1) return ms > 0 ? "1분↓" : "";
        if (min < 60) return min + "분";
        return (min / 60L) + "시간";
    }

    static String fmt(long ms) {
        long sec = ms / 1000L;
        if (sec < 60) return sec + "초";
        long min = sec / 60L;
        if (min < 60) return min + "분";
        return (min / 60L) + "시간 " + (min % 60L) + "분";
    }

    static String hourName(int h) {
        if (h == 0) return "0시 (자정)";
        if (h < 12) return "오전 " + h + "시";
        if (h == 12) return "낮 12시";
        return "오후 " + (h - 12) + "시";
    }

    static String mdOf(String key) {
        try {
            return Integer.parseInt(key.substring(4, 6)) + "/" + Integer.parseInt(key.substring(6, 8));
        } catch (Exception e) {
            return key;
        }
    }

    static String dashDay(String k) {
        return k.substring(0, 4) + "-" + k.substring(4, 6) + "-" + k.substring(6, 8);
    }

    static String normName(String s) {
        return s.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    static String streakText(MainActivity.Item it) {
        if (it.missed >= 2) return it.missed + "일째 안 함";
        if (it.streak >= 2) return it.streak + "일 연속";
        return null;
    }

    static String endText(MainActivity.Item it) {
        if (!it.updTime || it.updDur <= 0) return "";
        long end = it.upd + it.updDur;
        boolean sameDay = DateUtil.daysUntil(end) == DateUtil.daysUntil(it.upd);
        return " ~ " + (sameDay ? "" : "다음날 ")
                + new SimpleDateFormat("a h:mm", Locale.KOREA).format(new Date(end));
    }

    static String updText(long upd, boolean hasTime, long dur) {
        long du = DateUtil.daysUntil(upd);
        long now = System.currentTimeMillis();
        if (hasTime) {
            if (dur > 0 && now >= upd && now < upd + dur) {
                return "업데이트 중 · " + Fmt.fmt(upd + dur - now) + " 뒤 끝";
            }
            if (now < upd && upd - now < MainActivity.DAY_MS) return "업데이트 " + Fmt.fmt(upd - now) + " 뒤";
            if (now >= upd && du == 0) return "업데이트 오늘 완료";
        }
        if (du == 0) return "업데이트 오늘!";
        if (du > 0) return "업데이트 D-" + du;
        return "업데이트 " + (-du) + "일 지남";
    }
}
