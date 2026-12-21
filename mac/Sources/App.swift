import Network
import SwiftUI
import UniformTypeIdentifiers

/// Without a window: `--send host[:port] code folder…`, `--list host code` or `--delete host code id…`.
@main
enum Main {
    static func main() {
        let arguments = Array(CommandLine.arguments.dropFirst())
        if arguments.first == "--list" || arguments.first == "--delete" { return manage(arguments) }
        guard arguments.first == "--send" else { return AlbumDropApp.main() }
        guard arguments.count >= 4, let endpoint = Phone.endpoint(typed: arguments[1]) else {
            print("usage: AlbumDrop --send host[:port] code folder…")
            exit(2)
        }
        let phone = Phone(endpoint: endpoint, code: arguments[2])
        let items = arguments.dropFirst(3).map { URL(fileURLWithPath: $0) }
        Task {
            do {
                print("Connected to \(try await phone.hello())")
                let tracks = items.flatMap { Albums.tracks(in: $0) }
                if tracks.isEmpty { throw SendError("No FLAC or MP3 files there") }
                for track in tracks {
                    let new = try await phone.send(Albums.payload(for: track), to: track.path)
                    print("\(new ? "sent" : "already there"): \(track.path)")
                }
                exit(0)
            } catch {
                print("error: \(error.localizedDescription)")
                exit(1)
            }
        }
        dispatchMain()
    }

    private static func manage(_ arguments: [String]) {
        guard arguments.count >= 3, let endpoint = Phone.endpoint(typed: arguments[1]) else {
            print("usage: AlbumDrop --list host[:port] code | --delete host[:port] code id…")
            exit(2)
        }
        let phone = Phone(endpoint: endpoint, code: arguments[2])
        Task {
            do {
                if arguments[0] == "--list" {
                    let library = try await phone.library()
                    print("\(weight(library.free)) free of \(weight(library.total))")
                    for album in RemoteAlbum.group(library.songs, bySize: true) {
                        print("\(album.name) — \(album.artist): \(weight(album.size))")
                        for song in album.songs { print("    \(song.title)  \(weight(song.size))  \(song.id)") }
                    }
                } else {
                    let answer = try await phone.delete(Array(arguments.dropFirst(3)))
                    print("deleted \(answer.deleted.count), \(weight(answer.free)) free")
                }
                exit(0)
            } catch {
                print("error: \(error.localizedDescription)")
                exit(1)
            }
        }
        dispatchMain()
    }
}

struct AlbumDropApp: App {
    var body: some Scene {
        Window("Album Drop", id: "main") { ContentView() }
            .windowResizability(.contentSize)
    }
}

struct Found: Identifiable, Hashable {
    let name: String
    let endpoint: NWEndpoint
    var id: String { name }
}

@MainActor
final class Model: ObservableObject {
    @Published var phones: [Found] = []
    @Published var chosen = ""
    @Published var address = ""
    @Published var code = ""
    @Published var tracks: [Track] = []
    @Published var message = "On the phone, open Get Music → Connect to PC."
    @Published var done = 0
    @Published var sending: Task<Void, Never>?

    @Published var library: RemoteLibrary? {
        didSet {
            // Grouping and sorting a big library is slow: do it once per load, not on every redraw.
            let songs = library?.songs ?? []
            albumsBySize = RemoteAlbum.group(songs, bySize: true)
            albumsByName = RemoteAlbum.group(songs, bySize: false)
        }
    }
    @Published private(set) var albumsBySize: [RemoteAlbum] = []
    @Published private(set) var albumsByName: [RemoteAlbum] = []
    @Published var selected: Set<String> = []
    @Published var busy = false

    var canConnect: Bool {
        code.count == 6 && (!address.isEmpty || !chosen.isEmpty) && sending == nil && !busy
    }

    var selectedSize: Int64 {
        library?.songs.filter { selected.contains($0.id) }.reduce(0) { $0 + $1.size } ?? 0
    }

    private func phone() -> Phone? {
        let endpoint = address.isEmpty
            ? phones.first { $0.name == chosen }?.endpoint
            : Phone.endpoint(typed: address)
        guard let endpoint else {
            message = "That address is not valid."
            return nil
        }
        return Phone(endpoint: endpoint, code: code)
    }

    func loadLibrary() {
        guard let phone = phone() else { return }
        busy = true
        message = "Reading the phone's library…"
        Task {
            do {
                let found = try await phone.library()
                library = found
                selected.formIntersection(found.songs.map(\.id))
                message = found.songs.isEmpty ? "No music on the phone." : ""
            } catch {
                message = error.localizedDescription
            }
            busy = false
        }
    }

    func delete() {
        guard let phone = phone() else { return }
        let ids = Array(selected)
        busy = true
        message = "Confirm on the phone…"
        Task {
            do {
                let answer = try await phone.delete(ids)
                let gone = Set(answer.deleted)
                if let old = library {
                    library = RemoteLibrary(
                        free: answer.free, total: old.total, songs: old.songs.filter { !gone.contains($0.id) })
                }
                selected.subtract(gone)
                message = "Deleted \(songCount(gone.count))."
            } catch {
                message = error.localizedDescription
            }
            busy = false
        }
    }

    private let browser = NWBrowser(for: .bonjour(type: "_flacdrop._tcp", domain: nil), using: .tcp)

    init() {
        browser.browseResultsChangedHandler = { [weak self] results, _ in
            let found = results.compactMap { result -> Found? in
                guard case let .service(name, _, _, _) = result.endpoint else { return nil }
                return Found(name: name, endpoint: result.endpoint)
            }.sorted { $0.name < $1.name }
            Task { @MainActor in
                self?.phones = found
                if !found.contains(where: { $0.name == self?.chosen }) { self?.chosen = found.first?.name ?? "" }
            }
        }
        browser.start(queue: .main)
    }

    func add(_ items: [URL]) {
        guard sending == nil else { return }
        let new = items.flatMap { Albums.tracks(in: $0) }
        if new.isEmpty {
            message = "No FLAC or MP3 files there."
            return
        }
        let have = Set(tracks.map(\.path))
        tracks += new.filter { !have.contains($0.path) }
        done = 0
        message = "Ready to send."
    }

    var albums: [(name: String, count: Int)] {
        Dictionary(grouping: tracks) { String($0.path.prefix { $0 != "/" }) }
            .map { ($0.key, $0.value.count) }
            .sorted { $0.0 < $1.0 }
    }

    var canSend: Bool {
        !tracks.isEmpty && canConnect
    }

    func send() {
        guard let phone = phone() else { return }
        let queue = tracks
        done = 0
        message = "Connecting…"
        sending = Task {
            var skipped = 0
            do {
                let name = try await phone.hello()
                for track in queue {
                    try Task.checkCancellation()
                    message = "Sending \(track.file.lastPathComponent)"
                    let data = try await Task.detached { try Albums.payload(for: track) }.value
                    if try await !phone.send(data, to: track.path) { skipped += 1 }
                    done += 1
                }
                message = "Sent \(queue.count - skipped) to \(name)."
                    + (skipped > 0 ? " \(skipped) were already there." : "")
                tracks = []
            } catch {
                message = Task.isCancelled ? "Stopped." : error.localizedDescription
            }
            sending = nil
        }
    }
}

struct ContentView: View {
    @StateObject private var model = Model()
    @State private var choosing = false
    @State private var targeted = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Form {
                Picker("Phone", selection: $model.chosen) {
                    if model.phones.isEmpty { Text("Looking…").tag("") }
                    ForEach(model.phones) { Text($0.name).tag($0.name) }
                }
                TextField("Or address", text: $model.address, prompt: Text("only if not found"))
                TextField("Code", text: $model.code, prompt: Text("6 digits from the phone"))
            }
            TabView {
                send.padding(10).tabItem { Text("Send") }
                LibraryView(model: model).padding(10).tabItem { Text("Library") }
            }
        }
        .padding(16)
        .frame(width: 560)
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.folder, UTType(filenameExtension: "flac") ?? .audio, .mp3],
                      allowsMultipleSelection: true) { result in
            if case let .success(items) = result { model.add(items) }
        }
    }

    private var send: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack {
                if model.tracks.isEmpty {
                    Text("Drop album folders here").foregroundStyle(.secondary).frame(maxHeight: .infinity)
                } else {
                    List(model.albums, id: \.name) { album in
                        HStack {
                            Text(album.name)
                            Spacer()
                            Text("\(album.count) tracks").foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity, minHeight: 160, maxHeight: 160)
            .overlay(RoundedRectangle(cornerRadius: 8)
                .stroke(targeted ? Color.accentColor : .secondary.opacity(0.4), style: StrokeStyle(dash: [5])))
            .dropDestination(for: URL.self) { items, _ in
                model.add(items)
                return true
            } isTargeted: { targeted = $0 }

            if model.sending != nil {
                ProgressView(value: Double(model.done), total: Double(max(model.tracks.count, 1)))
            }
            Text(model.message).font(.callout).foregroundStyle(.secondary).lineLimit(3)

            HStack {
                Button("Choose…") { choosing = true }.disabled(model.sending != nil)
                Button("Clear") { model.tracks = [] }.disabled(model.tracks.isEmpty || model.sending != nil)
                Spacer()
                if let sending = model.sending {
                    Button("Stop") { sending.cancel() }
                } else {
                    Button("Send") { model.send() }.keyboardShortcut(.defaultAction).disabled(!model.canSend)
                }
            }
        }
    }
}
