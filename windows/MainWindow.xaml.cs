using System.Globalization;
using System.Windows;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Media;
using Microsoft.Win32;

namespace AlbumDrop;

public partial class MainWindow : Window
{
    private readonly Model _model = new();
    private readonly CancellationTokenSource _browsing = new();

    private static readonly Brush Quiet = new SolidColorBrush(Color.FromRgb(0xC7, 0xC7, 0xCC));
    private static readonly Brush Accent = new SolidColorBrush(Color.FromRgb(0x00, 0x7A, 0xFF));

    public MainWindow()
    {
        InitializeComponent();
        DataContext = _model;
        Loaded += (_, _) => _ = _model.Browse(_browsing.Token);
        Closed += (_, _) => _browsing.Cancel();
    }

    private void DragWindow(object sender, MouseButtonEventArgs e)
    {
        if (e.ButtonState == MouseButtonState.Pressed) DragMove();
    }

    private void Close_Click(object sender, RoutedEventArgs e) => Close();
    private void Minimise_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;

    // ---- Send ----

    private void Drop_DragEnter(object sender, DragEventArgs e)
    {
        DropOutline.Stroke = Accent;
        DropOutline.Fill = new SolidColorBrush(Color.FromArgb(0x14, 0x00, 0x7A, 0xFF));
        Allow(e);
    }

    private void Drop_DragOver(object sender, DragEventArgs e) => Allow(e);

    private void Drop_DragLeave(object sender, DragEventArgs e) => Rest();

    private void Drop_Drop(object sender, DragEventArgs e)
    {
        Rest();
        if (e.Data.GetData(DataFormats.FileDrop) is string[] items) _model.Add(items);
    }

    private void Rest()
    {
        DropOutline.Stroke = Quiet;
        DropOutline.Fill = new SolidColorBrush(Color.FromRgb(0xFA, 0xFA, 0xFB));
    }

    private void Allow(DragEventArgs e)
    {
        e.Effects = _model.CanAdd && e.Data.GetDataPresent(DataFormats.FileDrop) ? DragDropEffects.Copy : DragDropEffects.None;
        e.Handled = true;
    }

    private void AddFolder_Click(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFolderDialog { Multiselect = true, Title = "Choose album folders" };
        if (dialog.ShowDialog(this) == true) _model.Add(dialog.FolderNames);
    }

    private void AddFiles_Click(object sender, RoutedEventArgs e)
    {
        var dialog = new OpenFileDialog { Multiselect = true, Filter = "FLAC and MP3 files|*.flac;*.mp3" };
        if (dialog.ShowDialog(this) == true) _model.Add(dialog.FileNames);
    }

    private void Clear_Click(object sender, RoutedEventArgs e) => _model.Clear();
    private async void Send_Click(object sender, RoutedEventArgs e) => await _model.Send();
    private void Stop_Click(object sender, RoutedEventArgs e) => _model.Stop();

    // ---- Library ----

    private void SortSize_Checked(object sender, RoutedEventArgs e) => _model.BySize = true;
    private void SortName_Checked(object sender, RoutedEventArgs e) => _model.BySize = false;
    private async void Load_Click(object sender, RoutedEventArgs e) => await _model.LoadLibrary();

    private async void Delete_Click(object sender, RoutedEventArgs e)
    {
        var songs = _model.SelectedSongs().ToList();
        var ask = MessageBox.Show(this,
            $"Delete {Format.SongCount(songs.Count)} ({Format.Weight(songs.Sum(s => s.Size))}) from the phone?\n\n" +
            "This cannot be undone. The phone will ask you to confirm too.",
            "Album Drop", MessageBoxButton.YesNo, MessageBoxImage.Warning, MessageBoxResult.No);
        if (ask == MessageBoxResult.Yes) await _model.DeleteSelected();
    }
}

public sealed class BoolToVisible : IValueConverter
{
    public bool Invert { get; set; }

    public object Convert(object value, Type targetType, object parameter, CultureInfo culture) =>
        (value is true) != Invert ? Visibility.Visible : Visibility.Collapsed;

    public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture) =>
        throw new NotSupportedException();
}

/// <summary>Visible only when the number is zero.</summary>
public sealed class ZeroToVisible : IValueConverter
{
    public object Convert(object value, Type targetType, object parameter, CultureInfo culture) =>
        value is 0 ? Visibility.Visible : Visibility.Collapsed;

    public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture) =>
        throw new NotSupportedException();
}
