using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Platform.Storage;

namespace AlbumDrop;

public partial class MainWindow : Window
{
    private readonly Model _model = new();
    private readonly CancellationTokenSource _browsing = new();

    private static readonly IBrush Quiet = new SolidColorBrush(Color.Parse("#C7C7CC"));
    private static readonly IBrush Accent = new SolidColorBrush(Color.Parse("#007AFF"));
    private static readonly IBrush Rest = new SolidColorBrush(Color.Parse("#FAFAFB"));
    private static readonly IBrush Over = new SolidColorBrush(Color.Parse("#14007AFF"));

    public MainWindow()
    {
        InitializeComponent();
        DataContext = _model;
        DropZone.AddHandler(DragDrop.DragEnterEvent, Drop_DragEnter);
        DropZone.AddHandler(DragDrop.DragOverEvent, Drop_DragOver);
        DropZone.AddHandler(DragDrop.DragLeaveEvent, Drop_DragLeave);
        DropZone.AddHandler(DragDrop.DropEvent, Drop_Drop);
        Opened += (_, _) => _ = _model.Browse(_browsing.Token);
        Closed += (_, _) => _browsing.Cancel();
    }

    // ---- Send ----

    private void Drop_DragEnter(object? sender, DragEventArgs e)
    {
        DropOutline.Stroke = Accent;
        DropOutline.Fill = Over;
        Allow(e);
    }

    private void Drop_DragOver(object? sender, DragEventArgs e) => Allow(e);

    private void Drop_DragLeave(object? sender, DragEventArgs e) => Reset();

    private void Drop_Drop(object? sender, DragEventArgs e)
    {
        Reset();
        var paths = e.DataTransfer.TryGetFiles()?.Select(f => f.TryGetLocalPath()).OfType<string>().ToList();
        if (paths is { Count: > 0 }) _model.Add(paths);
    }

    private void Reset()
    {
        DropOutline.Stroke = Quiet;
        DropOutline.Fill = Rest;
    }

    private void Allow(DragEventArgs e)
    {
        e.DragEffects = _model.CanAdd && e.DataTransfer.Contains(DataFormat.File) ? DragDropEffects.Copy : DragDropEffects.None;
        e.Handled = true;
    }

    private async void AddFolder_Click(object? sender, RoutedEventArgs e)
    {
        var folders = await StorageProvider.OpenFolderPickerAsync(
            new FolderPickerOpenOptions { AllowMultiple = true, Title = "Choose album folders" });
        _model.Add(folders.Select(f => f.TryGetLocalPath()).OfType<string>());
    }

    private async void AddFiles_Click(object? sender, RoutedEventArgs e)
    {
        var files = await StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions
        {
            AllowMultiple = true,
            FileTypeFilter = [new FilePickerFileType("FLAC and MP3 files") { Patterns = ["*.flac", "*.mp3"] }],
        });
        _model.Add(files.Select(f => f.TryGetLocalPath()).OfType<string>());
    }

    private void Clear_Click(object? sender, RoutedEventArgs e) => _model.Clear();
    private async void Send_Click(object? sender, RoutedEventArgs e) => await _model.Send();
    private void Stop_Click(object? sender, RoutedEventArgs e) => _model.Stop();

    // ---- Library ----

    private void SortSize_Checked(object? sender, RoutedEventArgs e) => _model.BySize = true;
    private void SortName_Checked(object? sender, RoutedEventArgs e) => _model.BySize = false;
    private async void Load_Click(object? sender, RoutedEventArgs e) => await _model.LoadLibrary();

    private async void Delete_Click(object? sender, RoutedEventArgs e)
    {
        var songs = _model.SelectedSongs().ToList();
        var ask = $"Delete {Format.SongCount(songs.Count)} ({Format.Weight(songs.Sum(s => s.Size))}) from the phone?";
        if (await Confirm(ask, "This cannot be undone. The phone will ask you to confirm too.")) await _model.DeleteSelected();
    }

    private async Task<bool> Confirm(string title, string detail)
    {
        var dialog = new Window
        {
            Title = "Album Drop", Width = 380, SizeToContent = SizeToContent.Height, CanResize = false,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, Background = new SolidColorBrush(Color.Parse("#F2F2F2")),
        };
        var yes = new Button { Content = "Delete", Classes = { "mac", "danger" } };
        var no = new Button { Content = "Cancel", Classes = { "mac" }, IsDefault = true };
        yes.Click += (_, _) => dialog.Close(true);
        no.Click += (_, _) => dialog.Close(false);
        dialog.Content = new StackPanel
        {
            Margin = new Thickness(22), Spacing = 8,
            Children =
            {
                new TextBlock { Text = title, FontWeight = FontWeight.SemiBold, TextWrapping = TextWrapping.Wrap },
                new TextBlock { Text = detail, Foreground = new SolidColorBrush(Color.Parse("#8E8E93")), TextWrapping = TextWrapping.Wrap },
                new StackPanel
                {
                    Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right,
                    Spacing = 8, Margin = new Thickness(0, 12, 0, 0), Children = { yes, no },
                },
            },
        };
        return await dialog.ShowDialog<bool>(this);
    }
}
