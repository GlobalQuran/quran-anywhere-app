import Foundation
import Capacitor
import AuthenticationServices

/// Two small jobs for the offline library on iPhone and iPad:
///  - excludeFromBackup: saved recitations and fonts are large and can be downloaded again, so they must not go into the iCloud backup.
///  - freeSpace: the real free disk space, for the "space left" line in the Offline library.
///  - webSignIn: sign-in in the system's own authentication session (shares the person's Safari logins, hands the result straight back to the app
///    without the "Open in Global Quran?" question that a plain link to the app's own address would raise).
@objc(GqStorePlugin)
public class GqStorePlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "GqStorePlugin"
    public let jsName = "GqStore"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "excludeFromBackup", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "freeSpace", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "webSignIn", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "carSync", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "carPause", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "widgetSync", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "widgetState", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "widgetSaved", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "progressSync", returnType: CAPPluginReturnPromise)
    ]

    private var session: ASWebAuthenticationSession?
    private let presenter = SignInPresenter()

    public override func load() {
        // CarPlay (listening only): keep the scene delegate in the binary and let the car player tell the reader when it starts, so the two never play together
        _ = GqCarSceneDelegate.self
        DispatchQueue.main.async {
            GqShared.playing = false   // a fresh start: nothing is sounding yet, whatever was shared before
            CarPlayer.shared.onPlay = { [weak self] in self?.notifyListeners("carPlay", data: [:]) }
            CarPlayer.shared.onPlace = { [weak self] p in self?.notifyListeners("nativePlace", data: ["pos": p.ref, "at": p.at]) }
            ProgressStore.shared.onNative = { [weak self] state in self?.notifyListeners("nativeProgress", data: ["state": state]) }
            GqRemote.toReader = { [weak self] cmd, value in self?.notifyListeners("widgetCommand", data: ["command": cmd, "value": value]) }
        }
    }

    /// The reader hands over what the car screen and the home screen widgets show: the place, the player and the language.
    @objc func widgetSync(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            let playing = call.getBool("playing") ?? false
            if playing { CarPlayer.shared.yield() }
            GqRemote.readerPlaying = playing
            // the place is taken only when it is not older than the one here (the car or a widget may have moved on while the page slept)
            if let ref = call.getString("pos"), let at = call.getDouble("at"), let p = GqPlace(ref: ref, at: at), at >= (GqShared.place?.at ?? 0), !(CarPlayer.shared.owns && CarPlayer.shared.isPlaying) {
                GqShared.place = p
            }
            if !CarPlayer.shared.owns || playing {
                GqShared.playing = playing
                GqShared.recited = playing ? call.getString("recited").flatMap { GqPlace(ref: $0) } : nil
                GqShared.speed = call.getDouble("speed") ?? 1
                GqShared.repeatVerse = call.getBool("repeat") ?? false
                if let n = call.getString("reciterName") { GqShared.reciterName = n }
            }
            if let w = call.getObject("words") { GqShared.words = w.compactMapValues { $0 as? String } }
            GqShared.rtl = call.getBool("rtl") ?? false
            GqShared.arabicNames = call.getBool("arabicNames") ?? false
            GqShared.digitZero = call.getInt("zero") ?? 0
            if let t = call.getString("translation") { GqShared.translation = t }
            GqShared.translationRTL = call.getBool("translationRtl") ?? false
            if let bm = call.getArray("saved") as? [String] { GqShared.saved = bm }
            GqShared.defaults.set(call.getString("auth") ?? "", forKey: "gqw.auth")
            if let rtr = call.getString("rtr") {   // a reader that sends both voices (its reciter "" = translation only)
                CarPlayer.shared.adoptVoices(reciter: call.getString("reciter") ?? "", translation: rtr)
            } else {
                CarPlayer.shared.adopt(reciterId: call.getString("reciter"))
            }
            GqShared.reload()
            call.resolve()
        }
    }

    /// What changed natively while the page was away: the place, saves made on a widget, and whether the native player is on.
    @objc func widgetState(_ call: CAPPluginCall) {
        DispatchQueue.main.async {
            var out: [String: Any] = ["saves": GqShared.pendingSaves, "playing": CarPlayer.shared.owns && CarPlayer.shared.isPlaying, "chosen": GqShared.takeChosen()]
            if let p = GqShared.place { out["pos"] = p.ref; out["at"] = p.at }
            call.resolve(out)
        }
    }

    /// The reader has taken over these widget saves.
    @objc func widgetSaved(_ call: CAPPluginCall) {
        var pending = GqShared.pendingSaves
        if let done = call.getObject("saves") { for (k, v) in done where pending[k] == (v as? Bool) { pending[k] = nil } }
        if let bm = call.getArray("saved") as? [String] { GqShared.saved = bm }
        GqShared.pendingSaves = pending
        GqShared.reload()
        call.resolve()
    }

    /// The rings: the reader's record comes in, both are joined here, and the joined one goes back (GQRing.state / GQRing.absorb in the reader).
    @objc func progressSync(_ call: CAPPluginCall) {
        let state = call.getString("state") ?? "", stats = call.getBool("stats") ?? false
        DispatchQueue.main.async { call.resolve(["state": ProgressStore.shared.absorb(state, stats: stats)]) }
    }

    /// The reader says where the person is (surah, verse) and which reciter, so CarPlay's "Continue" picks up from there.
    @objc func carSync(_ call: CAPPluginCall) {
        let s = call.getInt("surah") ?? 0, a = call.getInt("ayah") ?? 0, r = call.getString("reciter")
        DispatchQueue.main.async { CarPlayer.shared.adopt(surah: s, ayah: a, reciterId: r); call.resolve() }
    }

    /// The reader started playing: the car player stops.
    @objc func carPause(_ call: CAPPluginCall) {
        DispatchQueue.main.async { GqRemote.readerPlaying = true; CarPlayer.shared.yield(); call.resolve() }
    }

    @objc func webSignIn(_ call: CAPPluginCall) {
        guard let text = call.getString("url"), let url = URL(string: text), url.scheme == "https" || url.scheme == "http",
              let scheme = call.getString("scheme"), !scheme.isEmpty else { call.reject("url and scheme are required"); return }
        DispatchQueue.main.async {
            self.presenter.plugin = self
            let s = ASWebAuthenticationSession(url: url, callbackURLScheme: scheme) { [weak self] callback, error in
                self?.session = nil
                if let e = error as? ASWebAuthenticationSessionError, e.code == .canceledLogin { call.reject("cancelled"); return }
                if let error = error { call.reject(error.localizedDescription); return }
                call.resolve(["url": callback?.absoluteString ?? ""])
            }
            s.presentationContextProvider = self.presenter
            s.prefersEphemeralWebBrowserSession = false
            self.session = s
            if !s.start() { self.session = nil; call.reject("could not open the sign-in window") }
        }
    }

    @objc func excludeFromBackup(_ call: CAPPluginCall) {
        guard let path = call.getString("path") else { call.reject("path is required"); return }
        var url = path.hasPrefix("file:") ? (URL(string: path) ?? URL(fileURLWithPath: path)) : URL(fileURLWithPath: path)
        do {
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try url.setResourceValues(values)
            call.resolve()
        } catch {
            call.reject("Could not exclude from backup: \(error.localizedDescription)")
        }
    }

    @objc func freeSpace(_ call: CAPPluginCall) {
        let home = URL(fileURLWithPath: NSHomeDirectory())
        do {
            let v = try home.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeTotalCapacityKey])
            call.resolve([
                "free": Double(v.volumeAvailableCapacityForImportantUsage ?? 0),
                "total": Double(v.volumeTotalCapacity ?? 0)
            ])
        } catch {
            call.reject("Could not read free space: \(error.localizedDescription)")
        }
    }
}

/// Tells the system which window the sign-in sheet belongs to.
final class SignInPresenter: NSObject, ASWebAuthenticationPresentationContextProviding {
    weak var plugin: CAPPlugin?
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        return plugin?.bridge?.viewController?.view.window ?? ASPresentationAnchor()
    }
}
