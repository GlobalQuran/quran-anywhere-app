import WidgetKit
import SwiftUI
import AppIntents

/// Design B, "Player": listen without opening the app, with the car player's controls.
struct GqPlayerWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "gq.player", provider: GqProvider()) { GqPlayerView(snap: $0.snap) }
            .configurationDisplayName("Player")
            .description("Play, pause and move through verses from the home screen.")
            .supportedFamilies([.systemSmall, .systemMedium])
            .contentMarginsDisabled()
    }
}

struct GqPlayerView: View {
    @Environment(\.widgetFamily) private var family
    let snap: GqSnapshot

    private var place: GqPlace { snap.current }
    private var title: String { "\(GqWords.surahName(place.surah)) · \(GqWords.ref(place))" }
    private var under: String {
        if snap.offline { return GqShared.word("You're offline") }
        return snap.reciterName.isEmpty ? GqWords.verseOf(place) : snap.reciterName
    }

    var body: some View {
        GqFrame { look in
            Group { if family == .systemSmall { small(look) } else { medium(look) } }
        }
        .widgetURL(gqOpen(place))
    }

    private func step(_ icon: String, _ label: String, _ look: GqLook, _ intent: some AppIntent) -> some View {
        Button(intent: intent) {
            Image(systemName: icon).font(.system(size: 16, weight: .semibold)).foregroundStyle(look.text).frame(width: 36, height: 40).contentShape(Rectangle())
        }
        .buttonStyle(.plain).accessibilityLabel(Text(verbatim: label))
    }

    private func controls(_ look: GqLook, repeats: Bool) -> some View {
        HStack(spacing: repeats ? 10 : 6) {
            step("backward.end.fill", GqShared.word("Previous verse"), look, GqPreviousIntent())
            Button(intent: GqToggleIntent()) { GqRound(icon: snap.playing ? "pause.fill" : "play.fill", size: 46, look: look) }
                .buttonStyle(.plain).accessibilityLabel(Text(verbatim: GqShared.word(snap.playing ? "Pause" : "Play")))
            step("forward.end.fill", GqShared.word("Next verse"), look, GqNextIntent())
            if repeats {
                Spacer(minLength: 0)
                Button(intent: GqRepeatIntent()) {
                    ZStack {
                        Circle().fill(snap.repeatOn ? look.gold : look.soft)
                        Image(systemName: "repeat").font(.system(size: 15, weight: .semibold)).foregroundStyle(snap.repeatOn ? look.onGold : look.softText)
                    }
                    .frame(width: 38, height: 38)
                }
                .buttonStyle(.plain).accessibilityLabel(Text(verbatim: GqShared.word("Repeat")))
            }
        }
        .environment(\.layoutDirection, .leftToRight)   // transport buttons keep their order in every language
    }

    private func small(_ look: GqLook) -> some View {
        VStack(spacing: 4) {
            GqName(surah: place.surah, size: 30, color: look.name).frame(height: 48)
            Text(verbatim: snap.offline ? GqShared.word("You're offline") : GqWords.ref(place))
                .font(.system(size: 14, weight: .bold)).foregroundStyle(look.text).lineLimit(1).minimumScaleFactor(0.6)
            Spacer(minLength: 0)
            controls(look, repeats: false)
        }
        .padding(.horizontal, 12).padding(.vertical, 14)
    }

    private func medium(_ look: GqLook) -> some View {
        HStack(spacing: 10) {
            GqRings(surah: place.surah, side: 120, look: look)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: title).font(.system(size: 16.5, weight: .bold)).foregroundStyle(look.text).lineLimit(1).minimumScaleFactor(0.7)
                Text(verbatim: under).font(.system(size: 12.5)).foregroundStyle(look.mute).lineLimit(1)
                Spacer(minLength: 6)
                GqBar(value: GqWords.progress(place), look: look)
                Spacer(minLength: 8)
                controls(look, repeats: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.vertical, 14).padding(.leading, 12).padding(.trailing, 14)
    }
}
