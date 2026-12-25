#!/bin/bash
# Aperçu des paysages sur un ordinateur, sans TV : compile le vrai code de dessin contre des doublures
# d'Android (tools/apercu) et écrit une image, ou une vidéo si l'on demande plusieurs images.
#   tools/apercu.sh lac nuit 71 -2 10 2026-12-24T21 20 1 1 /tmp/noel
#   tools/apercu.sh lac 24 1 9 10 2026-10-20T04 0 480 30 /tmp/journee 0.6666667      (une journée en 16 s)
#   VISITE=12 tools/apercu.sh cretes,lac,horizon,vallee soir 1 9 10 2026-07-20T21 0 2400 30 /tmp/visite 0.6666667      (la caméra passe de l'un à l'autre)
#   (scène, moment ou « soleil » ou nombre d.heures, code météo ou -1, °C, km/h, date, instant en s, nombre d'images, images/s, sortie, échelle)
# Demande un JDK, python3 avec Pillow (lecture du WebP) et, pour les vidéos, ffmpeg.
set -e
cd "$(dirname "$0")/.."
T=${APERCU_TMP:-/tmp/lumen-apercu}
mkdir -p "$T/classes" "$T/assets"
if [ -z "$APERCU_PRET" ]; then
  python3 - "$T/assets" <<'P'
import os, sys
from concurrent.futures import ThreadPoolExecutor
from PIL import Image
out = sys.argv[1]
def conv(f):
    d = os.path.join(out, os.path.relpath(f, 'assets'))
    if os.path.exists(d) and os.path.getmtime(d) >= os.path.getmtime(f): return
    os.makedirs(os.path.dirname(d), exist_ok=True)
    if f.endswith('.txt'): open(d, 'w').write(open(f).read())
    else: Image.open(f).save(d, 'PNG', compress_level=1)
fs = [os.path.join(r, n) for r, _, ns in os.walk('assets/paysages') for n in ns]
list(ThreadPoolExecutor(4).map(conv, fs))
P
  S=src/com/lumen/launcher
  javac -nowarn -encoding UTF-8 -d "$T/classes" $(find tools/apercu -name '*.java') $S/Mood.java $S/Sky.java $S/Light.java $S/SceneArt.java $S/LivingScene.java $S/WeatherFx.java
fi
[ "${10}" ] || exit 0
K=${11:-1}
run() { java -Djava.awt.headless=true -Dassets="$T/assets" -Dvisite="${VISITE:-10}" -cp "$T/classes" com.lumen.launcher.Apercu "$@"; }
if [ "$8" = 1 ]; then run "${@:1:10}" "$K"
else run "${@:1:10}" "$K" | ffmpeg -loglevel error -y -f rawvideo -pix_fmt bgr24 -s "$(python3 -c "print('%dx%d' % (round(1920*$K), round(1080*$K)))")" -r "$9" -i - -c:v libx264 -preset fast -crf 19 -pix_fmt yuv420p -movflags +faststart "${10}.mp4"
fi
