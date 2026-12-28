import CarPlay
import UIKit

/// The CarPlay screen (listening only, like the TV apps): Home quick picks, Surahs, Juz, Voices, and the Now Playing screen with
/// repeat verse / speed / voices / Up Next. Designs: the "Car apps" canvas, directions A and B, voices G1, buttons I1, picture H1.
@objc(GqCarSceneDelegate)
@MainActor
public final class GqCarSceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate, @preconcurrency CPNowPlayingTemplateObserver {
    private var interface: CPInterfaceController?
    private var home: CPGridTemplate?
    /// The Voices tab, and the same list when opened from the Now Playing button.
    private var voiceTemplates: [CPListTemplate] = []
    private let player = CarPlayer.shared
    private let progress = ProgressStore.shared
    /// The rows on screen that show a surah's small picture, so they can follow the progress.
    private final class SurahRow { let surah: Int, detail: Bool; var ring: GqRing; init(_ s: Int, _ d: Bool, _ r: GqRing) { surah = s; detail = d; ring = r } }
    private let rows = NSHashTable<CPListItem>.weakObjects()

    // MARK: connection
    public func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didConnect interfaceController: CPInterfaceController) {
        interface = interfaceController
        CPNowPlayingTemplate.shared.add(self)
        CPNowPlayingTemplate.shared.isUpNextButtonEnabled = true
        CPNowPlayingTemplate.shared.upNextTitle = "Up Next"
        refreshNowPlayingButtons()

        let home = homeTemplate()
        self.home = home
        let surahs = surahsTemplate()
        let juz = juzTemplate()
        let voices = voicesTemplate()
        voices.tabTitle = "Voices"
        voices.tabImage = CarArt.voicesIcon()
        let tabs = CPTabBarTemplate(templates: [home, surahs, juz, voices])
        interfaceController.setRootTemplate(tabs, animated: false, completion: nil)

        player.onChange = { [weak self] in self?.playerChanged() }
        player.animate = true
        progress.onChange = { [weak self] in self?.progressChanged() }
        progress.refresh()
        Task { [weak self] in
            await self?.player.loadReciter()
            self?.refreshVoices()
        }
    }

    public func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        CPNowPlayingTemplate.shared.remove(self)
        player.onChange = nil
        player.animate = false
        progress.onChange = nil
        interface = nil; home = nil; voiceTemplates = []
    }

    // MARK: playing
    private func start(surah: Int, ayah: Int = 1) {
        player.play(surah: surah, ayah: ayah)
        showNowPlaying()
    }

    private func showNowPlaying() {
        guard let interface else { return }
        if interface.topTemplate is CPNowPlayingTemplate { return }
        interface.pushTemplate(CPNowPlayingTemplate.shared, animated: true, completion: nil)
    }

    private func playerChanged() {
        refreshNowPlayingButtons()
        refreshHome()
    }

    // MARK: progress (the circle in each surah's small picture, and the last word of its line; nothing else on this screen shows it)
    private func thumb(_ surah: Int, _ side: CGFloat) -> UIImage { CarArt.thumb(surah: surah, side: side, ring: progress.ring(surah)) }
    private func detail(_ s: CarSurah) -> String {
        let r = progress.ring(s.n)
        return "\(s.me) · \(s.c) verses · \(r.full ? "finished" : r.shown ? "\(r.percent)%" : s.place)"
    }
    private func follow(_ item: CPListItem, _ surah: Int, detail: Bool = false) -> CPListItem {
        item.userInfo = SurahRow(surah, detail, progress.ring(surah)); rows.add(item)
        return item
    }
    private func progressChanged() {
        for item in rows.allObjects {
            guard let row = item.userInfo as? SurahRow else { continue }
            let now = progress.ring(row.surah)
            guard now != row.ring else { continue }
            row.ring = now
            item.setImage(thumb(row.surah, 96))
            if row.detail { item.setDetailText(detail(CarCatalog.surah(row.surah))) }
        }
        refreshHome()
    }

    // MARK: Home: quick picks (design B)
    private func gridButton(_ title: [String], _ image: UIImage, _ handler: @escaping () -> Void) -> CPGridButton {
        CPGridButton(titleVariants: title, image: image) { _ in handler() }
    }

    private func homeButtons() -> [CPGridButton] {
        let last = player.lastPosition
        let cont = CarCatalog.surah(last.surah)
        let continueTitle = player.hasPlayed ? ["Continue \(cont.en) \(last.surah):\(last.ayah)", "Continue \(cont.en)", "Continue"] : ["Start with Al-Fatiha", "Al-Fatiha"]
        var out: [CPGridButton] = []
        out.append(gridButton(continueTitle, CarArt.playTile(side: 160)) { [weak self] in
            guard let self else { return }
            Task { @MainActor in await self.player.continuePlace(); self.showNowPlaying() }
        })
        let picks: [(Int, Int)] = [(1, 1), (36, 1), (55, 1), (18, 1), (67, 1)]
        for (s, a) in picks {
            let su = CarCatalog.surah(s)
            out.append(gridButton([su.en, "Surah \(s)"], thumb(s, 160)) { [weak self] in self?.start(surah: s, ayah: a) })
        }
        out.append(gridButton(["Juz Amma", "Juz 30"], thumb(78, 160)) { [weak self] in self?.start(surah: 78, ayah: 1) })
        out.append(gridButton(["Ayat al-Kursi", "2:255"], thumb(2, 160)) { [weak self] in self?.start(surah: 2, ayah: 255) })
        return Array(out.prefix(8))
    }

    private func homeTemplate() -> CPGridTemplate {
        let t = CPGridTemplate(title: "Global Quran", gridButtons: homeButtons())
        t.tabTitle = "Home"
        t.tabImage = UIImage(systemName: "house.fill") ?? UIImage()
        return t
    }

    private func refreshHome() { home?.updateGridButtons(homeButtons()) }

    // MARK: Surahs (design A)
    private func surahItem(_ s: CarSurah) -> CPListItem {
        let item = follow(CPListItem(text: s.en, detailText: detail(s), image: thumb(s.n, 96)), s.n, detail: true)
        item.handler = { [weak self] _, done in self?.start(surah: s.n); done() }
        return item
    }

    private func surahsTemplate() -> CPListTemplate {
        let all = CarCatalog.surahs
        let maxItems = max(12, CPListTemplate.maximumItemCount)
        let t: CPListTemplate
        if all.count <= maxItems {
            t = CPListTemplate(title: "Surahs", sections: [CPListSection(items: all.map(surahItem))])
        } else {
            // a car that shows few rows: ranges first (1–12, 13–24 …), each opens its own list
            let size = max(6, maxItems)
            var rows: [CPListItem] = []
            var i = 0
            while i < all.count {
                let chunk = Array(all[i..<min(all.count, i + size)])
                let row = CPListItem(text: "\(chunk.first!.n)–\(chunk.last!.n)", detailText: "\(chunk.first!.en) to \(chunk.last!.en)")
                row.accessoryType = .disclosureIndicator
                row.handler = { [weak self] _, done in
                    let sub = CPListTemplate(title: "\(chunk.first!.n)–\(chunk.last!.n)", sections: [CPListSection(items: chunk.map { self?.surahItem($0) ?? CPListItem(text: $0.en, detailText: nil) })])
                    self?.interface?.pushTemplate(sub, animated: true, completion: nil); done()
                }
                rows.append(row)
                i += size
            }
            t = CPListTemplate(title: "Surahs", sections: [CPListSection(items: rows)])
        }
        t.tabTitle = "Surahs"
        t.tabImage = UIImage(systemName: "list.bullet") ?? UIImage()
        return t
    }

    // MARK: Juz
    private func juzTemplate() -> CPListTemplate {
        let items: [CPListItem] = CarCatalog.juz.enumerated().map { idx, start in
            let s = CarCatalog.surah(start.0)
            let item = self.follow(CPListItem(text: "Juz \(idx + 1)", detailText: "\(s.en) \(start.0):\(start.1)", image: self.thumb(start.0, 96)), start.0)
            item.handler = { [weak self] _, done in self?.start(surah: start.0, ayah: start.1); done() }
            return item
        }
        let maxItems = max(12, CPListTemplate.maximumItemCount)
        let t: CPListTemplate
        if items.count <= maxItems {
            t = CPListTemplate(title: "Juz", sections: [CPListSection(items: items)])
        } else {
            t = CPListTemplate(title: "Juz", sections: [CPListSection(items: Array(items.prefix(maxItems)))])
        }
        t.tabTitle = "Juz"
        t.tabImage = UIImage(systemName: "square.grid.2x2") ?? UIImage()
        return t
    }

    // MARK: Voices (design G1): the Quran reciter and the translation voice, each with None (never both None)
    private func voicesTemplate() -> CPListTemplate {
        let t = CPListTemplate(title: "Voices", sections: [CPListSection(items: [CPListItem(text: "Loading…", detailText: nil)])])
        voiceTemplates.append(t)
        return t
    }

    private func row(_ text: String, _ detail: String?, chosen: Bool = false, more: Bool = false, _ tap: @escaping () -> Void) -> CPListItem {
        let item = CPListItem(text: text, detailText: chosen ? (detail.map { "Chosen · \($0)" } ?? "Chosen") : detail)
        if chosen { item.setImage(UIImage(systemName: "checkmark")) }
        if more { item.accessoryType = .disclosureIndicator }
        item.handler = { _, done in tap(); done() }
        return item
    }

    /// Back to the voices list after a pick in one of its sub-lists (all reciters, languages).
    private func backToVoices() {
        guard let interface, let top = interface.topTemplate, !voiceTemplates.contains(where: { $0 === top }) else { return }
        if let pushed = interface.templates.last(where: { t in voiceTemplates.dropFirst().contains(where: { $0 === t }) }) {
            interface.pop(to: pushed, animated: true, completion: nil)
        } else {
            interface.popToRootTemplate(animated: true, completion: nil)   // the Voices tab
        }
    }

    private func setVoices(quran: CarReciter?, translation: CarReciter?) {
        Task {
            var q = quran, t = translation
            if q == nil && t == nil {   // never both off: the other comes back
                if player.quranOn { t = await CarPlayer.translationVoice("auto") } else { q = player.reciter }
            }
            player.setVoices(quran: q, translation: t)
            refreshVoices()
            backToVoices()
        }
    }

    private func voiceSections(quran: [CarReciter], translation: [CarReciter]) -> [CPListSection] {
        let maxItems = max(12, CPListTemplate.maximumItemCount)
        let r = player.reciter, t = player.trVoice, qOn = player.quranOn
        var q: [CPListItem] = []
        if qOn { q.append(row(r.name, nil, chosen: true) { }) }
        q.append(row("None", "Translation only", chosen: !qOn) { [weak self] in self?.setVoices(quran: nil, translation: self?.player.trVoice) })
        q.append(row("All reciters", "\(quran.count) reciters", more: true) { [weak self] in
            guard let self else { return }
            let items = quran.map { v in self.row(v.name, nil, chosen: qOn && v.id == r.id) { [weak self] in self?.setVoices(quran: v, translation: self?.player.trVoice) } }
            self.interface?.pushTemplate(CPListTemplate(title: "Quran reciter", sections: [CPListSection(items: Array(items.prefix(maxItems)))]), animated: true, completion: nil)
        })
        // the translation voice: the chosen one, None, the others in the same language, then all languages
        let lang = t?.lang ?? (Locale.current.languageCode ?? "en")
        var tr: [CPListItem] = []
        if let t { tr.append(row(t.name, t.language, chosen: true) { }) }
        tr.append(row("None", "Quran only", chosen: t == nil) { [weak self] in self?.setVoices(quran: (self?.player.quranOn ?? true) ? self?.player.reciter : nil, translation: nil) })
        for v in translation where v.lang == lang && v.id != t?.id {
            tr.append(row(v.name, v.language) { [weak self] in self?.setVoices(quran: (self?.player.quranOn ?? true) ? self?.player.reciter : nil, translation: v) })
        }
        let langs = Array(Set(translation.map { $0.lang })).sorted { CarReciter.languageName($0) < CarReciter.languageName($1) }
        tr.append(row("More languages", "\(langs.count) languages", more: true) { [weak self] in self?.pushLanguages(langs, translation) })
        return [CPListSection(items: Array(q.prefix(maxItems)), header: "Quran reciter", sectionIndexTitle: nil),
                CPListSection(items: Array(tr.prefix(maxItems)), header: "Translation voice", sectionIndexTitle: nil)]
    }

    private func pushLanguages(_ langs: [String], _ all: [CarReciter]) {
        let maxItems = max(12, CPListTemplate.maximumItemCount)
        let items: [CPListItem] = langs.map { l in
            let voices = all.filter { $0.lang == l }
            return row(CarReciter.languageName(l), voices.count == 1 ? voices[0].name : "\(voices.count) voices", chosen: player.trVoice?.lang == l, more: true) { [weak self] in
                guard let self else { return }
                let rows = voices.map { v in self.row(v.name, nil, chosen: self.player.trVoice?.id == v.id) { [weak self] in
                    self?.setVoices(quran: (self?.player.quranOn ?? true) ? self?.player.reciter : nil, translation: v) } }
                self.interface?.pushTemplate(CPListTemplate(title: CarReciter.languageName(l), sections: [CPListSection(items: Array(rows.prefix(maxItems)))]), animated: true, completion: nil)
            }
        }
        interface?.pushTemplate(CPListTemplate(title: "Translation voice", sections: [CPListSection(items: Array(items.prefix(maxItems)))]), animated: true, completion: nil)
    }

    private func refreshVoices() {
        Task { [weak self] in
            guard let self else { return }
            let q = await CarData.shared.reciters(), t = await CarData.shared.translationVoices()
            let stack = self.interface?.templates ?? []
            self.voiceTemplates = self.voiceTemplates.enumerated().filter { i, t in i == 0 || stack.contains { $0 === t } }.map { $0.1 }   // the tab, and the copies still open
            for tpl in self.voiceTemplates { tpl.updateSections(self.voiceSections(quran: q, translation: t)) }
        }
    }

    // MARK: Now Playing buttons (design I1): repeat verse, speed (showing its value), voices. Up Next is the system's own button.
    private static let speeds: [Float] = [1, 1.25, 1.5, 0.75]   // the reader's speeds, from normal
    private func refreshNowPlayingButtons() {
        let rep = CPNowPlayingImageButton(image: UIImage(systemName: "repeat.1") ?? UIImage()) { [weak self] button in
            guard let self else { return }
            self.player.repeatVerse.toggle()
            GqShared.choose("repeat", self.player.repeatVerse)
            button.isSelected = self.player.repeatVerse
        }
        rep.isSelected = player.repeatVerse
        let speed = CPNowPlayingImageButton(image: CarArt.speedLabel(player.rate)) { [weak self] _ in
            guard let self else { return }
            let s = Self.speeds, i = s.firstIndex(where: { abs($0 - self.player.rate) < 0.01 }) ?? 0
            self.player.setRate(s[(i + 1) % s.count])
            GqShared.choose("speed", Double(self.player.rate))
            self.refreshNowPlayingButtons()
        }
        let voices = CPNowPlayingImageButton(image: CarArt.voicesIcon()) { [weak self] _ in
            guard let self else { return }
            let list = self.voicesTemplate()
            self.interface?.pushTemplate(list, animated: true, completion: nil)
            self.refreshVoices()
        }
        CPNowPlayingTemplate.shared.updateNowPlayingButtons([rep, speed, voices])
    }

    // MARK: Up Next
    public func nowPlayingTemplateUpNextButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        let max = Swift.max(12, CPListTemplate.maximumItemCount)
        let items: [CPListItem] = player.upcoming(Swift.min(max, 20)).map { e in
            let s = CarCatalog.surah(e.surah)
            let item = CPListItem(text: self.player.title(e), detailText: s.me, image: self.thumb(e.surah, 96))
            item.handler = { [weak self] _, done in self?.player.jump(to: e); self?.interface?.popTemplate(animated: true, completion: nil); done() }
            return item
        }
        let list = CPListTemplate(title: "Up Next", sections: [CPListSection(items: items)])
        interface?.pushTemplate(list, animated: true, completion: nil)
    }

    public func nowPlayingTemplateAlbumArtistButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {}
}
