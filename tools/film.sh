#!/bin/bash
# Le vol de Lumen filmé sur un ordinateur, sans TV : le vrai moteur (World, Flight, FilmLight) tourne contre une
# doublure d'OpenGL, ses appels sont rejoués dans un navigateur. Une image JPEG par instant demandé.
#   tools/film.sh /tmp/vol 1280 720 lac,1,40,0,40,0,2026-07-20T21:20,0,1,20,10
#   (dossier, largeur, hauteur, puis un ou plusieurs plans : voir tools/film/Film.java)
#   PETITE=1 : comme une TV à 1 Go ; QUALITE=0 : qualité réduite ; PARTS=2 : deux calculs en parallèle
# Demande un JDK, python3 avec Pillow, node avec Playwright.
set -e
cd "$(dirname "$0")/.."
T=${FILM_TMP:-/tmp/lumen-film}
mkdir -p "$T/classes" "$T/assets/monde"
python3 - "$T/assets/monde" <<'P'
import os, shutil, sys
from PIL import Image
out = sys.argv[1]
for n in os.listdir('assets/monde'):
    s, d = 'assets/monde/' + n, os.path.join(out, n)
    if os.path.exists(d) and os.path.getmtime(d) >= os.path.getmtime(s): continue
    if n.endswith('.webp'): Image.open(s).save(d, 'PNG', compress_level=1)
    else: shutil.copyfile(s, d)
P
S=src/com/lumen/launcher
javac -nowarn -encoding UTF-8 -d "$T/classes" $(find tools/film -name '*.java') $S/World.java $S/Hamlet.java $S/Flora.java $S/Flight.java $S/FilmLight.java $S/Light.java $S/Mood.java $S/Sky.java
OUT=$1 W=$2 H=$3
shift 3
N=${PARTS:-1}
for ((k = 0; k < N; k++)); do
  java -Xmx1500m $JOPT -Dassets="$T/assets" -cp "$T/classes" com.lumen.launcher.Film "$W" "$H" "${QUALITE:-1}" "${PETITE:-0}" "$k/$N" "$@" | node tools/film/rejoue.js "$W" "$H" "$OUT" "${LISSE:-1}" &
done
wait
