package com.zevqora.zevvoice;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** What the phone heard by itself comes off the user's time. shared/minutes.tsv, the same on the iPhone and the computer. */
final class MinutesTest {
    private static void is(Object want, Object got, String of) { if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("want " + want + ", got " + got + ": " + of); }

    public static void main(String[] args) throws Exception {
        int n = 0;
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            if (line.startsWith("#") || line.isEmpty()) continue; String[] c = line.split("\t"); LocalDate now = LocalDate.parse(c[0]); Usage u = null; Minutes m = new Minutes(); n++;
            if (!c[1].equals("-")) { String[] s = c[1].split(","); u = new Usage(s[0], 50, Integer.parseInt(s[1]), Integer.parseInt(s[2]), s[4]); u.day = LocalDate.parse(s[3]).toEpochDay(); u.until = s[5].equals("-") ? -1 : LocalDate.parse(s[5]).atTime(12, 0).toEpochSecond(ZoneOffset.ofHours(8)); }
            for (String e : c[2].trim().split(" ")) if (!e.isEmpty()) { LocalDate at = LocalDate.parse(e.substring(0, 10)); int s = Integer.parseInt(e.substring(11)); if (e.charAt(10) == '+') m.heard(at, s); else m.told(at, s); m = Minutes.unpack(m.pack()); }
            is(c[3] + " " + c[4] + " " + c[5], m.left(now, u) + " " + m.today(now, u) + " " + m.owed(now), line); is(!c[3].equals("0") || !c[4].equals("0"), m.room(now, u), line);
        }
        if (n < 15) throw new AssertionError("cases: " + n);
        LocalDate day = LocalDate.of(2026, 12, 10); Usage u = new Usage("plus", 50, 3600, 60, "2027-01-01"); u.day = day.toEpochDay(); u.zev = -1; Minutes m = new Minutes(); is(50, m.shown(day, u).percent, "nothing heard");
        m.heard(day, 1800); Usage s = m.shown(day, u); is("75 1800 plus", s.percent + " " + s.left + " " + s.plan, "shown"); m.heard(day, 1795); is("99 5", m.shown(day, u).percent + " " + m.shown(day, u).left, "never full while something is left"); m.heard(day, 60); is(100, m.shown(day, u).percent, "gone");
        for (String odd : new String[]{"", "x", "1|2|3", "1|2|3|4|5|x", "||||||"}) is(900, Minutes.unpack(odd).left(day, null), odd);
        is("0 1 5", Minutes.in(null) + " " + Minutes.in(new byte[44 + 2000]) + " " + Minutes.in(new byte[44 + 5 * 32_000 + 900]), "seconds of a sound");
        System.out.println("PASS: " + n + " minute cases");
    }
}
