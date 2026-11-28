import WidgetKit
import SwiftUI
import AppIntents

/// Design A, "Continue": pick up where you left off. One tap to read, one button to listen.
struct GqContinueWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "gq.continue", provider: GqProvider()) { GqContinueView(snap: $0.snap) }
            .configurationDisplayName("Continue")
            .description("Pick up where you left off: read, or listen from your verse.")
            .supportedFamilies([.systemSmall, .systemMedium])
            .contentMarginsDisabled()
    }
}

struct GqContinueView: View {
    @Environment(\.widgetFamily) private var family
    let snap: GqSnapshot

    private var place: GqPlace { snap.current }
    private var caption: String {
        if snap.offline { return GqShared.word("You're offline") }
        return GqShared.word(snap.started ? "Continue" : "Start reading")
    }

    var body: some View {
        GqFrame { look in
            Group { if family == .systemSmall { small(look) } else { medium(look) } }
        }
        .widgetURL(gqOpen(place))
    }

    private func play(_ look: GqLook, _ size: CGFloat) -> some View {
        Group {
            if snap.playing {
                Button(intent: GqToggleIntent()) { GqRound(icon: "pause.fill", size: size, look: look) }
                    .accessibilityLabel(Text(verbatim: GqShared.word("Pause")))
            } else {
                // "Continue" asks the account first, so a place left on another device is picked up here
                Button(intent: GqToggleIntent()) { GqRound(icon: "play.fill", size: size, look: look) }
                    .accessibilityLabel(Text(verbatim: GqShared.word("Play")))
            }
        }
        .buttonStyle(.plain)
    }

    private func small(_ look: GqLook) -> some View {
        ZStack {
            GqRings(surah: place.surah, side: 118, look: look).offset(y: -9)
            VStack(spacing: 0) {
                HStack {
                    Text(verbatim: caption).font(.system(size: 12, weight: .semibold)).foregroundStyle(look.caption).lineLimit(1).minimumScaleFactor(0.7)
                    Spacer(minLength: 0)
                }
                Spacer(minLength: 0)
                HStack(alignment: .bottom, spacing: 8) {
                    VStack(alignment: .leading, spacing: 5) {
                        Text(verbatim: GqWords.ref(place)).font(.system(size: 18, weight: .bold)).foregroundStyle(look.text).lineLimit(1).minimumScaleFactor(0.6)
                        GqBar(value: GqWords.progress(place), look: look)
                    }
                    play(look, 42)
                }
            }
            .padding(14)
        }
    }

    private func medium(_ look: GqLook) -> some View {
        HStack(spacing: 12) {
            GqRings(surah: place.surah, side: 128, look: look)
            VStack(alignment: .leading, spacing: 0) {
                Text(verbatim: caption).font(.system(size: 12, weight: .semibold)).foregroundStyle(look.caption).lineLimit(1)
                Text(verbatim: GqWords.surahName(place.surah)).font(.system(size: 19, weight: .bold)).foregroundStyle(look.text).lineLimit(1).minimumScaleFactor(0.7)
                Text(verbatim: snap.started ? GqWords.verseOf(place) : GqShared.number("1:1")).font(.system(size: 12.5)).foregroundStyle(look.mute).lineLimit(1)
                Spacer(minLength: 4)
                if snap.offline {
                    Text(verbatim: GqShared.word("Saved surahs play in the app")).font(.system(size: 11.5)).foregroundStyle(look.text).lineLimit(2).minimumScaleFactor(0.8)
                    Spacer(minLength: 4)
                    Link(destination: gqOpen(place)) { GqPill(title: GqShared.word("Open the app"), look: look, wide: true) }
                } else {
                    GqBar(value: GqWords.progress(place), look: look)
                    Spacer(minLength: 8)
                    HStack {
                        Link(destination: gqOpen(place, view: "read")) { GqPill(title: GqShared.word("Read"), look: look) }
                        Spacer(minLength: 8)
                        play(look, 44)
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.vertical, 14).padding(.leading, 12).padding(.trailing, 16)
    }
}
