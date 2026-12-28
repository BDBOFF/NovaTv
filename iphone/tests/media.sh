#!/bin/bash
# Petites vidéos de test : film MKV (H.264, 2 pistes audio dont AC3, sous-titres) et flux direct TS
set -e
cd "$(dirname "$0")"; mkdir -p media
printf '1\n00:00:01,000 --> 00:00:59,000\nSous-titre de test : é à ç\n' > media/s.srt
ffmpeg -loglevel error -y -f lavfi -i testsrc2=s=1280x720:r=25:d=60 -f lavfi -i sine=440:d=60 -f lavfi -i sine=880:d=60 -i media/s.srt \
  -map 0:v -map 1:a -map 2:a -map 3 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a:0 aac -c:a:1 ac3 -c:s srt \
  -metadata:s:a:0 language=fre -metadata:s:a:1 language=eng -metadata:s:s:0 language=fre media/film.mkv
ffmpeg -loglevel error -y -f lavfi -i testsrc2=s=1280x720:r=25:d=60 -f lavfi -i sine=440:d=60 -c:v libx264 -preset ultrafast \
  -pix_fmt yuv420p -g 25 -c:a mp2 -f mpegts media/live.ts
