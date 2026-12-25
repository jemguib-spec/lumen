// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * On sonne : l'image de la caméra de la porte, en haut à droite, sur l'accueil ou par-dessus l'appli
 * à l'écran (service « Lumen télécommande »). Les images viennent de Home Assistant, sur le réseau de
 * la maison ; rien n'est gardé. La carte ne prend pas la sélection ; elle part seule, ou avec Retour.
 */
final class DoorCamera {
    private static final int W = 640, H = 360;
    private static final long SHOW_MS = 30_000, EVERY_MS = 700, RETRY_MS = 1500;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    /** Caméras de Home Assistant : { identifiant, nom } ; relues avec les capteurs (HouseAlerts). */
    private static volatile List<String[]> cams = new ArrayList<>();
    private static DoorCamera live;

    static List<String[]> cameras() { return cams; }

    /** Retient les caméras d'une réponse de /api/states. */
    static void remember(JSONArray states) {
        List<String[]> found = new ArrayList<>();
        for (int i = 0; i < states.length() && found.size() < 30; i++) {
            JSONObject o = states.optJSONObject(i);
            String id = o == null ? "" : o.optString("entity_id");
            if (!AlertPolicy.validCamera(id)) continue;
            JSONObject at = o.optJSONObject("attributes");
            String name = at == null ? "" : HomeAssistant.clean(at.optString("friendly_name", ""), 40);
            found.add(new String[]{id, name.isEmpty() ? id.substring(7).replace('_', ' ') : name});
        }
        cams = found;
    }

    /** Relit les caméras (page des réglages), puis prévient sur le fil principal. */
    static void refresh(final MainActivity a, final Runnable done) {
        final String url = a.prefs.haUrl(), token = a.prefs.haToken();
        IO.execute(new Runnable() {
            @Override public void run() {
                try { remember(new JSONArray(HomeAssistant.request(url, token, "GET", "/api/states", null))); } catch (Exception e) { return; }
                UI.post(done);
            }
        });
    }

    /** Caméra à montrer pour cette sonnette (« » : aucun appareil à deviner), selon le réglage. */
    static String forBell(Prefs p, String bellId, String bellName) {
        return p.doorCamera() ? AlertPolicy.camera(p.doorCameraId(), bellId, bellName, cams) : "";
    }

    static boolean showing() { return live != null; }
    static void close() { if (live != null) live.hide(); }

    /** Affiche la caméra ; false si rien ne peut s'afficher (pas de caméra, ou service éteint pendant une autre appli). */
    static boolean show(MainActivity a, String title, String text, String camera) {
        if (!AlertPolicy.validCamera(camera)) return false;
        if (live != null) live.remove();
        DoorCamera d = new DoorCamera(a, title, text, camera);
        if (!d.attach()) return false;
        live = d;
        d.next(0);
        return true;
    }

    private final MainActivity a;
    private final String camera, url, token;
    private final float unit;
    private final LinearLayout card;
    private final ImageView image;
    private final TextView wait;
    private final long until = System.currentTimeMillis() + SHOW_MS;
    private boolean service, seen, gone;

    private DoorCamera(MainActivity a, String title, String text, String camera) {
        this.a = a;
        this.camera = camera;
        url = a.prefs.haUrl();
        token = a.prefs.haToken();
        unit = a.unit;
        Context c = a.getApplicationContext();
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        final float radius = Radius.ICON * unit;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF013151B);
        bg.setCornerRadius(radius);
        card.setBackground(bg);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
        });
        card.setClipToOutline(true);
        FrameLayout screen = new FrameLayout(c);
        wait = text(c, 22, 0x99FFFFFF, false);
        wait.setText(L.t("Connexion à la caméra…"));
        screen.addView(wait, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        screen.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(screen, new LinearLayout.LayoutParams(px(W), px(H)));
        TextView t = text(c, 28, 0xFFFFFFFF, true), s = text(c, 22, 0xCCFFFFFF, false);
        t.setText(title);
        s.setText(text);
        t.setPadding(px(26), px(18), px(26), 0);
        s.setPadding(px(26), px(4), px(26), px(22));
        card.addView(t, new LinearLayout.LayoutParams(px(W), ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(s, new LinearLayout.LayoutParams(px(W), ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int px(float v) { return Math.round(v * unit); }

    private TextView text(Context c, int size, int color, boolean strong) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit);
        t.setTypeface(Fonts.get(strong ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private boolean attach() {
        service = !a.resumedNow;
        if (service) { if (!RemoteService.addPanel(card, px(64), px(56))) return false; }
        else {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.topMargin = px(56);
            lp.rightMargin = px(64);
            a.root.addView(card, lp);
        }
        card.setAlpha(0f);
        card.setTranslationY(-px(20));
        card.animate().alpha(1f).translationY(0).setDuration(Motion.FAST).setInterpolator(Motion.EASE).start();
        return true;
    }

    /** L'image suivante, dès que la précédente est affichée : jamais deux demandes à la fois. */
    private void next(long delay) {
        UI.postDelayed(new Runnable() {
            @Override public void run() {
                if (gone) return;
                if (System.currentTimeMillis() > until) { hide(); return; }
                IO.execute(new Runnable() {
                    @Override public void run() {
                        Bitmap b = null;
                        try { b = decode(HomeAssistant.bytes(url, token, "/api/camera_proxy/" + camera)); } catch (Exception ignored) { }
                        final Bitmap got = b;
                        UI.post(new Runnable() {
                            @Override public void run() {
                                if (gone) return;
                                if (got != null) { image.setImageBitmap(got); wait.setText(""); seen = true; }
                                else if (!seen) wait.setText(L.t("Caméra injoignable"));
                                next(got == null ? RETRY_MS : EVERY_MS);
                            }
                        });
                    }
                });
            }
        }, delay);
    }

    /** Réduite à la taille de la carte pendant la lecture : une caméra 4K ne pèse pas plus qu'une petite. */
    private static Bitmap decode(byte[] b) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int s = 1;
        while (o.outWidth / (s * 2) >= W && o.outHeight / (s * 2) >= H) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }

    private void hide() {
        if (gone) return;
        gone = true;
        if (live == this) live = null;
        card.animate().alpha(0f).setDuration(Motion.MEDIUM).withEndAction(new Runnable() { @Override public void run() { remove(); } }).start();
    }

    private void remove() {
        gone = true;
        if (live == this) live = null;
        card.animate().cancel();
        if (service) RemoteService.removePanel(card);
        else if (card.getParent() instanceof ViewGroup) ((ViewGroup) card.getParent()).removeView(card);
    }
}
