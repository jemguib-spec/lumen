// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

/**
 * Disposition des tuiles de la page Maison pour que tout tienne sur un écran, sans défiler :
 * nombre de colonnes, taille des tuiles, en évitant une tuile seule sur sa rangée. Le chauffage
 * prend une colonne à gauche, deux rangées par chauffage. Java pur, testé.
 */
final class GridFit {
    private GridFit() { }

    /** Colonnes de tuiles à droite du chauffage, rangées, largeur et hauteur d'une tuile ; fits : tout tient en hauteur. */
    static final class Layout {
        final int cols, rows, tw, th;
        final boolean fits;
        Layout(int cols, int rows, int tw, int th, boolean fits) { this.cols = cols; this.rows = rows; this.tw = tw; this.th = th; this.fits = fits; }
        /** Hauteur de toute la grille (le chauffage compris). */
        int height(int gap, int climates) { int r = Math.max(Math.max(rows, 2 * climates), 1); return r * th + (r - 1) * gap; }
    }

    /**
     * n tuiles (sans le chauffage), climates : chauffages empilés dans une colonne à gauche ; w, h : la place
     * disponible ; minTh, maxTh : bornes de la hauteur d'une tuile ; ratio : hauteur ≈ largeur × ratio
     * au plus. Sans solution qui tienne, la plus grande lisible (on défilera).
     */
    static Layout choose(int n, int climates, int w, int h, int gap, int minTh, int maxTh, float ratio) {
        boolean climate = climates > 0;
        if (n <= 0) n = 0;
        Layout best = null;
        double bestScore = -1;
        for (int cols = 2; cols <= 6; cols++) {
            int total = cols + (climate ? 1 : 0);
            int tw = (w - (total - 1) * gap) / total;
            if (tw <= 0) continue;
            int rows = n == 0 ? 0 : (n + cols - 1) / cols;
            int hr = Math.max(Math.max(rows, 2 * climates), 1);
            int byHeight = (h - (hr - 1) * gap) / hr;
            int th = Math.min(Math.min(maxTh, Math.round(tw * ratio)), byHeight);
            boolean fits = th >= minTh;
            if (!fits) th = Math.max(minTh, Math.min(maxTh, Math.round(tw * ratio)));
            // rangées trop peu remplies (tuile seule, colonnes vides) : moins bien
            int last = rows == 0 ? 0 : n - (rows - 1) * cols;
            double fill = rows == 0 ? 1 : (double) n / (rows * cols);
            double score = (double) tw * th * (0.55 + 0.45 * fill);
            if (rows > 1 && last == 1) score *= 0.6;
            if (rows == 1 && n < cols) score *= 0.5 + 0.5 * n / (double) cols;
            if (th < tw * 0.30f) score *= 0.7; // tuiles trop plates
            if (!fits) score *= 0.01;
            if (score > bestScore) { bestScore = score; best = new Layout(cols, rows, tw, th, fits); }
        }
        return best;
    }
}
