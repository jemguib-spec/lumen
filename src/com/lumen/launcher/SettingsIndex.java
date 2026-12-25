// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Réglages trouvables depuis la recherche des applis (« veille », « stockage », « pin »…).
 * Chaque entrée mène à sa rubrique. Java pur, testé.
 */
final class SettingsIndex {
    private SettingsIndex() { }

    /** Cibles spéciales (hors rubriques des réglages). */
    static final int PHONE = -2, STORAGE = -3, HOME = -4, RECO = -5, MATCH = -6, FILM = -7;
    /** Rubriques (mêmes numéros que SettingsPanel). */
    static final int FOND = 1, ACCUEIL = 2, VEILLE = 3, AMBIANCES = 4, SYSTEME = 5, ABOUT = 6, INSTALL = 14,
            PAYSAGES = 15, FOND_AVANCE = 16, REPRENDRE = 18, LISIBILITE = 19, DIAG = 20, AFFICHE = 21, TOUCHES = 22, SONS = 24, NOTIFS = 25, ROOT = 0, BOUTONS = 27, SYNC = 28, MAJ = 29, MAISON = 31, ACCUEIL_AVANCE = 32;

    static final class Entry {
        final String label, where, keywords;
        final int page;
        Entry(String label, String where, int page, String keywords) { this.label = label; this.where = where; this.page = page; this.keywords = keywords; }
    }

    private static final String F = "Fonds et veille", A = "Accueil et applis", V = "Mode veille", M = "Maison", S = "Système";
    static final Entry[] ALL = {
            new Entry("Source du fond d'écran", F, FOND, "fond ecran image photo video wallpaper paysage espace nature animaux"),
            new Entry("Changement de fond", F, FOND, "intervalle duree changer fond fixe"),
            new Entry("Galerie des fonds", F, FOND, "galerie masquer photos fonds"),
            new Entry("Langue de Lumen", S, LISIBILITE, "langue language english anglais francais traduction"),
            new Entry("Taille du texte", S, LISIBILITE, "texte police grand lisibilite"),
            new Entry("Contraste renforcé", S, LISIBILITE, "contraste lisibilite"),
            new Entry("Bandeau d'accueil", A, ACCUEIL_AVANCE, "bandeau salutation bonjour bonsoir"),
            new Entry("Bouton Maison (Home Assistant)", A, BOUTONS, "maison home assistant domotique lumiere"),
            new Entry("Applis masquées", A, ACCUEIL_AVANCE, "masquees cachees applis"),
            new Entry("Horloge de l'accueil", A, ACCUEIL_AVANCE, "horloge heure"),
            new Entry("Lancer le mode veille", V, VEILLE, "veille ecran repos"),
            new Entry("Images du mode veille", V, VEILLE, "veille images paysages"),
            new Entry("Écran de nuit", V, VEILLE, "nuit horloge noir sommeil"),
            new Entry("Météo et ville", V, VEILLE, "meteo ville temps temperature"),
            new Entry("Économiseur d'écran de la TV", V, VEILLE, "economiseur ecran screensaver daydream"),
            new Entry("Ambiances", F, AMBIANCES, "ambiances cheminee feu pluie videos son"),
            new Entry("Stockage", S, STORAGE, "stockage espace memoire plein vider supprimer cache"),
            new Entry("Rechercher une mise à jour", S, MAJ, "mise a jour version update rechercher"),
            new Entry("Notifications des applis", "Réglages", NOTIFS, "notifications notification alerte nouvelle sortie episode message cloche"),
            new Entry("Boutons de l'accueil", A, BOUTONS, "boutons bouton rond ronds masquer afficher cacher icones parametres tv profils ambiances entrees recherche cloche"),
            new Entry("Réglages de Lumen", "Réglages", ROOT, "reglages parametres options menu lumen"),
            new Entry("Bouton Sons sur l'accueil", A, BOUTONS, "bouton sons haut parleur masquer afficher accueil"),
            new Entry("Sons de l'interface", S, SONS, "sons son bip bips beep bruit bruits clic couper muet silence volume jeu timbre"),
            new Entry("Code PIN", S, SYSTEME, "code pin verrou enfant parental"),
            new Entry("Relier à une autre TV (réglages identiques)", S, SYNC, "synchro synchroniser synchronisation autres autre tv televiseur televiseurs relier lier delier copier envoyer recevoir reglages identiques pareils meme reseau maison"),
            new Entry("À propos et licences", S, ABOUT, "a propos version licences"),
            new Entry("Réglages d'À l'affiche", A, AFFICHE, "affiche tmdb films series plateformes selection type historique pour toi"),
            new Entry("Rangée Reprendre", A, REPRENDRE, "reprendre episodes en cours affiches historique"),
            new Entry("Paysages Lumen animés et météo", F, PAYSAGES, "paysages animes meteo pluie neige saison decors"),
            new Entry("Qualité et espace des vidéos", F, FOND_AVANCE, "qualite 4k hd espace go videos theme villes telecharger"),
            new Entry("Journal d'erreurs et mesures", S, DIAG, "journal erreurs mesures diagnostic redemarrer parametres tv conseils"),
            new Entry("Assistant de premier démarrage", S, DIAG, "assistant premier demarrage bienvenue configuration configurer recommencer profil cles"),
            new Entry("Installation", S, INSTALL, "installation installer adb accueil par defaut google launcher desactiver commandes"),
            new Entry("Nouveautés de la version", S, MAJ, "nouveautes version changements quoi de neuf"),
            new Entry("Touches de la télécommande", S, TOUCHES, "telecommande touche touches bouton boutons relier raccourci guide info couleur chiffre"),
            new Entry("Relier un téléphone", "Réglages", PHONE, "telephone qr code smartphone telecommande"),
            new Entry("Soirée film", M, FILM, "soiree film cinema lumieres volets tamiser baisser noir"),
            new Entry("Réglages de la soirée film", M, MAISON, "soiree film cinema piece appli volets lumieres"),
            new Entry("Caméra quand on sonne", M, MAISON, "camera sonnette porte interphone visiophone sonne entree"),
            new Entry("Alertes de la maison", M, MAISON, "alertes porte fenetre fuite fumee garage maison"),
            new Entry("Maison", "Home Assistant", HOME, "maison home assistant lumieres scenes volets"),
            new Entry("À l'affiche", "Films et séries du moment", RECO, "affiche films series tendances populaire recommandations nouveautes top"),
            new Entry("Ciné-Match", "Trouver un film en quelques ◀ ▶, seul ou à deux", MATCH, "cine match cinematch tinder swipe coup de coeur choisir un film quoi regarder ce soir duo a deux"),
            new Entry("Clé TMDB (films du moment)", A, AFFICHE, "cle tmdb api themoviedb films moment"),
            new Entry("Clé Pexels", F, FOND_AVANCE, "cle pexels api videos"),
            new Entry("Fonds masqués", F, FOND_AVANCE, "fonds masques caches reafficher fond suivant"),
            new Entry("Effets visuels", A, ACCUEIL_AVANCE, "effets visuels halo lueur couleurs accordees animation"),
    };

    /** Réglages qui correspondent à la recherche (au plus max). */
    static List<Entry> search(String q, int max) {
        List<Entry> out = new ArrayList<>();
        String f = AppCategory.fold(q == null ? "" : q).trim();
        if (f.length() < 2) return out;
        for (Entry e : ALL) {
            if (AppCategory.matches(e.label, f) || AppCategory.fold(e.keywords).contains(f)) out.add(e);
            if (out.size() >= max) break;
        }
        return out;
    }
}
