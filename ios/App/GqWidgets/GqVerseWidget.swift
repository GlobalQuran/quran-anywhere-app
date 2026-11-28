import WidgetKit
import SwiftUI
import AppIntents
import UIKit

/// Design C, "The verse": the verse you are on with its translation, on the app's paper with the double gold border.
/// The arrows show other verses without sound; it goes back to your place as soon as that moves. It is not a "verse of the day".
struct GqVerseEntry: TimelineEntry {
    let date: Date
    let shown: GqPlace
    let text: GqVerseText?
    let saved: Bool
    let playing: Bool          // this verse is being recited now
}

struct GqVerseProvider: TimelineProvider {
    private func shown() -> GqPlace {
        let snap = GqSnapshot.now(), place = snap.current
        if let b = GqShared.browse, b.at >= snap.place.at { return b }
        return GqPlace(surah: place.surah, ayah: max(1, place.ayah))
    }
    private func entry() async -> GqVerseEntry {
        let snap = GqSnapshot.now(), v = shown()
        let text = await GqText.verse(v)
        let playing = snap.playing && snap.current.surah == v.surah && max(1, snap.current.ayah) == v.ayah
        return GqVerseEntry(date: Date(), shown: v, text: text, saved: GqShared.isSaved(v.ref), playing: playing)
    }
    func placeholder(in context: Context) -> GqVerseEntry { GqVerseEntry(date: Date(), shown: shown(), text: nil, saved: false, playing: false) }
    func getSnapshot(in context: Context, completion: @escaping (GqVerseEntry) -> Void) { Task { completion(await entry()) } }
    func getTimeline(in context: Context, completion: @escaping (Timeline<GqVerseEntry>) -> Void) {
        Task {
            let e = await entry()
            completion(Timeline(entries: [e], policy: .after(Date().addingTimeInterval(e.text == nil ? 900 : 3600))))
        }
    }
}

struct GqVerseWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "gq.verse", provider: GqVerseProvider()) { GqVerseView(entry: $0) }
            .configurationDisplayName("The verse")
            .description("Your current verse with its translation.")
            .supportedFamilies([.systemMedium, .systemLarge])
            .contentMarginsDisabled()
    }
}

/// Fitting a verse into a widget that cannot scroll. A long verse stops at one of the Quran's own pause marks, never inside a word.
enum GqFit {
    struct Result { var arabic: String; var translation: String; var arabicSize: CGFloat; var translationSize: CGFloat; var cut: Bool }
    private static let pauses: Set<UInt32> = [0x06D6, 0x06D7, 0x06D8, 0x06DA, 0x06DB]   // stop signs (not "do not stop", not the short breathless pause)

    static func translationFont(_ size: CGFloat) -> UIFont {
        let base = UIFont.systemFont(ofSize: size)
        return base.fontDescriptor.withDesign(.serif).map { UIFont(descriptor: $0, size: size) } ?? base
    }
    private static func height(_ s: String, _ font: UIFont, _ width: CGFloat) -> CGFloat {
        guard !s.isEmpty else { return 0 }
        let p = NSMutableParagraphStyle(); p.alignment = .center
        return ceil((s as NSString).boundingRect(with: CGSize(width: width, height: 4000), options: [.usesLineFragmentOrigin, .usesFontLeading],
                                                 attributes: [.font: font, .paragraphStyle: p], context: nil).height)
    }
    /// The longest run of whole words that fits, preferring one that ends at a pause mark.
    private static func prefix(_ text: String, pauseFirst: Bool, fits: (String) -> Bool) -> String {
        let words = text.split(separator: " ").map(String.init)
        var atPause: String?, atWord: String?
        for i in 0..<max(0, words.count - 1) {
            let part = words[0...i].joined(separator: " ")
            if !fits(part) { break }
            let nextIsMark = words[i + 1].unicodeScalars.allSatisfy { (0x06D6...0x06ED).contains($0.value) }
            if !nextIsMark { atWord = part }
            if pauseFirst && words[i].unicodeScalars.contains(where: { pauses.contains($0.value) }) { atPause = part }
        }
        return atPause ?? atWord ?? words.first ?? text
    }

    static func fit(_ v: GqVerseText, width: CGFloat, height room: CGFloat, large: Bool) -> Result {
        let sizes: [(CGFloat, CGFloat)] = large ? [(28, 15.5), (25, 14.5), (22, 13.5), (20, 12.5)] : [(23, 13), (20, 12), (18, 11)]
        let gap: CGFloat = 6
        for (a, t) in sizes {
            if height(v.arabic, GqFonts.arabic(a), width) + gap + height(v.translation, translationFont(t), width) <= room {
                return Result(arabic: v.arabic, translation: v.translation, arabicSize: a, translationSize: t, cut: false)
            }
        }
        let (a, t) = sizes[large ? 2 : 1]
        let note: CGFloat = large ? 22 : 0
        let arFont = GqFonts.arabic(a), trFont = translationFont(t)
        let arRoom = v.translation.isEmpty ? room - note : (room - note) * (large ? 0.62 : 0.66)
        var arabic = v.arabic
        if height(arabic, arFont, width) > arRoom { arabic = prefix(v.arabic, pauseFirst: true) { height($0, arFont, width) <= arRoom } }
        let left = room - note - gap - height(arabic, arFont, width)
        var translation = v.translation
        if !translation.isEmpty, height(translation, trFont, width) > left {
            translation = left < trFont.lineHeight ? "" : prefix(v.translation, pauseFirst: false) { height($0 + "…", trFont, width) <= left } + "…"
        }
        return Result(arabic: arabic, translation: translation, arabicSize: a, translationSize: t, cut: true)
    }
}

struct GqVerseView: View {
    @Environment(\.widgetFamily) private var family
    let entry: GqVerseEntry

    private var large: Bool { family == .systemLarge }
    private var surah: CarSurah { CarCatalog.surah(entry.shown.surah) }
    private func neighbour(_ d: Int) -> GqPlace {
        var s = entry.shown.surah, a = entry.shown.ayah + d
        if a < 1 { if s > 1 { s -= 1; a = CarCatalog.surah(s).c } else { a = 1 } }
        if a > CarCatalog.surah(s).c { if s < 114 { s += 1; a = 1 } else { a = CarCatalog.surah(s).c } }
        return GqPlace(surah: s, ayah: a)
    }

    var body: some View {
        GqFrame(paper: true) { look in
            ZStack {
                RoundedRectangle(cornerRadius: 17, style: .continuous).stroke(look.gold.opacity(0.75), lineWidth: 1).padding(6)
                RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(look.gold.opacity(0.40), lineWidth: 1).padding(9)
                VStack(spacing: large ? 8 : 4) {
                    if large {
                        VStack(spacing: 0) {
                            GqName(surah: entry.shown.surah, size: 24, color: look.name).frame(height: 32)
                            Text(verbatim: GqWords.ref(entry.shown)).font(.system(size: 12, weight: .bold)).foregroundStyle(look.caption)
                        }
                    }
                    GeometryReader { g in words(look, g.size) }
                    controls(look)
                }
                .padding(.horizontal, 17).padding(.vertical, large ? 16 : 13)
            }
        }
        .widgetURL(gqOpen(entry.shown))
    }

    @ViewBuilder private func words(_ look: GqLook, _ size: CGSize) -> some View {
        if let text = entry.text {
            let f = GqFit.fit(text, width: size.width - 4, height: size.height, large: large)
            VStack(spacing: 6) {
                Text(verbatim: f.arabic).font(.custom(GqFonts.quran, fixedSize: f.arabicSize)).foregroundStyle(look.text)
                    .multilineTextAlignment(.center).environment(\.layoutDirection, .rightToLeft)
                if !f.translation.isEmpty {
                    Text(verbatim: f.translation).font(Font(GqFit.translationFont(f.translationSize) as CTFont)).foregroundStyle(look.mute)
                        .multilineTextAlignment(.center).environment(\.layoutDirection, GqShared.translationRTL ? .rightToLeft : .leftToRight)
                }
                if f.cut && large {
                    Text(verbatim: "… " + GqShared.word("Continues in the app")).font(.system(size: 11.5)).foregroundStyle(look.caption).lineLimit(1)
                }
            }
            .frame(width: size.width, height: size.height)
        } else {
            VStack(spacing: 4) {
                GqName(surah: entry.shown.surah, size: 30, color: look.name).frame(height: 42)
                Text(verbatim: GqShared.word("Open the app")).font(.system(size: 12)).foregroundStyle(look.mute)
            }
            .frame(width: size.width, height: size.height)
        }
    }

    private func arrow(_ icon: String, _ label: String, _ to: GqPlace, _ look: GqLook) -> some View {
        Button(intent: GqBrowseIntent(verse: to.ref)) {
            ZStack {
                Circle().fill(look.soft)
                Image(systemName: icon).font(.system(size: 14, weight: .bold)).foregroundStyle(look.softText)
            }
            .frame(width: large ? 42 : 34, height: large ? 42 : 34)
        }
        .buttonStyle(.plain).accessibilityLabel(Text(verbatim: GqShared.word(label)))
    }

    private func play(_ look: GqLook) -> some View {
        Group {
            if entry.playing {
                Button(intent: GqToggleIntent()) { GqRound(icon: "pause.fill", size: large ? 48 : 36, look: look) }
                    .accessibilityLabel(Text(verbatim: GqShared.word("Pause")))
            } else {
                Button(intent: GqPlayIntent(verse: entry.shown.ref)) { GqRound(icon: "play.fill", size: large ? 48 : 36, look: look) }
                    .accessibilityLabel(Text(verbatim: GqShared.word("Play")))
            }
        }
        .buttonStyle(.plain)
    }

    private func controls(_ look: GqLook) -> some View {
        HStack(spacing: large ? 18 : 9) {
            if !large {
                Text(verbatim: "\(GqWords.surahName(entry.shown.surah)) · \(GqWords.ref(entry.shown))")
                    .font(.system(size: 12, weight: .bold)).foregroundStyle(look.caption).lineLimit(1).minimumScaleFactor(0.7)
                Spacer(minLength: 4)
            }
            arrow("chevron.backward", "Previous verse", neighbour(-1), look)
            play(look)
            arrow("chevron.forward", "Next verse", neighbour(1), look)
            if large {
                Button(intent: GqSaveIntent(verse: entry.shown.ref)) {
                    ZStack {
                        Circle().fill(look.soft)
                        Image(systemName: entry.saved ? "star.fill" : "star").font(.system(size: 17, weight: .semibold)).foregroundStyle(look.softText)
                    }
                    .frame(width: 42, height: 42)
                }
                .buttonStyle(.plain).accessibilityLabel(Text(verbatim: GqShared.word(entry.saved ? "Saved" : "Save")))
            }
        }
    }
}
