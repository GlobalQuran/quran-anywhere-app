import Foundation

/// The native copy of the person's progress through the surahs (the rings), for the car, the home screen widgets and their player.
/// The reader keeps its own copy; the two are joined through the plugin (`progressSync`, event `nativeProgress`) and the reader leads, because
/// it knows who is signed in. With the reader asleep this copy counts what is heard and, signed in, sends it itself.
@MainActor
final class ProgressStore {
    static let shared = ProgressStore()

    private(set) var progress = GQProgress(json: GqShared.progressData)
    /// Something changed: the car redraws its small pictures.
    var onChange: (() -> Void)?
    /// Something changed that the reader does not know yet (its record as JSON).
    var onNative: ((String) -> Void)?

    private var busy = false, again = false
    private var askedAt = Date.distantPast
    private var timer: Task<Void, Never>?

    func ring(_ surah: Int) -> GqRing { GqRing(surah, progress) }
    var json: String { progress.json.flatMap { String(data: $0, encoding: .utf8) } ?? "{}" }
    private func save() { GqShared.progressData = progress.json }
    private func changed(tell: Bool) {
        save(); GqShared.reload(); onChange?()
        if tell { onNative?(json) }
    }

    /// A verse's recording played to its own end: the Arabic counts as listened, a translation voice as its meaning. The Bismillah before a surah is no verse.
    func ended(surah: Int, ayah: Int, translation: Bool, inCar: Bool) {
        guard ayah >= 1 else { return }
        GqShared.progressApp = inCar ? "carplay" : "widget"
        if progress.mark(surah, ayah, translation ? "u" : "l") == .none { save(); return }   // done before: only noted for the totals
        changed(tell: true)
        timer?.cancel()
        timer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            if !Task.isCancelled { await self?.sync(onlySend: true) }
        }
    }

    /// The reader's record comes in, the joined one goes back.
    func absorb(_ state: String, stats: Bool) -> String {
        GqShared.progressStats = stats
        if let o = try? JSONDecoder().decode(GQProgress.State.self, from: Data(state.utf8)) {
            if progress.absorb(o, leads: true) { changed(tell: false) } else { save() }
        }
        return json
    }

    // MARK: the account
    /// Playback stopped: what was heard goes out at once.
    func sendNow() {
        guard progress.dirty else { return }
        timer?.cancel(); timer = nil
        Task { await sync(onlySend: true) }
    }
    /// The car connected or playback began: send what waits, else ask what other devices did (at most every 5 seconds).
    func refresh() {
        guard Date().timeIntervalSince(askedAt) > 5 else { return }
        askedAt = Date()
        Task { await sync(onlySend: false) }
    }

    private func sync(onlySend: Bool) async {
        if busy { again = true; return }
        busy = true
        await exchange(onlySend: onlySend)
        while again { again = false; await exchange(onlySend: true) }
        busy = false
    }

    private func exchange(onlySend: Bool) async {
        if onlySend && !progress.dirty { return }
        guard let id = await PlaceSync.shared.user() else { return }   // signed out, or no connection: it stays here for the next time
        var new = false
        if progress.owner != id {
            let before = progress.owner
            guard let account = await PlaceSync.shared.progress(of: id), progress.owner == before else { return }
            progress.signedIn(id, account); new = true
        }
        // the reader may hand over another person's record while a request is on its way: that answer is then not for this record
        if progress.dirty {
            let t = progress.take()
            let answer = await PlaceSync.shared.progress(of: id, send: .init(z: t.record.z, s: t.record.s, m: t.how, app: GqShared.progressApp, stats: GqShared.progressStats))
            if progress.owner == id { if let answer { new = progress.took(t, answer) || new } else { progress.failed(t) } }
        } else if !onlySend, let answer = await PlaceSync.shared.progress(of: id), progress.owner == id {
            new = progress.got(answer) || new
        }
        if new { changed(tell: true) } else { save() }
    }
}
