using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;

namespace AlbumDrop;

public sealed class SendError(string text) : Exception(text);

/// <summary>
/// Talks to the receiver in the Android app: one plain HTTP request per connection, on the local network.
/// </summary>
public sealed class Phone(IPAddress address, int port, string code)
{
    public const int DefaultPort = 8787;

    private static readonly JsonSerializerOptions Json = new() { PropertyNameCaseInsensitive = true };

    /// <summary>The phone's name, if it is listening and the code is right.</summary>
    public Task<string> Hello(CancellationToken ct = default) => Request("GET /hello", null, null, ct);

    public async Task<RemoteLibrary> Library(CancellationToken ct = default) =>
        Decode<RemoteLibrary>(await Request("GET /library", null, null, ct));

    /// <summary>The phone asks its owner before it removes anything.</summary>
    public async Task<Deleted> Delete(IEnumerable<string> ids, CancellationToken ct = default)
    {
        var body = Encoding.UTF8.GetBytes(string.Join("\n", ids));
        return Decode<Deleted>(await Request("POST /delete", body.Length, (s, t) => s.WriteAsync(body, t).AsTask(), ct));
    }

    /// <summary>Sends one track, reading the file in pieces. Returns false if the phone already had it.</summary>
    public async Task<bool> Send(Albums.Payload payload, string path, CancellationToken ct = default)
    {
        async Task Write(Stream stream, CancellationToken t)
        {
            await stream.WriteAsync(payload.Head, t);
            await using var file = new FileStream(payload.File, FileMode.Open, FileAccess.Read, FileShare.Read, 1, FileOptions.Asynchronous | FileOptions.SequentialScan);
            file.Seek(payload.Skip, SeekOrigin.Begin);
            var buffer = System.Buffers.ArrayPool<byte>.Shared.Rent(262_144);
            try
            {
                int n;
                while ((n = await file.ReadAsync(buffer, t)) > 0) await stream.WriteAsync(buffer.AsMemory(0, n), t);
            }
            finally
            {
                System.Buffers.ArrayPool<byte>.Shared.Return(buffer);
            }
        }
        return await Request("PUT /file?path=" + Encode(path), payload.Length, Write, ct) != "exists";
    }

    private static T Decode<T>(string text)
    {
        try
        {
            return JsonSerializer.Deserialize<T>(text, Json) ?? throw new JsonException();
        }
        catch (JsonException)
        {
            throw new SendError("The phone's answer could not be read. Is the app up to date?");
        }
    }

    private static string Encode(string path)
    {
        var sb = new StringBuilder();
        foreach (var b in Encoding.UTF8.GetBytes(path))
        {
            var c = (char)b;
            if (b < 0x80 && (char.IsAsciiLetterOrDigit(c) || "-._~/".Contains(c))) sb.Append(c);
            else sb.Append('%').Append(b.ToString("X2"));
        }
        return sb.ToString();
    }

    private async Task<string> Request(string line, long? bodyLength, Func<Stream, CancellationToken, Task>? writeBody, CancellationToken ct)
    {
        var unreachable = new SendError("Cannot reach the phone. Is Connect to PC open, on the same Wi-Fi?");
        var seconds = line == "GET /hello" ? 10 : bodyLength == null ? 60 : 600;
        using var limit = CancellationTokenSource.CreateLinkedTokenSource(ct);
        limit.CancelAfter(TimeSpan.FromSeconds(seconds));

        // The phone only answers local IPv4 addresses.
        using var client = new TcpClient(AddressFamily.InterNetwork) { NoDelay = true };
        try
        {
            try
            {
                await client.ConnectAsync(address, port, limit.Token);
            }
            catch (SocketException)
            {
                throw unreachable;
            }

            await using var stream = client.GetStream();
            var head = $"{line} HTTP/1.1\r\nHost: phone\r\nX-Code: {code}\r\nConnection: close\r\n";
            if (bodyLength != null) head += $"Content-Length: {bodyLength}\r\n";
            head += "\r\n";
            await stream.WriteAsync(Encoding.ASCII.GetBytes(head), limit.Token);
            if (writeBody != null) await writeBody(stream, limit.Token);

            using var all = new MemoryStream();
            var buffer = new byte[262_144];
            while (all.Length < 64_000_000)
            {
                var n = await stream.ReadAsync(buffer, limit.Token);
                if (n == 0) break;
                all.Write(buffer, 0, n);
            }

            var answer = Encoding.UTF8.GetString(all.GetBuffer(), 0, (int)all.Length);
            var parts = answer.Split(' ', 3);
            var split = answer.IndexOf("\r\n\r\n", StringComparison.Ordinal);
            if (parts.Length < 2 || !int.TryParse(parts[1], out var status) || split < 0)
                throw new SendError("The phone did not answer");
            var text = answer[(split + 4)..];
            if (status != 200) throw new SendError(text);
            return text;
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            throw new SendError("The phone did not answer in time.");
        }
        catch (IOException e)
        {
            throw new SendError($"The connection dropped: {e.Message}");
        }
    }

    /// <summary>Parses "host[:port]" (default port 8787) into a phone, or null if it is not valid.</summary>
    public static Phone? FromTyped(string typed, string code)
    {
        var parts = typed.Trim().Split(':');
        if (parts.Length is < 1 or > 2 || parts[0].Length == 0) return null;
        var port = DefaultPort;
        if (parts.Length == 2 && (!int.TryParse(parts[1], out port) || port is < 1 or > 65535)) return null;
        try
        {
            var ip = Dns.GetHostAddresses(parts[0]).FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork);
            return ip == null ? null : new Phone(ip, port, code);
        }
        catch (SocketException)
        {
            return null;
        }
    }
}
