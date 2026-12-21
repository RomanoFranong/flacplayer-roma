using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Net;
using System.Runtime.CompilerServices;
using Zeroconf;

namespace AlbumDrop;

public class Observable : INotifyPropertyChanged
{
    public event PropertyChangedEventHandler? PropertyChanged;

    protected void Raise([CallerMemberName] string? name = null) =>
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));

    protected bool Set<T>(ref T field, T value, [CallerMemberName] string? name = null)
    {
        if (EqualityComparer<T>.Default.Equals(field, value)) return false;
        field = value;
        Raise(name);
        return true;
    }
}

public sealed record Found(string Name, IPAddress Address, int Port)
{
    public override string ToString() => Name;
}

public sealed record AlbumSummary(string Name, string Count);

/// <summary>A row in the phone's library: an album with songs under it, or one song.</summary>
public sealed class LibNode : Observable
{
    private readonly Action _changed;
    private bool _checked;

    public LibNode(string title, string detail, long size, Action changed, RemoteSong? song = null)
    {
        Title = title;
        Detail = detail;
        SizeText = Format.Weight(size);
        Song = song;
        _changed = changed;
    }

    public string Title { get; }
    public string Detail { get; }
    public string SizeText { get; }
    public RemoteSong? Song { get; }
    public List<LibNode> Children { get; } = [];

    public bool Deletable => Song?.Deletable ?? Children.Any(c => c.Deletable);

    public string Tooltip => Deletable ? "Select" : "In a folder added by hand on the phone, which the app cannot change";

    public bool? IsChecked
    {
        get
        {
            if (Song != null) return _checked;
            var options = Children.Where(c => c.Deletable).Select(c => c.IsChecked).ToList();
            if (options.Count == 0) return false;
            if (options.All(o => o == true)) return true;
            return options.All(o => o == false) ? false : null;
        }
        set
        {
            var on = value == true;
            if (Song != null)
            {
                if (!Song.Deletable) return;
                _checked = on;
            }
            else
            {
                foreach (var child in Children.Where(c => c.Deletable)) child._checked = on;
                foreach (var child in Children) child.Raise(nameof(IsChecked));
            }
            Raise();
            _changed();
        }
    }

    public IEnumerable<RemoteSong> SelectedSongs() =>
        Song != null ? (_checked && Song.Deletable ? [Song] : []) : Children.SelectMany(c => c.SelectedSongs());
}

public sealed class Model : Observable
{
    private Found? _chosen;
    private string _address = "";
    private string _code = "";
    private string _message = "On the phone, open Get Music → Connect to PC.";
    private int _done;
    private bool _busy;
    private bool _bySize = true;
    private CancellationTokenSource? _sending;
    private RemoteLibrary? _library;

    public ObservableCollection<Found> Phones { get; } = [];
    public ObservableCollection<AlbumSummary> Albums { get; } = [];
    public ObservableCollection<LibNode> Nodes { get; } = [];
    public List<Track> Tracks { get; private set; } = [];

    public Found? Chosen { get => _chosen; set { if (Set(ref _chosen, value)) Changed(); } }
    public string Address { get => _address; set { if (Set(ref _address, value)) Changed(); } }
    public string Code { get => _code; set { if (Set(ref _code, value)) Changed(); } }
    public string Message { get => _message; private set => Set(ref _message, value); }
    public int Done { get => _done; private set => Set(ref _done, value); }
    public int Total => Tracks.Count;
    public bool IsEmpty => Tracks.Count == 0;
    public bool NotSending => !IsSending;
    public bool NoLibrary => Nodes.Count == 0;
    public bool Busy { get => _busy; private set { if (Set(ref _busy, value)) Changed(); } }
    public bool IsSending => _sending != null;
    public bool BySize { get => _bySize; set { if (Set(ref _bySize, value)) Rebuild(); } }

    public bool CanConnect =>
        Code.Length == 6 && (Address.Length > 0 || Chosen != null) && !IsSending && !Busy;
    public bool CanSend => Tracks.Count > 0 && CanConnect;
    public bool CanDelete => SelectedSongs().Any() && CanConnect;
    public bool CanClear => Tracks.Count > 0 && !IsSending;
    public bool CanAdd => !IsSending;

    public string LibraryHeader => _library == null ? "" :
        $"{Format.Weight(_library.Free)} free of {Format.Weight(_library.Total)}  ·  Music {Format.Weight(_library.Songs.Sum(s => s.Size))}";
    public double UsedFraction => _library == null ? 0 : (double)(_library.Total - _library.Free) / Math.Max(_library.Total, 1);
    public string SelectionText
    {
        get
        {
            var chosen = SelectedSongs().ToList();
            return chosen.Count == 0 ? "" : $"{Format.SongCount(chosen.Count)}, {Format.Weight(chosen.Sum(s => s.Size))}";
        }
    }

    public IEnumerable<RemoteSong> SelectedSongs() => Nodes.SelectMany(n => n.SelectedSongs());

    private void Changed()
    {
        foreach (var name in new[] { nameof(CanConnect), nameof(CanSend), nameof(CanDelete), nameof(CanClear), nameof(CanAdd), nameof(IsSending), nameof(NotSending), nameof(Total), nameof(IsEmpty) })
            Raise(name);
    }

    private void SelectionChanged()
    {
        Raise(nameof(SelectionText));
        Raise(nameof(CanDelete));
    }

    private Phone? CurrentPhone()
    {
        var phone = Address.Length > 0
            ? Phone.FromTyped(Address, Code)
            : Chosen == null ? null : new Phone(Chosen.Address, Chosen.Port, Code);
        if (phone == null) Message = "That address is not valid.";
        return phone;
    }

    // ---- Finding the phone on the network (Bonjour / mDNS, `_flacdrop._tcp`) ----

    public async Task Browse(CancellationToken ct)
    {
        // Called from the window's Loaded event, so this is the UI thread's context.
        var ui = SynchronizationContext.Current;
        var pause = TimeSpan.FromSeconds(3);
        while (!ct.IsCancellationRequested)
        {
            // Do not compete with a transfer for the network.
            if (IsSending || Busy)
            {
                try { await Task.Delay(TimeSpan.FromSeconds(1), ct); } catch (OperationCanceledException) { return; }
                continue;
            }
            try
            {
                var hosts = await ZeroconfResolver.ResolveAsync("_flacdrop._tcp.local.", TimeSpan.FromSeconds(2),
                    retries: 1, retryDelayMilliseconds: 500, cancellationToken: ct);
                var found = hosts.SelectMany(h => h.Services.Select(s =>
                        (Name: ServiceName(s.Key, s.Value.Name, h.DisplayName), Ip: h.IPAddresses.Select(IPAddress.Parse)
                            .FirstOrDefault(a => a.AddressFamily == System.Net.Sockets.AddressFamily.InterNetwork), s.Value.Port)))
                    .Where(f => f.Ip != null)
                    .Select(f => new Found(f.Name, f.Ip!, f.Port))
                    .DistinctBy(f => f.Name)
                    .OrderBy(f => f.Name, StringComparer.Ordinal)
                    .ToList();
                if (ui != null) ui.Send(_ => Update(found), null); else Update(found);
                // Looking for a phone: check often. Found one: only notice when it goes away.
                pause = TimeSpan.FromSeconds(found.Count == 0 ? 3 : 15);
            }
            catch (OperationCanceledException) { return; }
            catch { /* no network yet: look again */ }
            try { await Task.Delay(pause, ct); } catch (OperationCanceledException) { return; }
        }
    }

    /// <summary>
    /// The name the phone advertises: the first label of "Pixel 9._flacdrop._tcp.local.". The library hands it over
    /// under different fields depending on the version, so each is tried, then the machine's host name.
    /// </summary>
    private static string ServiceName(string key, string name, string host)
    {
        foreach (var candidate in new[] { key, name })
        {
            var at = candidate.IndexOf("._flacdrop", StringComparison.OrdinalIgnoreCase);
            var label = at >= 0 ? candidate[..at] : candidate;
            // DNS writes odd characters as \032 (decimal) or \. and \\.
            label = System.Text.RegularExpressions.Regex.Replace(label, @"\\(\d{3}|.)", m =>
                m.Groups[1].Value.Length == 3 ? ((char)int.Parse(m.Groups[1].Value)).ToString() : m.Groups[1].Value).Trim();
            if (label.Length > 0 && !label.StartsWith('_')) return label;
        }
        return host.Replace(".local", "", StringComparison.OrdinalIgnoreCase);
    }

    private void Update(List<Found> found)
    {
        if (found.SequenceEqual(Phones)) return;
        var name = Chosen?.Name;
        Phones.Clear();
        foreach (var f in found) Phones.Add(f);
        Chosen = Phones.FirstOrDefault(p => p.Name == name) ?? Phones.FirstOrDefault();
    }

    // ---- Send ----

    public void Add(IEnumerable<string> items)
    {
        if (IsSending) return;
        var fresh = items.SelectMany(Albums_TracksIn).ToList();
        if (fresh.Count == 0)
        {
            Message = "No FLAC or MP3 files there.";
            return;
        }
        var have = Tracks.Select(t => t.Path).ToHashSet();
        Tracks = [.. Tracks, .. fresh.Where(t => have.Add(t.Path))];
        Done = 0;
        RefreshAlbums();
        Message = "Ready to send.";
    }

    private static List<Track> Albums_TracksIn(string item) => AlbumDrop.Albums.TracksIn(item);

    public void Clear()
    {
        Tracks = [];
        RefreshAlbums();
    }

    private void RefreshAlbums()
    {
        Albums.Clear();
        foreach (var g in Tracks.GroupBy(t => t.Path.Split('/')[0]).OrderBy(g => g.Key, StringComparer.Ordinal))
            Albums.Add(new AlbumSummary(g.Key, g.Count() == 1 ? "1 track" : $"{g.Count()} tracks"));
        Raise(nameof(Total));
        Changed();
    }

    public async Task Send()
    {
        var phone = CurrentPhone();
        if (phone == null) return;
        var queue = Tracks.ToList();
        Done = 0;
        Message = "Connecting…";
        _sending = new CancellationTokenSource();
        Changed();
        var ct = _sending.Token;
        var skipped = 0;
        try
        {
            var name = await phone.Hello(ct);
            foreach (var track in queue)
            {
                ct.ThrowIfCancellationRequested();
                Message = $"Sending {Path.GetFileName(track.File)}";
                var payload = await Task.Run(() => AlbumDrop.Albums.PayloadFor(track), ct);
                if (!await phone.Send(payload, track.Path, ct)) skipped++;
                Done++;
            }
            Message = $"Sent {queue.Count - skipped} to {name}." + (skipped > 0 ? $" {skipped} were already there." : "");
            Clear();
        }
        catch (OperationCanceledException)
        {
            Message = "Stopped.";
        }
        catch (Exception e)
        {
            Message = e.Message;
        }
        finally
        {
            _sending.Dispose();
            _sending = null;
            Changed();
        }
    }

    public void Stop() => _sending?.Cancel();

    // ---- Library ----

    public async Task LoadLibrary()
    {
        var phone = CurrentPhone();
        if (phone == null) return;
        Busy = true;
        Message = "Reading the phone's library…";
        try
        {
            var found = await phone.Library();
            var keep = SelectedSongs().Select(s => s.Id).ToHashSet();
            _library = found;
            Rebuild(keep);
            Message = found.Songs.Count == 0 ? "No music on the phone." : "";
        }
        catch (Exception e)
        {
            Message = e.Message;
        }
        Busy = false;
    }

    public async Task DeleteSelected()
    {
        var phone = CurrentPhone();
        if (phone == null) return;
        var ids = SelectedSongs().Select(s => s.Id).ToList();
        Busy = true;
        Message = "Confirm on the phone…";
        try
        {
            var answer = await phone.Delete(ids);
            var gone = answer.DeletedIds.ToHashSet();
            if (_library != null)
            {
                _library = new RemoteLibrary
                {
                    Free = answer.Free, Total = _library.Total,
                    Songs = _library.Songs.Where(s => !gone.Contains(s.Id)).ToList(),
                };
                Rebuild(ids.Where(i => !gone.Contains(i)).ToHashSet());
            }
            Message = $"Deleted {Format.SongCount(gone.Count)}.";
        }
        catch (Exception e)
        {
            Message = e.Message;
        }
        Busy = false;
    }

    private void Rebuild() => Rebuild(SelectedSongs().Select(s => s.Id).ToHashSet());

    private void Rebuild(HashSet<string> selected)
    {
        Nodes.Clear();
        foreach (var album in RemoteAlbum.Group(_library?.Songs ?? [], BySize))
        {
            var node = new LibNode(album.Name, $"{album.Artist} · {Format.SongCount(album.Songs.Count)}", album.Size, SelectionChanged);
            foreach (var song in album.Songs)
            {
                var child = new LibNode(song.Title, song.Artist == album.Artist ? song.Format : $"{song.Artist} · {song.Format}",
                    song.Size, SelectionChanged, song);
                if (selected.Contains(song.Id)) child.IsChecked = true;
                node.Children.Add(child);
            }
            Nodes.Add(node);
        }
        Raise(nameof(LibraryHeader));
        Raise(nameof(NoLibrary));
        Raise(nameof(UsedFraction));
        SelectionChanged();
    }
}
