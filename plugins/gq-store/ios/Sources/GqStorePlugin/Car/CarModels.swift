import Foundation

/// CarPlay support (listening only, like the TV apps): where it talks to and the small facts it needs.
/// Designs: the "Car apps" canvas, directions A (surah list + Now Playing) and B (quick picks grid) plus Siri (D).
enum GqCar {
    static let api = "https://api.globalquran.com"
    static let audio = "https://audio.globalquran.com"
    /// The iPhone app's identification key (same as native/native.js `KEYS.ios`), so car usage counts with the iPhone app.
    static let apiKey = "gq_ios_2246b2d4b8642107ec6a8a347430939e"
    /// The reader's list app id: what the admin hides per app version applies to the car too.
    static let listApp = "v5"
    static let defaultReciter = "ar.alafasy"

    static func request(_ url: URL) -> URLRequest {
        var r = URLRequest(url: url)
        if url.absoluteString.hasPrefix(api + "/") { r.setValue(apiKey, forHTTPHeaderField: "X-API-Key") }
        return r
    }
}

/// One surah's facts, from the bundled `data/surahs.json` (the same file the reader uses).
struct CarSurah: Decodable, Hashable {
    let n: Int
    let ar: String
    let en: String
    let me: String
    let c: Int          // verse count
    let g: Int          // global number of its first verse
    var t: String? = nil
    var j: Int? = nil
    var place: String { t == "D" ? "Medinan" : "Meccan" }
}
private struct CarSurahFile: Decodable { let surahs: [CarSurah] }

/// A voice: a Quran reciter (lang "ar") or a translation voice (any other language, read after the Arabic of each verse).
struct CarReciter: Hashable {
    let id: String
    let name: String
    let kbs: String
    var lang: String = "ar"
    /// The API's usual voice for its language (en.walk for English).
    var usual: Bool = false

    /// "English", "Urdu"… in English (the car screen is in English).
    var language: String { CarReciter.languageName(lang) }
    static func languageName(_ code: String) -> String { Locale(identifier: "en").localizedString(forLanguageCode: code) ?? code.uppercased() }
}

enum CarCatalog {
    /// All 114 surahs (names, verse counts, global first verse). Read once from the app's bundled reader files.
    static let surahs: [CarSurah] = {
        let candidates = [Bundle.main.url(forResource: "surahs", withExtension: "json", subdirectory: "public/data"),
                          Bundle.main.url(forResource: "surahs", withExtension: "json")]
        for case let u? in candidates {
            if let d = try? Data(contentsOf: u), let f = try? JSONDecoder().decode(CarSurahFile.self, from: d), f.surahs.count == 114 { return f.surahs }
        }
        return (1...114).map { CarSurah(n: $0, ar: "", en: "Surah \($0)", me: "", c: 286, g: 1, t: nil, j: nil) }
    }()
    static func surah(_ n: Int) -> CarSurah { surahs[max(0, min(113, n - 1))] }

    /// Where each juz starts (surah, verse), the standard Hafs division the reader uses.
    static let juz: [(Int, Int)] = [(1,1),(2,142),(2,253),(3,93),(4,24),(4,148),(5,82),(6,111),(7,88),(8,41),(9,93),(11,6),(12,53),(15,1),(17,1),
                                    (18,75),(21,1),(23,1),(25,21),(27,56),(29,46),(33,31),(36,28),(39,32),(41,47),(46,1),(51,31),(58,1),(67,1),(78,1)]

    /// The Arabic name written as the calligraphic ligature in the SurahNames font: "002".
    static func ligature(_ n: Int) -> String { String(format: "%03d", n) }
}
