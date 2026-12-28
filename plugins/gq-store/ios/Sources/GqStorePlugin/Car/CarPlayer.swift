import AVFoundation
import MediaPlayer
import UIKit

/// Plays the Quran verse by verse for CarPlay (and the lock screen): a queue of the verses' mp3 files, three ahead, so a verse never waits.
/// Like the reader, each verse can have two voices in turn: the Quran reciter, then a translation voice (either may be off, never both).
/// It runs on its own, apart from the reader's web view: starting it tells the reader (`onPlay`) so the two never play together.
/// Like the reader: a surah other than 1 and 9 starts with the Bismillah, playback rolls over into the next surah, stops after 114.
@MainActor
final class CarPlayer: NSObject {
    static let shared = CarPlayer()

    /// ayah 0 = the Bismillah that is read before a surah (the file of verse 1 of Al-Fatiha, for every voice); tr = the translation voice's turn.
    struct Entry: Equatable { var surah: Int; var ayah: Int; var tr = false }

    private(set) var current: Entry?
    private(set) var reciter = CarReciter(id: GqCar.defaultReciter, name: "Mishary Alafasy", kbs: "128")
    /// The Quran reciter is on (off = translation only).
    private(set) var quranOn = true
    /// The translation voice read after the Arabic; nil = none.
    private(set) var trVoice: CarReciter?
    /// The car screen is connected: the Now Playing picture moves with the voice (H1). The lock screen keeps the still picture.
    var animate = false { didSet { if oldValue != animate { ripples() } } }
    var repeatVerse = false { didSet { if oldValue != repeatVerse { rebuildAhead(); changed() } } }
    private(set) var rate: Float = 1
    var onChange: (() -> Void)?
    var onPlay: (() -> Void)?
    /// The place moved while this player was playing (the open reader follows it).
    var onPlace: ((GqPlace) -> Void)?
    /// True from the moment this player starts until the reader takes over: only then do the widgets show its state.
    private(set) var owns = false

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

    // MARK: where we are (shared with the reader and the home screen widgets, GqShared)
    var lastPosition: Entry {
        if let p = GqShared.place { return Entry(surah: p.surah, ayah: max(1, min(p.ayah, CarCatalog.surah(p.surah).c))) }
        if let p = defaults.string(forKey: "gq.car.pos"), let q = GqPlace(ref: p), q.ayah >= 1 {   // saved by version 1.1, before the shared place
            return Entry(surah: q.surah, ayah: min(q.ayah, CarCatalog.surah(q.surah).c))
        }
        return Entry(surah: 1, ayah: 1)
    }
    var hasPlayed: Bool { GqShared.place != nil || defaults.string(forKey: "gq.car.pos") != nil }
    /// This player reached a verse: it is now the place, on this device and (signed in) in the account.
    private func rememberPosition(_ e: Entry) {
        guard owns, e.ayah >= 1 else { return }
        let p = GqPlace(surah: e.surah, ayah: e.ayah, at: GqShared.nowMs())
        let moved = GqShared.place?.ref != p.ref
        GqShared.place = p
        guard moved else { return }
        onPlace?(p)
        Task { await PlaceSync.shared.send(p) }
    }

    /// The reader of an older web bundle says where the person is and which reciter (the current one uses `widgetSync`).
    func adopt(surah: Int, ayah: Int, reciterId: String?) {
        guard (1...114).contains(surah), ayah >= 1 else { return }
        if !isPlaying { GqShared.place = GqPlace(surah: surah, ayah: min(ayah, CarCatalog.surah(surah).c), at: GqShared.nowMs()); GqShared.reload() }
        adopt(reciterId: reciterId)
    }
    func adopt(reciterId: String?) {
        if let id = reciterId, !id.isEmpty, id != reciter.id { GqShared.reciter = id; Task { await loadReciter() } }
    }

    /// "Continue": from the place (the account's, when another device moved on since). Resumes the loaded verse when that is still the place.
    func continuePlace() async {
        if let remote = await Self.within(seconds: 2.5, { await PlaceSync.shared.fetch() }), remote.at > (GqShared.place?.at ?? 0), remote.ref != GqShared.place?.ref {
            GqShared.place = remote
        }
        await loadReciter()
        let p = lastPosition
        if let c = current, player.currentItem != nil, c.surah == p.surah, max(1, c.ayah) == p.ayah { resume() } else { play(surah: p.surah, ayah: p.ayah) }
    }
    private static func within<T: Sendable>(seconds: Double, _ work: @escaping @Sendable () async -> T?) async -> T? {
        await withTaskGroup(of: T?.self) { g in
            g.addTask { await work() }
            g.addTask { try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000)); return nil }
            let first = await g.next() ?? nil
            g.cancelAll()
            return first
        }
    }

    /// The reader started playing: this player stops and leaves the widgets to it.
    func yield() {
        guard owns else { if isPlaying { player.pause() }; return }
        pause()
        owns = false
    }
    private func takeOver() {
        if !isPlaying { ProgressStore.shared.refresh() }   // playback begins: other devices may have gone on
        if !owns { rate = Float(GqShared.speed); repeatVerse = GqShared.repeatVerse }
        owns = true
    }

    /// The voices as the app has them (the reader's choice, shared through GqShared), else the phone's language, else English.
    func loadReciter() async {
        let shared = GqShared.reciter
        let id = !shared.isEmpty ? shared : defaults.string(forKey: "gq.car.reciter") ?? GqCar.defaultReciter
        let r = await CarData.shared.reciter(id)
        let t = await Self.translationVoice(GqShared.trVoice ?? "auto")
        let q = !GqShared.quranOff || t == nil   // never silent
        apply(quran: r, on: q, translation: t)
    }

    /// "auto": the usual voice for the language of the translation the app shows (or the phone's language before the app has said), else English.
    static func translationVoice(_ choice: String) async -> CarReciter? {
        if choice.isEmpty { return nil }
        if choice != "auto", let v = await CarData.shared.voice(choice) { return v }
        let lang = GqShared.translationSet ? String(GqShared.translation.split(separator: ".").first ?? "en") : (Locale.current.languageCode ?? "en")
        if let v = await CarData.shared.usualVoice(lang) { return v }
        return await CarData.shared.usualVoice("en")
    }

    private func apply(quran r: CarReciter, on q: Bool, translation t: CarReciter?) {
        guard r != reciter || q != quranOn || t != trVoice else { changed(); return }
        reciter = r; quranOn = q; trVoice = t
        if let c = current { restart(at: first(c), play: isPlaying) } else { changed() }
    }

    /// Chosen in the car: kept for the app too (the reader takes it the next time it opens, as it does speed and repeat).
    func setVoices(quran r: CarReciter?, translation t: CarReciter?) {
        let q = r ?? reciter
        GqShared.reciter = q.id
        GqShared.quranOff = r == nil
        GqShared.trVoice = t?.id ?? ""
        GqShared.choose("voices", ["reciter": r?.id ?? "", "rtr": t?.id ?? ""])
        apply(quran: q, on: r != nil, translation: t)
    }

    /// The reader's voices (its reciter "" = none; its translation voice "auto", "" or an id).
    func adoptVoices(reciter id: String, translation choice: String) {
        GqShared.quranOff = id.isEmpty
        if !id.isEmpty { GqShared.reciter = id }
        GqShared.trVoice = choice
        Task { await loadReciter() }
    }

    func setRate(_ r: Float) { rate = r; if owns { GqShared.speed = Double(r); GqShared.choose("speed", Double(r)) }; if isPlaying { player.rate = r }; updateNowPlaying(); changed() }

    // MARK: entries
    private func globalAyah(_ e: Entry) -> Int { e.ayah == 0 ? 1 : CarCatalog.surah(e.surah).g + e.ayah - 1 }
    func voice(_ e: Entry) -> CarReciter { e.tr ? (trVoice ?? reciter) : reciter }
    private func url(_ e: Entry) -> URL {
        let v = voice(e)
        return URL(string: "\(GqCar.audio)/\(v.id)/mp3/\(v.kbs)kbs/\(globalAyah(e)).mp3")!
    }
    /// The first voice of a verse: the reciter, or the translation voice when the reciter is off.
    private func first(_ e: Entry) -> Entry { Entry(surah: e.surah, ayah: e.ayah, tr: !quranOn && trVoice != nil) }
    private var both: Bool { quranOn && trVoice != nil }
    private func firstEntry(of surah: Int) -> Entry { first(Entry(surah: surah, ayah: (surah == 1 || surah == 9) ? 1 : 0)) }
    /// The next file to play: the translation of this verse, else the next verse.
    func following(_ e: Entry) -> Entry? {
        if !e.tr && both { return Entry(surah: e.surah, ayah: e.ayah, tr: true) }
        return nextVerse(e)
    }
    /// The next verse (both voices of this one skipped).
    func nextVerse(_ e: Entry) -> Entry? {
        if e.ayah == 0 { return first(Entry(surah: e.surah, ayah: 1)) }
        if e.ayah < CarCatalog.surah(e.surah).c { return first(Entry(surah: e.surah, ayah: e.ayah + 1)) }
        return e.surah < 114 ? firstEntry(of: e.surah + 1) : nil
    }
    /// Repeating a verse: its translation, then its Arabic again.
    private func again(_ e: Entry) -> Entry { !e.tr && both ? Entry(surah: e.surah, ayah: e.ayah, tr: true) : first(e) }
    func preceding(_ e: Entry) -> Entry? {
        if e.ayah > 1 { return first(Entry(surah: e.surah, ayah: e.ayah - 1)) }
        if e.surah > 1 { let p = e.surah - 1; return first(Entry(surah: p, ayah: CarCatalog.surah(p).c)) }
        return nil
    }
    private func item(_ e: Entry) -> AVPlayerItem {
        let it = AVPlayerItem(url: url(e))
        it.audioTimePitchAlgorithm = .spectral
        meta[ObjectIdentifier(it)] = e
        CarLevel.attach(to: it)
        return it
    }
    private func topUp() {
        guard player.items().count > 0, var last = lastQueued else { return }
        while player.items().count < 4 {
            guard let nx = repeatVerse ? again(last) : following(last) else { break }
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
        restart(at: a == 1 ? firstEntry(of: surah) : first(Entry(surah: surah, ayah: a)), play: true)
    }

    private func restart(at e: Entry, play: Bool) {
        configure()
        if play { takeOver() }
        player.pause()
        player.removeAllItems(); meta.removeAll()
        let it = item(e)
        player.insert(it, after: nil)
        lastQueued = e; current = e
        topUp()
        if play { rememberPosition(e); activateSession(); player.rate = rate; onPlay?() }
        updateNowPlaying(); changed()
    }

    func resume() {
        configure()
        if player.currentItem == nil { let p = lastPosition; play(surah: p.surah, ayah: p.ayah); return }
        takeOver(); activateSession(); player.rate = rate; onPlay?(); updateNowPlaying(); changed()
    }
    func pause() {
        player.pause(); updateNowPlaying(); changed()
        if owns, let p = GqShared.place { Task { await PlaceSync.shared.send(p, now: true) } }
        ProgressStore.shared.sendNow()
    }
    func toggle() { isPlaying ? pause() : resume() }
    func next() { if let c = current, let n = nextVerse(c) { restart(at: n, play: true) } }
    func previous() {
        guard let c = current else { return }
        if elapsed > 3 { player.seek(to: .zero); updateNowPlaying(); return }
        if c.tr && quranOn { restart(at: first(c), play: true); return }   // in the translation: back to this verse's Arabic
        if let p = c.ayah == 0 ? preceding(Entry(surah: c.surah, ayah: 1)) : preceding(c) { restart(at: p, play: true) } else { player.seek(to: .zero) }
    }
    func nextSurah() { if let c = current, c.surah < 114 { restart(at: firstEntry(of: c.surah + 1), play: true) } }
    func jump(to e: Entry) { restart(at: e, play: true) }

    /// The verses that come next, for the "Up Next" list.
    func upcoming(_ count: Int = 12) -> [Entry] {
        var out: [Entry] = []; var c = current
        while out.count < count, let cc = c, let n = nextVerse(cc) { out.append(n); c = n }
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
        // only a recording that ran to its own end says this: going to another verse, stopping or a failed file does not
        NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] n in
            guard let it = n.object as? AVPlayerItem else { return }
            MainActor.assumeIsolated { self?.itemEnded(it) }
        }
        let rc = MPRemoteCommandCenter.shared()
        rc.playCommand.addTarget { [weak self] _ in Task { @MainActor in self?.resume() }; return .success }
        rc.pauseCommand.addTarget { [weak self] _ in Task { @MainActor in self?.pause() }; return .success }
        rc.togglePlayPauseCommand.addTarget { [weak self] _ in Task { @MainActor in self?.toggle() }; return .success }
        rc.nextTrackCommand.addTarget { [weak self] _ in Task { @MainActor in self?.next() }; return .success }
        rc.previousTrackCommand.addTarget { [weak self] _ in Task { @MainActor in self?.previous() }; return .success }
        rc.changePlaybackRateCommand.isEnabled = false   // no speed control in the car or on the lock screen; the app's own speed setting applies
    }

    private func activateSession() {
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playback, mode: .spokenAudio)
        try? s.setActive(true)
    }

    private func itemChanged() {
        guard let it = player.currentItem, let e = meta[ObjectIdentifier(it)] else { return }
        current = e
        rememberPosition(e)
        topUp()
        updateNowPlaying(); changed()
    }

    private func itemEnded(_ it: AVPlayerItem) {
        guard let e = meta[ObjectIdentifier(it)] else { return }
        ProgressStore.shared.ended(surah: e.surah, ayah: e.ayah, translation: e.tr, inCar: animate)
    }

    private func itemFailed() {
        // a translation file that is not there: go on with the next verse; else (no connection) stop quietly, the person can press play again
        if let it = player.currentItem, meta[ObjectIdentifier(it)]?.tr == true, player.items().count > 1 { player.advanceToNextItem(); return }
        pause()
    }

    private func changed() { publish(); ripples(); onChange?() }

    /// What the home screen widgets show of this player.
    private func publish() {
        guard owns else { return }
        GqShared.playing = isPlaying
        GqShared.recited = current.map { GqPlace(surah: $0.surah, ayah: $0.ayah) }
        GqShared.repeatVerse = repeatVerse
        GqShared.reciterName = quranOn ? reciter.name : (trVoice?.name ?? reciter.name)
        GqShared.reload()
    }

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
        var frac = d > 0 ? min(1, elapsed / d) : 0
        if both { frac = (e.tr ? 0.5 : 0) + frac / 2 }   // the verse's slot is shared by its two voices
        return (min(total, slot + frac), total)
    }

    /// The third line: the place, and the translation's language ("Verse 255 of 286 · English", or "· then English" while the Arabic plays).
    func detail(_ e: Entry) -> String {
        let s = CarCatalog.surah(e.surah)
        let place = e.ayah == 0 ? "Bismillah" : "Verse \(e.ayah) of \(s.c)"
        guard let t = trVoice else { return e.ayah == 0 ? "Global Quran" : place }
        return e.tr ? "\(place) · \(t.language)" : (both ? "\(place) · then \(t.language)" : place)
    }

    private var info: [String: Any] = [:]
    private func updateNowPlaying() {
        guard let e = current else { info = [:]; MPNowPlayingInfoCenter.default().nowPlayingInfo = nil; return }
        let art = (animate && isPlaying ? liveArt : nil) ?? MPMediaItemArtwork(boundsSize: CGSize(width: 600, height: 600)) { _ in CarArt.artwork(surah: e.surah) }
        // the bar shows the place in the surah (verse by verse), not the seconds of one short verse; the rate tells the car how fast it moves
        let p = surahProgress(e)
        let verseSeconds = duration > 0 ? duration : 8
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: title(e),
            MPMediaItemPropertyArtist: voice(e).name,
            MPMediaItemPropertyAlbumTitle: detail(e),
            MPMediaItemPropertyArtwork: art,
            MPMediaItemPropertyPlaybackDuration: p.total,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: p.elapsed,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? Double(rate) / verseSeconds : 0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: 1.0 / 8.0,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue
        ]
        if !isPlaying { info[MPNowPlayingInfoPropertyPlaybackRate] = 0.0 }
        self.info = info
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
        MPNowPlayingInfoCenter.default().playbackState = isPlaying ? .playing : .paused
    }

    // MARK: the picture moving with the voice (design H1, CarPlay only)
    /// While the car screen shows this player and it plays, the Now Playing picture is redrawn four times a second from the voice's loudness
    /// and waveform (CarLevel, read from the audio as it plays), like the Listen view's Ripples. Only the picture changes, never the title.
    private var ticker: Timer?
    private var liveArt: MPMediaItemArtwork?
    private var amp: Float = 0
    private var phase: Double = 0
    private func ripples() {
        let on = animate && isPlaying && current != nil
        if on, ticker == nil {
            ticker = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in Task { @MainActor in self?.frame() } }
        } else if !on, let t = ticker {
            t.invalidate(); ticker = nil; liveArt = nil; amp = 0
            updateNowPlaying()
        }
    }
    private func frame() {
        guard let e = current, !info.isEmpty else { return }
        let level = min(1, CarLevel.level * 3.4)
        amp += (level - amp) * (level > amp ? 0.6 : 0.3)
        phase += 0.25 * Double(rate)
        let img = CarArt.ripples(surah: e.surah, amp: CGFloat(amp), time: phase, wave: CarLevel.wave)
        let art = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
        liveArt = art
        info[MPMediaItemPropertyArtwork] = art
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
