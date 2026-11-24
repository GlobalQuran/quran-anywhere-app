import Foundation

/// The reciter list from the API (cached in the Caches folder, so the car still has it on a bad connection).
actor CarData {
    static let shared = CarData()
    private var cached: [CarReciter]?
    private let session = URLSession(configuration: .default)

    private var cacheFile: URL {
        let d = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("GlobalQuranCar", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d.appendingPathComponent("list-recitor.json")
    }

    /// Arabic reciters, best mp3 file first (never assume a bitrate: the list says which files exist).
    func reciters() async -> [CarReciter] {
        if let c = cached { return c }
        var data: Data?
        if let url = URL(string: "\(GqCar.api)/v2/list/recitor?app=\(GqCar.listApp)"), let (d, r) = try? await session.data(for: GqCar.request(url)),
           (r as? HTTPURLResponse)?.statusCode == 200 { data = d; try? d.write(to: cacheFile) }
        if data == nil { data = try? Data(contentsOf: cacheFile) }
        guard let data, let list = Self.parse(data), !list.isEmpty else { return [CarReciter(id: GqCar.defaultReciter, name: "Mishary Alafasy", kbs: "128")] }
        cached = list
        return list
    }

    func reciter(_ id: String) async -> CarReciter {
        let all = await reciters()
        return all.first(where: { $0.id == id }) ?? all.first(where: { $0.id == GqCar.defaultReciter }) ?? all[0]
    }

    private static func parse(_ data: Data) -> [CarReciter]? {
        struct M: Decodable { let status: String? }
        struct E: Decodable { let language_code: String?; let name: String?; let english_name: String?; let media: [String: M]? }
        struct R: Decodable { let list: [String: E] }
        guard let r = try? JSONDecoder().decode(R.self, from: data) else { return nil }
        let rank = ["mp3-128", "mp3-192", "mp3-64", "mp3-48", "mp3-40", "mp3-32"], bad = ["inactive", "disabled"]
        let out: [CarReciter] = r.list.compactMap { id, v in
            guard v.language_code == "ar" else { return nil }
            guard let k = rank.first(where: { key in v.media?[key] != nil && !bad.contains(v.media?[key]?.status ?? "") }) else { return nil }
            return CarReciter(id: id, name: v.english_name ?? v.name ?? id, kbs: String(k.dropFirst(4)))
        }
        return out.sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }
}
