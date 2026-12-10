// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import java.util.Locale;

/**
 * Définition des vidéos de fond selon ce que la puce vidéo de la TV sait décoder (règle pure, testée).
 */
final class VideoPolicy {
    private VideoPolicy() { }

    /** Décodeur logiciel (fait au processeur) d'après son nom Android. */
    static boolean softwareCodec(String name) {
        if (name == null) return true;
        String n = name.toLowerCase(Locale.ROOT);
        return n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("c2.google.")
                || n.startsWith("omx.ffmpeg.") || n.contains(".sw.") || n.endsWith(".sw");
    }

    /**
     * Hauteur visée pour une vidéo VP9 : 2160 en mode 4K sinon 1080, sans dépasser ce que la puce
     * décode ; sans puce VP9, 720p (le processeur d'une vieille box suit, pas en 1080p).
     */
    static int vp9Target(boolean want4k, int hardwareHeight) {
        int wanted = want4k ? 2160 : 1080;
        if (hardwareHeight <= 0) return 720;
        return Math.max(720, Math.min(wanted, hardwareHeight));
    }
}
