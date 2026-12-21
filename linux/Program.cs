using Avalonia;

namespace AlbumDrop;

public static class Program
{
    /// <summary>Without a window: `--send`, `--list`, `--delete` or `--discover`, as in the Mac and Windows apps.</summary>
    [STAThread]
    public static int Main(string[] args)
    {
        if (args.Length > 0 && args[0] == "--discover")
        {
            foreach (var h in Zeroconf.ZeroconfResolver.ResolveAsync("_flacdrop._tcp.local.", TimeSpan.FromSeconds(4)).GetAwaiter().GetResult())
            {
                Console.WriteLine($"host: {h.DisplayName} / {h.Id} / {string.Join(",", h.IPAddresses)}");
                foreach (var (key, s) in h.Services) Console.WriteLine($"  key='{key}' name='{s.Name}' port={s.Port}");
            }
            return 0;
        }
        if (args.Length > 0 && args[0] is "--send" or "--list" or "--delete")
            return Cli.Run(args).GetAwaiter().GetResult();

        return AppBuilder.Configure<App>().UsePlatformDetect().StartWithClassicDesktopLifetime(args);
    }
}
