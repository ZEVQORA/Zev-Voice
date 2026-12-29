import Foundation

/// The page «Миний тухай», in the same words on every device (shared/about.tsv).
public enum About {
    /// As the server takes it.
    public static let longest = 1500
    public static let why = "Zev чамайг таньдаг болбол хариуг чинь чам шиг бичнэ. Чамайг мэддэг AI-аас асуугаад авчир."
    public static let copied = "Асуулт хуулагдлаа. Тэнд буулгаад илгээ. Хариуг нь хуулаад энд буцаж ир."
    /// It came through the link that the user added to their assistant (GET /v1/about).
    public static let came = "AI-аас чинь чиний тухай шинэ бичвэр ирлээ. Уншаад зөв бол хадгал."
    public static let paste = "Хариуг буулгах"
    public static let hint = "Эсвэл өөрөө бич: Би Дарханд амьдардаг сурагч. Найздаа товч, багшдаа хүндэтгэлтэй бичдэг."
    public static let place = "Шифрлэж зөвхөн энэ төхөөрөмжид хадгална. Зэвээр бичүүлэх бүрд Claude эсвэл Gemini-д хамт очно, Google уншиж болзошгүй. Нууц үг, регистр, картын дугаар бүү оруул."
    /// What the user takes to their own assistant.
    public static let ask = "Намайг хэр мэддэгээрээ миний тухай товч бич. Үүнийг миний өмнөөс мессеж бичдэг туслахад өгнө.\n\nИйм мөрүүдтэй:\nХэн бэ: нэр, юу хийдэг\nЯаж бичдэг: найз, гэр бүл, багш эсвэл даргадаа ямар өнгөөр, хэр урт, байнга хэрэглэдэг үг\nСүүлийн үед: юу хийж, юуны тухай ярьж байгаа\nДуртай, дургүй зүйл\n\nЗөвхөн мэдэж байгаагаа бич, бүү таа. Мэдэхгүй мөрөө орхи. Монголоор, энгийн бичвэрээр, 1000 тэмдэгтээс бага. Нууц үг, хаяг, утас, дансны дугаар, эрүүл мэнд, бусдын хувийн зүйл бүү оруул."
    /// The assistants that may know the user, and where they are.
    public static let who = [("ChatGPT", "https://chatgpt.com/"), ("Gemini", "https://gemini.google.com/app"), ("Claude", "https://claude.ai/new")]

    /// What was brought back, short enough for the server. Nil: that was no answer.
    public static func brought(_ copied: String?) -> String? {
        let s = (copied ?? "").replacingOccurrences(of: "\r", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty || s == ask { return nil }
        return cut(s)
    }
    /// Ends with a whole line or sentence where it can.
    public static func cut(_ s: String) -> String {
        if s.unicodeScalars.count <= longest { return s }
        let head = String(String.UnicodeScalarView(s.unicodeScalars.prefix(longest))), line = head.range(of: "\n", options: .backwards)?.lowerBound, stop = head.range(of: ". ", options: .backwards).map { head.index(after: $0.lowerBound) }
        let end = max(line ?? head.startIndex, stop ?? head.startIndex)
        return (head.distance(from: head.startIndex, to: end) > longest / 2 ? String(head[..<end]) : head).trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
