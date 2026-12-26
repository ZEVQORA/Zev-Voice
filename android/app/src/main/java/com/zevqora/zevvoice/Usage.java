package com.zevqora.zevvoice;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

/** How full the month is, as the server last said it. Numbers only. The server and the database hold the limits. */
final class Usage {
    final String plan, resets; final int percent, left, today;
    Usage(String plan, int percent, int left, int today, String resets) { this.plan = plan; this.percent = percent; this.left = left; this.today = today; this.resets = resets; }

    /** From any answer that has "usage" in it. Null when it has none. */
    static Usage of(Map<String, Object> body) {
        Map<String, Object> u = body == null ? null : Json.object(body.get("usage")); String resets = Json.string(u, "resets"), plan = Json.string(u, "plan");
        if (u == null || plan == null || resets == null || !resets.matches("\\d{4}-\\d\\d-\\d\\d")) return null;
        double share = number(u.get("share")); int left = (int) number(u.get("left_seconds"));
        return new Usage(plan, left <= 0 ? 100 : Math.min(99, (int) Math.floor(share * 100)), Math.max(0, left), Math.max(0, (int) number(u.get("today_seconds"))), resets);
    }
    static Usage read(String text) { try { return of(Json.object(Json.parse(text))); } catch (RuntimeException e) { return null; } }
    private static double number(Object o) { return o instanceof Number ? ((Number) o).doubleValue() : 0; }

    /** One line for the settings store, and back. Null once the month it speaks of is over. */
    String pack() { return plan + "|" + percent + "|" + left + "|" + today + "|" + resets; }
    static Usage unpack(String s, LocalDate now) {
        try {
            String[] p = s.split("\\|"); Usage u = new Usage(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), p[4]);
            return now.isBefore(LocalDate.parse(u.resets)) ? u : null;
        } catch (RuntimeException e) { return null; }
    }
    static LocalDate now() { return LocalDate.now(ZoneOffset.ofHours(8)); } // the month in Ulaanbaatar, as the server counts it

    boolean low() { return percent >= 80; }
    String name() { return plan.equals("pro") ? "Pro" : plan.equals("plus") ? "Plus" : "Free"; }
    static String time(int seconds) {
        int m = seconds / 60; return seconds < 60 ? seconds + " секунд" : m < 60 ? m + " минут" : m / 60 + " цаг" + (m % 60 == 0 ? "" : " " + m % 60 + " минут");
    }
    /** What is left, in one sentence. Same words as Usage.swift and usage.js. */
    String line() {
        if (left > 0) return time(left) + " үлдсэн. " + Integer.parseInt(resets.substring(5, 7)) + " сарын 1-нд шинэчлэгдэнэ.";
        return today > 0 ? "Сарынх дууссан ч өнөөдөр " + time(today) + " ярьж болно." : "Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ.";
    }
    /** For the keyboard, next to the voice button. */
    String brief() { int s = left > 0 ? left : today; return s < 60 ? s + " сек" : s < 3600 ? s / 60 + " мин" : s / 3600 + " цаг" + (s % 3600 < 60 ? "" : " " + s % 3600 / 60 + " мин"); }
}
