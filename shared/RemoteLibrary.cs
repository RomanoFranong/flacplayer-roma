namespace AlbumDrop;

public sealed class RemoteSong
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public string Artist { get; set; } = "";
    public string Album { get; set; } = "";
    public string AlbumArtist { get; set; } = "";
    public int Disc { get; set; }
    public int Track { get; set; }
    public long Size { get; set; }
    public string Format { get; set; } = "";
    public bool Deletable { get; set; }
}

public sealed class RemoteLibrary
{
    public long Free { get; set; }
    public long Total { get; set; }
    public List<RemoteSong> Songs { get; set; } = [];
}

public sealed class Deleted
{
    [System.Text.Json.Serialization.JsonPropertyName("deleted")]
    public List<string> DeletedIds { get; set; } = [];
    public long Free { get; set; }
}

/// <summary>An album is its name plus its album artist, as on the phone.</summary>
public sealed record RemoteAlbum(string Name, string Artist, List<RemoteSong> Songs, long Size)
{
    public string Id => $"{Artist}\u0001{Name}";

    public static List<RemoteAlbum> Group(IEnumerable<RemoteSong> songs, bool bySize)
    {
        var albums = songs.GroupBy(s => (s.AlbumArtist, s.Album)).Select(g => new RemoteAlbum(
            g.Key.Album, g.Key.AlbumArtist,
            g.OrderBy(s => s.Disc).ThenBy(s => s.Track).ThenBy(s => s.Title, StringComparer.OrdinalIgnoreCase).ToList(),
            g.Sum(s => s.Size)));
        return (bySize
            ? albums.OrderByDescending(a => a.Size).ThenBy(a => a.Name.ToLowerInvariant(), StringComparer.Ordinal)
            : albums.OrderBy(a => a.Name.ToLowerInvariant(), StringComparer.Ordinal)).ThenBy(a => a.Artist, StringComparer.Ordinal).ToList();
    }
}

public static class Format
{
    public static string SongCount(int count) => count == 1 ? "1 song" : $"{count} songs";

    /// <summary>Decimal units, as the Mac app and Windows Explorer's drive sizes show them.</summary>
    public static string Weight(long bytes)
    {
        string[] units = ["bytes", "KB", "MB", "GB", "TB"];
        var value = (double)bytes;
        var i = 0;
        while (value >= 1000 && i < units.Length - 1)
        {
            value /= 1000;
            i++;
        }
        return i == 0 ? $"{bytes} bytes" : $"{value:0.##} {units[i]}";
    }
}
