package com.zevqora.zevvoice;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

/** How full the month is, as the server last said it. Numbers only. The server and the database hold the limits. */
final class Usage {
    final String plan, resets; final int percent, left, today;
    /** How often Free can still call Zev this month. -1: no such limit, or the server did not say. */
    int zev = -1;
    /** When a paid plan ends, unix seconds. -1: it has no end. 0: this answer did not say. */
    long until;
    /** The day the server said so. */
    long day = now().toEpochDay();
    Usage(String plan, int percent, int left, int today, String resets) { this.plan = plan; this.percent = percent; this.left = left; this.today = today; this.resets = resets; }

    /** From any answer that has "usage" in it. Null when it has none. */
    static Usage of(Map<String, Object> body) {
        Map<String, Object> u = body == null ? null : Json.object(body.get("usage")); String resets = Json.string(u, "resets"), plan = Json.string(u, "plan");
        if (u == null || plan == null || resets == null || !resets.matches("\\d{4}-\\d\\d-\\d\\d")) return null;
        double share = number(u.get("share")); int left = (int) number(u.get("left_seconds"));
        Usage out = new Usage(plan, left <= 0 ? 100 : Math.min(99, (int) Math.floor(share * 100)), Math.max(0, left), Math.max(0, (int) number(u.get("today_seconds"))), resets);
        if (u.get("zev_left") instanceof Number) out.zev = Math.max(0, (int) number(u.get("zev_left")));
        return out;
    }
    static Usage read(String text) { try { Map<String, Object> b = Json.object(Json.parse(text)); Usage u = of(b); if (u != null) u.until = b.get("until") instanceof Number ? ((Number) b.get("until")).longValue() : -1; return u; } catch (RuntimeException e) { return null; } }
    private static double number(Object o) { return o instanceof Number ? ((Number) o).doubleValue() : 0; }

    /** One line for the settings store, and back. Null once the month it speaks of is over. */
    String pack() { return plan + "|" + percent + "|" + left + "|" + today + "|" + resets + "|" + zev + "|" + until + "|" + day; }
    static Usage unpack(String s, LocalDate now) { Usage u = last(s); return u != null && now.isBefore(LocalDate.parse(u.resets)) ? u : null; }
    /** Also when its month is over: which plan it was. */
    static Usage last(String s) {
        try {
            String[] p = s.split("\\|"); Usage u = new Usage(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), p[4]); if (p.length > 5) u.zev = Integer.parseInt(p[5]); if (p.length > 6) u.until = Long.parseLong(p[6]);
            u.day = p.length > 7 ? Long.parseLong(p[7]) : 0; LocalDate.parse(u.resets); return u;
        } catch (RuntimeException e) { return null; }
    }
    static LocalDate now() { return LocalDate.now(ZoneOffset.ofHours(8)); } // the month in Ulaanbaatar, as the server counts it

    boolean low() { return percent >= 80; }
    String name() { return plan.equals("pro") ? "Pro" : plan.equals("plus") ? "Plus" : "Free"; }
    /** The plan that gives more than this one. Null: there is none. */
    String next() { return plan.equals("pro") ? null : plan.equals("plus") ? "Pro" : "Plus"; }
    /** Free: what is left of the taste of Zev, or what Plus gives. Null when there is nothing to say. Same words on every device. */
    String zevLine() { return zev < 0 ? null : zev > 0 ? (Channel.STORE ? "«Зэв ээ» " : "«Зэв ээ» үнэгүй ") + zev + " удаа үлдсэн." : "Үнэгүй «Зэв ээ» дууссан. Plus-д хүссэнээрээ дуудна."; }
    static String time(int seconds) {
        int m = seconds / 60; return seconds < 60 ? seconds + " секунд" : m < 60 ? m + " минут" : m / 60 + " цаг" + (m % 60 == 0 ? "" : " " + m % 60 + " минут");
    }
    /** What is left, in one sentence. Same words as Usage.swift and usage.js. */
    String line() {
        if (left > 0) return time(left) + " үлдсэн. " + Integer.parseInt(resets.substring(5, 7)) + " сарын 1-нд шинэчлэгдэнэ.";
        return today > 0 ? "Сарынх дууссан ч өнөөдөр " + time(today) + " ярьж болно." : "Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ.";
    }
    /** Below the big number: when it starts again, or what is left today. */
    String rest() { return left > 0 ? "ярих хугацаа үлдсэн. " + Integer.parseInt(resets.substring(5, 7)) + " сарын 1-нд дүүрнэ." : line(); }
    /** For the keyboard, next to the voice button. */
    String brief() { int s = left > 0 ? left : today; return s < 60 ? s + " сек" : s < 3600 ? s / 60 + " мин" : s / 3600 + " цаг" + (s % 3600 < 60 ? "" : " " + s % 3600 / 60 + " мин"); }
}
