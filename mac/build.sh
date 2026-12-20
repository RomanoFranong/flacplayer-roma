#!/bin/sh
# Builds "Album Drop.app" next to this script. Needs the Xcode command line tools.
set -e
cd "$(dirname "$0")"
app="build/Album Drop.app/Contents"
mkdir -p "$app/MacOS"
cp Info.plist "$app/Info.plist"
swiftc -O -parse-as-library -swift-version 5 -o "$app/MacOS/AlbumDrop" Sources/*.swift
codesign --force --sign - "build/Album Drop.app"
echo "Built $(pwd)/build/Album Drop.app"
