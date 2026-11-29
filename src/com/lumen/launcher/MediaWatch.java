// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 jemguib-spec — Lumen, lanceur pour Android TV (voir LICENSE)
package com.lumen.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * Ce que tu regardes vraiment dans les applis de streaming (Netflix, Prime Video…) : avec l'accès aux
 * notifications déjà donné à Lumen, Android permet de lire le titre en cours de lecture. Un titre
 * regardé au moins 20 minutes est noté sur la TV (jamais envoyé) ; au retour sur Lumen, il est
 * reconnu sur TMDB et rangé dans « déjà vu », et les goûts en apprennent. Les applis qui ne donnent
 * pas leur titre (ou seulement celui de l'épisode) sont simplement ignorées.
 */
final class MediaWatch {
    private MediaWatch() { }

    private static final long MIN = 20 * 60_000L;
    private static MediaSessionManager.OnActiveSessionsChangedListener listener;
    private static final List<MediaController> watched = new ArrayList<>();
    private static MediaController.Callback callback;
    private static String curPkg, curNames;
    private static long playingSince, accumulated;
    private static boolean recorded;

    /** Appelé quand Android donne l'accès aux notifications à Lumen (NotifyService). */
    static synchronized void start(final Context c) {
        try {
            final Context app = c.getApplicationContext();
            final MediaSessionManager m = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            final ComponentName cn = new ComponentName(app, NotifyService.class);
            if (callback == null) callback = new MediaController.Callback() {
                @Override public void onPlaybackStateChanged(PlaybackState state) { tick(app); }
                @Override public void onMetadataChanged(MediaMetadata metadata) { tick(app); }
                @Override public void onSessionDestroyed() { tick(app); }
            };
            if (listener == null) {
                listener = new MediaSessionManager.OnActiveSessionsChangedListener() {
                    @Override public void onActiveSessionsChanged(List<MediaController> l) { watch(app, l); }
                };
                m.addOnActiveSessionsChangedListener(listener, cn);
            }
            watch(app, m.getActiveSessions(cn));
        } catch (Throwable ignored) { } // accès retiré, ou TV qui ne le permet pas
    }

    private static boolean streaming(String pkg) {
        for (String[] p : TmdbPolicy.PROVIDERS) if (p[0].equals(pkg)) return true;
        return false;
    }

    private static synchronized void watch(Context c, List<MediaController> l) {
        for (MediaController mc : watched) try { mc.unregisterCallback(callback); } catch (Throwable ignored) { }
        watched.clear();
        if (l != null) for (MediaController mc : l) {
            if (!streaming(mc.getPackageName())) continue;
            try { mc.registerCallback(callback); watched.add(mc); } catch (Throwable ignored) { }
        }
        tick(c);
    }

    /** Noms donnés par l'appli : titre, titre affiché, album et artiste (souvent le nom de la série). */
    static String names(MediaMetadata m) {
        if (m == null) return null;
        StringBuilder b = new StringBuilder();
        for (String k : new String[]{MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_ALBUM, MediaMetadata.METADATA_KEY_ARTIST}) {
            String v = m.getString(k);
            if (v == null) continue;
            v = v.replaceAll("[\\t\\n\\r|]", " ").trim();
            if (v.length() < 2 || v.length() > 80 || b.indexOf(v) >= 0) continue;
            b.append(b.length() > 0 ? "|" : "").append(v);
        }
        return b.length() == 0 ? null : b.toString();
    }

    private static synchronized void tick(Context c) {
        MediaController playing = null;
        for (MediaController mc : watched) {
            PlaybackState s = mc.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { playing = mc; break; }
        }
        String pkg = playing == null ? null : playing.getPackageName();
        String nm = playing == null ? null : names(playing.getMetadata());
        long now = SystemClock.elapsedRealtime();
        if (playingSince > 0) { accumulated += now - playingSince; playingSince = 0; }
        if (!recorded && curNames != null && accumulated >= MIN) { record(c, curPkg, curNames, accumulated); recorded = true; }
        if (nm == null) return; // en pause ou arrêté : le même titre peut reprendre
        if (!nm.equals(curNames) || !pkg.equals(curPkg)) { curPkg = pkg; curNames = nm; accumulated = 0; recorded = false; }
        playingSince = now;
    }

    private static void record(Context c, String pkg, String names, long ms) {
        try {
            Prefs p = new Prefs(c);
            String line = pkg + "\t" + names + "\t" + (ms / 60_000L);
            List<String> lines = new ArrayList<>();
            for (String x : p.recoWatched().split("\n")) if (!x.trim().isEmpty() && !x.startsWith(pkg + "\t" + names + "\t")) lines.add(x);
            lines.add(line);
            while (lines.size() > 12) lines.remove(0);
            p.setRecoWatched(android.text.TextUtils.join("\n", lines));
        } catch (Throwable ignored) { }
    }
}
