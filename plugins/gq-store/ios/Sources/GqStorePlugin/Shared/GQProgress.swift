import Foundation

/// Progress through each surah: which verses were read or heard. One record that every device and the account share.
///
///   z, s[surah] = (e, k, b)
///   b  the verses done this time round, one bit per verse (verse 1 is the lowest bit of the first byte), base64, no trailing zero bytes
///   k  which time round this is: starting a finished surah again is the next round, with no verses done yet
///   e  when the surah was last reset (ms, 0 = never); z the same for "reset all"
///
/// Two records are joined without losing a verse: a later reset wins, then a later round, and in the same round the verses are added together.
/// Nothing here draws, stores or sends anything. The same file is in every Apple app, and the same rules are in the web and Android apps.
struct GQProgress {
    static let verses = [7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6]

    struct Surah: Codable, Equatable { var e: Double = 0; var k = 1; var b = "" }
    struct Record: Codable, Equatable { var z: Double = 0; var s: [String: Surah] = [:] }
    typealias How = [String: [String: String]]          // surah -> "r" read, "l" listened, "u" meaning -> verses
    struct Fresh: Codable, Equatable { var s: [String: Surah] = [:]; var m: How? = nil }
    struct State: Codable, Equatable { var z: Double = 0; var s: [String: Surah] = [:]; var m: How? = nil; var own: String? = nil; var dirty: Bool? = nil; var fresh: Fresh? = nil }
    enum Mark { case none, new, finished, again }
    struct Sent { var record: Record; var how: How; fileprivate var rev: Int }
    struct Snapshot { fileprivate var s: [String: Surah]; fileprivate var fresh: Fresh? }

    private(set) var state: State
    var now: () -> Double = { (Date().timeIntervalSince1970 * 1000).rounded(.down) }
    private var again: [Int: String] = [:]              // verses done of a surah that is already finished: verses 1 and 2 again mean a new round
    private var last: [Int: Int] = [:]                 // the verse that finished a surah: its translation, or a repeat of it, right after is not the start of a new round
    private var rev = 0

    init(_ saved: State? = nil) { state = saved ?? State() }
    init(json: Data?) { self.init(json.flatMap { try? JSONDecoder().decode(State.self, from: $0) }) }
    var json: Data? { try? JSONEncoder().encode(state) }

    // MARK: sets of verses
    static func bytes(_ b: String) -> [UInt8] { Data(base64Encoded: b).map(Array.init) ?? [] }
    static func pack(_ x: [UInt8]) -> String { var x = x; while x.last == 0 { x.removeLast() }; return Data(x).base64EncodedString() }
    static func has(_ b: String, _ a: Int) -> Bool { let x = bytes(b), i = (a - 1) >> 3; return a >= 1 && i < x.count && x[i] & (1 << UInt8((a - 1) & 7)) != 0 }
    static func add(_ b: String, _ a: Int) -> String { var x = bytes(b); let i = (a - 1) >> 3; while x.count <= i { x.append(0) }; x[i] |= 1 << UInt8((a - 1) & 7); return pack(x) }
    static func count(_ b: String) -> Int { bytes(b).reduce(0) { $0 + $1.nonzeroBitCount } }
    static func union(_ a: String, _ b: String) -> String { var x = bytes(a); let y = bytes(b); while x.count < y.count { x.append(0) }; for i in y.indices { x[i] |= y[i] }; return pack(x) }
    static func all(_ n: Int) -> String { var x = [UInt8](repeating: 0, count: (verses[n - 1] + 7) / 8); for i in 0..<verses[n - 1] { x[i >> 3] |= 1 << UInt8(i & 7) }; return pack(x) }

    // MARK: joining
    static func join(_ a: Record, _ b: Record) -> Record {
        var out = Record(z: max(a.z, b.z))
        for n in Set(a.s.keys).union(b.s.keys) {
            let j: Surah
            if let x = a.s[n], let y = b.s[n] { j = x.e != y.e ? (x.e > y.e ? x : y) : x.k != y.k ? (x.k > y.k ? x : y) : Surah(e: x.e, k: x.k, b: union(x.b, y.b)) } else { j = (a.s[n] ?? b.s[n])! }
            if j.e >= out.z { out.s[n] = j }
        }
        return out
    }
    /// What was done with nobody signed in goes into the account that signs in, also into surahs that account has reset or started again since.
    static func adopt(_ mine: [String: Surah], _ account: Record) -> Record {
        var fit = Record(z: account.z)
        for (n, x) in mine where x.k > 1 || !x.b.isEmpty { let y = account.s[n]; fit.s[n] = Surah(e: max(fit.z, y?.e ?? 0), k: max(x.k, y?.k ?? 1), b: x.b) }
        return join(fit, account)
    }

    // MARK: reading it
    private func at(_ n: Int) -> Surah { state.s["\(n)"] ?? Surah(e: state.z) }
    private static func ok(_ n: Int) -> Bool { n >= 1 && n <= 114 }
    func done(_ n: Int) -> Int { Self.ok(n) ? Self.count(at(n).b) : 0 }
    func left(_ n: Int) -> Int { Self.ok(n) ? Self.verses[n - 1] - done(n) : 0 }
    func part(_ n: Int) -> Double { Self.ok(n) ? Double(done(n)) / Double(Self.verses[n - 1]) : 0 }
    func full(_ n: Int) -> Bool { Self.ok(n) && done(n) >= Self.verses[n - 1] }
    func round(_ n: Int) -> Int { at(n).k }
    /// Finished at least once: starting again does not take it away.
    func finished(_ n: Int) -> Bool { at(n).k > 1 || full(n) }
    func has(_ n: Int, _ a: Int) -> Bool { Self.has(at(n).b, a) }
    /// Surahs finished, verses done at least once, and that as a part of the Quran.
    var total: (finished: Int, verses: Int, part: Double) {
        var f = 0, v = 0
        for n in 1...114 { if finished(n) { f += 1; v += Self.verses[n - 1] } else { v += done(n) } }
        return (f, v, Double(v) / 6236)
    }
    var owner: String { state.own ?? "" }
    var dirty: Bool { state.dirty ?? false }

    // MARK: changing it
    private static func put(_ s: inout [String: Surah], _ m: inout How?, _ z: Double, _ n: Int, _ a: Int, _ how: String?) {
        var x = s["\(n)"] ?? Surah(e: z); x.b = add(x.b, a); s["\(n)"] = x
        note(&m, n, a, how)
    }
    /// For the totals only; goes along with the next send.
    private static func note(_ m: inout How?, _ n: Int, _ a: Int, _ how: String?) {
        if let how { var all = m ?? [:]; all["\(n)", default: [:]][how] = add(all["\(n)"]?[how] ?? "", a); m = all }
    }
    private mutating func put(_ n: Int, _ a: Int, _ how: String?) {
        Self.put(&state.s, &state.m, state.z, n, a, how)
        if var f = state.fresh { Self.put(&f.s, &f.m, 0, n, a, how); state.fresh = f }
    }
    private mutating func changed() { state.dirty = true; rev += 1 }
    private mutating func next(_ n: Int) {
        let x = at(n); state.s["\(n)"] = Surah(e: x.e, k: x.k + 1)
        if let f = state.fresh?.s["\(n)"], Self.count(f.b) >= Self.verses[n - 1] { state.fresh?.s["\(n)"] = Surah(k: f.k + 1) }
        again[n] = nil
    }
    /// A verse was read ("r"), heard ("l") or its meaning was ("u").
    @discardableResult mutating func mark(_ n: Int, _ a: Int, _ how: String?) -> Mark {
        guard Self.ok(n), a >= 1, a <= Self.verses[n - 1] else { return .none }
        if full(n) {
            if last[n] == a { Self.note(&state.m, n, a, how); return .none }
            last[n] = nil
            let g = Self.add(again[n] ?? "", a); again[n] = g
            guard Self.has(g, 1), Self.has(g, 2) else { Self.note(&state.m, n, a, how); return .none }
            next(n)
            for i in 1...Self.verses[n - 1] where Self.has(g, i) { put(n, i, how) }
            changed(); if full(n) { last[n] = a }
            return full(n) ? .finished : .again
        }
        if has(n, a) { Self.note(&state.m, n, a, how); return .none }
        put(n, a, how); changed(); if full(n) { last[n] = a }
        return full(n) ? .finished : .new
    }
    mutating func markAll(_ n: Int) {
        let x = at(n); state.s["\(n)"] = Surah(e: x.e, k: x.k, b: Self.all(n))
        if state.fresh != nil { state.fresh!.s["\(n)"] = Surah(k: state.fresh!.s["\(n)"]?.k ?? 1, b: Self.all(n)) }
        again[n] = nil; changed()
    }
    mutating func startAgain(_ n: Int) { guard full(n) else { return }; next(n); changed() }
    mutating func reset(_ n: Int) {
        state.s["\(n)"] = Surah(e: max(now(), at(n).e + 1, state.z + 1)); state.m?["\(n)"] = nil
        state.fresh?.s["\(n)"] = nil; state.fresh?.m?["\(n)"] = nil; again[n] = nil; changed()
    }
    mutating func resetAll() {
        state.z = max(now(), state.z + 1, (state.s.values.map(\.e).max() ?? -1) + 1); state.s = [:]; state.m = [:]
        if state.fresh != nil { state.fresh = Fresh() }
        again = [:]; changed()
    }
    /// Undo: `before` is `snapshot` from before the change. What changed since is put back as a newer reset, so every device follows.
    var snapshot: Snapshot { Snapshot(s: state.s, fresh: state.fresh) }
    mutating func restore(_ before: Snapshot) {
        let t = max(now(), state.z + 1)
        for n in Set(before.s.keys).union(state.s.keys) where before.s[n] != state.s[n] {
            let x = before.s[n] ?? Surah(); state.s[n] = Surah(e: max(t, (state.s[n]?.e ?? 0) + 1), k: x.k, b: x.b)
        }
        if state.fresh != nil, let f = before.fresh { state.fresh = f }
        again = [:]; changed()
    }

    // MARK: whose it is
    mutating func signedOut() { if !owner.isEmpty, state.fresh == nil { state.fresh = Fresh(); rev += 1 } }
    /// Someone signed in and `account` is what the server has. The same person: everything joins. Somebody else: only what was done since the last sign-out.
    mutating func signedIn(_ id: String, _ account: Record?) {
        let acc = Self.join(account ?? Record(), Record()), mine: Record
        if owner == id { mine = Self.join(Record(z: state.z, s: state.s), acc) } else {
            mine = Self.adopt(owner.isEmpty ? state.s : state.fresh?.s ?? [:], acc)
            if !owner.isEmpty { state.m = state.fresh?.m ?? [:] }
        }
        state.z = mine.z; state.s = mine.s; state.own = id; state.fresh = nil; again = [:]; changed()
    }

    // MARK: sending: take() before the request, then took(answer) or failed(). Only the signed-in owner sends or asks, so from here on nothing counts as
    // "done since signing out" any more: kept, it would go to whoever signs in next.
    mutating func take() -> Sent { state.fresh = nil; let t = Sent(record: Record(z: state.z, s: state.s), how: state.m ?? [:], rev: rev); state.m = [:]; return t }
    /// True when something changed here.
    @discardableResult mutating func took(_ t: Sent, _ answer: Record) -> Bool { adoptAnswer(answer, same: t.rev == rev) }
    @discardableResult mutating func got(_ answer: Record) -> Bool { state.fresh = nil; return adoptAnswer(answer, same: !dirty) }
    private mutating func adoptAnswer(_ answer: Record, same: Bool) -> Bool {
        let was = Record(z: state.z, s: state.s), clean = Self.join(answer, Record()), to = same ? clean : Self.join(clean, was)
        if same { state.dirty = false }
        state.z = to.z; state.s = to.s
        return to != was
    }
    /// Another copy on the same device: the reader and the car and widget part of one app each keep one. `leads`: the other one is the reader, which knows
    /// who is signed in. How verses were done is not taken over, so nothing is counted twice. True when something changed here.
    @discardableResult mutating func absorb(_ o: State, leads: Bool) -> Bool {
        let was = state, isDirty = (state.dirty ?? false) || (o.dirty ?? false)
        if (o.own ?? "") != owner {
            guard leads else { return false }
            state = State(z: o.z, s: o.s, m: [:], own: o.own, dirty: o.dirty, fresh: o.fresh.map { Fresh(s: $0.s) }); again = [:]
        } else {
            let l = leads ? o : state, f = leads ? state : o; var fresh: Fresh? = nil
            if let lf = l.fresh {
                var x = Fresh(s: lf.s, m: state.fresh?.m)
                for (n, v) in f.fresh?.s ?? [:] where (f.s[n]?.e ?? f.z) >= max(l.z, l.s[n]?.e ?? 0) { x.s[n] = x.s[n].map { Self.join(Record(s: [n: $0]), Record(s: [n: v])).s[n]! } ?? v }
                fresh = x
            }
            let j = Self.join(Record(z: state.z, s: state.s), Record(z: o.z, s: o.s))
            state.z = j.z; state.s = j.s; state.fresh = fresh; state.dirty = isDirty
        }
        if was.z == state.z, was.s == state.s, (was.own ?? "") == owner, was.fresh?.s == state.fresh?.s { return false }
        rev += 1; return true
    }
    mutating func failed(_ t: Sent) {
        var m = state.m ?? [:]
        for (n, v) in t.how { for (h, b) in v { m[n, default: [:]][h] = Self.union(m[n]?[h] ?? "", b) } }
        state.m = m
    }
}
