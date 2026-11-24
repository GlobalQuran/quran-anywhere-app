import AVFoundation
import MediaPlayer
import UIKit

/// Plays the Arabic recitation verse by verse for CarPlay (and the lock screen): a queue of the verses' mp3 files, three ahead, so a verse never waits.
/// It runs on its own, apart from the reader's web view: starting it tells the reader (`onPlay`) so the two never play together.
/// Like the reader: a surah other than 1 and 9 starts with the Bismillah, playback rolls over into the next surah, stops after 114.
@MainActor
final class CarPlayer: NSObject {
    static let shared = CarPlayer()

    /// ayah 0 = the Bismillah that is read before a surah (the file of verse 1 of Al-Fatiha).
    struct Entry: Equatable { var surah: Int; var ayah: Int }

    private(set) var current: Entry?
    private(set) var reciter = CarReciter(id: GqCar.defaultReciter, name: "Mishary Alafasy", kbs: "128")
    var repeatVerse = false { didSet { if oldValue != repeatVerse { rebuildAhead(); changed() } } }
    private(set) var rate: Float = 1
    var onChange: (() -> Void)?
    var onPlay: (() -> Void)?

    private let player = AVQueuePlayer()
    private var meta: [ObjectIdentifier: Entry] = [:]
    private var lastQueued: Entry?
    private var observers: [NSKeyValueObservation] = []
    private let defaults = UserDefaults.standard
    private var configured = false
    private var wasPlayingBeforeInterruption = false

    var isPlaying: Bool { player.timeControlStatus != .paused }
    var elapsed: Double { let s = player.currentTime().seconds; return s.isFinite ? max(0, s) : 0 }
    var duration: Double { let s = player.currentItem?.duration.seconds ?? 0; return s.isFinite ? s : 0 }

    // MARK: where we are (saved, and handed over by the reader)
    var lastPosition: Entry {
        if let p = defaults.string(forKey: "gq.car.pos") {
            let a = p.split(separator: ":").compactMap { Int($0) }
            if a.count == 2, (1...114).contains(a[0]), a[1] >= 1 { return Entry(surah: a[0], ayah: min(a[1], CarCatalog.surah(a[0]).c)) }
        }
        return Entry(surah: 1, ayah: 1)
    }
    var hasPlayed: Bool { defaults.string(forKey: "gq.car.pos") != nil }
    func rememberPosition(_ e: Entry) { guard e.ayah >= 1 else { return }; defaults.set("\(e.surah):\(e.ayah)", forKey: "gq.car.pos") }

    /// The reader says where the person last was (and with which reciter); "Continue" in the car picks it up.
    func adopt(surah: Int, ayah: Int, reciterId: String?) {
        guard (1...114).contains(surah), ayah >= 1 else { return }
        if !isPlaying { rememberPosition(Entry(surah: surah, ayah: min(ayah, CarCatalog.surah(surah).c))) }
        if let id = reciterId, !id.isEmpty, id != reciter.id { defaults.set(id, forKey: "gq.car.reciter"); Task { await loadReciter() } }
    }

    func loadReciter() async {
        let id = defaults.string(forKey: "gq.car.reciter") ?? GqCar.defaultReciter
        let r = await CarData.shared.reciter(id)
        if r != reciter { reciter = r; if current != nil { restart(at: current!, play: isPlaying) } else { changed() } }
        else { changed() }
    }

    func setReciter(_ r: CarReciter) {
        defaults.set(r.id, forKey: "gq.car.reciter")
        guard r != reciter else { return }
        reciter = r
        if let c = current { restart(at: c, play: isPlaying) } else { changed() }
    }

    func setRate(_ r: Float) { rate = r; if isPlaying { player.rate = r }; updateNowPlaying(); changed() }

    // MARK: entries
    private func globalAyah(_ e: Entry) -> Int { e.ayah == 0 ? 1 : CarCatalog.surah(e.surah).g + e.ayah - 1 }
    private func url(_ e: Entry) -> URL {
        URL(string: "\(GqCar.audio)/\(reciter.id)/mp3/\(reciter.kbs)kbs/\(globalAyah(e)).mp3")!
    }
    private func firstEntry(of surah: Int) -> Entry { (surah == 1 || surah == 9) ? Entry(surah: surah, ayah: 1) : Entry(surah: surah, ayah: 0) }
    func following(_ e: Entry) -> Entry? {
        if e.ayah == 0 { return Entry(surah: e.surah, ayah: 1) }
        if e.ayah < CarCatalog.surah(e.surah).c { return Entry(surah: e.surah, ayah: e.ayah + 1) }
        return e.surah < 114 ? firstEntry(of: e.surah + 1) : nil
    }
    func preceding(_ e: Entry) -> Entry? {
        if e.ayah > 1 { return Entry(surah: e.surah, ayah: e.ayah - 1) }
        if e.surah > 1 { let p = e.surah - 1; return Entry(surah: p, ayah: CarCatalog.surah(p).c) }
        return nil
    }
    private func item(_ e: Entry) -> AVPlayerItem {
        let it = AVPlayerItem(url: url(e))
        it.audioTimePitchAlgorithm = .spectral
        meta[ObjectIdentifier(it)] = e
        return it
    }
    private func topUp() {
        guard player.items().count > 0, var last = lastQueued else { return }
        while player.items().count < 4 {
            guard let nx = repeatVerse ? last : following(last) else { break }
            player.insert(item(nx), after: player.items().last)
            last = nx
        }
        lastQueued = last
    }
    private func rebuildAhead() {
        guard let cur = player.currentItem else { return }
        for it in player.items() where it !== cur { player.remove(it); meta[ObjectIdentifier(it)] = nil }
        lastQueued = meta[ObjectIdentifier(cur)] ?? current
        topUp()
    }

    // MARK: commands
    func play(surah: Int, ayah: Int = 1) {
        guard (1...114).contains(surah) else { return }
        let a = max(1, min(ayah, CarCatalog.surah(surah).c))
        restart(at: a == 1 ? firstEntry(of: surah) : Entry(surah: surah, ayah: a), play: true)
    }

    private func restart(at e: Entry, play: Bool) {
        configure()
        player.pause()
        player.removeAllItems(); meta.removeAll()
        let it = item(e)
        player.insert(it, after: nil)
        lastQueued = e; current = e
        topUp()
        if e.ayah >= 1 { rememberPosition(e) }
        if play { activateSession(); player.rate = rate; onPlay?() }
        updateNowPlaying(); changed()
    }

    func resume() {
        configure()
        if player.currentItem == nil { let p = lastPosition; play(surah: p.surah, ayah: p.ayah); return }
        activateSession(); player.rate = rate; onPlay?(); updateNowPlaying(); changed()
    }
    func pause() { player.pause(); updateNowPlaying(); changed() }
    func toggle() { isPlaying ? pause() : resume() }
    func next() { if let c = current, let n = following(c) { restart(at: n, play: true) } }
    func previous() {
        guard let c = current else { return }
        if elapsed > 3 { player.seek(to: .zero); updateNowPlaying(); return }
        if let p = c.ayah == 0 ? preceding(Entry(surah: c.surah, ayah: 1)) : preceding(c) { restart(at: p, play: true) } else { player.seek(to: .zero) }
    }
    func nextSurah() { if let c = current, c.surah < 114 { restart(at: firstEntry(of: c.surah + 1), play: true) } }
    func jump(to e: Entry) { restart(at: e, play: true) }

    /// The verses that come next, for the "Up Next" list.
    func upcoming(_ count: Int = 12) -> [Entry] {
        var out: [Entry] = []; var c = current
        while out.count < count, let cc = c, let n = following(cc) { out.append(n); c = n }
        return out
    }

    // MARK: system integration
    private func configure() {
        guard !configured else { return }
        configured = true
        observers.append(player.observe(\.currentItem, options: [.new]) { [weak self] _, _ in Task { @MainActor in self?.itemChanged() } })
        observers.append(player.observe(\.timeControlStatus, options: [.new]) { [weak self] _, _ in Task { @MainActor in self?.updateNowPlaying(); self?.changed() } })
        player.actionAtItemEnd = .advance
        player.automaticallyWaitsToMinimizeStalling = true
        player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 1, preferredTimescale: 1), queue: .main) { [weak self] _ in
            Task { @MainActor in self?.updateNowPlaying() }
        }
        NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            let type = (n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt).flatMap(AVAudioSession.InterruptionType.init) ?? .ended
            let opts = AVAudioSession.InterruptionOptions(rawValue: (n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt) ?? 0)
            Task { @MainActor in
                guard let self else { return }
                if type == .began { self.wasPlayingBeforeInterruption = self.isPlaying }
                else if opts.contains(.shouldResume), self.wasPlayingBeforeInterruption { self.resume() }
            }
        }
        NotificationCenter.default.addObserver(forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.itemFailed() }
        }
        let rc = MPRemoteCommandCenter.shared()
        rc.playCommand.addTarget { [weak self] _ in Task { @MainActor in self?.resume() }; return .success }
        rc.pauseCommand.addTarget { [weak self] _ in Task { @MainActor in self?.pause() }; return .success }
        rc.togglePlayPauseCommand.addTarget { [weak self] _ in Task { @MainActor in self?.toggle() }; return .success }
        rc.nextTrackCommand.addTarget { [weak self] _ in Task { @MainActor in self?.next() }; return .success }
        rc.previousTrackCommand.addTarget { [weak self] _ in Task { @MainActor in self?.previous() }; return .success }
        rc.changePlaybackRateCommand.supportedPlaybackRates = [0.75, 1, 1.25, 1.5]
        rc.changePlaybackRateCommand.addTarget { [weak self] e in
            if let r = (e as? MPChangePlaybackRateCommandEvent)?.playbackRate { Task { @MainActor in self?.setRate(r) } }
            return .success
        }
    }

    private func activateSession() {
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playback, mode: .spokenAudio)
        try? s.setActive(true)
    }

    private func itemChanged() {
        guard let it = player.currentItem, let e = meta[ObjectIdentifier(it)] else { return }
        current = e
        if e.ayah >= 1 { rememberPosition(e) }
        topUp()
        updateNowPlaying(); changed()
    }

    private func itemFailed() {
        // a file that is not there (or no connection): stop quietly, the person can press play again
        pause()
    }

    private func changed() { onChange?() }

    /// Reference first: "2:255 · Al-Baqara" (the small card beside the map cuts long lines, so the number leads).
    func title(_ e: Entry) -> String {
        let s = CarCatalog.surah(e.surah)
        return e.ayah == 0 ? "Bismillah · \(s.en)" : "\(e.surah):\(e.ayah) · \(s.en)"
    }

    /// How far through the surah we are, in verses: the Bismillah (where it is read) is slot 0, verse 1 is slot 1 (slot 0 for Al-Fatiha and At-Tawba).
    private func surahProgress(_ e: Entry) -> (elapsed: Double, total: Double) {
        let s = CarCatalog.surah(e.surah)
        let hasBismillah = e.surah != 1 && e.surah != 9
        let slot = Double(hasBismillah ? e.ayah : e.ayah - 1)
        let total = Double(hasBismillah ? s.c + 1 : s.c)
        let d = duration
        let frac = d > 0 ? min(1, elapsed / d) : 0
        return (min(total, slot + frac), total)
    }

    private func updateNowPlaying() {
        guard let e = current else { MPNowPlayingInfoCenter.default().nowPlayingInfo = nil; return }
        let s = CarCatalog.surah(e.surah)
        let art = MPMediaItemArtwork(boundsSize: CGSize(width: 600, height: 600)) { _ in CarArt.artwork(surah: e.surah) }
        // the bar shows the place in the surah (verse by verse), not the seconds of one short verse; the rate tells the car how fast it moves
        let p = surahProgress(e)
        let verseSeconds = duration > 0 ? duration : 8
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: title(e),
            MPMediaItemPropertyArtist: reciter.name,
            MPMediaItemPropertyAlbumTitle: e.ayah == 0 ? "Global Quran" : "Verse \(e.ayah) of \(s.c)",
            MPMediaItemPropertyArtwork: art,
            MPMediaItemPropertyPlaybackDuration: p.total,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: p.elapsed,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? Double(rate) / verseSeconds : 0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: 1.0 / 8.0,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue
        ]
        if !isPlaying { info[MPNowPlayingInfoPropertyPlaybackRate] = 0.0 }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        MPNowPlayingInfoCenter.default().playbackState = isPlaying ? .playing : .paused
    }
}
