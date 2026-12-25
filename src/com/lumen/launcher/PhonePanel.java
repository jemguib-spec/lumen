// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Intent;
import android.graphics.Bitmap;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;


/** Panneau du QR code pour régler Lumen depuis le téléphone. */
final class PhonePanel {
    private PhonePanel() { }

    static void openPhonePanel(final MainActivity a) {
        if (a.phone.connected()) { openConnected(a); return; }
        showQr(a);
    }

    /** Un téléphone est déjà connecté : le déconnecter, ou en connecter un autre (nouveau QR code). */
    private static void openConnected(final MainActivity a) {
        FrameLayout o = a.openOverlay(null);
        LinearLayout card = a.menuCard(40);
        card.addView(a.menuHeader(L.t("Téléphone connecté"), a.phone.deviceName()));
        card.addView(a.actionRow(L.t("Connecter un autre téléphone"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(false); showQr(a); }
        }, false), a.rowLp());
        card.addView(a.actionRow(L.t("Télécommande dans les autres applis"), new MainActivity.Value() {
            @Override public String get() { return RemoteService.connected() ? "Activée" : "À activer"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) {
                // la TV bloque peut-être le service : la page des réglages l'active et dit comment le débloquer
                if (!RemoteService.connected() && InstallPolicy.serviceMayBeBlocked(android.os.Build.VERSION.SDK_INT) && !a.prefs.hasPin()) {
                    a.closeOverlay(false);
                    SettingsPanel.openAt(a, SettingsPanel.TOUCHES);
                    return;
                }
                try {
                    a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    a.showNotice(L.t("Choisis « Lumen télécommande » et active-le"));
                } catch (Exception e) { a.showNotice(L.t("Paramètres › Accessibilité › Lumen télécommande")); }
            }
        }, false), a.rowLp());
        card.addView(a.actionRow(L.t("Accès du téléphone"), new MainActivity.Value() {
            @Override public String get() { return a.prefs.phoneRemoteOnly() ? "Télécommande seulement" : "Complet"; }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { a.prefs.setPhoneRemoteOnly(!a.prefs.phoneRemoteOnly()); }
        }, false), a.rowLp());
        card.addView(a.actionRow(L.t("Oublier les téléphones mémorisés"), new MainActivity.Value() {
            @Override public String get() { int n = a.prefs.trustedPhones().size(); return n == 0 ? "Aucun" : String.valueOf(n); }
        }, new View.OnClickListener() {
            @Override public void onClick(View v) { a.phone.forgetPhones(); a.showNotice("Chaque téléphone devra de nouveau être accepté sur la TV"); }
        }, false), a.rowLp());
        card.addView(a.menuDivider());
        LinearLayout off = a.actionRow(L.t("Déconnecter le téléphone"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(true); a.phone.disconnect(); a.showNotice("Téléphone déconnecté"); }
        }, true);
        card.addView(off, a.rowLp());
        o.addView(card, new FrameLayout.LayoutParams(a.u(680), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        card.getChildAt(1).requestFocus();
    }

    private static void showQr(final MainActivity a) {
        final String url = a.phone.start();
        if (url == null) { a.showNotice(L.t("Pas de connexion réseau")); return; }
        showQr(a, url);
    }

    /** À gauche ce qu'il faut faire, à droite le code en grand. */
    private static void showQr(final MainActivity a, String url) {
        FrameLayout o = a.openOverlay(null);
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView title = a.text(96, "sans-serif-thin", Palette.TEXT);
        title.setText(L.t("Vise le code avec ton téléphone"));
        title.setLineSpacing(0, 0.95f);
        left.addView(title);
        TextView sub = a.text(32, "sans-serif", Palette.TEXT_2);
        sub.setText(L.t("Il devient la télécommande, sans rien installer. Même Wi-Fi que la TV."));
        sub.setPadding(0, a.u(36), 0, 0);
        left.addView(sub);
        TextView addr = a.text(24, "sans-serif", Palette.TEXT_2);
        addr.setText(url.replaceFirst("#.*$", ""));
        addr.setPadding(0, a.u(28), 0, 0);
        left.addView(addr);
        LinearLayout ok = a.listRow(L.t("Retour"), null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeOverlay(true); }
        });
        LinearLayout.LayoutParams okl = new LinearLayout.LayoutParams(a.u(420), a.u(88));
        okl.topMargin = a.u(56);
        okl.leftMargin = -a.u(GlassUi.INSET); // le texte de la ligne s'aligne sur le titre
        left.addView(ok, okl);
        left.setClipChildren(false);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(a.u(900), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL);
        ll.leftMargin = a.u(112);
        o.addView(left, ll);

        ImageView qr = new ImageView(a);
        qr.setImageBitmap(qrBitmap(a, url, a.u(560)));
        qr.setContentDescription(L.t("Téléphone"));
        qr.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline ol) { ol.setRoundRect(0, 0, v.getWidth(), v.getHeight(), a.u(Radius.QR)); }
        });
        qr.setClipToOutline(true);
        FrameLayout.LayoutParams ql = new FrameLayout.LayoutParams(a.u(560), a.u(560), Gravity.END | Gravity.CENTER_VERTICAL);
        ql.rightMargin = a.u(180);
        o.addView(qr, ql);
        ok.requestFocus();
    }

    static Bitmap qrBitmap(final MainActivity a, String text, int px) {
        QrCode q = QrCode.encode(text);
        int quiet = 3, n = q.size + quiet * 2;
        int scale = Math.max(1, px / n);
        Bitmap b = Bitmap.createBitmap(n * scale, n * scale, Bitmap.Config.ARGB_8888);
        b.eraseColor(Palette.SELECTED);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(Palette.ON_SELECTED);
        for (int y = 0; y < q.size; y++) for (int x = 0; x < q.size; x++)
            if (q.get(x, y)) c.drawRect((x + quiet) * scale, (y + quiet) * scale, (x + quiet + 1) * scale, (y + quiet + 1) * scale, p);
        return b;
    }

}
