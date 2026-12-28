#if canImport(AVFoundation)
import AVFoundation

/// Any file the phone can play, and voice messages in Ogg Opus: 16 kHz mono, turned into that while it is read.
public enum SoundFile {
    /// Reads all of it into `to`. Throws `file_unreadable` or `file_long`. Run it away from the screen's thread.
    public static func read(_ url: URL, into to: FileSpeech) async throws {
        // A file in the cloud comes down first.
        var trouble: NSError?; NSFileCoordinator().coordinate(readingItemAt: url, options: .withoutChanges, error: &trouble) { _ in }
        guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 0, size <= FileSpeech.largest else { throw BackendError("file_unreadable") }
        if let all = try? Data(contentsOf: url, options: .mappedIfSafe), Ogg.looks(all) { try opus(Ogg(all), into: to) } else { try await track(url, into: to) }
        to.end()
    }
    private static func track(_ url: URL, into to: FileSpeech) async throws {
        // Without this the length of some MP3 files is only a guess.
        let asset = AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let track = try? await asset.loadTracks(withMediaType: .audio).first else { throw BackendError("file_unreadable") }
        if let length = try? await asset.load(.duration).seconds, length.isFinite, FileSpeech.long(length) { throw BackendError("file_long") }
        let out = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 16000, AVNumberOfChannelsKey: 1,
            AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false, AVLinearPCMIsBigEndianKey: false, AVLinearPCMIsNonInterleaved: false,
        ])
        out.alwaysCopiesSampleData = false
        guard let reader = try? AVAssetReader(asset: asset), reader.canAdd(out) else { throw BackendError("file_unreadable") }
        reader.add(out)
        guard reader.startReading() else { throw BackendError("file_unreadable") }
        defer { reader.cancelReading() }
        while let part = out.copyNextSampleBuffer() {
            try Task.checkCancellation()
            guard let block = CMSampleBufferGetDataBuffer(part) else { continue }
            var sound = [Int16](repeating: 0, count: CMBlockBufferGetDataLength(block) / 2)
            if sound.isEmpty { continue }
            let done = sound.withUnsafeMutableBytes { CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: $0.count, destination: $0.baseAddress!) }
            guard done == kCMBlockBufferNoErr else { throw BackendError("file_unreadable") }
            guard to.hear(sound) else { throw BackendError("file_long") }
        }
        guard reader.status == .completed else { throw BackendError("file_unreadable") }
    }
    private static func opus(_ file: Ogg, into to: FileSpeech) throws {
        var at = 0, skip = file.skip / 3 // 48 000 a second there, 16 000 here
        while at < file.packets.count {
            // The decoder is told once how much sound is in a packet, so a file that changes it gets another decoder.
            let each = Ogg.length(file.packets[at]), end = file.packets[at...].firstIndex { Ogg.length($0) != each } ?? file.packets.count
            try decode(file.packets[at..<end], each ?? 0, file.channels) { sound in
                let cut = min(skip, sound.count); skip -= cut
                guard to.hear(Array(sound[cut...])) else { throw BackendError("file_long") }
            }
            at = end
        }
    }
    private static func decode(_ packets: ArraySlice<[UInt8]>, _ each: Int, _ channels: Int, _ hear: (UnsafeBufferPointer<Int16>) throws -> Void) throws {
        var kind = AudioStreamBasicDescription(mSampleRate: 48000, mFormatID: kAudioFormatOpus, mFormatFlags: 0, mBytesPerPacket: 0, mFramesPerPacket: UInt32(each), mBytesPerFrame: 0, mChannelsPerFrame: UInt32(channels), mBitsPerChannel: 0, mReserved: 0)
        let most = packets.map(\.count).max() ?? 0
        guard most > 0, let from = AVAudioFormat(streamDescription: &kind), let into = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true),
              let converter = AVAudioConverter(from: from, to: into), let out = AVAudioPCMBuffer(pcmFormat: into, frameCapacity: 16000) else { throw BackendError("file_unreadable") }
        converter.downmix = true // otherwise only the left side is heard
        let one = AVAudioCompressedBuffer(format: from, packetCapacity: 1, maximumPacketSize: most)
        var next = packets.startIndex
        while true {
            try Task.checkCancellation()
            var trouble: NSError?
            let how = converter.convert(to: out, error: &trouble) { _, status in
                guard next < packets.endIndex else { status.pointee = .endOfStream; return nil }
                let p = packets[next]; next += 1
                p.withUnsafeBytes { one.data.copyMemory(from: $0.baseAddress!, byteCount: p.count) }
                one.packetDescriptions?.pointee = AudioStreamPacketDescription(mStartOffset: 0, mVariableFramesInPacket: 0, mDataByteSize: UInt32(p.count))
                one.packetCount = 1; one.byteLength = UInt32(p.count); status.pointee = .haveData
                return one
            }
            guard how != .error, let p = out.int16ChannelData?[0] else { throw BackendError("file_unreadable") }
            if out.frameLength > 0 { try hear(UnsafeBufferPointer(start: p, count: Int(out.frameLength))) }
            if how == .endOfStream || out.frameLength == 0 { return }
        }
    }
}
#endif
