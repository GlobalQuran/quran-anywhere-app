import AVFoundation
import MediaToolbox

/// How loud the voice is right now, and the shape of its waveform, read from the audio as it plays (an audio tap on each verse's file),
/// so the Now Playing picture can move with the recitation like the Listen view's Ripples (which uses the web's AnalyserNode the same way).
/// Written on the audio thread and only read for drawing: a stale value costs nothing.
enum CarLevel {
    /// 0…1, the RMS of the last buffer (the reader multiplies it by 3.4 the same way).
    static var level: Float = 0
    /// 64 samples of the last buffer, -1…1.
    static var wave = [Float](repeating: 0, count: 64)

    static func attach(to item: AVPlayerItem) {
        Task {
            guard let track = try? await item.asset.loadTracks(withMediaType: .audio).first else { return }
            var callbacks = MTAudioProcessingTapCallbacks(
                version: kMTAudioProcessingTapCallbacksVersion_0, clientInfo: nil,
                init: nil, finalize: nil, prepare: nil, unprepare: nil, process: process)
            var tap: MTAudioProcessingTap?
            guard MTAudioProcessingTapCreate(kCFAllocatorDefault, &callbacks, kMTAudioProcessingTapCreationFlag_PostEffects, &tap) == noErr, let tap else { return }
            let params = AVMutableAudioMixInputParameters(track: track)
            params.audioTapProcessor = tap
            let mix = AVMutableAudioMix()
            mix.inputParameters = [params]
            await MainActor.run { item.audioMix = mix }
        }
    }

    private static let process: MTAudioProcessingTapProcessCallback = { tap, frames, _, buffers, framesOut, flagsOut in
        guard MTAudioProcessingTapGetSourceAudio(tap, frames, buffers, flagsOut, nil, framesOut) == noErr else { return }
        let list = UnsafeMutableAudioBufferListPointer(buffers)
        guard let b = list.first, let data = b.mData else { return }
        let count = Int(b.mDataByteSize) / MemoryLayout<Float>.size
        guard count > 0 else { return }
        let p = data.assumingMemoryBound(to: Float.self)
        var sum: Float = 0, i = 0
        while i < count { sum += p[i] * p[i]; i += 2 }
        level = (sum / Float((count + 1) / 2)).squareRoot()
        let step = max(1, count / 64)
        var w = wave
        for k in 0..<64 { w[k] = p[min(count - 1, k * step)] }
        wave = w
    }
}
