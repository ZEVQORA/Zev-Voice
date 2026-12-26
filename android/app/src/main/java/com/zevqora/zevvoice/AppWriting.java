package com.zevqora.zevvoice;

/** Only for the foreground voice screen, never the keyboard or a Zev answer. */
final class AppWriting {
    private AppWriting() {}
    static String format(String text, int tone, boolean latin) {
        String value = latin ? Translit.toLatin(text, null) : text;
        if (tone == 2 && value.endsWith(".") && !value.endsWith(".."))
            return value.substring(0, value.length() - 1);
        return value;
    }
}
