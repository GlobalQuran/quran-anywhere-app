import Foundation

/// The voices from the API (cached in the Caches folder, so the car still has them on a bad connection): the Arabic reciters and the translation voices.
actor CarData {
    static let shared = CarData()
    private var cached: (quran: [CarReciter], translation: [CarReciter])?
    private let session = URLSession(configuration: .default)

    private var cacheFile: URL {
        let d = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("GlobalQuranCar", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d.appendingPathComponent("list-recitor.json")
    }

    private func all() async -> (quran: [CarReciter], translation: [CarReciter]) {
        if let c = cached { return c }
        var data: Data?
        if let url = URL(string: "\(GqCar.api)/v2/list/recitor?app=\(GqCar.listApp)"), let (d, r) = try? await session.data(for: GqCar.request(url)),
           (r as? HTTPURLResponse)?.statusCode == 200 { data = d; try? d.write(to: cacheFile) }
        if data == nil { data = try? Data(contentsOf: cacheFile) }
        let fallback = CarReciter(id: GqCar.defaultReciter, name: "Mishary Alafasy", kbs: "128")
        guard let data, let list = Self.parse(data), !list.isEmpty else { return ([fallback], [CarReciter(id: "en.walk", name: "Ibrahim Walk", kbs: "192", lang: "en", usual: true)]) }
        let q = list.filter { $0.lang == "ar" }, t = list.filter { $0.lang != "ar" }
        let out = (quran: q.isEmpty ? [fallback] : q.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending },
                   translation: t.sorted { ($0.language, $0.name) < ($1.language, $1.name) })
        cached = out
        return out
    }

    /// Arabic reciters, best mp3 file first (never assume a bitrate: the list says which files exist).
    func reciters() async -> [CarReciter] { await all().quran }
    /// Translation voices that read verse by verse (whole-surah recordings cannot follow the verses).
    func translationVoices() async -> [CarReciter] { await all().translation }

    func reciter(_ id: String) async -> CarReciter {
        let all = await reciters()
        return all.first(where: { $0.id == id }) ?? all.first(where: { $0.id == GqCar.defaultReciter }) ?? all[0]
    }
    func voice(_ id: String) async -> CarReciter? { await translationVoices().first { $0.id == id } }
    /// A language's usual translation voice: the API's default, else its first.
    func usualVoice(_ lang: String) async -> CarReciter? {
        let l = await translationVoices().filter { $0.lang == lang }
        return l.first { $0.usual } ?? l.first
    }

    private static func parse(_ data: Data) -> [CarReciter]? {
        struct M: Decodable { let status: String? }
        struct E: Decodable { let language_code: String?; let name: String?; let english_name: String?; let media: [String: M]?; let `default`: Bool? }
        struct R: Decodable { let list: [String: E] }
        guard let r = try? JSONDecoder().decode(R.self, from: data) else { return nil }
        let rank = ["mp3-128", "mp3-192", "mp3-120", "mp3-64", "mp3-48", "mp3-40", "mp3-32", "mp3-16"], bad = ["inactive", "disabled", "draft", "blocked", "incomplete"]
        return r.list.compactMap { id, v in
            guard let lang = v.language_code, !lang.isEmpty else { return nil }
            guard let k = rank.first(where: { key in v.media?[key] != nil && !bad.contains(v.media?[key]?.status ?? "") }) else { return nil }
            return CarReciter(id: id, name: v.english_name ?? v.name ?? id, kbs: String(k.dropFirst(4)), lang: lang, usual: v.default ?? false)
        }
    }
}
