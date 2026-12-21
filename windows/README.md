# Album Drop for Windows

A port of the macOS app in `../mac`: send album folders to the phone over Wi-Fi, and see and delete the phone's music.
WPF on .NET 8; the phone is found with Bonjour/mDNS (`_flacdrop._tcp`, via the `Zeroconf` package).

## Build
Needs the .NET 8 SDK (`winget install Microsoft.DotNet.SDK.8`).

```powershell
dotnet build windows/AlbumDrop.csproj -c Release
```

Single-file build: `dotnet publish windows/AlbumDrop.csproj -c Release -r win-x64 --self-contained false -p:PublishSingleFile=true -o windows/publish`

## Command line
Same as the Mac app: `AlbumDrop.exe --send host[:port] code folder…`, `--list host[:port] code`,
`--delete host[:port] code id…`.

## Notes
- Windows Firewall may ask to allow mDNS discovery the first time; if the phone is not listed, type its IP address
  in *Or address* instead.
- **The connection to the phone is not encrypted**; use a network you trust.
