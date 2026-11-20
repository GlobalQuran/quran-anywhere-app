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
        CAPPluginMethod(name: "webSignIn", returnType: CAPPluginReturnPromise)
    ]

    private var session: ASWebAuthenticationSession?
    private let presenter = SignInPresenter()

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
