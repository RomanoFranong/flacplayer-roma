namespace AlbumDrop;

/// <summary>Without a window: `--send host[:port] code folder…`, `--list host code` or `--delete host code id…`.</summary>
public static class Cli
{
    public static async Task<int> Run(string[] args)
    {
        var need = args[0] == "--send" ? 4 : 3;
        var phone = args.Length >= need ? Phone.FromTyped(args[1], args[2]) : null;
        if (phone == null)
        {
            Console.WriteLine(args[0] == "--send"
                ? "usage: AlbumDrop --send host[:port] code folder…"
                : "usage: AlbumDrop --list host[:port] code | --delete host[:port] code id…");
            return 2;
        }
        try
        {
            if (args[0] == "--send")
            {
                Console.WriteLine($"Connected to {await phone.Hello()}");
                var tracks = args.Skip(3).SelectMany(Albums.TracksIn).ToList();
                if (tracks.Count == 0) throw new SendError("No FLAC or MP3 files there");
                foreach (var track in tracks)
                {
                    var added = await phone.Send(Albums.PayloadFor(track), track.Path);
                    Console.WriteLine($"{(added ? "sent" : "already there")}: {track.Path}");
                }
            }
            else if (args[0] == "--list")
            {
                var library = await phone.Library();
                Console.WriteLine($"{Format.Weight(library.Free)} free of {Format.Weight(library.Total)}");
                foreach (var album in RemoteAlbum.Group(library.Songs, true))
                {
                    Console.WriteLine($"{album.Name} — {album.Artist}: {Format.Weight(album.Size)}");
                    foreach (var song in album.Songs)
                        Console.WriteLine($"    {song.Title}  {Format.Weight(song.Size)}  {song.Id}");
                }
            }
            else
            {
                var answer = await phone.Delete(args.Skip(3));
                Console.WriteLine($"deleted {answer.DeletedIds.Count}, {Format.Weight(answer.Free)} free");
            }
            return 0;
        }
        catch (Exception e)
        {
            Console.WriteLine($"error: {e.Message}");
            return 1;
        }
    }
}
