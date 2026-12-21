import Foundation
import Network

struct SendError: LocalizedError {
    let errorDescription: String?
    init(_ text: String) { errorDescription = text }
}

/// Talks to the receiver in the Android app: one plain HTTP request per connection, on the local network.
struct Phone: Sendable {
    let endpoint: NWEndpoint
    let code: String

    /// The phone's name, if it is listening and the code is right.
    func hello() async throws -> String {
        try await request("GET /hello", body: nil)
    }

    func library() async throws -> RemoteLibrary {
        try decode(try await request("GET /library", body: nil))
    }

    /// The phone asks its owner before it removes anything.
    func delete(_ ids: [String]) async throws -> Deleted {
        try decode(try await request("POST /delete", body: Data(ids.joined(separator: "\n").utf8)))
    }

    private func decode<T: Decodable>(_ text: String) throws -> T {
        do {
            return try JSONDecoder().decode(T.self, from: Data(text.utf8))
        } catch {
            throw SendError("The phone's answer could not be read. Is the app up to date?")
        }
    }

    /// Returns false if the phone already had the file.
    func send(_ data: Data, to path: String) async throws -> Bool {
        let allowed = CharacterSet(charactersIn:
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~/")
        let encoded = path.addingPercentEncoding(withAllowedCharacters: allowed) ?? ""
        return try await request("PUT /file?path=\(encoded)", body: data) != "exists"
    }

    private func request(_ line: String, body: Data?) async throws -> String {
        let parameters = NWParameters.tcp
        // The phone only answers local IPv4 addresses.
        (parameters.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options)?.version = .v4
        let connection = NWConnection(to: endpoint, using: parameters)
        let queue = DispatchQueue(label: "phone")
        // Cancelling the connection ends whatever is waiting on it. A cancelled timer source drops its
        // handler at once, so a finished request does not keep its connection alive until the deadline.
        let seconds: Double = line == "GET /hello" ? 10 : body == nil ? 60 : 600
        let timeout = DispatchSource.makeTimerSource(queue: queue)
        timeout.schedule(deadline: .now() + seconds)
        timeout.setEventHandler { connection.cancel() }
        timeout.resume()
        defer {
            timeout.cancel()
            connection.cancel()
        }
        try await withTaskCancellationHandler {
            try await ready(connection, queue)
        } onCancel: {
            connection.cancel()
        }
        var head = "\(line) HTTP/1.1\r\nHost: phone\r\nX-Code: \(code)\r\nConnection: close\r\n"
        if let body { head += "Content-Length: \(body.count)\r\n" }
        head += "\r\n"
        try await withTaskCancellationHandler {
            try await write(Data(head.utf8), to: connection)
            var sent = 0
            while let body, sent < body.count {
                let end = min(sent + 262_144, body.count)
                try await write(body.subdata(in: (body.startIndex + sent)..<(body.startIndex + end)), to: connection)
                sent = end
            }
        } onCancel: {
            connection.cancel()
        }
        let answer = String(decoding: try await readAll(connection), as: UTF8.self)
        guard let status = answer.split(separator: " ").dropFirst().first.flatMap({ Int($0) }),
              let split = answer.range(of: "\r\n\r\n") else { throw SendError("The phone did not answer") }
        let text = String(answer[split.upperBound...])
        if status != 200 { throw SendError(text) }
        return text
    }

    private func ready(_ connection: NWConnection, _ queue: DispatchQueue) async throws {
        let unreachable = SendError("Cannot reach the phone. Is Connect to PC open, on the same Wi-Fi?")
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    connection.stateUpdateHandler = nil
                    done.resume()
                case .failed, .cancelled, .waiting:
                    connection.stateUpdateHandler = nil
                    done.resume(throwing: unreachable)
                default:
                    break
                }
            }
            connection.start(queue: queue)
        }
    }

    private func write(_ data: Data, to connection: NWConnection) async throws {
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            connection.send(content: data, completion: .contentProcessed { error in
                if let error { done.resume(throwing: SendError("The connection dropped: \(error)")) }
                else { done.resume() }
            })
        }
    }

    private func readAll(_ connection: NWConnection) async throws -> Data {
        var all = Data()
        while all.count < 64_000_000 {
            let (chunk, finished): (Data?, Bool) = await withCheckedContinuation { done in
                connection.receive(minimumIncompleteLength: 1, maximumLength: 262_144) { data, _, complete, error in
                    done.resume(returning: (data, complete || error != nil))
                }
            }
            if let chunk { all += chunk }
            if finished { break }
        }
        return all
    }

    static func endpoint(typed: String) -> NWEndpoint? {
        let parts = typed.trimmingCharacters(in: .whitespaces).split(separator: ":")
        guard let host = parts.first, parts.count <= 2 else { return nil }
        guard let port = NWEndpoint.Port(parts.count == 2 ? String(parts[1]) : "8787") else { return nil }
        return .hostPort(host: NWEndpoint.Host(String(host)), port: port)
    }
}
