import Foundation
#if canImport(WidgetKit)
import WidgetKit
#endif

/// A place in the Quran: surah, verse (0 = the Bismillah read before a surah) and when the person set it (ms since 1970).
public struct GqPlace: Equatable {
    public var surah: Int
    public var ayah: Int
    public var at: Double
    public init(surah: Int, ayah: Int, at: Double = 0) { self.surah = surah; self.ayah = ayah; self.at = at }
    public init?(ref: String, at: Double = 0) {
        let p = ref.split(separator: ":").compactMap { Int($0) }
        guard p.count == 2, (1...114).contains(p[0]), p[1] >= 0, p[1] <= 286 else { return nil }
        self.init(surah: p[0], ayah: p[1], at: at)
    }
    public var ref: String { "\(surah):\(max(1, ayah))" }
}

/// How far one surah is done, as the widgets and the car's small pictures show it (rules: gq-app-rules/progress).
struct GqRing: Equatable {
    let done, total, round: Int
    init(_ surah: Int, _ p: GQProgress) { total = GQProgress.verses[max(1, min(114, surah)) - 1]; done = min(total, p.done(surah)); round = p.round(surah) }
    var full: Bool { done >= total }
    /// Not started looks as it did before there were rings.
    var shown: Bool { done > 0 || round > 1 }
    var part: Double { Double(done) / Double(total) }
    /// 1% from the first verse on, and never 100% before the last one.
    var percent: Int { done == 0 ? 0 : full ? 100 : min(99, max(1, Int((part * 100).rounded()))) }
}

/// What the app, the car screen and the home screen widgets share (an App Group, so the widget's own process sees it).
/// This one file is compiled into the app (through this plugin) and into the widget extension. No Capacitor here.
/// The reader writes it through `native.js`; the native player writes the place while it plays.
public enum GqShared {
    public static let appGroup = "group.com.globalquran.app"
    public static var defaults: UserDefaults { UserDefaults(suiteName: appGroup) ?? .standard }

    private static func text(_ key: String) -> String { defaults.string(forKey: "gqw." + key) ?? "" }
    private static func put(_ key: String, _ value: Any?) { defaults.set(value, forKey: "gqw." + key) }

    // MARK: the place
    /// Where the person left off (reading or listening), on this device. Nil until something has been read or played.
    public static var place: GqPlace? {
        get { GqPlace(ref: text("pos"), at: defaults.double(forKey: "gqw.posAt")) }
        set { if let p = newValue { put("pos", p.ref); put("posAt", p.at) } else { put("pos", nil); put("posAt", nil) } }
    }
    public static func nowMs() -> Double { (Date().timeIntervalSince1970 * 1000).rounded() }

    // MARK: the player, as the widgets show it
    public static var playing: Bool { get { defaults.bool(forKey: "gqw.playing") } set { put("playing", newValue) } }
    /// The verse being recited (ayah 0 = Bismillah); nil when nothing is on.
    public static var recited: GqPlace? {
        get { GqPlace(ref: text("recited")) }
        set { put("recited", newValue.map { "\($0.surah):\($0.ayah)" }) }
    }
    public static var reciter: String { get { text("reciter") } set { put("reciter", newValue) } }
    public static var reciterName: String { get { text("reciterName") } set { put("reciterName", newValue) } }
    public static var speed: Double { get { let v = defaults.double(forKey: "gqw.speed"); return v > 0 ? v : 1 } set { put("speed", newValue) } }
    public static var repeatVerse: Bool { get { defaults.bool(forKey: "gqw.repeat") } set { put("repeat", newValue) } }
    /// No Quran reciter: translation only (the reader's reciter is ""; `reciter` keeps the last one chosen).
    public static var quranOff: Bool { get { defaults.bool(forKey: "gqw.quranOff") } set { put("quranOff", newValue) } }
    /// The translation voice as the reader keeps it (gq2.rtr): "auto" (the usual voice of the translation's language), "" (none) or a voice id.
    /// Nil until the reader has said; the car then starts with the phone's language, else English.
    public static var trVoice: String? { get { defaults.string(forKey: "gqw.rtr") } set { put("rtr", newValue) } }

    /// Speed or repeat picked on a widget or in the car, waiting for the reader to take it (else its next sync would put its own back).
    public static func choose(_ key: String, _ value: Any) {
        var c = defaults.dictionary(forKey: "gqw.chosen") ?? [:]; c[key] = value; put("chosen", c)
    }
    public static func takeChosen() -> [String: Any] {
        let c = defaults.dictionary(forKey: "gqw.chosen") ?? [:]
        if !c.isEmpty { defaults.removeObject(forKey: "gqw.chosen") }
        return c
    }

    /// When a widget's Play found no connection (0 = it did not).
    public static var offlineAt: Double { get { defaults.double(forKey: "gqw.offlineAt") } set { put("offlineAt", newValue) } }

    // MARK: language
    /// Words in the reader's language, keyed by the English text (as in the reader). Missing words show in English.
    public static var words: [String: String] { get { defaults.dictionary(forKey: "gqw.words") as? [String: String] ?? [:] } set { put("words", newValue) } }
    public static func word(_ english: String) -> String { let w = words[english] ?? ""; return w.isEmpty ? english : w }
    public static var rtl: Bool { get { defaults.bool(forKey: "gqw.rtl") } set { put("rtl", newValue) } }
    public static var arabicNames: Bool { get { defaults.bool(forKey: "gqw.arabicNames") } set { put("arabicNames", newValue) } }
    /// The code point of the reader's digit zero (0 = 0123...).
    public static var digitZero: Int { get { defaults.integer(forKey: "gqw.zero") } set { put("zero", newValue) } }
    public static func number(_ s: String) -> String {
        let zero = digitZero
        guard zero > 48 else { return s }
        return String(String.UnicodeScalarView(s.unicodeScalars.map { c in
            (48...57).contains(Int(c.value)) ? (Unicode.Scalar(zero + Int(c.value) - 48) ?? c) : c }))
    }
    public static func number(_ n: Int) -> String { number(String(n)) }

    /// The translation shown under a verse; "" = Arabic only (Arabic readers). Before the app has said anything: Sahih International.
    /// The reader has said which translation it shows (else `translation` is only the default).
    public static var translationSet: Bool { defaults.string(forKey: "gqw.tr") != nil }
    public static var translation: String { get { defaults.string(forKey: "gqw.tr") ?? "en.sahih" } set { put("tr", newValue) } }
    public static var translationRTL: Bool { get { defaults.bool(forKey: "gqw.trRtl") } set { put("trRtl", newValue) } }

    // MARK: saved verses
    /// The reader's saved verses, so the verse widget can show its star.
    public static var saved: [String] { get { defaults.stringArray(forKey: "gqw.bm") ?? [] } set { put("bm", newValue) } }
    /// Saved or unsaved from a widget and not yet taken over by the reader: verse -> saved.
    public static var pendingSaves: [String: Bool] { get { defaults.dictionary(forKey: "gqw.bmPending") as? [String: Bool] ?? [:] } set { put("bmPending", newValue) } }
    public static func isSaved(_ ref: String) -> Bool { pendingSaves[ref] ?? saved.contains(ref) }
    public static func toggleSaved(_ ref: String) { var p = pendingSaves; p[ref] = !isSaved(ref); pendingSaves = p }

    // MARK: progress through the surahs (the rings; written by ProgressStore in the app, only read by the widgets)
    static var progressData: Data? { get { defaults.data(forKey: "gqw.progress") } set { put("progress", newValue) } }
    /// The person allowed statistics (the reader's last answer; no until it has said).
    static var progressStats: Bool { get { defaults.bool(forKey: "gqw.progressStats") } set { put("progressStats", newValue) } }
    /// Where the last verse was heard: "widget" or "carplay".
    static var progressApp: String { get { let a = text("progressApp"); return a.isEmpty ? "widget" : a } set { put("progressApp", newValue) } }

    // MARK: the verse widget's arrows
    /// A verse the person moved to with the widget's arrows (without sound). It gives way as soon as the place changes.
    public static var browse: GqPlace? {
        get { GqPlace(ref: text("browse"), at: defaults.double(forKey: "gqw.browseAt")) }
        set { put("browse", newValue?.ref); put("browseAt", newValue?.at) }
    }

    public static func reload() {
        #if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }
}
