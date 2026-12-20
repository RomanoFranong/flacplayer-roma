# Writes the demo albums as tagged 24-bit/96 kHz FLAC with embedded covers, and the trailer's soundtrack.
import subprocess, sys, os
from music import render, save
work = sys.argv[1]
albums = [("Tidal Lanterns","Mira Sol",["Harbour Lights","Low Water","Night Ferry"]),
          ("Green Static","The Fernways",["Undergrowth","Canopy","Moss Radio"]),
          ("Quarter Turns","Ada North",["Corner Piece","Primary","Blueprint"]),
          ("Neon Meridian","Vector Bloom",["Sunset Grid","Afterglow","Night Drive"]),
          ("Paper Mountains","Juno Vale",["First Ascent","Ridge Line","Summit"]),
          ("Rain Gardens","Ostara",["Droplets","Petrichor","Overflow"])]
for a, (album, artist, titles) in enumerate(albums):
    for t, title in enumerate(titles):
        wav = f"{work}/tmp.wav"; save(wav, render(24, seed=a*10+t+1, transpose=[0,-2,3,0,5,-4][a], full_from=0 if (a, t) else 0))
        folder = f"{work}/lib/{album}"; os.makedirs(folder, exist_ok=True)
        subprocess.run(["ffmpeg","-v","error","-y","-i",wav,"-i",f"{work}/cover{a}.jpg","-map","0:a","-map","1:v",
            "-c:v","copy","-disposition:v","attached_pic","-ar","96000","-sample_fmt","s32","-bits_per_raw_sample","24",
            "-metadata",f"title={title}","-metadata",f"artist={artist}","-metadata",f"album={album}",
            "-metadata",f"track={t+1}","-c:a","flac",f"{folder}/{t+1:02d} {title}.flac"], check=True)
