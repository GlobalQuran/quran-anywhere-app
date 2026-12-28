import WidgetKit
import SwiftUI

/// Everything a widget draws, read from what the app shares (GqShared) at the moment of drawing.
struct GqSnapshot {
    var place: GqPlace
    var started: Bool          // false: nothing read or heard on this device yet
    var playing: Bool
    var recited: GqPlace?      // ayah 0 = Bismillah
    var repeatOn: Bool
    var reciterName: String
    var offline: Bool
    var ring: GqRing           // how far the surah shown is done

    static func now(at date: Date = Date()) -> GqSnapshot {
        let place = GqShared.place
        let offlineAt = GqShared.offlineAt
        let playing = GqShared.playing, recited = GqShared.recited, at = place ?? GqPlace(surah: 1, ayah: 1)
        return GqSnapshot(place: at, started: place != nil, playing: playing, recited: recited,
                          repeatOn: GqShared.repeatVerse, reciterName: GqShared.reciterName,
                          offline: offlineAt > 0 && date.timeIntervalSince1970 * 1000 - offlineAt < 60_000,
                          ring: GqRing((playing ? recited ?? at : at).surah, GQProgress(json: GqShared.progressData)))
    }

    /// The verse the player shows: what is being recited, else the place.
    var current: GqPlace { playing ? (recited ?? place) : place }
}

enum GqWords {
    static func surahName(_ n: Int) -> String {
        let s = CarCatalog.surah(n)
        guard GqShared.arabicNames else { return s.en }
        let plain = String(String.UnicodeScalarView(s.ar.unicodeScalars.filter { v in
            !((0x064B...0x065F).contains(v.value) || v.value == 0x0670 || (0x06D6...0x06ED).contains(v.value)) }))
        return plain.replacingOccurrences(of: "سورة ", with: "").replacingOccurrences(of: "ٱ", with: "ا")
    }
    static func ref(_ p: GqPlace) -> String { p.ayah == 0 ? GqShared.word("Bismillah") : GqShared.number("\(p.surah):\(p.ayah)") }
    static func verseOf(_ p: GqPlace) -> String {
        if p.ayah == 0 { return GqShared.word("Bismillah") }
        let c = CarCatalog.surah(p.surah).c
        return GqShared.word("Ayah {n} of {total}").replacingOccurrences(of: "{n}", with: GqShared.number(p.ayah)).replacingOccurrences(of: "{total}", with: GqShared.number(c))
    }
    static func percent(_ r: GqRing) -> String { GqShared.number("\(r.percent)%") }
    /// "42% · 165 left", or "Finished · 7 verses". The reader sends each surah length with its plural ("7 verses").
    static func status(_ r: GqRing) -> String {
        if r.full { return GqShared.word("Finished") + " · " + GqShared.number(GqShared.word("\(r.total) verses")) }
        return GqShared.word("{p} · {n} left").replacingOccurrences(of: "{p}", with: percent(r)).replacingOccurrences(of: "{n}", with: GqShared.number(r.total - r.done))
    }
    static func progress(_ p: GqPlace) -> Double { Double(p.ayah) / Double(max(1, CarCatalog.surah(p.surah).c)) }
}

struct GqEntry: TimelineEntry {
    let date: Date
    let snap: GqSnapshot
}

/// The app and the native player ask for a redraw whenever something changes; the hourly refresh is only a safety net.
struct GqProvider: TimelineProvider {
    func placeholder(in context: Context) -> GqEntry { GqEntry(date: Date(), snap: .now()) }
    func getSnapshot(in context: Context, completion: @escaping (GqEntry) -> Void) { completion(GqEntry(date: Date(), snap: .now())) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<GqEntry>) -> Void) {
        let now = Date()
        var entries = [GqEntry(date: now, snap: .now(at: now))]
        if entries[0].snap.offline { let later = now.addingTimeInterval(61); entries.append(GqEntry(date: later, snap: .now(at: later))) }
        completion(Timeline(entries: entries, policy: .after(now.addingTimeInterval(3600))))
    }
}

/// The frame shared by every widget: the reader's writing direction and the teal look, dark even on a phone set to light.
struct GqFrame<Content: View>: View {
    @ViewBuilder let content: (GqLook) -> Content
    var body: some View {
        let look = GqLook()
        content(look)
            .environment(\.layoutDirection, GqShared.rtl ? .rightToLeft : .leftToRight)
            .environment(\.colorScheme, .dark)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .containerBackground(for: .widget) { look.teal }
    }
}
