using System.Runtime.InteropServices;
using System.Windows;

namespace AlbumDrop;

/// <summary>Without a window: `--send host[:port] code folder…`, `--list host code` or `--delete host code id…`.</summary>
public static partial class Program
{
    [LibraryImport("kernel32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool AttachConsole(int processId);

    [STAThread]
    public static int Main(string[] args)
    {
        if (args.Length > 0 && args[0] == "--discover")
        {
            AttachConsole(-1);
            foreach (var h in Zeroconf.ZeroconfResolver.ResolveAsync("_flacdrop._tcp.local.", TimeSpan.FromSeconds(4)).GetAwaiter().GetResult())
            {
                Console.WriteLine($"host: {h.DisplayName} / {h.Id} / {string.Join(",", h.IPAddresses)}");
                foreach (var (key, s) in h.Services) Console.WriteLine($"  key='{key}' name='{s.Name}' port={s.Port}");
            }
            return 0;
        }
        if (args.Length > 0 && args[0] is "--send" or "--list" or "--delete")
        {
            AttachConsole(-1);
            return Cli.Run(args).GetAwaiter().GetResult();
        }
        var app = new Application { ShutdownMode = ShutdownMode.OnMainWindowClose };
        return app.Run(new MainWindow());
    }

}
