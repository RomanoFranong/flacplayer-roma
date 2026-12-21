# Album Drop for Linux

The same app as `../mac` and `../windows`, built with Avalonia on .NET 8. The code that talks to the phone
(`../shared`) is shared with the Windows app; only the window is different.

## Run
```bash
tar xzf Album-Drop-v1.0.0-linux-x64.tar.gz
./AlbumDrop
```
Self-contained: no .NET install needed. Needs a desktop session (X11 or Wayland via XWayland) and, for finding the
phone automatically, a network that allows multicast. If it is not listed, type its IP address in *Or address*.

## Build
Works from Windows, macOS or Linux with the .NET 8 SDK:
```bash
dotnet publish linux/AlbumDrop.Linux.csproj -c Release -r linux-x64 --self-contained true \
  -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -o linux/publish
```
Command line, as in the other apps: `AlbumDrop --send host[:port] code folder…`, `--list`, `--delete`, `--discover`.

**The connection to the phone is not encrypted**; use a network you trust.
