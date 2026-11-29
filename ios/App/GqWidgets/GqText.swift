import Foundation

/// One verse's words for the verse widget: Arabic and, when the reader shows one, the chosen translation. A whole surah is asked for at once
/// and kept (in the shared folder), so the arrows work without waiting and without a connection afterwards.
struct GqVerseText: Equatable {
    var arabic: String
    var translation: String
}

enum GqText {
    private static var folder: URL {
        let base = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: GqShared.appGroup)
            ?? FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        let d = base.appendingPathComponent("Library/Caches/gq-widget-text", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }

    /// Saved text is asked for again after a week, so a correction to the published text reaches the widgets. If that fails, the saved copy
    /// stays in use and the next try is a day later.
    private static let week: TimeInterval = 7 * 86400, day: TimeInterval = 86400

    private static func lines(_ edition: String, _ surah: Int) async -> [String]? {
        let safe = edition.filter { $0.isLetter || $0.isNumber || $0 == "." || $0 == "-" || $0 == "_" }
        let file = folder.appendingPathComponent("\(safe)-\(surah).json")
        var saved: [String]?
        if let d = try? Data(contentsOf: file), let l = try? JSONDecoder().decode([String].self, from: d), l.count == CarCatalog.surah(surah).c {
            let at = (try? FileManager.default.attributesOfItem(atPath: file.path))?[.modificationDate] as? Date ?? .distantPast
            let age = Date().timeIntervalSince(at)
            if age >= 0 && age < week { return l }
            saved = l
        }
        guard let fresh = await download(safe, surah, timeout: saved == nil ? 12 : 4) else {   // a copy to show: do not keep the widget waiting
            if saved != nil { try? FileManager.default.setAttributes([.modificationDate: Date(timeIntervalSinceNow: day - week)], ofItemAtPath: file.path) }
            return saved
        }
        if let d = try? JSONEncoder().encode(fresh) { try? d.write(to: file, options: .atomic) }
        return fresh
    }

    /// A whole surah from the API, or nil unless every verse arrived.
    private static func download(_ safe: String, _ surah: Int, timeout: TimeInterval) async -> [String]? {
        guard let url = URL(string: "\(GqCar.api)/v1/surah/\(surah)/\(safe)") else { return nil }
        var request = GqCar.request(url); request.timeoutInterval = timeout
        request.cachePolicy = .reloadIgnoringLocalCacheData
        struct Verse: Decodable { let ayah: Int; let verse: String }
        struct Reply: Decodable { let quran: [String: [String: Verse]] }
        guard let (data, r) = try? await URLSession.shared.data(for: request), (r as? HTTPURLResponse)?.statusCode == 200,
              let verses = (try? JSONDecoder().decode(Reply.self, from: data))?.quran[safe] else { return nil }
        let count = CarCatalog.surah(surah).c
        var out = [String](repeating: "", count: count)
        for v in verses.values where v.ayah >= 1 && v.ayah <= count { out[v.ayah - 1] = v.verse.trimmingCharacters(in: .whitespacesAndNewlines) }
        return out.contains("") ? nil : out
    }

    static func verse(_ p: GqPlace) async -> GqVerseText? {
        let a = max(1, p.ayah), edition = GqShared.translation
        guard let arabic = await lines("quran-uthmani", p.surah), a <= arabic.count else { return nil }
        let translation = edition.isEmpty ? nil : await lines(edition, p.surah)
        return GqVerseText(arabic: arabic[a - 1], translation: translation?[a - 1] ?? "")
    }
}
