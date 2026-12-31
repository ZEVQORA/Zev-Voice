package com.zevqora.zevvoice;

import java.time.LocalDate;

/**
 * Speech this device heard by itself, in seconds. It is the user's own time like any other: it comes off at once, also without
 * the internet, and the server is told how much it was when it is asked the next time. Numbers only. Same as Minutes.swift and
 * minutes.rs; shared/minutes.tsv.
 */
final class Minutes {
    /** The same numbers as app/plans.py. */
    static final int DAY = 60; static int of(String plan) { return plan.equals("pro") ? 32_400 : plan.equals("plus") ? 7_200 : 900; }
    private int month, used, owed, today, late; private long day;

    /** A new month or day begins with nothing. A clock that was set back changes nothing. */
    private void turn(LocalDate now) {
        int m = now.getYear() * 100 + now.getMonthValue(); if (m > month) { month = m; used = owed = 0; }
        if (now.toEpochDay() > day) { day = now.toEpochDay(); today = late = 0; }
    }
    void heard(LocalDate now, int seconds) { turn(now); used += seconds; owed += seconds; today += seconds; late += seconds; }
    void told(LocalDate now, int seconds) { turn(now); owed = Math.max(0, owed - seconds); late = Math.max(0, late - seconds); }
    int owed(LocalDate now) { turn(now); return owed; }

    /** What the server said is still true: the month goes on and so does the plan. */
    private static boolean stands(LocalDate now, Usage u) { return u != null && now.isBefore(LocalDate.parse(u.resets)) && !over(now, u); }
    private static boolean over(LocalDate now, Usage u) { return u.until > 0 && java.time.Instant.ofEpochSecond(u.until).atZone(java.time.ZoneOffset.ofHours(8)).toLocalDate().isBefore(now); }
    int left(LocalDate now, Usage u) { turn(now); return Math.max(0, stands(now, u) ? u.left - owed : of(u == null || over(now, u) ? "free" : u.plan) - used); }
    int today(LocalDate now, Usage u) { turn(now); return Math.max(0, stands(now, u) && u.day == now.toEpochDay() ? u.today - late : DAY - today); }
    /** The last words go in whole, even when they are longer than what is left, as on the server. */
    boolean room(LocalDate now, Usage u) { return left(now, u) > 0 || today(now, u) > 0; }
    /** What the screen shows. */
    Usage shown(LocalDate now, Usage u) {
        int left = left(now, u); Usage out = new Usage(u.plan, left == 0 ? 100 : u.left <= 0 ? u.percent : Math.min(99, 100 - (int) ((100L - u.percent) * left / u.left)), left, today(now, u), u.resets);
        out.zev = u.zev; out.until = u.until; out.day = u.day; return out;
    }

    /** Seconds of a sound without the silence around it, as the server counts. 16-bit, one channel. */
    static int in(byte[] wav) { return wav == null ? 0 : Math.max(1, Math.round((wav.length - 44) / (float) (Wav.RATE * 2))); }

    String pack() { return month + "|" + used + "|" + owed + "|" + day + "|" + today + "|" + late; }
    static Minutes unpack(String s) {
        Minutes m = new Minutes(); String[] p = s.split("\\|");
        try { if (p.length == 6) { m.month = Integer.parseInt(p[0]); m.used = Integer.parseInt(p[1]); m.owed = Integer.parseInt(p[2]); m.day = Long.parseLong(p[3]); m.today = Integer.parseInt(p[4]); m.late = Integer.parseInt(p[5]); } } catch (NumberFormatException e) { return new Minutes(); }
        return m;
    }
}
