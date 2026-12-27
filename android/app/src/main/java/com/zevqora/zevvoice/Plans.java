package com.zevqora.zevvoice;

import java.util.Map;

/** What each plan gives, in the same words on every device (shared/plans.tsv). The server says what it costs now. */
final class Plans {
    static final String[] IDS = {"free", "plus", "pro"}, NAMES = {"Free", "Plus", "Pro"};
    static final int[] PRICES = {0, 3900, 14900};
    static final String[] TIME = {"Сард 15 минут ярина", "Сард 2 цаг ярина", "Сард 9 цаг ярина"};
    static final String[] ZEV = {"«Зэв ээ» сард 5 удаа", "«Зэв ээ» хүссэнээрээ", "«Зэв ээ» хүссэнээрээ"};
    static final String OPEN = "Төлбөрийн хуудас хөтчид нээгдэнэ. Төлөөд апп руугаа буцаж ирээрэй. Дараа сард өөрөө мөнгө татахгүй.", SHUT = "Төлбөр хараахан нээгдээгүй. Нээгдмэгц эндээс авна.";

    static int at(String plan) { for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(plan)) return i; return 0; }
    /** Prices for the page from /v1/config. Null while nothing is sold. */
    static int[] prices(Map<String, Object> config) {
        Map<String, Object> p = config == null ? null : Json.object(config.get("prices")); if (p == null || !(p.get("plus") instanceof Number) || !(p.get("pro") instanceof Number)) return null;
        return new int[]{0, ((Number) p.get("plus")).intValue(), ((Number) p.get("pro")).intValue()};
    }
    static String money(int n) { return n == 0 ? "Үнэгүй" : String.format(java.util.Locale.US, "%,d₮", n); }
    /** What the button of a plan says. Null: no button, because the user has this much or more. */
    static String button(int plan, int mine) { return plan == 0 || plan < mine ? null : plan == mine ? "30 хоног сунгах" : NAMES[plan] + " авах"; }
    /** «1 сарын 26 хүртэл», in Ulaanbaatar. */
    static String until(long seconds) { java.time.LocalDate d = java.time.Instant.ofEpochSecond(seconds).atOffset(java.time.ZoneOffset.ofHours(8)).toLocalDate(); return d.getMonthValue() + " сарын " + d.getDayOfMonth() + " хүртэл"; }

    /** A payment that was begun: the number to ask about, for two days. */
    static String begun(long number, long now) { return number + "|" + now; }
    static long waiting(String kept, long now) { try { String[] p = kept.split("\\|"); return now - Long.parseLong(p[1]) < 172_800_000L ? Long.parseLong(p[0]) : 0; } catch (RuntimeException e) { return 0; } }
}
