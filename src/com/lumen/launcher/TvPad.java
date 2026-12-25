// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Pavé posé par-dessus l'appli à l'écran, piloté aux flèches de la télécommande :
 * - chiffres, couleurs et chaînes, pour une télécommande qui n'a pas ces boutons ;
 * - une seule fois, le code que la TV affiche pour accepter ces touches.
 * La fenêtre ne prend pas la sélection : l'appli garde la main et reçoit les touches envoyées. Les
 * flèches, OK et Retour arrivent ici par le service « Lumen télécommande » (RemoteService.onKeyEvent).
 */
final class TvPad {
    private static final String[] DIGITS = {"1", "2", "3", "183", "4", "5", "6", "184", "7", "8", "9", "185", "167", "0", "166", "186"};
    private static final String[] HEX = {"1", "2", "3", "A", "4", "5", "6", "B", "7", "8", "9", "C", "0", "D", "E", "F"};
    private static final int COLS = 4, KEY_W = 104, KEY_H = 76;
    private static final long IDLE_MS = 12_000, CODE_MS = 120_000;
    private static TvPad live;

    static boolean showing() { return live != null; }

    static void digits(Context c) { if (live != null && !live.code) live.hide(); else open(c, false); }
    static void code(Context c) { open(c, true); }

    private static void open(Context c, boolean code) {
        if (live != null) live.hide();
        TvPad p = new TvPad(c, code);
        if (!RemoteService.addPanel(p.card, Gravity.BOTTOM | Gravity.END, p.px(64), p.px(56))) { if (code) TvKeys.cancel(c); return; }
        live = p;
        p.later();
    }

    /** Touche de la télécommande pendant que le pavé est ouvert ; vrai si elle est pour lui. */
    static boolean key(KeyEvent e) {
        TvPad p = live;
        if (p == null) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT: if (down) p.move(-1, 0); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) p.move(1, 0); break;
            case KeyEvent.KEYCODE_DPAD_UP: if (down) p.move(0, -1); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (down) p.move(0, 1); break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER: if (down && e.getRepeatCount() == 0) p.press(); break;
            // au relâchement : sinon l'appli recevrait la fin de l'appui et se fermerait
            case KeyEvent.KEYCODE_BACK: if (!down) p.back(); break;
            default: return false;
        }
        p.later();
        return true;
    }

    private final Context c;
    private final boolean code;
    private final float unit;
    private final LinearLayout card;
    private final TextView title, hint;
    private final TextView[] keys = new TextView[DIGITS.length];
    private String typed = "";
    private boolean busy, left;
    private int at;

    private final Runnable idle = new Runnable() { @Override public void run() { hide(); } };

    TvPad(Context context, boolean code) {
        c = context.getApplicationContext();
        this.code = code;
        Fonts.init(c);
        DisplayMetrics dm = new DisplayMetrics();
        ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(dm);
        unit = Math.max(dm.widthPixels, dm.heightPixels) / 1920f;
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(Radius.PAD), px(Radius.PAD), px(Radius.PAD), px(Radius.PAD));
        card.setBackground(plate(Palette.PANEL, Radius.outer(Radius.ROW, Radius.PAD)));
        title = text(code ? 40 : 26, Palette.TEXT);
        hint = text(20, Palette.TEXT_2);
        title.setPadding(px(10), px(4), px(10), 0);
        hint.setPadding(px(10), px(4), px(10), px(16));
        hint.setMaxLines(3);
        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(px(COLS * KEY_W), LinearLayout.LayoutParams.WRAP_CONTENT);
        card.addView(title, full);
        card.addView(hint, full);
        String[] names = code ? HEX : DIGITS;
        LinearLayout row = null;
        for (int i = 0; i < names.length; i++) {
            if (i % COLS == 0) { row = new LinearLayout(c); card.addView(row); }
            TextView k = text(32, Palette.TEXT);
            k.setGravity(Gravity.CENTER);
            int tv = names[i].length() == 3 ? Integer.parseInt(names[i]) : 0;
            k.setText(tv == 0 ? names[i] : tv == 166 ? L.t("Ch +") : tv == 167 ? L.t("Ch −") : "●");
            if (tv > 180) k.setTextColor(Palette.REMOTE_KEYS[tv - 183]);
            else if (tv != 0) k.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24 * unit);
            if (tv != 0) k.setContentDescription(RemoteKeys.actionName(RemoteKeys.KEY_PREFIX + tv));
            row.addView(k, new LinearLayout.LayoutParams(px(KEY_W), px(KEY_H)));
            keys[i] = k;
        }
        title.setText(code ? "" : L.t("Chiffres et couleurs"));
        hint.setText(code ? L.t("Recopie le code affiché par la TV, une seule fois. Il est caché ? Pousse le pavé avec ◀ ou ▶.") : L.t("Retour pour fermer"));
        if (code) slots();
        at = code ? 0 : 5; // au milieu : le chemin le plus court vers chaque chiffre
        select();
    }

    private int px(float v) { return Math.round(v * unit); }

    private TextView text(int size, int color) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit);
        t.setTypeface(Fonts.get("sans-serif", Typeface.NORMAL));
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable plate(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius * unit);
        return g;
    }

    private void select() {
        for (int i = 0; i < keys.length; i++) keys[i].setBackground(i == at ? plate(Palette.PLATE, Radius.ROW) : null);
    }

    private void slots() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append(i < typed.length() ? typed.charAt(i) : '–').append(i < 5 ? "  " : "");
        title.setText(b);
    }

    private void move(int dx, int dy) {
        int x = at % COLS + dx, y = at / COLS + dy;
        if (x < 0 || x >= COLS) { // au bord : le pavé change de côté, pour ne rien cacher
            boolean toLeft = x < 0;
            if (toLeft != left) { left = toLeft; RemoteService.movePanel(card, Gravity.BOTTOM | (left ? Gravity.START : Gravity.END)); }
            return;
        }
        if (y < 0 || y >= keys.length / COLS) return;
        at = y * COLS + x;
        select();
    }

    private void press() {
        if (!code) {
            String k = DIGITS[at];
            TvKeys.send(c, k.length() == 3 ? Integer.parseInt(k) : KeyEvent.KEYCODE_0 + k.charAt(0) - '0');
            return;
        }
        if (busy || typed.length() >= 6) return;
        typed += HEX[at];
        slots();
        if (typed.length() < 6) return;
        busy = true;
        TvKeys.finish(c, typed, new TvKeys.Done() {
            @Override public void with(GoogleRemote.Result r) {
                busy = false;
                if (r == GoogleRemote.Result.BAD_CODE) {
                    typed = "";
                    slots();
                    hint.setText(L.t("Ce n'est pas le bon code. Vérifie-le et recommence."));
                    return;
                }
                hide();
                boolean ok = r == GoogleRemote.Result.OK;
                RemoteService.showBanner(L.t("Touches de télé"), ok ? L.t("C'est relié. Appuie de nouveau sur ton bouton.") : L.t("La TV a refermé son code. Appuie de nouveau sur ton bouton."),
                        ok ? Palette.ACCENT : Palette.DANGER, 4000);
            }
        });
    }

    private void back() {
        if (code && !busy && !typed.isEmpty()) { typed = typed.substring(0, typed.length() - 1); slots(); return; }
        hide();
    }

    private void later() {
        TvKeys.UI.removeCallbacks(idle);
        if (live == this) TvKeys.UI.postDelayed(idle, code ? CODE_MS : IDLE_MS);
    }

    private void hide() {
        TvKeys.UI.removeCallbacks(idle);
        if (live != this) return;
        live = null;
        if (code) TvKeys.cancel(c); // sans effet si la liaison est faite
        RemoteService.removePanel(card);
    }
}
