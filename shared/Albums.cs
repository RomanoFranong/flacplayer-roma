using System.Text;

namespace AlbumDrop;

/// <summary>One FLAC or MP3 file to send: where it is, and where it goes under the phone's Music folder.</summary>
public sealed record Track(string File, string Path, string? CoverFile);

public static class Albums
{
    /// <summary>Compares names the way a file manager does: "Track 2" before "Track 10".</summary>
    private static int Natural(string? a, string? b)
    {
        a ??= ""; b ??= "";
        int i = 0, j = 0;
        while (i < a.Length && j < b.Length)
        {
            if (char.IsDigit(a[i]) && char.IsDigit(b[j]))
            {
                var si = i; var sj = j;
                while (i < a.Length && char.IsDigit(a[i])) i++;
                while (j < b.Length && char.IsDigit(b[j])) j++;
                var x = a[si..i].TrimStart('0'); var y = b[sj..j].TrimStart('0');
                if (x.Length != y.Length) return x.Length < y.Length ? -1 : 1;
                var c = string.CompareOrdinal(x, y);
                if (c != 0) return c;
            }
            else
            {
                var c = char.ToUpperInvariant(a[i]).CompareTo(char.ToUpperInvariant(b[j]));
                if (c != 0) return c;
                i++; j++;
            }
        }
        return (a.Length - i).CompareTo(b.Length - j);
    }

    /// <summary>Every FLAC and MP3 file in a dropped folder or file. The folder's name becomes the album folder.</summary>
    public static List<Track> TracksIn(string item)
    {
        item = System.IO.Path.GetFullPath(item).TrimEnd('\\', '/');
        if (File.Exists(item))
        {
            if (!IsAudio(item)) return [];
            var folder = System.IO.Path.GetDirectoryName(item) ?? "";
            return [new Track(item, Join([System.IO.Path.GetFileName(folder), System.IO.Path.GetFileName(item)]), Cover(folder))];
        }
        if (!Directory.Exists(item)) return [];

        var root = System.IO.Path.GetFileName(item);
        var found = new List<Track>();
        var options = new EnumerationOptions
        {
            RecurseSubdirectories = true,
            IgnoreInaccessible = true,
            AttributesToSkip = FileAttributes.Hidden | FileAttributes.System,
        };
        foreach (var file in Directory.EnumerateFiles(item, "*", options).Where(IsAudio))
        {
            var inside = System.IO.Path.GetRelativePath(item, file).Split('\\', '/');
            if (inside.Any(p => p.StartsWith('.'))) continue;
            // The phone takes two levels under the album folder; deeper ones are folded together.
            var parts = new List<string> { root };
            parts.AddRange(inside);
            if (parts.Count > 4) parts = [.. parts.Take(2), .. parts.TakeLast(2)];
            var folder = System.IO.Path.GetDirectoryName(file)!;
            found.Add(new Track(file, Join(parts), Cover(folder) ?? Cover(item)));
        }
        return found.OrderBy(t => t.Path, Comparer<string>.Create(Natural)).ToList();
    }

    public static bool IsAudio(string path) =>
        System.IO.Path.GetExtension(path).ToLowerInvariant() is ".flac" or ".mp3";

    /// <summary>Names with characters the phone refuses are made safe.</summary>
    private static string Join(IEnumerable<string> parts) => string.Join("/", parts.Select(part =>
    {
        var name = new string(part.Select(c => "\\/:*?\"<>|".Contains(c) || c < ' ' ? '_' : c).ToArray());
        name = name.TrimStart('.');
        if (name.Length > 120)
        {
            var ext = System.IO.Path.GetExtension(name);
            var keep = char.IsHighSurrogate(name[49]) ? 49 : 50;
            name = name[..keep] + ext;
        }
        return string.IsNullOrWhiteSpace(name) ? "_" : name.Trim(' ', '\t');
    }));

    private static string? Cover(string folder)
    {
        string[] files;
        try { files = Directory.GetFiles(folder); } catch { return null; }
        foreach (var name in new[] { "cover", "folder", "front" })
        {
            var hit = files.FirstOrDefault(f =>
                System.IO.Path.GetFileNameWithoutExtension(f).Equals(name, StringComparison.OrdinalIgnoreCase)
                && System.IO.Path.GetExtension(f).ToLowerInvariant() is ".jpg" or ".jpeg" or ".png");
            if (hit != null) return hit;
        }
        return null;
    }

    /// <summary>
    /// What goes over the wire for one track: a small rewritten start, then the rest of the file untouched.
    /// <see cref="Length"/> is the total number of bytes sent. Only the start is ever held in memory.
    /// </summary>
    public sealed record Payload(byte[] Head, string File, long Skip, long Length);

    /// <summary>
    /// Android does not let the app save loose pictures in Music, so a folder's cover is put inside the copy of
    /// each track that has no picture. The audio and your files are unchanged.
    /// </summary>
    public static Payload PayloadFor(Track track)
    {
        var length = new FileInfo(track.File).Length;
        var plain = new Payload([], track.File, 0, length);
        if (track.CoverFile == null) return plain;
        try
        {
            if (new FileInfo(track.CoverFile).Length >= 8_000_000) return plain;
            var picture = System.IO.File.ReadAllBytes(track.CoverFile);
            var png = System.IO.Path.GetExtension(track.CoverFile).Equals(".png", StringComparison.OrdinalIgnoreCase);
            var mp3 = System.IO.Path.GetExtension(track.File).Equals(".mp3", StringComparison.OrdinalIgnoreCase);
            using var file = new FileStream(track.File, FileMode.Open, FileAccess.Read, FileShare.Read);
            var start = mp3 ? EmbedMp3(picture, png, file) : EmbedFlac(picture, png, file);
            return start == null ? plain : new Payload(start.Value.Head, track.File, start.Value.Skip, start.Value.Head.Length + length - start.Value.Skip);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return plain;
        }
    }

    private static byte[] ReadAt(FileStream file, long offset, int count)
    {
        var buffer = new byte[count];
        file.Seek(offset, SeekOrigin.Begin);
        file.ReadExactly(buffer);
        return buffer;
    }

    private static byte[] Syncsafe(int value) => [.. new[] { 21, 14, 7, 0 }.Select(s => (byte)((value >> s) & 0x7F))];

    private static byte[] Number(int value) => [.. new[] { 24, 16, 8, 0 }.Select(s => (byte)(value >> s))];

    /// <summary>
    /// The new start of an MP3 (an ID3 tag with a front-cover APIC frame) and how many bytes of the old file it
    /// replaces, or null if it has a picture or its tag cannot safely be rewritten.
    /// </summary>
    private static (byte[] Head, long Skip)? EmbedMp3(byte[] picture, bool png, FileStream file)
    {
        var length = file.Length;
        if (length <= 128) return null;
        byte version = 3;
        var frames = new List<byte>();
        long audio = 0;
        var top = ReadAt(file, 0, 10);
        if (top[0] == 'I' && top[1] == 'D' && top[2] == '3')
        {
            version = top[3];
            // Flags mean unsynchronisation, an extended header or a footer: leave those alone.
            if (version is not (3 or 4) || top[5] != 0) return null;
            var size = 0;
            for (var i = 6; i < 10; i++) size = size << 7 | top[i];
            audio = 10 + (long)size;
            if (audio > length || audio > 16_000_000) return null;
            var tag = ReadAt(file, 0, (int)audio);
            var at = 10;
            while (at + 10 <= audio && tag[at] != 0)
            {
                if (tag[at] == 'A' && tag[at + 1] == 'P' && tag[at + 2] == 'I' && tag[at + 3] == 'C') return null;
                var frame = 0;
                for (var i = 4; i < 8; i++) frame = frame << (version == 4 ? 7 : 8) | tag[at + i];
                if (frame < 0 || at + 10 + (long)frame > audio) return null;
                at += 10 + frame;
            }
            frames.AddRange(tag.AsSpan(10, at - 10).ToArray());
        }
        else
        {
            var end = ReadAt(file, length - 128, 3);
            // Only an old-style tag at the end: a new tag in front would hide its title and artist.
            if (end[0] == 'T' && end[1] == 'A' && end[2] == 'G') return null;
        }

        var body = new List<byte> { 0 };
        body.AddRange(Encoding.ASCII.GetBytes(png ? "image/png" : "image/jpeg"));
        body.AddRange([0, 3, 0]);
        body.AddRange(picture);
        frames.AddRange(Encoding.ASCII.GetBytes("APIC"));
        frames.AddRange(version == 4 ? Syncsafe(body.Count) : Number(body.Count));
        frames.AddRange([0, 0]);
        frames.AddRange(body);

        var head = new List<byte>(frames.Count + 10);
        head.AddRange(Encoding.ASCII.GetBytes("ID3"));
        head.AddRange([version, 0, 0]);
        head.AddRange(Syncsafe(frames.Count));
        head.AddRange(frames);
        return ([.. head], audio);
    }

    /// <summary>
    /// The new start of a FLAC (up to and including a front-cover PICTURE block after STREAMINFO) and how many
    /// bytes of the old file it replaces, or null if it has a picture or is not plain FLAC.
    /// </summary>
    private static (byte[] Head, long Skip)? EmbedFlac(byte[] picture, bool png, FileStream file)
    {
        var length = file.Length;
        if (length <= 8 || !ReadAt(file, 0, 4).AsSpan().SequenceEqual("fLaC"u8)) return null;
        long offset = 4, afterFirst = 0, lastHeader = 0;
        while (true)
        {
            if (offset + 4 > length) return null;
            var header = ReadAt(file, offset, 4);
            var type = header[0] & 0x7F;
            var size = header[1] << 16 | header[2] << 8 | header[3];
            if (type == 6) return null;
            lastHeader = offset;
            offset += 4 + size;
            if (afterFirst == 0) afterFirst = offset;
            if ((header[0] & 0x80) != 0) break;
        }
        if (offset > length || afterFirst > 1_000_000) return null;

        var mime = Encoding.ASCII.GetBytes(png ? "image/png" : "image/jpeg");
        var block = new List<byte>();
        block.AddRange(Number(3));
        block.AddRange(Number(mime.Length));
        block.AddRange(mime);
        block.AddRange(Number(0));
        // Width, height, depth and colour count may be left as unknown.
        for (var i = 0; i < 4; i++) block.AddRange(Number(0));
        block.AddRange(Number(picture.Length));
        block.AddRange(picture);

        // If STREAMINFO was the only block, the picture becomes the last one.
        var onlyOne = lastHeader == 4;
        var header4 = Number(block.Count);
        header4[0] = (byte)(onlyOne ? 0x86 : 0x06);
        var start = ReadAt(file, 0, (int)afterFirst);
        if (onlyOne) start[4] &= 0x7F;
        var head = new List<byte>(start.Length + 4 + block.Count);
        head.AddRange(start);
        head.AddRange(header4);
        head.AddRange(block);
        return ([.. head], afterFirst);
    }
}
