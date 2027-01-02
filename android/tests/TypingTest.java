package com.zevqora.zevvoice;

import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Typing, Latin Mongolian, learning and key geometry, with the real word list. No Android. */
public class TypingTest {
    static int passed;
    static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); passed++; }
    static void same(Object want, Object got, String name) { check(Objects.equals(want, got), name + ": want <" + want + "> got <" + got + ">"); }

    /** A text field with the cursor at the end. */
    static final class Field implements Typist.Editor {
        String s = ""; Typist t; int asked;
        /** The app changes its text itself, and says so. */
        void put(String text) { s = text; if (t != null) t.stale(); }
        public String before(int n) { asked++; return s.substring(Math.max(0, s.length() - n)); }
        public void replace(int d, String t) { s = s.substring(0, s.length() - d) + t; }
        public boolean hasSelection() { return false; }
    }
    static Lexicon words;
    static Typist typist(Field f, boolean english, boolean convert) {
        Typist t = new Typist(); t.words = words; t.assist = true; t.english = english; t.convert = convert; t.bind(f); f.t = t; return t;
    }
    static void write(Typist t, String s) { for (char c : s.toCharArray()) if (c == ' ') t.space(false); else t.type(String.valueOf(c)); }
    static List<String> offers(Typist t) { List<String> l = new ArrayList<>(); for (Typist.Suggestion s : t.suggestions()) l.add(s.text); return l; }

    /** The way of a finger, "x,y x,y", on our own keys, 360 wide and 50 a row. */
    static Glide.Way way(String points, boolean en) {
        String[] p = points.split(" "); float[] x = new float[p.length], y = new float[p.length]; for (int i = 0; i < p.length; i++) { x[i] = Float.parseFloat(p[i].split(",")[0]); y[i] = Float.parseFloat(p[i].split(",")[1]); }
        StringBuilder letters = new StringBuilder(); List<Keys.Key> keys = new ArrayList<>(); for (Keys.Key k : Keys.layout(en ? Keys.Page.EN : Keys.Page.MN, 0, 360, 0, 50)) if (k.kind == Keys.Kind.TEXT && Character.isLetter(k.text.charAt(0))) { keys.add(k); letters.append(k.text); }
        float[] kx = new float[keys.size()], ky = new float[kx.length]; for (int i = 0; i < kx.length; i++) { Keys.Key k = keys.get(i); kx[i] = (k.left + k.before + k.right - k.after) / 2; ky[i] = (k.top + k.bottom) / 2; }
        return new Glide.Way(x, y, p.length, letters.toString(), kx, ky, 36);
    }
    static Glide.Way slid(String word) { return slid(word, false); }
    /** Straight from the middle of one letter to the next. */
    static Glide.Way slid(String word, boolean en) {
        Glide.Way w = way("0,0", en); StringBuilder b = new StringBuilder(); for (char c : word.toCharArray()) { int i = w.letters.indexOf(c); b.append(w.kx[i]).append(',').append(w.ky[i]).append(' '); } return way(b.toString().trim(), en);
    }

    public static void main(String[] a) throws Exception {
        long started = System.nanoTime();
        words = Lexicon.load(new FileInputStream("../shared/lexicon.tsv"), new FileInputStream("../shared/chat.tsv"), new FileInputStream("../shared/english.tsv"), new FileInputStream("../shared/sounds.tsv"));
        for (String line : Files.readAllLines(Paths.get("../shared/translit.tsv"), StandardCharsets.UTF_8)) {
            String[] p = line.split("\t"); if (line.startsWith("#")) continue;
            same(p[2], p[0].equals("read") ? words.toCyrillic(p[1], null) : Translit.toLatin(p[1], null), p[0] + " " + p[1]);
        }

        for (String line : Files.readAllLines(Paths.get("../shared/heard.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t"); same(p[1], Translit.toLatin(p[0], null), "by its sound: " + p[0]); }

        Snippets s = new Snippets(); for (String[] p : new String[][]{{"миний хаяг", "СБД, 1-р хороо, 5-р байр"}, {"Миний хаяг  хот", "Дархан, 7-р баг"}, {"данс", "x"}, {"гарын үсэг", "Хүндэтгэсэн,\nНэро"}, {"данс", " 5001234567 "}}) check(s.add(p[0], p[1]), "a snippet is taken");
        check(!s.add("", "x") && !s.add("...", "x") && !s.add("a", " ") && s.all.size() == 4, "a useless one is not");
        for (String line : Files.readAllLines(Paths.get("../shared/manner.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) {
            String[] p = line.split("\t", -1); Style one = new Style(); for (String m : p[0].split(" \\| ")) one.observeMessage(m); String forms = p[4].isEmpty() ? "[]" : "[\"" + p[4].replace(" ", "\",\"") + "\"]", emoji = p[5].isEmpty() ? "[]" : "[\"" + p[5].replace(" ", "\",\"") + "\"]";
            same("{\"small\":" + p[1].equals("1") + ",\"open\":" + p[2].equals("1") + ",\"length\":" + p[3] + ",\"forms\":" + forms + ",\"emoji\":" + emoji + "}", Style.decode(one.encode()).manner(), "manner of " + p[0]);
        }
        for (String line : Files.readAllLines(Paths.get("../shared/orders.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) {
            String[] p = line.split("\t"); Orders o = Orders.of(p[0]); same(p[1].equals("-") ? null : p[1], o == null ? null : o.kind.name().toLowerCase(java.util.Locale.ROOT), "order " + p[0]); if (p.length > 2) { same(p[2], o.say, "said for short"); same(p[3], o.write, "the whole text"); }
        }
        for (String line : Files.readAllLines(Paths.get("../shared/copied.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t"); same(p[1].equals("yes"), Orders.copied(p[0]), "about what was copied: " + p[0]); }
        for (String line : Files.readAllLines(Paths.get("../shared/risky.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t"); same(p[1].equals("yes"), Clips.risky(p[0]), "risky: " + p[0]); }
        for (String line : Files.readAllLines(Paths.get("../shared/mail.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t"); same(p[1].equals("yes"), Account.misspelled(p[0]), "misspelled Gmail: " + p[0]); }
        Clips clips = new Clips(); clips.add("нэг", 1000); clips.add("хоёр\nмөр \\ зураас", 2000); clips.add("гурав", 3000); clips.add("нэг", 4000); clips.add("  ", 5000);
        same(3, clips.list(5000).size(), "the same text once, nothing empty"); same("нэг", clips.list(5000).get(0).text, "the newest first"); clips.pin(clips.list(5000).get(2), true); same("хоёр\nмөр \\ зураас", clips.list(5000).get(0).text, "pinned ones on top");
        same(1, clips.list(5000 + Clips.LIFE).size(), "only the pinned one after an hour"); Clips other = new Clips(); other.decode(clips.encode()); same("хоёр\nмөр \\ зураас", other.list(0).get(0).text, "as it was, lines and all");
        for (int i = 0; i < 50; i++) clips.add("бичвэр " + i, 9000 + i); same(1 + Clips.MOST, clips.list(9100).size(), "the last twenty"); clips.forget(); same(1, clips.list(9100).size(), "the setting was turned off");
        for (String x : new String[]{"See you at the meeting", "明日の会議は何時ですか", "Привет"}) same(!x.equals("Привет"), Clips.foreign(x), "another language: " + x); for (String x : new String[]{"https://zev-voice.vercel.app", "99112233", "AB12", "name@mail.com", "Маргааш ok"}) check(!Clips.foreign(x), "nothing to translate: " + x);
        same(null, Orders.of(""), "nothing asked"); same(null, Orders.of("сана"), "nothing to remember");
        Style young = new Style(); same(null, young.manner(), "nothing is known"); young.start = 1; check(young.manner().contains("бна") && young.finish("Маргааш уулзъя.").equals("маргааш уулзъя"), "an age to begin with"); young.start = 4; same("Маргааш уулзъя.", young.finish("Маргааш уулзъя."), "another age");
        for (Snippets x : new Snippets[]{s, Snippets.decode(s.encode())}) for (String line : Files.readAllLines(Paths.get("../shared/snippets.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t"); same(p[1].replace("\\n", "\n"), x.fill(x.mark(p[0])), "snippet " + p[0]); }

        same("сайн уу, маргааш уулзъя", words.mongolian("sain uu, margaash uulzy"), "Latin Mongolian is read"); same(null, words.mongolian("Can you send me the file before the meeting?"), "English stays English");
        same(null, words.mongolian("Маргааш GitHub дээр"), "Cyrillic already");

        // Sliding over the letters: the shared cases, then what it does to the field.
        check(!words.slidable(), "not before the ways are made"); words.slides();
        for (String line : Files.readAllLines(Paths.get("../shared/glide.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) {
            String[] p = line.split("\t"); boolean en = p[0].equals("en");
            same(p[2], String.join(" | ", words.slide(way(p[3], en), en, p[1].equals("-") ? null : p[1], false, m -> m.charAt(0) == '\n' ? words.meant(m.substring(1)) : m, 3)), "slid after " + p[1]);
        }
        Field g = new Field(); Typist sl = typist(g, false, false); Glide.Way hi = slid("сайн"), are = slid("байна");
        check(sl.slide(hi, true, false) && sl.slide(are, false, false), "slid"); same("Сайн байна ", g.s, "a space comes along, the first one with a capital");
        check(offers(sl).size() == 3 && !offers(sl).contains("байна"), "what else it may have been: " + offers(sl)); String else_ = offers(sl).get(1);
        sl.pick(else_); same("Сайн " + else_ + " ", g.s, "another one instead"); check(sl.delete(), "one backspace"); same("Сайн ", g.s, "takes the slid word back");
        sl.slide(are, false, false); sl.space(false); same("Сайн байна ", g.s, "a space by habit is not doubled"); sl.space(false); same("Сайн байна  ", g.s, "the second one is meant");
        g = new Field(); sl = typist(g, false, false); sl.slide(are, false, false); sl.type("."); same("байна. ", g.s, "a full stop goes to the word"); write(sl, "за"); sl.slide(are, false, true); same("байна. за БАЙНА ", g.s, "after a typed word a space first; caps lock");
        g = new Field(); sl = typist(g, true, true); sl.slide(slid("sain", true), false, false); same("сайн ", g.s, "Latin keys, Cyrillic word"); sl.convert = false; sl.slide(slid("bna", true), false, false); same("сайн bna ", g.s, "as it is written in chats");
        g = new Field(); sl = typist(g, false, false); sl.assist = false; check(!sl.slide(are, false, false) && g.s.isEmpty(), "never in a password field");
        long begun = System.nanoTime(); for (int i = 0; i < 50; i++) words.slide(are, false, "сайн", false, m -> m, 4); check((System.nanoTime() - begun) / 50 < 60_000_000, "fast enough for a phone");

        // Latin stays Latin unless the user turns conversion on, and so does what is offered: English, or Mongolian as they spell it.
        Find find = Find.load(Files.newBufferedReader(Paths.get("../shared/emojifind.tsv"), StandardCharsets.UTF_8), x -> true); for (String line : Files.readAllLines(Paths.get("../shared/find.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t", -1); same(p[1], String.join(" ", find.find(p[0], 5)), "an emoji for " + p[0]); }
        for (String line : Files.readAllLines(Paths.get("../shared/latin.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t", -1); Field l = new Field(); Typist lt = typist(l, true, false); l.put(p[0]); same(p[1], String.join(" | ", offers(lt)), "offered for " + p[0]); }
        // A sum: only the answer is offered, and nothing goes into the field before it is tapped.
        for (String line : Files.readAllLines(Paths.get("../shared/sums.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t", -1); Field l = new Field(); Typist lt = typist(l, false, false); l.put(p[0]); String was = Sums.of(p[0]); same(p[1], was == null ? "" : was, "sum " + p[0]); if (was != null) { same("[" + was + "]", offers(lt).toString(), "offered for " + p[0]); lt.pick(was); same(p[0] + was + " ", l.s, "a tap puts it after the sign"); } }
        // A slip of the finger: the word that was meant is offered and nothing changes by itself.
        for (String line : Files.readAllLines(Paths.get("../shared/near.tsv"), StandardCharsets.UTF_8)) if (!line.startsWith("#")) { String[] p = line.split("\t", -1); Field l = new Field(); Typist lt = typist(l, !Translit.hasCyrillic(p[0]), false); l.put(p[0]); same(p[1], String.join(" | ", offers(lt)), "meant by " + p[0]); same(p[0], l.s, "as typed"); }
        long from = System.nanoTime(); for (int i = 0; i < 200; i++) words.near("баярлаллаа", null, 3); check((System.nanoTime() - from) / 200 < 3_000_000, "fast enough for a key");
        Field f = new Field(); Typist t = typist(f, true, false);
        write(t, "sain bna"); for (String o : offers(t)) check(!Translit.hasCyrillic(o), "no Cyrillic is offered: " + offers(t));
        write(t, " uu"); same("sain bna uu", f.s, "nothing is changed behind the user's back");
        f = new Field(); t = typist(f, true, false); write(t, "zugeer"); t.pick("зүгээр"); same("зүгээр ", f.s, "a picked word replaces the typed one");
        t.type("."); same("зүгээр. ", f.s, "punctuation moves next to a picked word");

        f = new Field(); t = typist(f, true, true); write(t, "bi margaash"); check(offers(t).contains("маргааш"), "Cyrillic when it was asked for: " + offers(t)); write(t, " ochno deploy hiihgui ");
        same("би маргааш очно deploy хийхгүй ", f.s, "conversion keeps English");
        check(t.delete(), "undo"); same("би маргааш очно deploy hiihgui ", f.s, "one backspace gives the typed word back");
        check(!t.delete(), "the next backspace is ordinary");
        f = new Field(); t = typist(f, true, true); t.correct = false; write(t, "sain git bna "); same("sain git bna ", f.s, "correction off: every word stays as typed");
        t.suggest = false; write(t, "sain"); same(0, t.suggestions().size(), "suggestions off"); t.autoCapital = true; t.capitals = false; f.put(""); check(!t.capital(), "capitals off");
        f = new Field(); t = typist(f, true, true); write(t, "medku. "); same("мэдэхгүй. ", f.s, "punctuation also finishes a word");

        f = new Field(); t = typist(f, false, false); write(t, "сайн"); t.space(false); t.space(true); same("сайн. ", f.s, "two quick spaces make a full stop");
        f = new Field(); t = typist(f, false, false); write(t, "сайн"); t.space(false); t.space(false); same("сайн  ", f.s, "two slow spaces stay");
        f = new Field(); t = typist(f, false, false); write(t, "маргаа"); check(offers(t).contains("маргааш"), "Cyrillic completion " + offers(t));
        write(t, "ш "); check(t.suggestions().size() > 0, "next word");
        f = new Field(); t = typist(f, true, false); write(t, "deplo"); check(f.s.equals("deplo"), "unknown English stays");

        t.autoCapital = true; f.put(""); check(t.capital(), "capital at the start"); f.put("Hi "); check(!t.capital(), "not inside"); f.put("Hi. "); check(t.capital(), "after a full stop");

        // However much was learned: a key asks the app for its text at most twice, and a word that follows another comes first.
        f = new Field(); t = typist(f, true, false); t.learning = true; int taught = 0; for (String l : Files.readAllLines(Paths.get("../shared/lexicon.tsv"), StandardCharsets.UTF_8)) { String[] c = l.split("\t"); if (c[0].equals("m") && c[1].indexOf(' ') < 0 && taught++ < 900) t.style.observe(Translit.toLatin(c[1], null), c[1]); }
        same(600, t.style.learnedWords(), "no more words than that are kept"); f.asked = 0; for (char c : "margaash".toCharArray()) { t.type(String.valueOf(c)); t.capital(); t.suggestions(); t.between(); t.suggestions(); } check(f.asked <= 16, "questions to the app: " + f.asked);
        t.convert = true; check(offers(t).contains("маргааш"), "still right after all that: " + offers(t)); t.convert = false; List<String> after = words.next("сайн", 3); check(!after.isEmpty(), "known followers"); same(after.get(0), words.complete(after.get(0).substring(0, 1), "сайн", 3).get(0), "the follower first");

        // Password, incognito, addresses: assist off means plain keys and nothing learned.
        f = new Field(); t = typist(f, true, true); t.assist = false; t.learning = true; write(t, "bna medku. "); t.space(true);
        same("bna medku.  ", f.s, "plain"); same(0, t.style.learnedWords(), "nothing learned"); same(0, t.suggestions().size(), "nothing offered");

        // Learning: spelling, abbreviations, lower case and missing full stops.
        f = new Field(); t = typist(f, true, false); t.learning = true;
        for (String m : new String[]{"khaana baigaa we", "bi khool idseen", "khun ikh baina", "bi khurdan ochno", "khairtai shuu", "bna bna bna", "khamag yum"}) { write(t, m); t.space(false); f.put(""); t.fieldChanged(); }
        same("bi khotod bna", t.dictated("Би хотод байна."), "dictation comes out the way this user writes");
        same("УИХ".length() > 0 ? "chi 15:30-d irekh uu?" : "", t.dictated("Чи 15:30-д ирэх үү?"), "numbers and question marks are never touched");
        Style again = Style.decode(t.style.encode());
        same(t.style.encode().length(), again.encode().length(), "habits survive saving"); same("khotod bna", again.finish(Translit.toLatin("хотод байна.", again)), "after reload");
        String saved = t.style.encode(); check(!saved.contains("khaana baigaa"), "no sentence is stored");
        t.learning = false; int before = t.style.learnedWords(); f.put(""); write(t, "ajil ikhtei bsn "); same(before, t.style.learnedWords(), "no learning after opting out");
        f = new Field(); t = typist(f, true, false); t.style = again; f.put("kh"); for (String o : offers(t)) check(o.startsWith("kh"), "their spelling: " + offers(t)); f.put("ire"); check(offers(t).contains("irekh"), "their spelling: " + offers(t));
        same("kh", again.write("х"), "letter habit"); same(null, new Style().spelling("байна"), "no habit yet");
        check(words.read("khun", null, false, again, 1).get(0).text.equals("хүн"), "habit helps reading");

        // Dictation follows the script already in the field.
        f.put("za tegeed "); check(t.dictateInLatin(), "Latin chat"); f.put("за тэгээд "); check(!t.dictateInLatin(), "Cyrillic chat"); f.put("За GitHub руу push request."); check(!t.dictateInLatin(), "English words in Cyrillic text"); f.put(""); check(t.dictateInLatin(), "empty: EN keyboard");

        // Emoji pages: the user's age decides which come first; without one everybody's are there.
        String[][][] ages = new String[5][][]; for (int years = 0; years < 5; years++) ages[years] = Keys.pages(new java.io.InputStreamReader(new FileInputStream("../shared/emoji.tsv"), StandardCharsets.UTF_8), years, x -> true);
        check(ages[1][0][0].equals("😭") && ages[4][0][0].equals("🙏") && ages[0][0][0].equals("😂") && ages[1][9].length > 0 && ages[4][9].length > 0 && !ages[1][9][0].equals(ages[4][9][0]), "each age has its own beginning and its own signs");
        for (String[][] groups : ages) { check(groups.length == Keys.ICONS.length && Keys.SAID.length == groups.length, "a key for every group"); for (String[] one : groups) for (String x : one) check(!x.isBlank(), "nothing empty"); check(groups[1].length > 300 && groups[8][0].equals("🇲🇳"), "all of them"); }
        same("b", String.join(" ", Keys.pages(new java.io.StringReader("start\t0\ta b c"), 0, x -> x.equals("b"))[0]), "what this phone cannot draw is left out");
        same("🎉 😂 a", String.join(" ", Keys.recent(java.util.Arrays.asList("🎉", "😂", "🎉"), new String[]{"😂", "a"})), "the last one first, each once");
        Keys.EMOJI = ages[1];
        // Geometry: every point hits a key, no overlaps, thumbs-size targets on a small phone.
        for (Keys.Page p : Keys.Page.values()) for (float w : new float[]{320, 360, 411, 800}) for (int e = 0; e < (p == Keys.Page.EMOJI ? 9 : 1); e++) {
          for (int make = 0; make < 3; make++) {
            List<Keys.Key> keys = Keys.layout(p, e * 731, w, 46, 54, make, Keys.Field.TEXT); Keys.Key like = null;
            for (Keys.Key k : keys) if ((p == Keys.Page.MN || p == Keys.Page.EN) && k.kind == Keys.Kind.TEXT && Character.isLetter(k.text.charAt(0))) { if (like == null) like = k; check(Math.abs(k.seen() - like.seen()) < .01f, p + " letters are drawn equally wide: " + k.text); }
            for (float x = 1; x < w; x += 7) for (float y = 47; y < 46 + 4 * 54; y += 9) {
                int n = 0; for (Keys.Key k : keys) if (k.has(x, y)) n++;
                check(n == 1 || n == 0 && p == Keys.Page.EMOJI && y < 46 + 3 * 54, p + " " + w + " at " + x + "," + y + " hits " + n);
            }
            for (Keys.Key k : keys) check(k.width() >= (p == Keys.Page.EMOJI ? k.kind == Keys.Kind.TEXT ? 40 : w / 13 : w / 12.1f), p + " " + w + " narrow key " + k.text + " " + k.width());
        } }
        // An address has its sign beside the space bar, a password and a chat do not; every letter of the first row is also a number.
        for (int make = 0; make < 3; make++) for (Keys.Page p : new Keys.Page[]{Keys.Page.MN, Keys.Page.EN, Keys.Page.NUMBERS}) for (Keys.Field w : Keys.Field.values()) {
            List<Keys.Key> keys = Keys.layout(p, 0, 360, 0, 50, make, w); StringBuilder foot = new StringBuilder(); float end = 0; float low = keys.get(keys.size() - 1).top; for (Keys.Key k : keys) if (k.top == low) { check(Math.abs(k.left - end) < .01f && k.width() >= 360 / 12.1f, "no gap, no narrow key"); end = k.right; if (k.kind == Keys.Kind.TEXT) foot.append(k.text); }
            boolean sign = w != Keys.Field.TEXT && p != Keys.Page.NUMBERS; String dot = make == Keys.IPHONE && !sign ? "" : "."; same((sign ? w == Keys.Field.EMAIL ? "@" : "/" : make == Keys.SAMSUNG ? "," : "") + dot, foot.toString(), make + " " + p + " " + w); same(360f, end, "to the edge");
        }
        for (String row : new String[]{"фцужэнгшүз", "qwertyuiop"}) for (int i = 0; i < 10; i++) { String n = "1234567890".substring(i, i + 1); check((" " + Keys.more(row.substring(i, i + 1)) + " ").contains(" " + n + " "), "a number under " + row.charAt(i)); }
        same("ү", Keys.more("у").split(" ")[0], "the other letter first"); check(Clips.fits(" 482 913 ", Clips.DIGITS) && Clips.fits("+976 9911-2233", Clips.DIGITS) && !Clips.fits("код 4821", Clips.DIGITS) && !Clips.fits("--", Clips.DIGITS), "numbers");
        check(Clips.fits("bat@mail.mn\n", Clips.ADDRESS) && Clips.fits("https://zev-voice.xyz/docs", Clips.ADDRESS) && !Clips.fits("сайн уу. за", Clips.ADDRESS) && !Clips.fits("сайн", Clips.ADDRESS) && Clips.fits("сайн уу", Clips.ANY) && !Clips.fits(" ", Clips.ANY), "addresses");
        // Silence is cut, speech is kept.
        byte[] pcm = new byte[Wav.RATE * 2 * 3]; for (int i = Wav.RATE; i < 2 * Wav.RATE; i++) { short v = (short) (6000 * Math.sin(i * .2)); pcm[2 * i] = (byte) v; pcm[2 * i + 1] = (byte) (v >> 8); }
        double kept = (Wav.trim(Wav.pcm16Mono(pcm, pcm.length)).length - 44) / 2.0 / Wav.RATE; check(kept > 1.5 && kept < 1.7, "trimmed to speech plus margins " + kept);
        same(null, Wav.trim(Wav.pcm16Mono(new byte[96000], 96000)), "silence is not sent");
        for (int i = 0; i < pcm.length / 2; i++) { short v = (short) (900 * Math.sin(i * .9)); pcm[2 * i] = (byte) v; pcm[2 * i + 1] = (byte) (v >> 8); }
        same(pcm.length + 44, Wav.trim(Wav.pcm16Mono(pcm, pcm.length)).length, "steady sound is kept whole");
        System.out.println("PASS typing " + passed + " checks in " + (System.nanoTime() - started) / 1_000_000 + " ms");
    }
}
