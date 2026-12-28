import SwiftUI
import WidgetKit
import UIKit
import CoreText

/// The widgets' look (approved designs A, B, C): the brand teal of the Listen view with gold, whatever the phone's light or dark setting.
struct GqLook {
    let text = Color(hex: 0xEFE9D6)
    let mute = Color(hex: 0xB9C6C4)
    let caption = Color(hex: 0xD9BD62)
    let name = Color(hex: 0xF6E4A6)
    let gold = Color(hex: 0xDFC366)
    let onGold = Color(hex: 0x15242B)
    let soft = Color.white.opacity(0.10)
    let softEdge = Color(hex: 0xDFC366).opacity(0.5)
    let softText = Color(hex: 0xF6E4A6)
    let track = Color.white.opacity(0.16)
    let badge = Color(hex: 0xE5ECEA), onBadge = Color(hex: 0x1F2A2B)

    var teal: some View {
        RadialGradient(colors: [Color(hex: 0x2F4A50), Color(hex: 0x15242B)], center: UnitPoint(x: 0.4, y: 0.4), startRadius: 0, endRadius: 260)
    }
}

extension Color {
    init(hex: UInt32) { self.init(.sRGB, red: Double((hex >> 16) & 255) / 255, green: Double((hex >> 8) & 255) / 255, blue: Double(hex & 255) / 255, opacity: 1) }
}

/// The two fonts the widgets carry: the calligraphic surah names and Amiri Quran (both are the reader's own files).
/// They are declared in Info.plist (UIAppFonts) and always asked for by name. Never register them from a file address here: iOS stores a
/// widget's drawing with the font in it, and the address breaks when the app moves to a new folder (seen after reinstalls: blank widget).
enum GqFonts {
    static let names = "sura_names", quran = "AmiriQuran-Regular"
    static var hasNames: Bool { UIFont(name: names, size: 12) != nil }
    /// For measuring text; draw with `Font.custom(GqFonts.quran, fixedSize:)`.
    static func arabic(_ size: CGFloat) -> UIFont { UIFont(name: quran, size: size) ?? UIFont.systemFont(ofSize: size) }
}

/// The calligraphic surah name (the SurahNames ligature "002"); the digits are never turned into the reader's digits.
struct GqName: View {
    let surah: Int
    let size: CGFloat
    let color: Color
    var body: some View {
        if GqFonts.hasNames {
            Text(verbatim: CarCatalog.ligature(surah)).font(.custom(GqFonts.names, fixedSize: size)).foregroundStyle(color).lineLimit(1).minimumScaleFactor(0.5)
                .environment(\.layoutDirection, .leftToRight).widgetAccentable()
                .accessibilityLabel(Text(verbatim: CarCatalog.surah(surah).en))
        } else {
            Text(verbatim: CarCatalog.surah(surah).en).font(.system(size: size * 0.5, weight: .semibold)).foregroundStyle(color)
        }
    }
}

/// The name on rings of light, as in the Listen view and the car.
struct GqRings: View {
    let surah: Int
    let side: CGFloat
    let look: GqLook
    var body: some View {
        ZStack {
            ForEach(Array([(1.0, 0.10), (0.81, 0.18), (0.62, 0.28)].enumerated()), id: \.offset) { _, r in
                Circle().stroke(look.gold.opacity(r.1), lineWidth: 1).frame(width: side * r.0, height: side * r.0)
            }
            GqName(surah: surah, size: side * 0.27, color: look.name).frame(width: side * 0.86)
        }
        .frame(width: side, height: side)
    }
}

/// The name inside the person's progress through the surah (drawing W1): an arc clockwise from the top, a gold disc with a dark name when it is
/// finished, and ×2 from the second time round.
struct GqProgressRing: View {
    @Environment(\.widgetRenderingMode) private var mode
    let surah: Int
    let ring: GqRing
    let side: CGFloat
    let look: GqLook
    var corner: Alignment = .bottomTrailing   // of the ×2: at the top where the play button is close by
    var body: some View {
        let line = side * 0.055, colour = mode == .fullColor   // in the tinted and clear looks a gold disc would swallow the name: it turns faint
        ZStack {
            Circle().inset(by: line / 2).stroke(ring.full ? look.gold : Color.white.opacity(0.18), lineWidth: line).widgetAccentable(ring.full)
            if ring.full {
                Circle().inset(by: line * 1.55).fill(colour ? look.gold : Color.white.opacity(0.18))
            } else if ring.done > 0 {
                Circle().inset(by: line / 2).trim(from: 0, to: ring.part).stroke(look.gold, style: StrokeStyle(lineWidth: line, lineCap: .round))
                    .rotationEffect(.degrees(-90)).widgetAccentable()
            }
            GqName(surah: surah, size: side * 0.35, color: ring.full && colour ? look.onGold : look.name).frame(width: side * 0.72)
        }
        .frame(width: side, height: side)
        .environment(\.layoutDirection, .leftToRight)   // clockwise from the top in every language (a shape is mirrored in right-to-left ones)
        .overlay(alignment: corner) {
            if ring.round > 1 {
                Text(verbatim: "×" + GqShared.number(ring.round)).font(.system(size: 11, weight: .bold)).foregroundStyle(look.onBadge)
                    .padding(.horizontal, 5).frame(minWidth: 20, minHeight: 19).background(Capsule().fill(look.badge)).environment(\.layoutDirection, .leftToRight)
            }
        }
    }
}

/// How far into the surah (shows only; widgets cannot be dragged).
struct GqBar: View {
    let value: Double
    let look: GqLook
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(look.track)
                Capsule().fill(look.gold).frame(width: max(4, g.size.width * min(1, max(0, value)))).widgetAccentable()
            }
        }
        .frame(height: 3.5)
    }
}

/// The round gold button (play / pause). In the phone's tinted and clear looks all colour is removed, so the disc turns faint to keep the sign visible.
struct GqRound: View {
    @Environment(\.widgetRenderingMode) private var mode
    let icon: String
    let size: CGFloat
    let look: GqLook
    var body: some View {
        ZStack {
            Circle().fill(mode == .fullColor ? look.gold : Color.white.opacity(0.28))
            Image(systemName: icon).font(.system(size: size * 0.38, weight: .bold)).foregroundStyle(mode == .fullColor ? look.onGold : .white)
        }
        .frame(width: size, height: size)
        .environment(\.layoutDirection, .leftToRight)
    }
}

/// A word button in a soft capsule (Read, Open the app).
struct GqPill: View {
    let title: String
    let look: GqLook
    var wide = false
    var body: some View {
        Text(verbatim: title).font(.system(size: 13.5, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.7)
            .foregroundStyle(look.softText).padding(.horizontal, 14).frame(maxWidth: wide ? .infinity : 96).frame(height: 36)
            .background(Capsule().fill(look.soft)).overlay(Capsule().stroke(look.softEdge, lineWidth: 1))
    }
}

/// Where a tap opens the app: at a verse, optionally in the reading view or with the voices list.
func gqOpen(_ p: GqPlace, view: String? = nil, voices: Bool = false) -> URL {
    var s = "com.globalquran.app://open?ref=\(p.ref)"
    if let view { s += "&view=\(view)" }
    if voices { s += "&voices=1" }
    return URL(string: s)!
}
