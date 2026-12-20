#!/bin/zsh
# Records the trailer's scenes from the app on a running emulator (1080x2400) into $1.
# Run after the demo library (library.py) is in the emulator's Music folder and the app is open on the Library menu.
OUT=$1; export ANDROID_SERIAL=${ANDROID_SERIAL:-emulator-5554}; A=~/Library/Android/sdk/platform-tools/adb
tap(){ $A shell input swipe $1 $2 $1 $2 120; }
menu(){ tap 540 1250; sleep ${1:-0.8}; }
select_(){ tap 540 1595; sleep ${1:-0.8}; }
# Taps the row or control carrying this exact text.
row(){ $A shell uiautomator dump /sdcard/u.xml >/dev/null; $A pull /sdcard/u.xml $OUT/u.xml >/dev/null
  local at=$(python3 -I -c '
import re,sys,xml.etree.ElementTree as E
n=[n for n in E.parse(sys.argv[1]).iter("node") if n.get("text","").startswith(sys.argv[2])][0]
a,b,c,d=map(int,re.findall(r"\d+",n.get("bounds")));print((a+c)//2,(b+d)//2)' $OUT/u.xml "$1")
  [[ -n $at ]] || { echo "no row $1"; return 1; }; tap ${=at}; sleep ${2:-1}; }
# A finger circling the wheel: degrees to turn (negative is anticlockwise), starting at the top right.
spin(){ $A shell "$(python3 -I -c '
import math,sys
deg=float(sys.argv[1]); step=17 if deg>0 else -17
def at(a): return "%d %d" % (540+350*math.cos(math.radians(a)), 1595+350*math.sin(math.radians(a)))
a=-55; out=["input motionevent DOWN "+at(a)]
for i in range(int(deg/step)): a+=step; out.append("input motionevent MOVE "+at(a))
out.append("input motionevent UP "+at(a)); print("; ".join(out))' $1)"; }
rec(){ $A shell screenrecord --bit-rate 24000000 --time-limit $2 /sdcard/$1.mp4 & sleep 1.2; }
done_(){ wait; $A pull /sdcard/$1.mp4 $OUT/$1.mp4 >/dev/null; echo "recorded $1"; }

root(){ for i in 1 2 3 4; do menu 0.6; done; }
theme(){ root; row Settings; row Theme; row $1; root; }

case $2 in
scroll) root; row Music; row Songs
  rec scroll 14; sleep 0.5; spin 270; sleep 0.3; spin 200; sleep 0.3; spin -330; sleep 0.5; select_ 3; done_ scroll ;;
playing) root; row "Now Playing"
  rec playing 12; sleep 2.5; select_ 0.6; spin 200; sleep 0.8; select_ 0.8; select_ 0.8; select_ 2; done_ playing ;;
signal) root; row "Now Playing"
  rec signal 9; sleep 1; row "FLAC" 5; done_ signal ;;
wall) root; row Music; row "Album Wall"
  rec wall 13; sleep 0.8; for d in 17 17 17 17 17 -17 -17 -17; do spin $d; sleep 0.7; done; done_ wall ;;
themes) theme Silver; row Settings; row Theme
  rec themes 25; for t in Black Slate Paper Pulse Aurora Halftone; do row $t 0.8; done; sleep 1; done_ themes ;;
visuals) for t in Pulse Aurora Grooves Halftone; do theme $t; row "Now Playing" 2; rec $t 9; sleep 8; done_ $t; done; theme Silver ;;
mac) $A shell pm grant dev.flacplayer.app android.permission.ACCESS_LOCAL_NETWORK; root; row "Get Music"
  rec mac 11; sleep 2.5; row "Connect to Mac" 6; done_ mac ;;
esac
