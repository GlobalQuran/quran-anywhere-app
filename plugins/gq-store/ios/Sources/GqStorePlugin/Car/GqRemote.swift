import Foundation
import Network

/// What a home screen widget's buttons do. The widget's intents run in the app's process (AudioPlaybackIntent) and call this.
/// Whoever holds the sound takes the command: the reader while it is reciting, else the native player (shared with CarPlay),
/// which can start with the app not open. The two never sound together.
@MainActor
public enum GqRemote {
    /// The reader is reciting right now (told by `widgetSync`).
    static var readerPlaying = false
    /// Hands a command to the reader; set by the plugin when the web view is up.
    static var toReader: ((String, Double) -> Void)?

    private static var player: CarPlayer { CarPlayer.shared }

    private static func handled(_ command: String, _ value: Double = 0) -> Bool {
        guard readerPlaying, let send = toReader else { return false }
        send(command, value)
        return true
    }

    public static func toggle() async {
        if handled("pause") { readerPlaying = false; GqShared.playing = false; GqShared.reload(); return }
        if player.owns && player.isPlaying { player.pause(); return }
        guard await online() else { return }
        await player.continuePlace()
        await settle()
    }

    /// Recites from the given verse ("2:255").
    public static func play(from ref: String) async {
        guard let p = GqPlace(ref: ref) else { return }
        guard await online() else { return }
        _ = handled("stop"); readerPlaying = false
        await player.loadReciter()
        player.play(surah: p.surah, ayah: max(1, p.ayah))
        await settle()
    }

    public static func next() async { await step(1) }
    public static func previous() async { await step(-1) }
    private static func step(_ d: Int) async {
        if handled(d > 0 ? "next" : "previous") { return }
        guard await online() else { return }
        if player.owns, player.current != nil { d > 0 ? player.next() : player.previous() }
        else {
            await player.loadReciter()
            let p = player.lastPosition
            if let e = d > 0 ? player.following(p) : player.preceding(p) { player.play(surah: e.surah, ayah: max(1, e.ayah)) }
        }
        await settle()
    }

    public static func toggleRepeat() async {
        if handled("repeat") { return }
        let on = !GqShared.repeatVerse
        GqShared.repeatVerse = on
        GqShared.choose("repeat", on)
        player.repeatVerse = on
        GqShared.reload()
    }

    /// The player streams, so with no connection a widget press says so (the widgets show it for a minute) instead of doing nothing.
    private static func online() async -> Bool {
        final class Once: @unchecked Sendable { var answered = false }   // only touched on the monitor's own queue
        let up: Bool = await withCheckedContinuation { done in
            let monitor = NWPathMonitor()
            let once = Once()
            monitor.pathUpdateHandler = { path in
                guard !once.answered else { return }
                once.answered = true; monitor.cancel(); done.resume(returning: path.status == .satisfied)
            }
            monitor.start(queue: DispatchQueue(label: "gq.path"))
        }
        GqShared.offlineAt = up ? 0 : GqShared.nowMs()
        if !up { GqShared.reload() }
        return up
    }

    /// An intent that starts sound must not return before it is playing, or the system may suspend the app again.
    private static func settle() async {
        for _ in 0..<30 {
            if player.elapsed > 0.05 { break }
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
        GqShared.playing = player.isPlaying
        GqShared.reload()
    }
}
