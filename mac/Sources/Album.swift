import Foundation

/// One FLAC or MP3 file to send: where it is, and where it goes under the phone's Music folder.
struct Track: Sendable {
    let file: URL
    let path: String
    let coverFile: URL?
}

enum Albums {
    /// Every FLAC and MP3 file in a dropped folder or file. The folder's name becomes the album folder.
    static func tracks(in item: URL) -> [Track] {
        let item = item.standardizedFileURL
        var isFolder: ObjCBool = false
        guard FileManager.default.fileExists(atPath: item.path, isDirectory: &isFolder) else { return [] }
        if !isFolder.boolValue {
            guard isAudio(item) else { return [] }
            let folder = item.deletingLastPathComponent()
            return [Track(file: item, path: join([folder.lastPathComponent, item.lastPathComponent]),
                          coverFile: cover(in: folder))]
        }
        guard let walker = FileManager.default.enumerator(
            at: item, includingPropertiesForKeys: nil, options: [.skipsHiddenFiles]) else { return [] }
        let depth = item.pathComponents.count
        var found: [Track] = []
        for case let file as URL in walker where isAudio(file) {
            let inside = Array(file.standardizedFileURL.pathComponents.dropFirst(depth))
            let folder = file.deletingLastPathComponent()
            // The phone takes two levels under the album folder; deeper ones are folded together.
            var parts = [item.lastPathComponent] + inside
            if parts.count > 4 { parts = Array(parts.prefix(2)) + Array(parts.suffix(2)) }
            found.append(Track(file: file, path: join(parts), coverFile: cover(in: folder) ?? cover(in: item)))
        }
        return found.sorted { $0.path.localizedStandardCompare($1.path) == .orderedAscending }
    }

    static func isAudio(_ url: URL) -> Bool { ["flac", "mp3"].contains(url.pathExtension.lowercased()) }

    /// Names with characters the phone refuses are made safe.
    private static func join(_ parts: [String]) -> String {
        parts.map { part in
            var name = String(part.map { "\\/:*?\"<>|".contains($0) || $0 < " " ? "_" : $0 })
            while name.hasPrefix(".") { name.removeFirst() }
            if name.utf16.count > 120 {
                let ext = (name as NSString).pathExtension
                name = String(name.prefix(50)) + (ext.isEmpty ? "" : "." + ext)
            }
            return name.trimmingCharacters(in: .whitespaces).isEmpty ? "_" : name
        }.joined(separator: "/")
    }

    private static func cover(in folder: URL) -> URL? {
        let files = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        for name in ["cover", "folder", "front"] {
            if let hit = files.first(where: {
                $0.deletingPathExtension().lastPathComponent.lowercased() == name
                    && ["jpg", "jpeg", "png"].contains($0.pathExtension.lowercased())
            }) { return hit }
        }
        return nil
    }

    /// The bytes to send. Android does not let the app save loose pictures in Music, so a folder's cover
    /// is put inside the copy of each track that has no picture. The audio and your files are unchanged.
    static func payload(for track: Track) throws -> Data {
        let data = try Data(contentsOf: track.file, options: .mappedIfSafe)
        guard let coverFile = track.coverFile, let picture = try? Data(contentsOf: coverFile),
              picture.count < 8_000_000 else { return data }
        let png = coverFile.pathExtension.lowercased() == "png"
        let withCover = track.file.pathExtension.lowercased() == "mp3"
            ? embedMp3(picture, png: png, into: data)
            : embed(picture, png: png, into: data)
        return withCover ?? data
    }

    /// `data` with an ID3 front-cover (APIC) frame, or nil if it has one or its tag cannot safely be
    /// rewritten.
    static func embedMp3(_ picture: Data, png: Bool, into data: Data) -> Data? {
        let file = [UInt8](data)
        guard file.count > 128 else { return nil }
        func syncsafe(_ value: Int) -> [UInt8] { [21, 14, 7, 0].map { UInt8((value >> $0) & 0x7F) } }
        var version: UInt8 = 3
        var frames: [UInt8] = []
        var audio = 0
        if Array(file[0..<3]) == Array("ID3".utf8) {
            version = file[3]
            // Flags mean unsynchronisation, an extended header or a footer: leave those alone.
            guard version == 3 || version == 4, file[5] == 0 else { return nil }
            audio = 10 + file[6..<10].reduce(0) { $0 << 7 | Int($1) }
            guard audio <= file.count else { return nil }
            var at = 10
            while at + 10 <= audio, file[at] != 0 {
                if Array(file[at..<at + 4]) == Array("APIC".utf8) { return nil }
                let size = file[at + 4..<at + 8].reduce(0) { $0 << (version == 4 ? 7 : 8) | Int($1) }
                guard at + 10 + size <= audio else { return nil }
                at += 10 + size
            }
            frames = Array(file[10..<at])
        } else if Array(file[(file.count - 128)..<(file.count - 125)]) == Array("TAG".utf8) {
            // Only an old-style tag at the end: a new tag in front would hide its title and artist.
            return nil
        }
        var body: [UInt8] = [0]
        body += Array((png ? "image/png" : "image/jpeg").utf8) + [0, 3, 0]
        body += [UInt8](picture)
        let size = version == 4 ? syncsafe(body.count)
            : [24, 16, 8, 0].map { UInt8(truncatingIfNeeded: body.count >> $0) }
        frames += Array("APIC".utf8) + size + [0, 0] + body
        var out = Array("ID3".utf8) + [version, 0, 0] + syncsafe(frames.count) + frames
        out += file[audio...]
        return Data(out)
    }

    /// `data` with a front-cover PICTURE block after STREAMINFO, or nil if it has one or is not plain FLAC.
    static func embed(_ picture: Data, png: Bool, into data: Data) -> Data? {
        let bytes = data.startIndex
        guard data.count > 8, data.prefix(4) == Data("fLaC".utf8) else { return nil }
        var offset = 4
        var afterFirst = 0
        var lastHeader = 0
        while true {
            guard offset + 4 <= data.count else { return nil }
            let header = data[bytes + offset]
            let type = header & 0x7F
            let length = (1...3).reduce(0) { $0 << 8 | Int(data[bytes + offset + $1]) }
            if type == 6 { return nil }
            lastHeader = offset
            offset += 4 + length
            if afterFirst == 0 { afterFirst = offset }
            if header & 0x80 != 0 { break }
        }
        guard offset <= data.count else { return nil }

        func number(_ value: Int) -> Data {
            Data([24, 16, 8, 0].map { UInt8(truncatingIfNeeded: value >> $0) })
        }
        let mime = Data((png ? "image/png" : "image/jpeg").utf8)
        var block = number(3) + number(mime.count) + mime + number(0)
        // Width, height, depth and colour count may be left as unknown.
        block += number(0) + number(0) + number(0) + number(0) + number(picture.count) + picture

        // If STREAMINFO was the only block, the picture becomes the last one.
        let onlyOne = lastHeader == 4
        var header = number(block.count)
        header[header.startIndex] = onlyOne ? 0x86 : 0x06
        var out = Data(data[bytes..<(bytes + afterFirst)])
        if onlyOne { out[out.startIndex + 4] &= 0x7F }
        out += header
        out += block
        out += data[(bytes + afterFirst)...]
        return out
    }
}
