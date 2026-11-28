import AppIntents
#if !GQ_WIDGET
import GqStorePlugin
#endif

/// The home screen widgets' buttons. This file is compiled into the app and into the widget extension (GQ_WIDGET).
/// The ones that start or stop sound are `AudioPlaybackIntent`s: the system runs them in the app's process, in the background,
/// where `GqRemote` hands them to whoever is reciting. The silent ones (arrows, save) only change what the widgets share.

@available(iOS 17.0, *)
struct GqToggleIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Play or pause"
    static var isDiscoverable: Bool = false
    func perform() async throws -> some IntentResult {
        #if !GQ_WIDGET
        await GqRemote.toggle()
        #endif
        return .result()
    }
}

@available(iOS 17.0, *)
struct GqPlayIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Recite from a verse"
    static var isDiscoverable: Bool = false
    @Parameter(title: "Verse") var verse: String
    init() {}
    init(verse: String) { self.verse = verse }
    func perform() async throws -> some IntentResult {
        #if !GQ_WIDGET
        await GqRemote.play(from: verse)
        #endif
        return .result()
    }
}

@available(iOS 17.0, *)
struct GqNextIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Next verse"
    static var isDiscoverable: Bool = false
    func perform() async throws -> some IntentResult {
        #if !GQ_WIDGET
        await GqRemote.next()
        #endif
        return .result()
    }
}

@available(iOS 17.0, *)
struct GqPreviousIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Previous verse"
    static var isDiscoverable: Bool = false
    func perform() async throws -> some IntentResult {
        #if !GQ_WIDGET
        await GqRemote.previous()
        #endif
        return .result()
    }
}

@available(iOS 17.0, *)
struct GqRepeatIntent: AudioPlaybackIntent {
    static var title: LocalizedStringResource = "Repeat this verse"
    static var isDiscoverable: Bool = false
    func perform() async throws -> some IntentResult {
        #if !GQ_WIDGET
        await GqRemote.toggleRepeat()
        #endif
        return .result()
    }
}

/// The verse widget's arrows: shows another verse, without sound.
@available(iOS 17.0, *)
struct GqBrowseIntent: AppIntent {
    static var title: LocalizedStringResource = "Show another verse"
    static var isDiscoverable: Bool = false
    @Parameter(title: "Verse") var verse: String
    init() {}
    init(verse: String) { self.verse = verse }
    func perform() async throws -> some IntentResult {
        GqShared.browse = GqPlace(ref: verse, at: GqShared.nowMs())
        return .result()
    }
}

/// The verse widget's star: kept here, and added to the saved verses when the app next comes forward.
@available(iOS 17.0, *)
struct GqSaveIntent: AppIntent {
    static var title: LocalizedStringResource = "Save this verse"
    static var isDiscoverable: Bool = false
    @Parameter(title: "Verse") var verse: String
    init() {}
    init(verse: String) { self.verse = verse }
    func perform() async throws -> some IntentResult {
        GqShared.toggleSaved(verse)
        return .result()
    }
}
