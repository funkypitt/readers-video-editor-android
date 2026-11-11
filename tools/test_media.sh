#!/usr/bin/env bash
# Synthetic test media: a test pattern with a counter, and a voice made by espeak-ng reading a
# text with pauses. Never a personal recording (CHANTIER.md §0).
#
#   tools/test_media.sh OUT_DIR [minutes]     → OUT_DIR/test-<minutes>min.mp4 and .m4a
#   SIZE=640x360 tools/test_media.sh …         a lighter picture (an emulator has little room)
#
# Two minutes for the everyday checks, twenty-five for the interrupted transcription (§11.2).
set -euo pipefail
out=${1:?output folder}
minutes=${2:-2}
mkdir -p "$out"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# Sentences in French then English, each followed by a pause of its own length; a long silence
# every few sentences, like someone who stops to think.
mapfile -t lines <<'EOF'
fr|Bonjour, et bienvenue dans ce petit essai de montage.
fr|Nous allons voir comment couper une vidéo en surlignant son texte.
fr|Chaque mot prononcé apparaît sur la page, à sa place.
fr|On garde ce qui compte, on laisse tomber les hésitations.
en|This part is in English, to check that the language is found.
en|The words are placed on the moments where the voice speaks.
fr|Voilà : une phrase, puis une autre ; et enfin la dernière !
fr|Le silence qui suit est long, pour voir s'il devient un passage sans paroles.
en|Thank you for listening, and see you soon.
EOF
pauses=(0.4 0.7 0.3 2.6 0.5 0.9 0.4 3.2 1.0)

n=0
list="$tmp/list.txt"
: > "$list"
total=0
target=$((minutes * 60))
while (( $(printf '%.0f' "$total") < target )); do
  for i in "${!lines[@]}"; do
    lang=${lines[$i]%%|*}; text=${lines[$i]#*|}
    f="$tmp/s$n.wav"
    espeak-ng -v "$lang" -s 160 -w "$f" "$text"
    ffmpeg -v error -y -i "$f" -ar 48000 -ac 1 "$tmp/r$n.wav"
    ffmpeg -v error -y -f lavfi -i "anullsrc=r=48000:cl=mono" -t "${pauses[$i]}" "$tmp/p$n.wav"
    echo "file 'r$n.wav'" >> "$list"; echo "file 'p$n.wav'" >> "$list"
    d=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$tmp/r$n.wav")
    total=$(echo "$total + $d + ${pauses[$i]}" | bc)
    n=$((n + 1))
    (( $(printf '%.0f' "$total") >= target )) && break
  done
done
ffmpeg -v error -y -f concat -safe 0 -i "$list" -c:a pcm_s16le "$tmp/voice.wav"
dur=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$tmp/voice.wav")
# A faint hiss under the voice, as any microphone has.
ffmpeg -v error -y -i "$tmp/voice.wav" -f lavfi -i "anoisesrc=r=48000:a=0.002:seed=7" \
  -filter_complex "[0:a][1:a]amix=inputs=2:duration=first:normalize=0" -ar 48000 -ac 1 "$tmp/sound.wav"
ffmpeg -v error -y -f lavfi -i "testsrc2=size=${SIZE:-1280x720}:rate=30" -i "$tmp/sound.wav" -t "$dur" \
  -c:v libx264 -preset veryfast -crf 28 -pix_fmt yuv420p -c:a aac -b:a 128k -shortest -movflags +faststart \
  "$out/test-${minutes}min.mp4"
ffmpeg -v error -y -i "$tmp/sound.wav" -c:a aac -b:a 96k "$out/test-${minutes}min.m4a"
ls -la "$out/test-${minutes}min.mp4" "$out/test-${minutes}min.m4a"
