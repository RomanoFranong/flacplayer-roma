#!/bin/zsh
# Turns the recordings in $1 (record.sh) into ../FLACPlayer-trailer.mp4, 1920x1080 at 60 fps.
# Stills only, for checking: build.sh <recordings> 2,8,16
set -e
W=$1; HERE=${0:a:h}; FONT=$HERE/../../ui/screen/src/main/res/font/pixelify_sans.ttf
for n in scroll wall playing signal themes Pulse Aurora Grooves Halftone mac; do
  [[ -d $W/frames/$n && $W/frames/$n -nt $W/$n.mp4 ]] && continue
  rm -rf $W/frames/$n; mkdir -p $W/frames/$n
  ffmpeg -v error -i $W/$n.mp4 -vf "fps=60,scale=486:1080:flags=lanczos" -q:v 2 $W/frames/$n/%05d.jpg
done
swiftc -O -o $W/compose $HERE/compose.swift
if [[ -n $2 ]]; then $W/compose $W/frames $FONT $2 $W; exit; fi
PYTHONDONTWRITEBYTECODE=1 python3 -c "import sys; sys.path.insert(0, '$HERE'); from music import *; save('$W/soundtrack.wav', render(60, seed=7, full_from=4.0, fade=3.0))"
$W/compose $W/frames $FONT | ffmpeg -v error -y -f rawvideo -pix_fmt rgba -s 1920x1080 -r 60 -i - -i $W/soundtrack.wav \
  -vf "scale=out_color_matrix=bt709,format=yuv420p" -c:v libx264 -preset medium -crf 18 \
  -colorspace bt709 -color_primaries bt709 -color_trc bt709 -c:a aac -b:a 256k -movflags +faststart -shortest $HERE/../FLACPlayer-trailer.mp4
