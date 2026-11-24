import CarPlay
import UIKit

/// The CarPlay screen (listening only, like the TV apps): Home quick picks, Surahs, Juz, Reciters, and the Now Playing screen with
/// repeat verse / speed / reciter / Up Next. Designs: the "Car apps" canvas, directions A and B.
@objc(GqCarSceneDelegate)
@MainActor
public final class GqCarSceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate, @preconcurrency CPNowPlayingTemplateObserver {
    private var interface: CPInterfaceController?
    private var home: CPGridTemplate?
    private var reciterTemplate: CPListTemplate?
    private let player = CarPlayer.shared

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
        let reciters = recitersTemplate()
        reciterTemplate = reciters
        let tabs = CPTabBarTemplate(templates: [home, surahs, juz, reciters])
        interfaceController.setRootTemplate(tabs, animated: false, completion: nil)

        player.onChange = { [weak self] in self?.playerChanged() }
        Task { [weak self] in
            await self?.player.loadReciter()
            self?.refreshReciters()
        }
    }

    public func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene, didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        CPNowPlayingTemplate.shared.remove(self)
        player.onChange = nil
        interface = nil; home = nil; reciterTemplate = nil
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
            if !self.player.hasPlayed { self.start(surah: 1) } else if self.player.current != nil { self.player.resume(); self.showNowPlaying() } else { self.start(surah: last.surah, ayah: last.ayah) }
        })
        let picks: [(Int, Int)] = [(1, 1), (36, 1), (55, 1), (18, 1), (67, 1)]
        for (s, a) in picks {
            let su = CarCatalog.surah(s)
            out.append(gridButton([su.en, "Surah \(s)"], CarArt.thumb(surah: s, side: 160)) { [weak self] in self?.start(surah: s, ayah: a) })
        }
        out.append(gridButton(["Juz Amma", "Juz 30"], CarArt.thumb(surah: 78, side: 160)) { [weak self] in self?.start(surah: 78, ayah: 1) })
        out.append(gridButton(["Ayat al-Kursi", "2:255"], CarArt.thumb(surah: 2, side: 160)) { [weak self] in self?.start(surah: 2, ayah: 255) })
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
        let item = CPListItem(text: s.en, detailText: "\(s.me) · \(s.c) verses · \(s.place)", image: CarArt.thumb(surah: s.n, side: 96))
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
            let item = CPListItem(text: "Juz \(idx + 1)", detailText: "\(s.en) \(start.0):\(start.1)", image: CarArt.thumb(surah: start.0, side: 96))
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

    // MARK: Reciters
    private func reciterItems(_ list: [CarReciter]) -> [CPListItem] {
        list.map { r in
            let item = CPListItem(text: r.name, detailText: r.id == player.reciter.id ? "Current reciter" : nil)
            item.isPlaying = r.id == player.reciter.id
            item.handler = { [weak self] _, done in
                guard let self else { done(); return }
                self.player.setReciter(r)
                self.refreshReciters()
                if self.interface?.topTemplate !== self.reciterTemplate, self.interface?.topTemplate is CPListTemplate {
                    // opened from Now Playing: go back to it
                    self.interface?.popTemplate(animated: true, completion: nil)
                }
                done()
            }
            return item
        }
    }

    private func recitersTemplate() -> CPListTemplate {
        let t = CPListTemplate(title: "Reciters", sections: [CPListSection(items: [CPListItem(text: "Loading…", detailText: nil)])])
        t.tabTitle = "Reciters"
        t.tabImage = UIImage(systemName: "person.wave.2.fill") ?? UIImage()
        return t
    }

    private func refreshReciters() {
        Task { [weak self] in
            guard let self else { return }
            let list = await CarData.shared.reciters()
            let maxItems = max(12, CPListTemplate.maximumItemCount)
            // the chosen reciter first, then the rest
            let sorted = list.filter { $0.id == self.player.reciter.id } + list.filter { $0.id != self.player.reciter.id }
            self.reciterTemplate?.updateSections([CPListSection(items: Array(self.reciterItems(sorted).prefix(maxItems)))])
        }
    }

    // MARK: Now Playing buttons (repeat verse, speed, reciter)
    private func refreshNowPlayingButtons() {
        let rep = CPNowPlayingImageButton(image: UIImage(systemName: "repeat.1") ?? UIImage()) { [weak self] button in
            guard let self else { return }
            self.player.repeatVerse.toggle()
            button.isSelected = self.player.repeatVerse
        }
        rep.isSelected = player.repeatVerse
        let rate = CPNowPlayingPlaybackRateButton { [weak self] _ in
            guard let self else { return }
            let steps: [Float] = [1, 1.25, 1.5, 0.75]
            let i = steps.firstIndex(of: self.player.rate) ?? 0
            self.player.setRate(steps[(i + 1) % steps.count])
        }
        let rec = CPNowPlayingImageButton(image: UIImage(systemName: "mic.fill") ?? UIImage()) { [weak self] _ in
            guard let self else { return }
            let list = CPListTemplate(title: "Reciter", sections: [CPListSection(items: [CPListItem(text: "Loading…", detailText: nil)])])
            self.interface?.pushTemplate(list, animated: true, completion: nil)
            Task {
                let all = await CarData.shared.reciters()
                let items = self.reciterItems(all)
                list.updateSections([CPListSection(items: Array(items.prefix(max(12, CPListTemplate.maximumItemCount))))])
            }
        }
        CPNowPlayingTemplate.shared.updateNowPlayingButtons([rep, rate, rec])
    }

    // MARK: Up Next
    public func nowPlayingTemplateUpNextButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        let max = Swift.max(12, CPListTemplate.maximumItemCount)
        let items: [CPListItem] = player.upcoming(Swift.min(max, 20)).map { e in
            let s = CarCatalog.surah(e.surah)
            let item = CPListItem(text: self.player.title(e), detailText: s.me, image: CarArt.thumb(surah: e.surah, side: 96))
            item.handler = { [weak self] _, done in self?.player.jump(to: e); self?.interface?.popTemplate(animated: true, completion: nil); done() }
            return item
        }
        let list = CPListTemplate(title: "Up Next", sections: [CPListSection(items: items)])
        interface?.pushTemplate(list, animated: true, completion: nil)
    }

    public func nowPlayingTemplateAlbumArtistButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {}
}
