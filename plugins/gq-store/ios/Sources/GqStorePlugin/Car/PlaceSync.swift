import Foundation
import Security

/// Keeps the signed-in person's place in step while the native player is in charge (home screen widgets, car screen), when the reader's
/// own sync may not be running at all. It uses the app's device token (written to the Keychain by `native.js`) and the same endpoint as
/// the reader. It also carries the progress record for `ProgressStore`. Signed out, or offline: it does nothing and everything stays on the device.
actor PlaceSync {
    static let shared = PlaceSync()
    /// `refresh`: the device token it was made from. When somebody else signs in that one changes, and the old person's access must not be used again.
    private var access: (token: String, expires: Date, refresh: String, user: String)?
    private var pending: GqPlace?
    private var sender: Task<Void, Never>?
    private let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral; c.timeoutIntervalForRequest = 8; return URLSession(configuration: c)
    }()
    /// A local login service may be named for testing (only on this machine); otherwise the real one.
    private var base: String {
        let dev = GqShared.defaults.string(forKey: "gqw.auth") ?? ""
        if let u = URL(string: dev), u.host == "localhost" || u.host == "127.0.0.1" { return dev }
        return "https://api-login.globalquran.com"
    }

    private func refreshToken() -> String? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: "gq.device",
                                kSecAttrSynchronizable as String: kSecAttrSynchronizableAny, kSecReturnData as String: true,
                                kSecMatchLimit as String: kSecMatchLimitOne]
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data,
              let j = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        return j["refresh"] as? String
    }

    private func call(_ method: String, _ path: String, body: Data? = nil, token: String? = nil) async -> Data? {
        guard let url = URL(string: base + path) else { return nil }
        var r = URLRequest(url: url)
        r.httpMethod = method
        if let t = token { r.setValue("Bearer " + t, forHTTPHeaderField: "Authorization") }
        if let b = body { r.setValue("application/json", forHTTPHeaderField: "Content-Type"); r.httpBody = b }
        guard let (data, resp) = try? await session.data(for: r), let code = (resp as? HTTPURLResponse)?.statusCode else { return nil }
        if code == 401 { access = nil }
        return code == 200 ? data : nil
    }
    private func call(_ method: String, _ path: String, json: [String: Any]?, token: String? = nil) async -> [String: Any]? {
        guard let d = await call(method, path, body: json.flatMap { try? JSONSerialization.data(withJSONObject: $0) }, token: token) else { return nil }
        return try? JSONSerialization.jsonObject(with: d) as? [String: Any]
    }

    private func token() async -> String? { await signedIn()?.token }
    private func signedIn() async -> (token: String, user: String)? {
        // the Keychain is asked every time, so signing out in the app stops this at once
        guard let refresh = refreshToken() else { access = nil; return nil }
        if let a = access, a.refresh == refresh, a.expires.timeIntervalSinceNow > 60 { return (a.token, a.user) }
        guard let j = await call("POST", "/api/gq/app/refresh", json: ["refresh_token": refresh]), let t = j["token"] as? String else { return nil }
        let user = (j["user"] as? [String: Any])?["user_id"].map { "\($0)" } ?? ""
        access = (t, Date().addingTimeInterval((j["expires_in"] as? Double) ?? 600), refresh, user)
        return (t, user)
    }

    // MARK: progress through the surahs (ProgressStore)
    struct ProgressBody: Encodable { var z: Double; var s: [String: GQProgress.Surah]; var m: GQProgress.How; var app: String; var stats: Bool }
    /// The person this device is signed in as; nil when signed out or unreachable.
    func user() async -> String? { await signedIn().flatMap { $0.user.isEmpty ? nil : $0.user } }
    /// This person's record in the account, after adding `send` to it. Nil when it did not work, or when somebody else has signed in meanwhile.
    func progress(of user: String, send: ProgressBody? = nil) async -> GQProgress.Record? {
        guard let a = await signedIn(), a.user == user else { return nil }
        let body = send.flatMap { try? JSONEncoder().encode($0) }
        if send != nil, body == nil { return nil }
        guard let d = await call(body == nil ? "GET" : "PUT", "/api/gq/progress", body: body, token: a.token) else { return nil }
        return try? JSONDecoder().decode(GQProgress.Record.self, from: d)
    }

    /// The account's place, with the time the account was last written.
    func fetch() async -> GqPlace? {
        guard let t = await token(), let j = await call("GET", "/api/gq/sync", json: nil, token: t),
              let data = j["data"] as? [String: Any], let ref = data["pos"] as? String else { return nil }
        let f = ISO8601DateFormatter(); f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let when = (j["updated_at"] as? String).flatMap { f.date(from: $0) ?? ISO8601DateFormatter().date(from: $0) }
        return GqPlace(ref: ref, at: (when?.timeIntervalSince1970 ?? 0) * 1000)
    }

    /// Sends the newest place a few seconds from now (verses change every few seconds while listening), or at once.
    func send(_ place: GqPlace, now: Bool = false) {
        pending = place
        if now { sender?.cancel(); sender = nil }
        guard sender == nil else { return }
        sender = Task {
            if !now { try? await Task.sleep(nanoseconds: 4_000_000_000) }
            if Task.isCancelled { return }
            await flush()
        }
    }

    private func flush() async {
        sender = nil
        guard let p = pending else { return }
        pending = nil
        guard let t = await token() else { return }
        _ = await call("PUT", "/api/gq/sync", json: ["data": ["pos": p.ref]], token: t)
    }
}
