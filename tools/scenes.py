"""
Paysages Lumen : 4 scènes (crêtes, lac, horizon, vallée) x 5 lumières, rendues ici en calques puis
animées sur la TV par LivingScene.java, qui glisse d'une lumière à l'autre avec le vrai soleil
(Light.java). Rien n'est photographié : le relief est calculé (terrain.py).

    pip install numpy scipy numba pillow
    python3 tools/scenes.py [scène…]      # sans argument : tout, plus les nuages et la brume

Écrit assets/paysages/<scène>/ :
  <moment>_0.webp (lointain) … <moment>_n.webp (proche), <moment>_nuages.webp, neige_<k>.webp (manteau
  d'hiver, en gris, à teinter), plan.txt (ce que la TV doit connaître : soleil, lune, eau, fenêtres, couleurs du ciel)
Le ciel lui-même est peint sur la TV : le soleil s'y déplace.
"""
import os, sys
os.environ.setdefault('NUMBA_NUM_THREADS', '4')
import numpy as np
from PIL import Image
from numba import njit
from scipy.ndimage import gaussian_filter, gaussian_filter1d, map_coordinates
from terrain import noise, fbm, ridged, carve, grow, shadow, view, grain, woods

W, H = 1920, 1080
S = int(os.environ.get('FINESSE', 2))     # rendu en double, réduit ensuite : bords nets sans escalier (1 pour un essai rapide)
OW, OH = 2560, 1440      # taille des images gardées : la caméra s'approche sur la TV, il faut de la réserve (SceneArt.DETAIL)
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'paysages')
CACHE = os.environ.get('LUMEN_RELIEF', '/tmp/lumen-relief')
PERIODS = ['aube', 'jour', 'soir', 'nuit', 'bleue']     # bleue : l'heure bleue, avant l'aube et après le soir


def rgb(*c): return np.array(c, np.float32) / 255


# ciel : couleurs de haut en bas (position, couleur) ; light = direction vers le soleil (droite, loin, haut)
P = {
    'aube': dict(sky=[(0, rgb(52, 66, 112)), (.22, rgb(104, 104, 148)), (.38, rgb(186, 146, 160)), (.52, rgb(246, 194, 164)), (1, rgb(250, 206, 178))],
                 sun=(.70, .47), glow=rgb(255, 206, 160), glowk=.55, light=(.72, .50, .24), sunc=rgb(255, 186, 140) * 1.55,
                 amb=rgb(108, 112, 158) * .62, haze=rgb(206, 170, 178), sky_haze=.5, dark=rgb(25, 30, 37)),
    'jour': dict(sky=[(0, rgb(34, 84, 146)), (.3, rgb(84, 138, 190)), (.52, rgb(170, 202, 222)), (1, rgb(196, 216, 228))],
                 sun=(.16, -.06), glow=rgb(255, 246, 226), glowk=.40, light=(-.70, .10, .60), sunc=rgb(255, 238, 208) * 1.35,
                 amb=rgb(110, 146, 190) * .62, haze=rgb(158, 190, 214), sky_haze=.4, dark=rgb(14, 26, 32)),
    'soir': dict(sky=[(0, rgb(28, 30, 70)), (.2, rgb(74, 52, 98)), (.36, rgb(158, 84, 102)), (.50, rgb(244, 146, 92)), (1, rgb(250, 170, 110))],
                 sun=(.36, .49), glow=rgb(255, 184, 104), glowk=.75, light=(-.62, .62, .20), sunc=rgb(255, 142, 78) * 1.6,
                 amb=rgb(86, 68, 120) * .56, haze=rgb(196, 112, 104), sky_haze=.6, dark=rgb(24, 19, 24)),
    'nuit': dict(sky=[(0, rgb(5, 9, 24)), (.3, rgb(14, 24, 52)), (.52, rgb(36, 56, 94)), (1, rgb(42, 62, 100))],
                 sun=(.72, .19), glow=rgb(150, 178, 230), glowk=.20, light=(.62, .16, .55), sunc=rgb(150, 180, 235) * .52,
                 amb=rgb(40, 58, 104) * .42, haze=rgb(34, 52, 90), sky_haze=.3, dark=rgb(3, 6, 14)),
    # le soleil est sous l'horizon : plus d'ombres, tout vient du ciel. Sert matin et soir, donc aucun côté n'est plus clair
    'bleue': dict(sky=[(0, rgb(14, 26, 62)), (.22, rgb(34, 56, 104)), (.40, rgb(86, 104, 148)), (.52, rgb(176, 146, 152)), (1, rgb(196, 156, 150))],
                  sun=(.5, .70), glow=rgb(255, 176, 124), glowk=.62, light=(.05, .10, 1.), sunc=rgb(118, 134, 190) * .42,
                  amb=rgb(84, 106, 164) * .56, haze=rgb(92, 104, 144), sky_haze=.4, dark=rgb(10, 15, 27)),
}


# chaque paysage a son ciel : place du soleil ou de la lune, d'où vient la lumière, et parfois ses teintes
# derrière une montagne, l'horizon est caché : la lueur de l'heure bleue doit monter plus haut pour se voir
HAUT = dict(sky=[(0, rgb(16, 30, 70)), (.14, rgb(38, 62, 114)), (.29, rgb(98, 116, 160)), (.41, rgb(190, 158, 162)), (1, rgb(204, 164, 156))])
OWN = {
    'cretes': dict(bleue=HAUT,
                   aube=dict(sun=(-.04, .40), light=(-.80, -.24, .30), sunc=rgb(255, 166, 128) * 1.75, glowk=.65),     # les sommets s'allument face au levant
                   jour=dict(sun=(.92, -.08), light=(.66, -.10, .52)),
                   soir=dict(sun=(.70, .40), light=(.52, .60, .24)),
                   nuit=dict(sun=(.74, .17), light=(.60, -.10, .50))),
    'lac': dict(bleue=HAUT,
                aube=dict(sun=(.60, .47), light=(.80, .22, .27), sky=[(0, rgb(44, 70, 118)), (.22, rgb(98, 124, 164)), (.40, rgb(206, 176, 176)), (.54, rgb(252, 208, 170)), (1, rgb(252, 214, 184))], haze=rgb(200, 182, 188)),
                jour=dict(sun=(.12, -.06), light=(-.66, -.10, .55)),
                soir=dict(sun=(1.03, .42), light=(.80, -.26, .27), sunc=rgb(255, 138, 92) * 1.8, sky=[(0, rgb(36, 42, 88)), (.2, rgb(82, 70, 122)), (.38, rgb(188, 112, 128)), (.54, rgb(250, 168, 128)), (1, rgb(250, 180, 140))], haze=rgb(188, 124, 128)),
                nuit=dict(sun=(.44, .15), light=(-.55, -.10, .52))),
    'horizon': dict(aube=dict(sun=(.60, .525), light=(.30, .70, .22)), soir=dict(sun=(.38, .515), light=(-.40, .72, .20)), nuit=dict(sun=(.55, .20), light=(.3, .3, .55))),
    'vallee': dict(bleue=dict(light=(.42, .34, .46), sunc=rgb(118, 134, 190) * .7),
                   aube=dict(sun=(.34, .40), light=(-.50, .52, .30), glowk=.7),
                   jour=dict(sun=(.80, -.04), light=(.62, .20, .52)),
                   soir=dict(sun=(.70, .43), light=(.60, .52, .24), glow=rgb(255, 196, 116)),
                   nuit=dict(sun=(.64, .15), light=(.45, .30, .55))),
}


def pal(scene, q): return {**P[q], **OWN[scene].get(q, {})}


def ramp(stops, t):
    x = [s[0] for s in stops]
    return np.dstack([np.interp(t, x, [s[1][c] for s in stops]) for c in range(3)]).astype(np.float32)


def smooth(a, b, x):
    t = ((x - a) / (b - a)).clip(0, 1); return t * t * (3 - 2 * t)


def sun_glow(p, w, h, wide):
    v, u = np.mgrid[0:h, 0:w].astype(np.float32); u /= w; v /= h
    d = np.hypot((u - p['sun'][0]) * 16 / 9, (v - p['sun'][1]) * 1.35)
    return np.exp(-(d / wide) ** 1.25)[..., None]


def milky_way():
    """La Voie lactée, à peine : un voile en travers du ciel, creusé de poussières sombres."""
    y, x = np.mgrid[0:OH, 0:OW].astype(np.float32) / OH; r = np.random.default_rng(77)
    a = (x - .42) * .80 - (.52 - y) * .60; l = (x - .42) * .60 + (.52 - y) * .80          # a : écart à la bande ; l : le long
    f = np.asarray(Image.fromarray(fbm(1024, 6, 7, r, .6).astype(np.float32)).resize((OW, OW), 3))[:OH]
    band = np.exp(-((a + f * .05) / (.105 + .03 * np.sin(l * 4))) ** 2)
    dust = smooth(.0, .5, f + .55 * np.exp(-((a - .012 + f * .06) / .030) ** 2))
    star = gaussian_filter((r.random((OH, OW)) > .986 - .03 * band) * r.random((OH, OW)) ** 3, .62) * band
    v = band * (.55 + f * .5).clip(0) * (1 - .72 * dust) * smooth(.56, .30, y)
    return v[..., None] * rgb(62, 66, 92) * .72 + star[..., None] * smooth(.52, .3, y)[..., None] * rgb(200, 212, 255) * .8


CLOUD = {  # lumière reçue, ombre propre
    'aube': (rgb(255, 206, 178), rgb(126, 112, 150)), 'jour': (rgb(255, 255, 255), rgb(150, 172, 200)),
    'soir': (rgb(255, 168, 112), rgb(104, 68, 108)), 'nuit': (rgb(86, 106, 150), rgb(20, 28, 52)),
    'bleue': (rgb(150, 146, 184), rgb(48, 58, 98)),
}
# hauteur de l'horizon des nuages, taille, étirement, seuil, douceur, sens des traînées
KINDS = {'cretes': (.50, .17, 1.5, .10, .62, .5), 'lac': (.56, .30, 2.2, .04, .60, -.35), 'horizon': (.60, .11, 3.4, .06, .70, .25), 'vallee': (.52, .13, 4.5, .06, .80, -.6)}
CW, CH = 1920, 586                       # nuages : 1,1 fois la largeur de l'écran


def clouds(p, scene, q, seed):
    """Une nappe de nuages en altitude, vue en perspective et éclairée par le soleil du moment."""
    hy, size, stretch, th, soft, ang = KINDS[scene]; rnd = np.random.default_rng(seed); n = 2048
    a, b = fbm(n, 4, 3, rnd), fbm(n, 4, 3, rnd); f = fbm(n, 5, 9, rnd, .56) + .45 * fbm(n, 24, 6, rnd, .6)
    yy, xx = np.mgrid[0:n, 0:n]
    f = map_coordinates(f, [yy + a * 90, xx + b * 90], order=1, mode='grid-wrap')         # volutes
    patch = fbm(n, 3, 2, rnd) * .55
    d = ((f * .8 + patch - th) / soft).clip(0, 1.6).astype(np.float32); d = d * d / (d + .18)      # épais au cœur, effiloché au bord
    v, u = np.mgrid[0:CH, 0:CW].astype(np.float32); u = (u / CW - .5) * 1.1; v = v / CH * hy * .985
    def plane(x, y):
        z = 1 / (hy + .02 - y).clip(.02); X = x * z * 1.78; Z = z
        return (X * np.cos(ang) + Z * np.sin(ang)) * size * n / stretch ** .5, (-X * np.sin(ang) + Z * np.cos(ang)) * size * n * stretch ** .5 * .6
    px, py = plane(u, v); sx, sy = plane(np.float32(p['sun'][0] - .5), np.float32(np.clip(p['sun'][1], -.4, hy - .03)))
    dx, dy = sx - px, sy - py; L = np.hypot(dx, dy) + 1e-3; dx /= L; dy /= L
    at = lambda x, y: map_coordinates(d, [y % n, x % n], order=1, mode='grid-wrap')
    lod = 1 / (hy + .02 - v)                                      # au loin, les détails se fondent
    D = at(px, py); shade = sum(at(px + dx * k * 9, py + dy * k * 9) for k in range(1, 9)) / 8
    T = np.exp(-shade * 2.3 - D * .5); g = np.exp(-((np.hypot((u + .5 - p['sun'][0]) * 1.78, (v - p['sun'][1]) * 1.3)) / .42) ** 1.3)
    lit, dark = CLOUD[q]; near = g * (1 if q in ('aube', 'soir') else 0)
    c = dark + (lit - dark) * (T * 1.45 + .06).clip(0, 1)[..., None]
    c = c + (p['glow'] * 1.05 - c) * (near * T * .9).clip(0, 1)[..., None]
    c = c + (ramp(p['sky'], v) - c) * smooth(12, 34, lod)[..., None] * .75
    al = (1 - np.exp(-D * 3.4)) * (.62 if q == 'nuit' else .94) * smooth(0, .10, v + .05) * smooth(hy * .985, hy * .80, v)
    px = np.dstack([c, al]).clip(0, 1)
    Image.fromarray((px * 255).astype(np.uint8), 'RGBA').save(f'{OUT}/{scene}/{q}_nuages.webp', quality=66, method=6, alpha_quality=70)
    return px


def save_jpg(img, path, seed, q=88):
    r = np.random.default_rng(seed)       # un grain très fin : pas de bandes dans les dégradés
    a = img * 255 + r.normal(0, 1.1, (*img.shape[:2], 1))
    Image.fromarray(a.clip(0, 255).astype(np.uint8)).save(path, quality=q, progressive=True, optimize=True)


def down(a):
    h, w = a.shape[0] // S, a.shape[1] // S
    return a[:h * S, :w * S].reshape(h, S, w, S, -1).mean((1, 3))


def fine(a, y0, y1):
    """Réduit à la taille gardée, lignes y0 à y1 (repère 1080)."""
    a = a.astype(np.float32) if a.ndim == 3 else a.astype(np.float32)[..., None]
    c = [np.asarray(Image.fromarray(a[..., k]).resize((OW, OH), Image.HAMMING)) for k in range(a.shape[2])]
    return np.dstack(c)[y0 * OH // H:y1 * OH // H]


def save_layer(col, a, path, q=82, end=H):
    """Calque avec transparence ; rend la première ligne utile (les lignes vides du haut sont coupées)."""
    top = int(np.argmax(down(a[..., None])[..., 0].max(1) > .004)); top -= top % 6
    c = fine(col * a[..., None], top, end); a = fine(a, top, end)
    px = np.dstack([c / np.maximum(a, 1e-4), a])
    Image.fromarray((px.clip(0, 1) * 255 + .5).astype(np.uint8), 'RGBA').save(path, quality=q, method=6, alpha_quality=88)
    return top


def save_mask(a, top, path, end=H):
    """Un masque en gris (blanc = couvert), aussi fin que le relief : une neige floue rend tout flou."""
    Image.fromarray((fine(a, top, end)[..., 0].clip(0, 1) * 255).astype(np.uint8)).save(path, quality=74, method=6)


# ------------------------------------------------------------------ relief

def relief(seed, wide=2):
    """Une chaîne de montagnes de 4096 x 4096, tuilable, creusée par les rivières de plus en plus finement (mise en cache)."""
    os.makedirs(CACHE, exist_ok=True)
    f = f'{CACHE}/{seed}_{wide}_4096.npy'
    if os.path.exists(f): return np.load(f)
    r = np.random.default_rng(seed)
    u = ridged(256, wide, 3, r, .5) + fbm(256, 3, 3, r) * .35
    u = (u - u.min()) / (u.max() - u.min())
    base = u < np.quantile(u, .10)
    up = np.where(base, 0, (u - .1).clip(0) ** 1.3)
    h = carve(u * .5 + r.random(u.shape) * .05, up * .6, base, 60, .10, 1.1, .03)
    for n, steps, rough in ((512, 25, 1.2), (1024, 14, .8), (2048, 8, .7)):
        h = carve(grow(h, n) * 2 + fbm(n, n // 16, 4, r) * rough, grow(up, n).clip(0) * .8, grow(base * 1., n) > .5, steps, .10, 1.15, .03)
    h = grow(h, 4096).clip(0)
    k = h / h.max()
    h += fbm(4096, 256, 4, r, .55) * 1.5 * np.sqrt(k) + ridged(4096, 160, 4, r) * 3.2 * k
    h = h.astype(np.float32)
    np.save(f, h)
    return h


class Ground:
    """Relief + ce qui ne dépend pas de l'heure : pentes, strates, neige des sommets, forêt, creux."""
    def __init__(self, seed, zs, wide=2, shape=None, snowline=.54):
        h = (relief(seed, wide) * zs * (1 if shape is None else shape)).astype(np.float32); self.max = m = h.max()
        N = len(h); r = N / 2048; rng = np.random.default_rng(9)
        t = fbm(N, 32, 6, rng).astype(np.float32); fine = fbm(N, 512, 3, rng).astype(np.float32); k = h / m
        s = gaussian_filter(h, 2. * r, mode='wrap'); gy, gx = np.gradient(s); slope = np.hypot(gx, gy) * r / zs
        hollow = ((gaussian_filter(h, 5 * r, mode='wrap') - h) / (m * .02)).clip(-1, 1)     # la neige tient dans les couloirs
        forest = ((.42 - k + t * .09 - (slope - 1.0).clip(0) * .25) * 11).clip(0, 1)
        h = h + forest * np.abs(fine) * 1.2 * zs                                    # la cime des arbres accroche la lumière
        self.h = h = h.astype(np.float32); gy, gx = np.gradient(h); gx = gx * r; gy = gy * r
        n = np.dstack([-gx, -gy, np.ones_like(gx)]); self.n = (n / np.linalg.norm(n, axis=2, keepdims=True)).astype(np.float32)
        self.snow = ((k - snowline + t * .10 + np.where(hollow > 0, hollow * .07, hollow * .26)) * 11 - (slope - .85) * 3.4 + fine * .5).clip(0, 1)
        raide = np.hypot(self.n[..., 0], self.n[..., 1])                    # la roche raide reste presque nue
        self.winter = (.28 + .72 * smooth(.92, .74, .5 * raide + .5 * gaussian_filter(raide, 1.2 * r) + t * .04)) * (1 - self.snow * .7)
        band = np.sin(k * 95 + t * 5) * .5 + np.sin(k * 41 + t * 8) * .5            # strates de la roche
        rock = (rgb(104, 95, 92) + (rgb(74, 74, 84) - rgb(104, 95, 92)) * smooth(-.4, .5, t)[..., None]) * (1 + band * .13 + fine * .22)[..., None]
        grass = smooth(.62, .46, k + t * .06) * smooth(1.05, .7, slope)
        rock += (rgb(74, 82, 52) - rock) * grass[..., None] * .75
        wood = rgb(24, 40, 33) * (1 + t * .30 + fine * .55)[..., None]
        self.rock = rock.astype(np.float32); self.forest = forest.astype(np.float32); self.zs = zs
        self.autumn = (forest * (1 - self.snow) * smooth(-.05, .35, t + fine * .6) * (.80 + fine * .6)).clip(0, 1)
        self.ao = (1 + (h - gaussian_filter(h, 24 * r, mode='wrap')) / (m * .40) + (h - gaussian_filter(h, 4 * r, mode='wrap')) / (m * .10)).clip(.25, 1.25)[..., None].astype(np.float32)

    def shade(self, p):
        """Les ombres portées du moment, sur la carte."""
        L = np.array(p['light']); L = L / np.linalg.norm(L); q = np.hypot(L[0], L[1])
        return gaussian_filter(shadow(self.h, L[0] / q * 2.2, L[1] / q * 2.2, L[2] / q * 2.2, .14), 1., mode='wrap').astype(np.float32)


def tilt(n, g, k):
    """Penche la normale selon le grain : c'est la lumière qui dessine ensuite chaque pierre."""
    g = np.dstack([g[..., 1], g[..., 3], g[..., 2]])
    m = n - k * (g - n * (g * n).sum(2, keepdims=True))
    return m / np.maximum(np.linalg.norm(m, axis=2, keepdims=True), 1e-6)


class Shot:
    """Un plan du relief vu par la caméra : matières, normales et grain par pixel. La lumière se pose ensuite, à chaque moment."""
    def __init__(self, g, cam, z0, z1):
        self.g, self.cam, self.cut = g, cam, (z0, z1); f = cam['f'] * W * S; persp = cam.get('persp', 1)
        rock, self.dist, self.alt = self.see(g.rock); d = self.dist; on = d > 0
        a, _, _ = self.see(np.dstack([g.forest, g.snow, g.winter])); n, _, _ = self.see(g.n); b, _, _ = self.see(np.dstack([g.autumn, g.ao[..., 0], g.forest]))
        n = n / np.maximum(np.linalg.norm(n, axis=2, keepdims=True), 1e-6)
        X, Y = np.meshgrid(np.arange(W * S, dtype=np.float32), np.arange(H * S, dtype=np.float32))
        x = (cam['x'] + (X - W * S / 2) / f * d) if persp else X / (W * S) * 2048
        y = cam['y'] * g.max + (cam['hor'] * H * S - Y) / f * d                   # hauteur exacte du pixel, même sur une paroi
        px = np.where(on, d / f if persp else np.maximum(d / f, 2048 / (W * S)), 0).astype(np.float32)
        e = grain(x.astype(np.float32), y.astype(np.float32) * 1.4, (d + cam['z']).astype(np.float32), px, 16., .125, 7)
        v = e[..., 0]; wood = a[..., 0]
        snow = smooth(.30, .62, a[..., 1] + v * .20 * smooth(0, .25, a[..., 1]))
        small = grain(x.astype(np.float32), y.astype(np.float32) * 1.4, (d + cam['z']).astype(np.float32), px, 4., .125, 19)[..., 0]
        fall = smooth(.36, .58, a[..., 2] + small * .17 + n[..., 2] * .10 - .04)      # la neige tient sur les replats, la pierre perce ailleurs
        stone = rock * (1 + .42 * v[..., None])
        floor = rgb(24, 40, 33) * (.7 + .35 * v[..., None])
        c = stone * (1 - wood[..., None]) + floor * wood[..., None]
        c = c * (1 - snow[..., None]) + rgb(240, 244, 252) * snow[..., None]
        rough = (.30 * (1 - snow) + .07 * snow) * (1 - .5 * wood)
        m = tilt(n, e, rough[..., None]); self.nw = tilt(n, e, (.09 + .12 * (1 - fall))[..., None])
        # teinte, normale, ombre propre, (libre), neige d'hiver, or des mélèzes, arbre
        gb = np.dstack([c, m, b[..., 1:2] * (1 + .16 * v[..., None]) , snow, fall * (1 - .72 * snow) * (1 - .55 * wood), b[..., 0] * .5, v * 0]).astype(np.float32)
        self.idx = np.arange(d.size, dtype=np.int64).reshape(d.shape)
        r = np.random.default_rng(12); tall = 2.7 / np.maximum(px, 1e-6) * on
        p = smooth(.30, .75, wood + v * .12) * smooth(2.5, 4.5, tall) * 1.7 / np.maximum(tall * tall * .36, 2)
        ys, xs = np.nonzero(r.random(d.shape) < p); o = np.argsort(-d[ys, xs] + r.random(len(ys)) * .5); ys, xs = ys[o], xs[o]
        woods(self.idx, d, gb, xs, ys, (tall[ys, xs] * r.uniform(.5, 1.35, len(xs))).astype(np.float32), 5)
        self.alt = self.alt.ravel()[self.idx]; self.gb = gb; self.tree = gb[..., 10]
        self.on = (d > 0).astype(np.float32)
        self.nw = np.where(self.tree[..., None] > 0, gb[..., 3:6], self.nw)

    def see(self, m):
        c, g = self.cam, self.g; f = W * S
        if m.dtype != np.float32: m = m.astype(np.float32)
        return view(g.h, np.ascontiguousarray(m), W * S, H * S, c['x'], c['z'], c['y'] * g.max, c['hor'] * H * S, c['f'] * f, *self.cut, c.get('persp', 1), c.get('rise', 260.))

    def lit(self, p, sh):
        L = np.array(p['light']); L = (L / np.linalg.norm(L)).astype(np.float32); gb = self.gb
        s, _, _ = self.see(np.repeat(sh[..., None], 3, 2)); s = s[..., 0].ravel()[self.idx]
        n = gb[..., 3:6]; t = self.tree
        d = (n @ L); d = np.where(t > 0, (d * .7 + .3), d).clip(0) * s * np.where(t > 0, gb[..., 6] * 1.5, 1)
        sky = .62 + .38 * n[..., 2]                                         # le ciel éclaire surtout ce qui le regarde
        return (gb[..., :3] * (d[..., None] * p['sunc'] + p['amb'] * (gb[..., 6] * sky * 1.1)[..., None])).astype(np.float32)


_shots = {}


def shots(g, cam, cuts):
    key = id(g), repr(sorted(cam.items())), repr(cuts)
    if key not in _shots: _shots[key] = [Shot(g, cam, *c) for c in cuts]
    return _shots[key]


# ------------------------------------------------------------------ sapins

@njit(cache=True)
def _firs(col, a, snow, gold, larch, xs, ys, hs, tone, light, seed):
    """Chaque sapin est dessiné branche par branche : elles retombent, s'allongent vers le bas, jamais pareilles."""
    np.random.seed(seed)
    HH, WW = a.shape
    for k in range(len(xs)):
        h = hs[k]; y1 = ys[k]; y0 = y1 - h
        lean = (np.random.random() - .5) * .05; fat = .13 + np.random.random() * .08
        for y in range(max(0, int(y0)), min(HH, int(y1) + 1)):          # tronc
            x = int(xs[k] + lean * (y - y1)); r = int(h * .006 * (y - y0) / h + .5)
            for xx in range(max(0, x - r), min(WW, x + r + 1)):
                a[y, xx] = 1.; snow[y, xx] = 0.; gold[y, xx] = 0.
                for c in range(3): col[y, xx, c] = tone[k, c] * .5
        n = int(16 + h * .16); drop = .25 + np.random.random() * .3
        for q in range(n * 2):
            t = (q // 2 + np.random.random()) / n
            if t > .97: continue
            side = 1. if q % 2 else -1.
            w = h * fat * (t ** .85) * (.55 + .6 * np.random.random()) + 1.
            by = y0 + t * h; bx = xs[k] + lean * (by - y1); th = h * (.010 + .012 * t) + .6
            sh = .55 + .55 * np.random.random()
            li = max(0., side * light) * (.4 + .6 * np.random.random())
            for i in range(int(w) + 1):
                u = i / w; x = int(bx + side * i)
                if x < 0 or x >= WW: continue
                yy = by + w * (drop * u + .25 * u * u) - w * .1 * u ** 3
                half = th * (1 - u * .75) * (.6 + .7 * np.random.random())
                for y in range(int(yy - half * .5), int(yy + half * 1.3) + 1):
                    if y < 0 or y >= HH: continue
                    e = (y - yy + half * .5) / (half * 1.8 + 1e-3)
                    g = sh * (.55 + .6 * u) * (1.15 - .5 * e)
                    for c in range(3): col[y, x, c] = tone[k, c] * g + tone[k, 3 + c] * li * u * (1 - e)
                    a[y, x] = 1.
                    gold[y, x] = larch[k] * min(1., g * .62 + li * .35)
                    snow[y, x] = max(0., 1 - e * 1.5) * (.35 + .65 * u) * min(1., sh + .1)


def line(seed, f, octaves=5):
    r = np.random.default_rng(seed); x = np.arange(W * S) / (W * S); out = np.zeros(W * S); amp = 1.
    for _ in range(octaves):
        p = r.normal(0, 1, f + 1); out += amp * np.interp(x * f, np.arange(f + 1), p); f *= 2; amp *= .5
    return gaussian_filter1d(out, 3)


def bank(p, prof, clumps, tall, seed, haze, deep=.26, rim=.075):
    """Un premier plan : pente sombre couverte de sapins. prof et tall en fraction de la hauteur."""
    HH, WW = H * S, W * S
    col = np.zeros((HH, WW, 3), np.float32); a = np.zeros((HH, WW), np.float32); sn = np.zeros((HH, WW), np.float32); go = np.zeros((HH, WW), np.float32)
    y = np.arange(HH)[:, None]; e = prof * HH
    m = y >= e[None]
    r = np.random.default_rng(seed)
    tex = np.asarray(Image.fromarray(fbm(512, 16, 5, r).astype(np.float32)).resize((WW, HH)))
    d = ((y - e[None]) / HH)
    body = p['dark'] * (1.15 + tex[..., None] * .35) * np.exp(-d.clip(0) * 2.2)[..., None]
    col[m] = body[m]; a[m] = 1; sn[m] = (.62 + tex[m] * .6).clip(0, 1) * np.exp(-d[m] * 3.5)
    n = int(3000 * clumps[1])
    x = r.random(n) * WW; q = r.random(n) ** 1.35 * deep          # q : distance sous la crête, donc plus près de nous
    dens = clumps[0][x.astype(int)]; keep = r.random(n) < np.maximum(dens, smooth(.02, .16, q) * .8)
    x, q, dens = x[keep], q[keep], dens[keep]
    yb = e[x.astype(int)] + q * HH
    hs = tall * HH * (.22 + .78 * r.random(len(x)) ** 1.8) * (.5 + .5 * dens.clip(0, 1)) * (.62 + q * 4.2)
    o = np.argsort(yb); x, q, yb, hs = x[o], q[o], yb[o], hs[o]
    near = smooth(0, .22, q)[:, None]                              # de la lisière voilée au premier plan sombre
    v = r.uniform(.7, 1.3, (len(x), 1))
    body = (p['dark'] * (1.35 - .75 * near) + p['haze'] * .085 * (1 - near)) * v
    larch = ((np.sin(x / WW * 23 + seed) * .5 + r.random(len(x))) > .72).astype(np.float32) * (1 - .55 * near[:, 0])   # par bouquets
    _firs(col, a, sn, go, larch, x, yb + hs * .05, hs, np.hstack([body, p['sunc'] * rgb(205, 235, 175) * rim * (1 - .66 * near) * v]), float(np.sign(p['sun'][0] - .5)), seed)
    fade = 1 - .75 * smooth(.80, 1., y / HH)                       # le bas s'éteint : le texte s'y pose
    col *= fade[..., None]; sn *= fade ** 1.5 * (1 - .5 * smooth(.02, .2, d)); go *= fade ** 1.5
    col = col * (1 - haze) + p['haze'] * haze
    return col, a, sn, go * (1 - haze)


# ------------------------------------------------------------------ mise en scène

def air(p, img, dist, alt, reach, low, lowk, even=False):
    """Perspective aérienne : le lointain se fond dans la couleur du ciel, l'air stagne dans les vallées."""
    hh, ww = dist.shape
    f = 1 - np.exp(-(dist / reach) ** 1.5)
    g = lowk * np.exp(-(alt.clip(0) / low) ** 1.4) * smooth(.12, .7, dist / reach)
    f = (1 - (1 - f) * (1 - g))[..., None]
    if even: return img * (1 - f) + p['haze'] * f
    if p['sun'][1] > .6: return img * (1 - f) + p['haze'] * f          # soleil couché : l'air n'a pas de côté
    c = p['haze'] + (p['glow'] - p['haze']) * sun_glow(p, ww, hh, .34) * min(1, p['glowk'] * 1.1)
    return img * (1 - f) + c * f


def layers_of(g, p, cam, cuts, floor=None):
    sh = g.shade(p); out = []
    for (z0, z1), v in zip(cuts, shots(g, cam, cuts)):
        col = v.lit(p, sh)
        if floor is not None: col = col + (floor - col) * smooth(z0 + 70, z0 + 4, v.dist)[..., None]    # sous le bord de la carte
        out.append((air(p, col, v.dist, v.alt, cam['reach'], cam['low'] * g.max, cam['lowk'], not cam.get('persp', 1)), v.on.copy(), v.dist, v.alt))
    return out


def masks_of(g, cam, cuts, scene):
    """Manteau de neige et or des mélèzes, vus par la même caméra : (hiver, automne) par plan. Le relief y garde ses ombres."""
    L = np.array(pal(scene, 'jour')['light']); L = (L / np.linalg.norm(L)).astype(np.float32); out = []
    for (z0, z1), v in zip(cuts, shots(g, cam, cuts)):
        s = ((v.nw @ L).clip(0) * .95 + .30 * v.gb[..., 6]).clip(0, 1.1)
        f = np.exp(-(v.dist / cam['reach']) ** 1.5) * smooth(z0 + 4, z0 + 70, v.dist)
        out.append((v.gb[..., 8] * (.45 + .6 * s) * f, v.gb[..., 9] * (.22 + .85 * s) * f))
    return out


def ebb(c, *m, frm=.62, k=.80):
    """Le bas de l'image s'éteint doucement : l'accueil s'y pose."""
    f = (1 - k * smooth(frm, 1., np.arange(H * S) / (H * S)))[:, None].astype(np.float32)
    return (c * f[..., None], *[x * f for x in m])


def write(name, period, lay, plan):
    """lay : liste de (couleur, alpha, neige ou None, automne ou None), du lointain au proche."""
    d = f'{OUT}/{name}'; os.makedirs(d, exist_ok=True)
    # ce qu'un calque plus proche (ou l'eau) cache partout n'est pas gardé : autant de mémoire en moins sur la TV
    hid = np.zeros((H, W), np.float32); ends = []
    if 'eau' in plan: hid[int(np.ceil(plan['eau'] * H)):] = 1
    alphas = [down(a[..., None])[..., 0] for _, a, _, _ in lay]; front = int(plan.get('devant', 0))
    for k in range(len(lay) - 1, -1, -1):
        seen = alphas[k] * (1 if k >= len(lay) - front else 1 - hid)
        rows = np.nonzero(seen.max(1) > .01)[0]; ends.insert(0, min(H, int(rows[-1]) + 85) // 6 * 6)
        a = np.repeat(alphas[k].min(1)[:, None], W, 1) if plan.get('defile') else alphas[k]
        if k < len(lay) - front: hid = 1 - (1 - hid) * (1 - a)
    rows = np.nonzero((1 - hid).max(1) > .01)[0]
    plan['ciel'] = min(H, int(rows[-1]) + 70)            # la caméra bouge : une marge est gardée. Au-dessous, le relief cache toujours le ciel
    tops = []
    for k, (c, a, s, o) in enumerate(lay):
        top = save_layer(c, a, f'{d}/{period}_{k}.webp', end=ends[k]); tops.append(top)
        if s is not None and period == 'jour': save_mask(s, top, f'{d}/neige_{k}.webp', ends[k])
        if o is not None and period == 'jour' and o.max() > .05: save_mask(o, top, f'{d}/automne_{k}.webp', ends[k])
    plan['tops'] = tops
    return plan


def write_plan(name, plan):
    lines = [f"{k}={' '.join(str(round(float(x), 4)) for x in (v if isinstance(v, (list, tuple)) else [v]))}" for k, v in plan.items()]
    lines.append(f'nuages={KINDS[name][0] * .985:.4f}')
    n8 = lambda c: ' '.join(str(int(round(float(v) * 255))) for v in c)
    for q in PERIODS:
        p = pal(name, q); lines.append('astre_%s=%s %s' % (q, *p['sun']))
        lines.append(f'ciel_{q}=' + ' '.join(f'{y} {n8(c)}' for y, c in p['sky']))        # couleurs de haut en bas
        lines.append(f"halo_{q}={n8(p['glow'])} {0 if q == 'nuit' else p['glowk']}")       # la nuit, le halo suit la vraie lune
    open(f'{OUT}/{name}/plan.txt', 'w').write('\n'.join(lines) + '\n')


def cabin(col, a, sn, go, p, x, y, w, plan, seed=0):
    """Un chalet : volume sombre, toit débordant. Ses fenêtres sont notées dans plan.txt, la TV les allume."""
    x, y, w = x * W * S, y * H * S, w * S; h = w * .40; ro = w * .30
    yy, xx = np.mgrid[int(y - h - ro - 4):int(y + 3), int(x - w):int(x + w)]
    wall = (abs(xx - x) < w / 2) & (yy > y - h) & (yy < y + 2)
    roof = (abs(xx - x) < (yy - (y - h - ro)) * (w * .60 / ro)) & (yy >= y - h - ro) & (yy < y - h + w * .07)
    sl = np.s_[yy[0, 0]:yy[-1, 0] + 1, xx[0, 0]:xx[0, -1] + 1]
    c, al, s_ = col[sl], a[sl], sn[sl]; go[sl][wall | roof] = 0
    here = c.mean((0, 1))                  # le chalet prend l'air de l'endroit où il est posé
    m = .82 if w < 15 * S else .62         # au loin, il se fond dans la brume
    c[wall] = here * m + p['dark'] * (1 - m) * .6; al[wall] = 1; s_[wall] = 0
    c[roof] = here * (m - .10) + p['dark'] * (1 - m) * .6; al[roof] = 1; s_[roof] = .95
    if plan is not None:
        for dx in (-.24, .10) if seed % 2 == 0 else (-.05,):
            plan.setdefault('fenetres', []).extend([(x + dx * w) / W / S, (y - h * .62) / H / S, w * .15 / W / S, h * .34 / H / S])


def cretes(periods):
    """Un grand sommet, une vallée boisée où dort un village, la chaîne enneigée au fond."""
    g = Ground(4, 1.5, snowline=.41)
    cam = dict(x=1195., z=1395., y=.46, hor=.41, f=.84, reach=1700., low=.20, lowk=.80, rise=240.)
    cuts = [(1250, 3000), (430, 1250)]
    m = masks_of(g, cam, cuts, 'cretes'); u = np.arange(W * S) / (W * S)
    prof = .90 - .15 * smooth(.30, .0, u) - .11 * smooth(.74, 1, u) + line(5, 5) * .008
    clump = (.35 + .7 * smooth(.32, .05, u) + .7 * smooth(.74, .98, u) + line(6, 9) * .3).clip(0.2, 1), .8
    for q in periods:
        p = pal('cretes', q); plan = {}; L = layers_of(g, p, cam, cuts, p['dark']); near = [*ebb(L[1][0], *m[1], frm=.60), L[1][1]]; c, wi, au, a = near
        for k, (x, y, w) in enumerate(VILLAGE): cabin(c, a, wi, au, p, x, y, w, plan, k)
        plan['sapin'] = SAPIN
        write('cretes', q, [(L[0][0], L[0][1], *m[0]), (c, a, wi, au), bank(p, prof, clump, .20, 21, 0.)], plan)
        clouds(p, 'cretes', q, 5)
    write_plan('cretes', plan)


VILLAGE = [(.7615, .6465, 11), (.7710, .6435, 10), (.7785, .6495, 12), (.7885, .6460, 10), (.7520, .6520, 12), (.7685, .6570, 13)]
SAPIN = [.7755, .6585, .030]


def lac(periods):
    """Un cirque enneigé qui se reflète dans un lac tranquille."""
    g = Ground(4, 1.5, snowline=.50); wy = .60
    cam = dict(x=1640., z=-130., y=.05, hor=wy - .012, f=.80, reach=2100., low=.12, lowk=.85, rise=260.)
    cuts = [(420, 3200)]
    m = masks_of(g, cam, cuts, 'lac'); u = np.arange(W * S) / (W * S)
    shore = wy - .010 - .030 * smooth(.45, 0, u) - .020 * smooth(.62, 1, u) + line(8, 7) * .004
    left = np.where(u > .34, 1.2, 1.02 - .20 * smooth(.30, 0, u) + line(9, 6) * .008)
    for q in periods:
        p = pal('lac', q); plan = {'eau': wy, 'devant': 1}; L = layers_of(g, p, cam, cuts)   # devant : ce nombre de calques passe devant l'eau
        c, a, wi, au = bank(p, shore, ((.62 + line(10, 11) * .75).clip(.08, 1), 5.), .062, 31, .07, .05, .022)
        cut = np.arange(H * S) >= wy * H * S
        for k, (x, y, w) in enumerate([(.660, wy - .003, 26), (.690, wy - .004, 21), (.637, wy - .002, 19)]): cabin(c, a, wi, au, p, x, y, w, plan, k)
        plan['sapin'] = [.6755, wy - .003, .050]
        a[cut] = 0; wi[cut] = 0; au[cut] = 0; L[0][1][cut] = 0
        n = bank(p, left, (np.where(u < .33, .9 * smooth(.33, .1, u), 0), .55), .30, 41, 0.)
        n[1][:, u > .335] *= n[1][:, u > .335] > 0
        write('lac', q, [(L[0][0], L[0][1], *m[0]), (c, a, wi, au), n], plan)
        clouds(p, 'lac', q, 8)
    write_plan('lac', plan)


def sea(p, name, wy):
    """La mer en perspective : chaque pixel regarde le ciel qu'il reflète, selon la pente de la vague."""
    hh = H * S - int(wy * H * S); ww = W * S
    y, x = np.mgrid[0:hh, 0:ww].astype(np.float32); t = (y + 1.5) / hh
    z = 1 / t; r = np.random.default_rng(12)
    f1, f2 = fbm(1024, 6, 7, r, .62).astype(np.float32), fbm(1024, 9, 6, r, .6).astype(np.float32)
    def at(f, k, sq):
        a = ((x / ww - .5) * z * k * 1024).astype(int) % 1024; b = (z * k * sq * 1024).astype(int) % 1024
        return f[b, a]
    sl = (at(f1, .55, 2.6) + .6 * at(f2, 1.7, 2.4)) * (t ** .35)
    sl = gaussian_filter(sl, (.5 * S, S))
    for k, sq, w, near in ((5.1, 2.1, .42, .06), (13., 1.9, .34, .16), (31., 1.7, .26, .34)):        # rides de plus en plus fines vers nous
        sl += gaussian_filter(at(f2, k, sq), (.3, .6)) * w * smooth(near, near * 2.6, t)
    up = (.50 - .50 * (t * .55 + sl * .16 + .05)).clip(0, .52)          # hauteur de ciel reflétée
    c = ramp(p['sky'], up); fres = (.62 - .42 * t + sl * .10).clip(.08, .8)[..., None]
    out = c * fres * .88 + p['dark'] * .55 * (1 - fres)
    dx = (x / ww - p['sun'][0]); wid = .035 + .16 * t
    gl = np.exp(-(dx / wid) ** 2) * smooth(.16, .75, sl + .28) * (0 if name == 'bleue' else p['glowk']) * (1.25 - .75 * t)
    if name == 'jour': gl *= .35
    out = out + p['glow'] * gl[..., None] * .9
    out *= (1 - .62 * smooth(.35, 1, t))[..., None]
    k = smooth(.05, 0, t)[..., None]; out = out * (1 - k * .5) + p['haze'] * k * .5
    return out


def horizon(periods):
    yy, xx = np.mgrid[0:4096, 0:4096].astype(np.float32) / 2; wy = .56
    b = lambda x, z, rx, rz: np.exp(-(((xx - x) / rx) ** 2 + ((yy - z) / rz) ** 2) ** 1.4)
    g = Ground(3, .85, shape=np.maximum.reduce([b(1640, 900, 330, 200), .55 * b(1240, 1010, 60, 50), .8 * b(330, 1750, 260, 120), .6 * b(760, 1900, 160, 90)]))
    g.h -= g.max * .055
    cam = dict(x=1024., z=0., y=.10, hor=wy, f=.80, reach=2300., low=.05, lowk=.35, rise=1.)
    cuts = [(1300, 2040), (560, 1300)]
    m = masks_of(g, cam, cuts, 'horizon')
    for q in periods:
        p = pal('horizon', q); plan = {'eau': wy, 'mer': 1, 'devant': 0}; L = layers_of(g, p, cam, cuts); lay = []
        for k, (c, a, d, al) in enumerate(L):
            a = a * (al > 0); a[int((wy + .035) * H * S):] = 0; w = m[k][0] * a; o = m[k][1] * a
            if k == 1:                     # le phare, au bout du cap
                X, R = .672, 3.2 * S; col = a[:, int(X * W * S)]; Y = int(np.argmax(col > .5)); h = int(.040 * H * S)
                for yv in range(Y - h, Y + 6):
                    r_ = R * (.62 + .38 * (yv - Y + h) / h); a[yv, int(X * W * S - r_):int(X * W * S + r_)] = 1
                    c[yv, int(X * W * S - r_):int(X * W * S + r_)] = p['haze'] * .45 + p['sunc'] * .16 * (1 - (np.arange(int(X * W * S + r_) - int(X * W * S - r_)) / (2 * r_))[:, None] * (1 if p['light'][0] < 0 else -.5)); w[yv, int(X * W * S - r_):int(X * W * S + r_)] = 0
                a[Y - h - 5 * S:Y - h, int(X * W * S - 2 * S):int(X * W * S + 2 * S)] = 1; c[Y - h - 5 * S:Y - h, int(X * W * S - 2 * S):int(X * W * S + 2 * S)] = p['dark']
                plan['phare'] = [X, (Y - h - 2.5 * S) / H / S]
            lay.append((c, a, w, o))
        write('horizon', q, lay, plan); clouds(p, 'horizon', q, 3)
        s = sea(p, q, wy); hh = round(OH * (1 - wy)); s = np.dstack([np.asarray(Image.fromarray(s[..., k].astype(np.float32)).resize((OW, hh), Image.HAMMING)) for k in range(3)])
        Image.fromarray((s.clip(0, 1) * 255).astype(np.uint8)).save(f'{OUT}/horizon/{q}_eau.webp', quality=80, method=6)
    write_plan('horizon', plan)


class Billow:
    """Le dessus d'une mer de nuages : des bosses rondes, tuilables, qui boivent la lumière au lieu de la renvoyer."""
    def __init__(self, seed, height):
        r = np.random.default_rng(seed); h = np.zeros((2048, 2048)); amp = 1.; f = 7
        for _ in range(7): h += amp * np.abs(noise(2048, f, r)); amp *= .50; f *= 2          # valeur absolue : creux vifs, sommets ronds
        yy, xx = np.mgrid[0:2048, 0:2048]; a, b = fbm(2048, 5, 3, r) * 24, fbm(2048, 5, 3, r) * 24
        h = map_coordinates(h, [yy + a, xx + b], order=1, mode='grid-wrap')      # aucun alignement ne doit se voir
        h = (h + fbm(2048, 3, 2, r) * .9); h = (h - h.min()) / (h.max() - h.min())
        self.h = (gaussian_filter(h, 2.6, mode='wrap') * height).astype(np.float32); self.max = height
        gy, gx = np.gradient(self.h); n = np.dstack([-gx, -gy, np.ones_like(gx)]); self.n = n / np.linalg.norm(n, axis=2, keepdims=True)
        self.ao = ((self.h - gaussian_filter(self.h, 14, mode='wrap')) / (height * .16)).clip(-1, 1)[..., None]

    def lit(self, p, q):
        L = np.array(p['light']); L = L / np.linalg.norm(L); lit, dark = CLOUD[q]
        d = ((self.n @ L) * .75 + .25).clip(0, 1)[..., None]                    # la lumière diffuse aussi du côté à l'ombre
        d = d * (.45 + .55 * gaussian_filter(shadow(self.h, *(L / np.hypot(L[0], L[1]) * 2), .5), 2, mode='wrap'))[..., None]
        k = (.10 + 1.15 * d + .16 * self.ao).clip(0, 1.1)
        return (dark * .92 + (lit - dark * .92) * k).astype(np.float32)


def vallee(periods):
    """Mer de nuages : des sommets en îles, des nuages en vagues ; tout se raccorde et défile sans fin."""
    far, mid = Ground(3, 1.25, snowline=.44), Ground(2, 1.35, snowline=.50); low = Billow(5, 100.), Billow(6, 62.)
    HH = np.arange(H * S)[:, None] / (H * S)
    for q in periods:
        p = pal('vallee', q); lay = []; plan = {'defile': 1}
        def peaks(g, y, hor, z0, z1, reach):
            cam = dict(x=0., z=300., y=y, hor=hor, f=.70, reach=reach, low=.30, lowk=.9, persp=0, rise=200.)
            (c, a, d, al), = layers_of(g, p, cam, [(z0, z1)], p['haze']); (w, o), = masks_of(g, cam, [(z0, z1)], 'vallee')
            k = np.exp(-(al.clip(0) / (g.max * .20)) ** 2.); a = a * (1 - k * .97); w = w * (1 - k); o = o * (1 - k)   # le pied se perd dans les nuages
            return c, a, w, o
        def cloud(b, y, hor, z0, z1, reach, dark):
            col, dist, alt = view(b.h, b.lit(p, q), W * S, H * S, 0., 0., y, hor * H * S, .70 * W * S, z0, z1, 0, 650.)
            c = air(p, col, dist, alt, reach, 1., 0., True); a = (dist > 0).astype(np.float32)
            a = gaussian_filter(a, 1.6 * S)                                             # un bord de nuage n'est jamais net
            c = np.where((dist > 0)[..., None], c, c * 0 + col[dist > 0].mean(0))
            if dark: c = c * ((.80 if q == 'jour' else 1) * (1 - .92 * smooth(.54, .90, HH)))[..., None]       # les noms de l'accueil se lisent dessus
            return c, a, None, None
        lay.append(peaks(far, .50, .455, 1500, 2700, 2900.))
        lay.append(cloud(low[0], 185., .445, 900, 2600, 2600., False))
        lay.append(peaks(mid, .55, .50, 900, 1500, 2600.))
        lay.append(cloud(low[1], 135., .505, 430, 1500, 2600., True))
        prof = .925 + .030 * np.cos(np.arange(W * S) / (W * S) * 2 * np.pi)
        lay.append(bank(p, prof, (np.full(W * S, .75), .7), .13, 51, 0.))
        write('vallee', q, lay, plan); clouds(p, 'vallee', q, 6)
    write_plan('vallee', plan)


# ------------------------------------------------------------------ nuages et brume (communs à toutes les scènes)

def sheet(seed, w, h, fx, sq):
    f = fbm(1024, fx, 7, np.random.default_rng(seed), .55)
    y = (np.arange(h) * sq * 1024 / w).astype(int) % 1024; x = (np.arange(w) * 1024 / w).astype(int)
    return f[y][:, x]


def rides():
    """Les reflets qui courent sur l'eau : des milliers de petits traits de lumière, fins au loin, larges vers nous. Se raccorde en x."""
    w, h = 2048, 640; a = np.zeros((h, w), np.float32); r = np.random.default_rng(15)
    for _ in range(15000):
        d = r.random() ** 1.5; y = d * h; l = (4 + 60 * d) * r.uniform(.4, 1.6); e = (.55 + 2.4 * d) * r.uniform(.6, 1.3); x = r.random() * w; v = r.uniform(.15, 1) ** 2; bend = r.uniform(-.06, .06)
        xs = np.arange(int(x - l), int(x + l) + 1); u = (xs - x) / l
        y0 = y + bend * l * u * u; hh = e * np.sqrt((1 - u * u).clip(0))
        for yy in range(max(0, int(y - e * 2 - 2)), min(h, int(y + e * 2 + 3))):
            a[yy, xs % w] += v * (hh + .5 - abs(yy - y0)).clip(0, 1) * (1 - u * u).clip(0)
    v = np.arange(h)[:, None] / h
    Image.fromarray(((1 - np.exp(-a * .8)) * smooth(0, .03, v) * smooth(1, .8, v) * 255).astype(np.uint8)).save(f'{OUT}/rides.webp', quality=72, method=6)


def ciel(_):
    rides()
    save_jpg(milky_way()[:826], f'{OUT}/voie.jpg', 4, 84)          # ajoutée au ciel quand il fait vraiment nuit
    def put(l, a, name, q=70):
        px = np.dstack([l, l, l, a]).clip(0, 1); Image.fromarray((px * 255).astype(np.uint8), 'RGBA').save(f'{OUT}/{name}.webp', quality=q, method=6, alpha_quality=80)
    w, h = 1280, 480; v = np.linspace(0, 1, h)[:, None]
    f = sheet(71, w, h, 3, 2.2) * .8 + sheet(72, w, h, 7, 3.) * .4
    put((.72 + .30 * f).clip(.35, 1), smooth(1, .5, v) * (.90 + .1 * f), 'couvert')
    w, h = 1024, 220; v = np.linspace(-1, 1, h)[:, None]
    f = sheet(81, w, h, 4, 2.6)
    put(np.full((h, w), 1.), np.exp(-((v - .25 * f) / .42) ** 2) * (.55 + .6 * f).clip(.05, 1) * smooth(1, .8, abs(v)), 'brume')


SCENES = dict(cretes=cretes, lac=lac, horizon=horizon, vallee=vallee, ciel=ciel)
if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for s in sys.argv[1:] or SCENES: SCENES[s](os.environ.get('MOMENTS', ' '.join(PERIODS)).split())
