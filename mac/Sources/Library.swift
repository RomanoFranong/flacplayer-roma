import SwiftUI

struct RemoteSong: Decodable, Identifiable, Sendable {
    let id: String
    let title: String
    let artist: String
    let album: String
    let albumArtist: String
    let disc: Int
    let track: Int
    let size: Int64
    let format: String
    let deletable: Bool
}

struct RemoteLibrary: Decodable, Sendable {
    let free: Int64
    let total: Int64
    var songs: [RemoteSong]
}

struct Deleted: Decodable, Sendable {
    let deleted: [String]
    let free: Int64
}

/// An album is its name plus its album artist, as on the phone.
struct RemoteAlbum: Identifiable {
    let name: String
    let artist: String
    let songs: [RemoteSong]
    let size: Int64
    var id: String { "\(artist)\u{1}\(name)" }

    static func group(_ songs: [RemoteSong], bySize: Bool) -> [RemoteAlbum] {
        Dictionary(grouping: songs) { [$0.albumArtist, $0.album] }.map { key, songs in
            RemoteAlbum(
                name: key[1], artist: key[0],
                songs: songs.sorted { ($0.disc, $0.track, $0.title) < ($1.disc, $1.track, $1.title) },
                size: songs.reduce(0) { $0 + $1.size })
        }.sorted {
            if bySize && $0.size != $1.size { return $0.size > $1.size }
            return ($0.name.lowercased(), $0.artist) < ($1.name.lowercased(), $1.artist)
        }
    }
}

func songCount(_ count: Int) -> String { count == 1 ? "1 song" : "\(count) songs" }

func weight(_ bytes: Int64) -> String { bytes.formatted(.byteCount(style: .file)) }

struct LibraryView: View {
    @ObservedObject var model: Model
    @State private var bySize = true
    @State private var open: Set<String> = []
    @State private var confirming = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                if let library = model.library {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(weight(library.free)) free of \(weight(library.total))  ·  Music \(weight(library.songs.reduce(0) { $0 + $1.size }))")
                        ProgressView(value: Double(library.total - library.free), total: Double(max(library.total, 1)))
                    }
                }
                Spacer()
                Picker("Sort", selection: $bySize) {
                    Text("Largest").tag(true)
                    Text("Name").tag(false)
                }.pickerStyle(.segmented).labelsHidden().fixedSize()
                Button(model.library == nil ? "Load" : "Refresh") { model.loadLibrary() }
                    .disabled(!model.canConnect)
            }
            List {
                ForEach(RemoteAlbum.group(model.library?.songs ?? [], bySize: bySize)) { album in
                    DisclosureGroup(isExpanded: Binding(
                        get: { open.contains(album.id) },
                        set: { if $0 { open.insert(album.id) } else { open.remove(album.id) } })
                    ) {
                        ForEach(album.songs) { song in
                            row(songs: [song], title: song.title,
                                detail: song.artist == album.artist ? song.format : "\(song.artist) · \(song.format)",
                                size: song.size)
                        }
                    } label: {
                        row(songs: album.songs, title: album.name,
                            detail: "\(album.artist) · \(songCount(album.songs.count))", size: album.size)
                    }
                }
            }
            .frame(minHeight: 300)
            HStack {
                Text(model.message).font(.callout).foregroundStyle(.secondary).lineLimit(3)
                Spacer()
                if model.busy { ProgressView().controlSize(.small) }
                if !model.selected.isEmpty {
                    Text("\(songCount(model.selected.count)), \(weight(model.selectedSize))")
                }
                Button("Delete…", role: .destructive) { confirming = true }
                    .disabled(model.selected.isEmpty || !model.canConnect)
            }
        }
        .confirmationDialog(
            "Delete \(songCount(model.selected.count)) (\(weight(model.selectedSize))) from the phone?",
            isPresented: $confirming
        ) {
            Button("Delete", role: .destructive) { model.delete() }
        } message: {
            Text("This cannot be undone. The phone will ask you to confirm too.")
        }
    }

    private func row(songs: [RemoteSong], title: String, detail: String, size: Int64) -> some View {
        let ids = songs.filter(\.deletable).map(\.id)
        let chosen = ids.filter(model.selected.contains).count
        let icon = chosen == 0 ? "square" : chosen == ids.count ? "checkmark.square.fill" : "minus.square.fill"
        return HStack {
            Button {
                if chosen == ids.count { model.selected.subtract(ids) } else { model.selected.formUnion(ids) }
            } label: {
                Image(systemName: ids.isEmpty ? "lock" : icon).frame(width: 16)
            }
            .buttonStyle(.borderless)
            .disabled(ids.isEmpty)
            .help(ids.isEmpty ? "In a folder added by hand on the phone, which the app cannot change" : "Select")
            .accessibilityLabel("Select \(title)")
            VStack(alignment: .leading) {
                Text(title).lineLimit(1)
                Text(detail).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer()
            Text(weight(size)).monospacedDigit().foregroundStyle(.secondary)
        }
    }
}
