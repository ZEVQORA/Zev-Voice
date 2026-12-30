package com.zevqora.zevvoice;

/** The page «Миний тухай», in the same words on every device (shared/about.tsv). */
final class About {
    private About() {}
    /** As the server takes it. */
    static final int LONGEST = 1500;
    static final String WHY = "Zev чамайг таньдаг болбол хариуг чинь чам шиг бичнэ. Чамайг мэддэг AI-аас асуугаад авчир.";
    static final String COPIED = "Асуулт хуулагдлаа. Тэнд буулгаад илгээ. Хариуг нь хуулаад энд буцаж ир.";
    /** It came through the link that the user added to their assistant (GET /v1/about). */
    static final String CAME = "AI-аас чинь чиний тухай шинэ бичвэр ирлээ. Уншаад зөв бол хадгал.";
    static final String PASTE = "Хариуг буулгах";
    static final String HINT = "Эсвэл өөрөө бич: Би Дарханд амьдардаг сурагч. Найздаа товч, багшдаа хүндэтгэлтэй бичдэг.";
    static final String WHERE = "Шифрлэж зөвхөн энэ төхөөрөмжид хадгална. Зэвээр бичүүлэх бүрд Claude эсвэл Gemini-д хамт очно, Google уншиж болзошгүй. Нууц үг, регистр, картын дугаар бүү оруул.";
    /** What the user takes to their own assistant. */
    static final String ASK = "Намайг хэр мэддэгээрээ миний тухай товч бич. Үүнийг миний өмнөөс мессеж бичдэг туслахад өгнө.\n\nИйм мөрүүдтэй:\nХэн бэ: нэр, юу хийдэг\nЯаж бичдэг: найз, гэр бүл, багш эсвэл даргадаа ямар өнгөөр, хэр урт, байнга хэрэглэдэг үг\nСүүлийн үед: юу хийж, юуны тухай ярьж байгаа\nДуртай, дургүй зүйл\n\nЗөвхөн мэдэж байгаагаа бич, бүү таа. Мэдэхгүй мөрөө орхи. Монголоор, энгийн бичвэрээр, 1000 тэмдэгтээс бага. Нууц үг, хаяг, утас, дансны дугаар, эрүүл мэнд, бусдын хувийн зүйл бүү оруул.";
    /** The assistants that may know the user, and where they are. */
    static final String[][] WHO = {{"ChatGPT", "https://chatgpt.com/"}, {"Gemini", "https://gemini.google.com/app"}, {"Claude", "https://claude.ai/new"}};

    /** What was brought back, short enough for the server. Null: that was no answer. */
    static String brought(CharSequence copied) {
        String s = copied == null ? "" : copied.toString().trim();
        if (s.isEmpty() || s.replace("\r", "").equals(ASK)) return null;
        if (s.length() <= LONGEST) return s;
        int end = Math.max(s.lastIndexOf('\n', LONGEST), s.lastIndexOf(". ", LONGEST - 1) + 1); return s.substring(0, end > LONGEST / 2 ? end : Character.isHighSurrogate(s.charAt(LONGEST - 1)) ? LONGEST - 1 : LONGEST).trim();
    }
}
