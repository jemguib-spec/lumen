# Lumen

Écran d'accueil (launcher) pour Android TV / Google TV : minimaliste, en verre dépoli, sans publicité, sans compte, sans télémétrie.

![L'accueil de Lumen : les applis en grands mots sur une ligne de lumière, devant un paysage animé](docs/captures/accueil.jpg)

*Captures prises sur un émulateur Android TV (1080p) avec Lumen 4.26.3, refaites automatiquement par la CI (`tools/captures.sh`).*

Lumen remplace l'accueil de la TV : tes applis en grands mots, posés sur une ligne de lumière devant un fond vivant (paysages qui suivent le soleil et la météo, photos, vidéos), et autour, tout ce qu'on attend d'un salon tranquille : ambiances avec minuterie de sommeil, mode veille, lumières de la maison, télécommande sur le téléphone, profils et code PIN. Tout se règle à la télécommande, en français ou en anglais.

Installation et utilisation détaillée : [INSTALLATION.md](INSTALLATION.md) · Sécurité et organisation du code : [SECURITE.md](SECURITE.md)

---

## L'accueil

<img src="docs/captures/accueil-selection.jpg" width="49%" alt="Rangée Reprendre : le fond est celui de l'épisode choisi, la ligne montre son avancement">

- **La ligne** : les favoris en grands mots, ◀ ▶ les fait glisser. ▲ ▼ change de rangée : Lumen (Rechercher, Ambiances, Réglages…), Applis, Reprendre, À l'affiche, Maison. La ligne souligne le mot choisi, ou montre l'avancement d'un épisode et l'intensité d'une lumière.
- **La rangée Lumen** (▲ depuis les applis, rappelée en haut à gauche) : Rechercher, Ambiances, Entrées (si la TV a des entrées HDMI ou des chaînes), Maison, Profils, Toutes les applications, Paramètres de la TV, Réglages. Le nombre de notifications s'y ajoute quand il y en a ; Sons (coupés d'un appui) est masqué par défaut. Chaque mot s'affiche ou se masque dans Réglages › Accueil et applis › Boutons de l'accueil. À droite, l'horloge et la date, dans la langue de Lumen.
- **Notifications** : quand une appli annonce une nouvelle sortie, un épisode ou un message, une petite carte de verre l'affiche à gauche, puis la notification reste dans le **volet** : ▲ depuis la rangée Lumen (ou OK sur les notifications) le fait descendre, avec la météo à gauche (température, ciel, trois jours suivants, soleil) puis toutes les notifications côte à côte ; OK en ouvre une dans son appli (accès aux notifications à autoriser une fois).
- **Paramètres de la TV** en un appui : réseau, Bluetooth, son, image, entrées, puis tous les paramètres d'Android.
- **Bandeau d'accueil** au-dessus des mots : salutation selon l'heure et météo de ta ville, ou l'épisode en cours de l'appli choisie.
- **État de la TV** sous l'horloge, seulement quand il y a quelque chose à dire : pas de réseau, pile de la télécommande faible, mise à jour prête.
- **Applis selon l'heure** : l'appli que tu ouvres d'habitude à ce moment est déjà sélectionnée (calcul fait sur la TV, rien n'est envoyé).
- **Reprendre** (▼ depuis les applis) : les épisodes en cours que tes applis partagent avec la TV, avec leur image en fond et leur avancement sur la ligne. ◀ depuis la première appli : les dernières applis utilisées.
- **À l'affiche** (une rangée de plus, clé TMDB facultative) : films et séries du moment, filtrés sur tes applis, avec « Regarder sur… », bande-annonce et titres similaires.
- **Appui long sur OK** : déplacer, ajouter ou retirer des favoris, masquer, verrouiller par code, fermer, infos, désinstaller.
- Accueil presque vide (premier lancement) : une ligne explique comment ajouter ses applis.
- Au bout de 45 s sans toucher la télécommande, l'interface s'efface pour laisser le fond.

## Toutes les applications et la recherche

<img src="docs/captures/applications.jpg" width="49%" alt="Page Applications : recherche, favoris et applis rangées par catégorie">

- ▼ depuis la dernière rangée de l'accueil, ou « Toutes les applis » : une recherche en haut, puis des rangées rangées toutes seules — Favoris, « Ce soir » (les habitudes), Vidéo et TV, Musique et radio, Jeux, Outils et autres, Sources HDMI.
- La **recherche** (loupe, touche Recherche ou micro de la télécommande) trouve les applis, les épisodes en cours, les réglages, les ambiances et les appareils de la maison. Elle tolère les fautes et les initiales (« netflx », « ytm »), et propose « Chercher « … » dans » Google TV ou directement dans Netflix, Plex, YouTube…
- « plex Dune » ou « netflix stranger things » cherche le titre directement dans l'appli.

## Fonds d'écran

<img src="docs/captures/fond.jpg" width="49%" alt="Réglages › Fond d'écran"> <img src="docs/captures/galerie.jpg" width="49%" alt="Galerie des fonds : chaque image se coche ou se décoche">

Réglages › Fond d'écran, au choix :

| Source | Ce que c'est |
|---|---|
| **Paysages Lumen** | Haute vallée, lac, cap et son phare : relief et nuages calculés par Lumen (`tools/scenes.py`), un ciel propre à chacun. Aube, jour, soir, nuit suivent le vrai lever et coucher du soleil de ta ville ; vraie phase de la Lune ; brume, pluie, neige au sol, orage selon la météo réelle ; touches discrètes à Noël, au Nouvel An, à Halloween, le 14 juillet, mi-août et les soirs de juin ; mélèzes dorés en automne. |
| **Paysages animés** | Des sommets en îles sur une mer de nuages qui défile lentement, avec la même météo et les mêmes saisons. |
| **Espace, Nature, Animaux** | Photos primées de Wikimedia Commons et de la NASA, jusqu'en 4K, avec auteur et licence. |
| **Vidéos 4K** | Vraies prises de vue (villes en drone, paysages, la Terre vue de l'ISS), à choisir sur aperçus : rien n'est téléchargé sans être coché. |
| **Mélange de photos**, **Photo du jour** | Les photos mélangées, ou la photo du jour de Wikimedia Commons avec sa légende. |
| **Mes photos et vidéos** | Celles envoyées depuis le téléphone. |

Changement de fond toutes les 15 s à 5 min ou jamais, galerie pour cocher chaque image, « Masquer ce fond », qualité HD ou 4K et place réservée aux vidéos (3 à 20 Go). Lumen garde toujours de la place libre sur la TV.

Les paysages Lumen sont générés par `tools/scenes.py` :

![Les paysages Lumen : haute vallée, lac, cap et mer de nuages, à l'aube, le jour, le soir et la nuit](docs/paysages.jpg)

## Ambiances et minuterie de sommeil

Bouton ✦ de l'accueil : de vraies vidéos en plein écran avec leur son — **Cheminée, Pluie, Aquarium, Nuit étoilée, Vagues, Neige**. ◀ ▶ changent d'ambiance, OK ouvre le menu : choisir les vidéos (sur aperçus), couper le son, **minuterie** de 15, 30, 60 ou 90 min (le son baisse, l'écran passe au noir, la TV se met en veille). Tes propres vidéos, envoyées depuis le téléphone, passent en premier.

## Mode veille

<img src="docs/captures/veille-reglages.jpg" width="49%" alt="Réglages › Mode veille"> <img src="docs/captures/mode-veille.jpg" width="49%" alt="Le mode veille : l'heure en grand sur la ligne du soleil">

- Après 1 à 10 minutes sans activité (ou jamais) : le fond en plein écran et l'heure en très grand, posée sur **une ligne** qui avance du lever au coucher du soleil, puis du coucher au lever. Dessous, la date, la météo, le prochain lever ou coucher et la phase de la Lune. L'ensemble bouge de quelques pixels chaque minute pour protéger l'écran.
- **Écran de nuit** (de 22 h, 23 h ou minuit jusqu'à 7 h) : presque noir, une grande horloge très douce.
- Images au choix (comme l'accueil, paysages, espace, nature, photos…), et Lumen peut devenir l'**économiseur d'écran officiel** de la TV, par-dessus n'importe quelle appli.

## Le téléphone comme télécommande

<img src="docs/captures/telephone.jpg" width="49%" alt="Le QR code pour piloter la TV depuis le téléphone"> <img src="docs/captures/page-telephone.jpg" width="49%" alt="La page du téléphone : Télécommande, Ouvrir, Régler">

Réglages › Téléphone affiche un **QR code** : scanné sur le même Wi-Fi, il ouvre une page avec trois onglets — **Télécommande** (pavé tactile, volume, lecture, écrire ou dicter dans la recherche), **Ouvrir** (une appli, une source HDMI, une ambiance, Ciné-Match à deux) et **Régler** (tes photos et vidéos, les fonds, les favoris, les profils, Home Assistant, le stockage, la sauvegarde, le code PIN). Chaque nouveau téléphone doit être accepté sur la TV ; tout reste sur le réseau local, un seul téléphone à la fois.

## Maison (Home Assistant)

<img src="docs/captures/maison.jpg" width="49%" alt="Maison : chaque appareil sur sa ligne, dans la couleur de la lumière">

Bouton Maison de l'accueil, une fois Home Assistant relié depuis le téléphone : lumières, prises, scènes, volets et lecteurs chacun sur sa ligne. La ligne d'une lumière allumée prend sa vraie couleur, aussi loin que son intensité ; OK maintenu puis ◀ ▶ règle l'intensité ou la position ; un onglet par pièce. Les scènes favorites se lancent depuis l'accueil, et le mode **Cinéma** tamise les lumières quand un film démarre. Serrures et alarmes ne sont jamais pilotables depuis la TV.

## Profils, enfants et code PIN

<img src="docs/captures/profils.jpg" width="49%" alt="Profils : un par personne, « Qui regarde ? » au démarrage">

- Un **profil** par personne : favoris, fond, affichage, mode veille, sons, recherches et habitudes, et une **image** au choix (un personnage ou un motif dessinés par Lumen, sinon l'initiale). Dès deux profils, « Qui regarde ? » s'affiche au démarrage.
- **Profil enfant** : seulement ses applis favorites ; tout le reste (réglages, autres applis, sortir du profil) demande le code.
- **Code PIN** facultatif pour les réglages, la désinstallation et les applis verrouillées.

## Plusieurs TV dans la maison

Deux TV **reliées** restent identiques, en permanence. Pour les relier : sur la TV qui doit suivre, Réglages › Système › Autres TV › **Recevoir** affiche un code à 6 chiffres ; sur la TV de référence, même page, choisis l'autre TV dans la liste (trouvée toute seule sur le Wi-Fi, ou par son adresse) et tape le code. L'autre TV prend tous ses réglages, puis chaque changement fait sur l'une arrive sur l'autre en quelques secondes quand Lumen est à l'écran sur les deux, sinon dès qu'il y revient. Une TV neuve peut le faire dès l'installation : l'assistant du premier démarrage propose « Me synchroniser avec une autre TV du foyer ».

Tout est synchronisé : profils, favoris, applis masquées et verrouillées, fonds, boutons, sons, vidéos cochées, ville de la météo, clés TMDB et Pexels, Home Assistant, code PIN, habitudes. Restent propres à chaque TV : les touches de la télécommande, la place réservée aux vidéos et la qualité 4K. Les échanges sont chiffrés (personne sur le Wi-Fi ne peut les lire ni retrouver le code). « Délier les deux TV » les sépare ; chacune garde alors ses réglages. Il faut Lumen 4.34 ou plus sur les deux TV.

## Tous les réglages

<img src="docs/captures/reglages.jpg" width="49%" alt="Les réglages : les rubriques"> <img src="docs/captures/accueil-et-applis.jpg" width="49%" alt="Réglages › Accueil et applis">
<img src="docs/captures/systeme.jpg" width="49%" alt="Réglages › Système : mises à jour, code PIN, sauvegarde, diagnostic">

Bouton Réglages ou touche Menu. Les réglages à deux états ont un interrupteur ; ceux à plusieurs valeurs se changent avec ◀ ▶ sans quitter la ligne.

| Rubrique | Ce qu'on y règle |
|---|---|
| **Fond d'écran** | Source, suivre l'heure de la journée, rythme de changement, Paysages Lumen (animés, météo, décors de saison), galerie, fonds vidéo, fond suivant, masquer un fond ; Avancé : 4K/HD, place pour les vidéos, thème et villes des vidéos, clé Pexels |
| **Accueil et applis** | Bandeau d'accueil, horloge, estomper l'interface au repos, applis selon l'heure ; Boutons de l'accueil (un interrupteur par mot de la rangée Lumen : Notifications, Rechercher, Ambiances, Entrées, Maison, Profils, Toutes les applications, Paramètres de la TV, Sons, Réglages) ; Reprendre (affiches, fond de l'épisode en cours) ; Lisibilité (langue, taille du texte, contraste renforcé) ; À l'affiche (clé TMDB, plateformes, tri, historique) ; applis masquées |
| **Mode veille** | Délai, images, écran de nuit, lancer le mode veille, ville pour la météo, économiseur d'écran de la TV |
| **Ambiances** | Ouvrir, choisir les vidéos, son de la vidéo |
| **Sons** | Sons de l'interface, jeu de sons (Cristal, Bois, Gouttes, Ouate), volume propre à Lumen, écouter |
| **Notifications** | Afficher les notifications sur l'accueil, accès aux notifications, durée à l'écran (6, 10 ou 20 s), applis qui notifient (les couper une à une), dernières notifications, essayer |
| **Profils** | Ajouter, renommer, image du profil, supprimer, profil enfant, profil au démarrage |
| **Téléphone** | QR code, accès du téléphone (complet ou télécommande seulement), télécommande dans les autres applis |
| **Télécommande** | Relier les touches sans rôle (Guide, Info, couleurs, chiffres…) à une fonction ou à une appli |
| **Système** | Mises à jour (automatiques, nouveautés), stockage, code PIN, sauvegarde des réglages, autres TV (relier deux TV pour qu'elles restent identiques), assistant de premier démarrage, assistant d'installation, diagnostic (mesures à l'écran, journal d'erreurs, redémarrer Lumen), à propos, licences |

## Accessibilité

Français ou anglais (réglage par profil), trois tailles de texte, contraste renforcé, lecteur d'écran TalkBack pris en charge, recherche vocale par le micro de la télécommande.

## Vie privée

Aucune publicité, aucun compte, aucune télémétrie. Internet sert seulement à télécharger, en HTTPS et depuis une liste fermée de serveurs (Wikimedia Commons, NASA, Open-Meteo ; TMDB et Pexels seulement avec ta clé), des contenus sous licence libre, vérifiés avant affichage. Les habitudes, l'historique et les notifications des applis restent sur la TV (les notifications ne sont même pas enregistrées). Détails dans [SECURITE.md](SECURITE.md).

## Installer

En bref (détails et commandes exactes dans [INSTALLATION.md](INSTALLATION.md)) : activer le débogage USB sur la TV, `adb install Lumen.apk`, puis désactiver l'accueil Google (réversible). Au premier lancement, un **assistant de premier démarrage** demande s'il faut démarrer de zéro (prénom, accueil, boutons, clés via le téléphone) ou se synchroniser avec une autre TV du foyer ; puis Lumen affiche lui-même un **assistant d'installation** avec l'état de la TV, les commandes à copier (adresse IP déjà remplie) et un QR code vers le guide. Ensuite, Lumen se met à jour tout seul depuis les Releases GitHub, après vérification de la signature.

---

## Compiler

Sous Ubuntu/Debian :

    sudo apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 openjdk-17-jdk
    ./build.sh        # produit build/Lumen.apk
    tests/run.sh      # tests

`build.sh` crée une clé de signature locale (`lumen.keystore`) si elle n'existe pas. Garde la même clé pour pouvoir installer les mises à jour par-dessus l'appli existante.

`dist/services.json` : clé TMDB partagée du projet (facultative), proposée aux TV qui n'ont pas de clé personnelle pour « À l'affiche ». Pour la fournir, crée une clé gratuite sur themoviedb.org, mets-la dans le champ `tmdb` et pousse sur `main`.

`tools/i18n_check.py` vérifie que chaque texte de l'interface a sa traduction (`assets/lang/en.tsv`).

`tools/scenes.py` régénère les paysages de `assets/paysages` (Python : numpy, scipy, numba, Pillow) ; `tools/apercu.sh` les dessine sur un ordinateur avec le vrai code de la TV, à l'heure, à la date et par le temps de son choix.

Police : Inter (licence OFL, `assets/fonts/LICENCE-Inter.txt`).

## Vérification continue

À chaque envoi, GitHub Actions compile Lumen, lance les tests, contrôle la cohérence de `dist/latest.json` et du `CHANGELOG.md`, puis installe l'APK sur un émulateur Android TV :

- `tools/smoke.sh` parcourt l'accueil, la page Applications et les réglages, et vérifie qu'il n'y a ni plantage ni blocage ;
- `tools/captures.sh` fait ensuite la visite guidée de l'interface en français, écran par écran.

Les captures sont dans l'artefact « captures » de chaque exécution (onglet Actions) ; la CI se relance à la main sur une branche (« Run workflow »). Les deux scripts marchent aussi sur une TV branchée en adb : `tools/smoke.sh build/Lumen.apk captures`, puis `tools/captures.sh captures/visite`. Les captures du README sont celles de `docs/captures/`, réduites à 1280 pixels de large.

## Publier une mise à jour

Les TV équipées de Lumen lisent toutes les 6 heures (ou à l'ouverture de Réglages › Système) `dist/latest.json` sur la branche `main`, puis téléchargent l'APK de la [GitHub Release](https://github.com/jemguib-spec/lumen/releases) correspondante si la version est plus récente. Les nouveautés de la version s'affichent sur la TV (Réglages › Système › Nouveautés).

1. Augmenter `versionCode` et `versionName` dans `AndroidManifest.xml`.
2. Décrire la version dans `CHANGELOG.md` (section `## <version>`) : c'est le texte de la Release et des nouveautés sur la TV.
3. `tools/publish.sh` (compile, lance les tests, crée la Release `v<version>` avec l'APK, met à jour `dist/latest.json`). Nécessite `gh` connecté.
4. Pousser sur `main`.

L'APK doit être signé avec la même clé (`lumen.keystore`, jamais publiée) que la version installée : sinon Lumen le refuse, et Android aussi.

`dist/Lumen.apk` n'est plus qu'un pont pour les TV encore en 4.19 ou avant, qui ne connaissent pas les Releases ; `tools/publish.sh --sans-pont` cesse de le publier quand toutes les TV sont passées.

## Contribuer

Voir [CONTRIBUTING.md](CONTRIBUTING.md) : compiler, tester, proposer une idée ou signaler un problème.

## Licence
Copyright (C) 2026 jemguib-spec. Lumen est un logiciel libre : vous pouvez le redistribuer et le modifier selon les termes de la GNU General Public License, version 3 ou (à votre choix) toute version ultérieure. Il est distribué sans aucune garantie. Voir [LICENSE](LICENSE).
