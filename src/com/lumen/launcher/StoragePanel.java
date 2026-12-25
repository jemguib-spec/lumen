// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Place occupée par Lumen sur la TV, et de quoi la libérer (jamais « Mes photos et vidéos »). */
final class StoragePanel {
    private StoragePanel() { }

    static void open(final MainActivity a) {
        FrameLayout o = a.openOverlay(null);
        final LinearLayout card = a.menuCard(40);
        a.rowRefreshers.clear();
        TextView title = a.heading(L.t("Stockage"));
        card.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView free = a.text(22, "sans-serif", Palette.TEXT_2);
        free.setPadding(a.u(GlassUi.INSET), a.u(10), a.u(GlassUi.INSET), a.u(26));
        card.addView(free, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final long[][] st = {a.online.storage()};
        final Runnable refreshFree = new Runnable() {
            @Override public void run() {
                long left = a.getFilesDir().getUsableSpace();
                String s = L.t("Libre sur la TV : ") + Online.human(left);
                // Lumen ne remplit jamais la TV : il garde de la place libre avant de télécharger
                if (left < Online.RESERVE + (50L << 20))
                    s += L.t("\nVidéos d'ambiance en pause : Lumen garde ") + Online.human(Online.RESERVE) + L.t(" libres");
                else s += L.t("   ·   Lumen garde toujours ") + Online.human(Online.RESERVE) + L.t(" libres");
                free.setText(s);
            }
        };
        refreshFree.run();
        LinearLayout first = a.actionRow(L.t("Vider · ") + L.t("Vidéos des ambiances"), new MainActivity.Value() {
            @Override public String get() { return Online.human(st[0][0]); }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { clear(a, st, refreshFree); }
        }, false);
        card.addView(first, a.rowLp());
        card.addView(a.listRow(L.t("Mes photos et vidéos"), new MainActivity.Value() {
            @Override public String get() { return Online.human(st[0][1]) + " · à gérer depuis le téléphone"; }
        }, new View.OnClickListener() { @Override public void onClick(View v) { } }), a.rowLp());
        o.addView(card, new FrameLayout.LayoutParams(a.u(860), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        first.requestFocus();
    }

    private static void clear(final MainActivity a, final long[][] st, final Runnable refreshFree) {
        a.online.clearCosy();
        st[0] = a.online.storage();
        for (Runnable r : new java.util.ArrayList<>(a.rowRefreshers)) r.run();
        refreshFree.run();
        a.showNotice(L.t("Place libérée"));
    }
}
