import Foundation
import Capacitor

/// Two small jobs for the offline library on iPhone and iPad:
///  - excludeFromBackup: saved recitations and fonts are large and can be downloaded again, so they must not go into the iCloud backup.
///  - freeSpace: the real free disk space, for the "space left" line in the Offline library.
@objc(GqStorePlugin)
public class GqStorePlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "GqStorePlugin"
    public let jsName = "GqStore"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "excludeFromBackup", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "freeSpace", returnType: CAPPluginReturnPromise)
    ]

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
