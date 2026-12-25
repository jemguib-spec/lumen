"""
Le monde de Lumen : un seul décor en relief (montagnes, forêts, lac, fjord, chalets), que la TV survole en
direct derrière les oiseaux. Il se raccorde sur lui-même des quatre côtés : le vol n'a ni début ni fin.

    python3 tools/monde.py [dossier] [--carte]   (assets/monde par défaut, environ une minute)

Écrit : relief.webp (altitude, 16 bits sur deux couleurs), pente_x, pente_z et creux.webp (gris), sol.webp (forêt, neige,
herbe), grain.webp (détails de la roche), tapis.webp (cimes, herbe, sous-bois), feuillage.webp, arbres.bin, vol.bin et plan.txt.
Lu par World.java ; film et essais sans TV : tools/film.sh.
"""
import json, os, sys
import numpy as np
from PIL import Image, ImageDraw
from scipy.ndimage import gaussian_filter, maximum_filter1d, gaussian_filter1d
from scipy.spatial import cKDTree
from numba import njit
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from terrain import fbm, ridged, noise
import scenes

SIZE = 6144.; N = 2048; M = SIZE / N                # mètres ; 3 m par point
LAC = 230.
HAUT = 1100.                                        # altitude codée de -100 à HAUT - 100
args = [a for a in sys.argv[1:] if not a.startswith('--')]
out = args[0] if args else os.path.join(os.path.dirname(os.path.abspath(__file__)), '../assets/monde')
os.makedirs(out, exist_ok=True)
smooth = scenes.smooth

# le trajet : x, z, altitude du fond de vallée (-1 : ne creuse rien, simple point de passage). Une boucle.
PIEU = (1270., 1477.)                               # le poteau du ponton où l'oiseau se pose
TRAJET = np.array([(600, 5150, 0), (1450, 5085, 0), (2330, 5010, 0), (3250, 4930, 0), (4250, 4350, 15), (4750, 3300, 120), (4350, 2300, 330), (3500, 1720, 520),
                   (2850, 1590, 330), (2600, 1530, 260), (2380, 1500, LAC), (2150, 1520, LAC), (1920, 1545, LAC), (1690, 1550, LAC), (1490, 1535, LAC), (1370, 1512, LAC),
                   (*PIEU, LAC), (1250, 1489, LAC), (1216, 1522, LAC), (1180, 1585, 240), (1120, 1720, 280), (980, 1900, 320), (860, 2080, 370), (770, 2290, 420), (740, 2500, 460),
                   (720, 3250, 560), (480, 4200, 180), (430, 4720, 20)], float)


def spline(p, step):
    """Courbe fermée passant par les points (Catmull-Rom centripète : ni boucle ni dépassement), un point tous les step mètres."""
    k = len(p); out = []
    for i in range(k):
        a, b, c, d = (p[(i + o) % k].copy() for o in (-1, 0, 1, 2))
        kn = lambda u, v: np.sqrt(np.hypot(*(u - v)[:2]) + 1e-3)
        t0 = 0; t1 = t0 + kn(a, b); t2 = t1 + kn(b, c); t3 = t2 + kn(c, d); t = (t1 + (t2 - t1) * np.arange(400) / 400)[:, None]
        l = lambda u, v, x, y: (u * (y - t) + v * (t - x)) / (y - x)
        A, B, C = l(a, b, t0, t1), l(b, c, t1, t2), l(c, d, t2, t3)
        out.append(l(l(A, B, t0, t2), l(B, C, t1, t3), t1, t2))
    q = np.concatenate(out); u = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(np.concatenate([q, q[:1]])[:, :2], axis=0).T))])
    m = int(round(u[-1] / step)); q = np.concatenate([q, q[:1]])
    x = (u[TRAJET.tolist().index([*PIEU, LAC]) * 400] + np.arange(m) * u[-1] / m) % u[-1]          # le premier point est exactement sur le pieu
    return np.stack([np.interp(x, u, q[:, j]) for j in range(q.shape[1])], 1), u[-1]


P, LONG = spline(TRAJET, 4.); NP = len(P)
tree = cKDTree(np.mod(P[:, :2], SIZE), boxsize=SIZE)
yy, xx = np.mgrid[0:N, 0:N].astype(np.float32) * M
r = np.random.default_rng(5)
wx, wz = fbm(N, 5, 4, r) * 150, fbm(N, 5, 4, r) * 150
q = np.stack([np.mod(xx + wx, SIZE).ravel(), np.mod(yy + wz, SIZE).ravel()], 1)
d, near = tree.query(q, workers=-1); d = d.reshape(N, N)
base = gaussian_filter(P[near, 2].reshape(N, N).clip(0), 55, mode='wrap')

rel = np.load(os.path.join(scenes.CACHE, '4_2_4096.npy')) if os.path.exists(os.path.join(scenes.CACHE, '4_2_4096.npy')) else scenes.relief(4)
rel = np.roll(rel.reshape(N, 2, N, 2).mean((1, 3)), (310, 180), (0, 1)) * (SIZE / 2048) * 1.55
amp = .10 + 1.02 * smooth(90, 950, d)
h = base * (1 - .35 * smooth(500, 1500, d)) + rel * amp + 90 * smooth(250, 900, d) + fbm(N, 24, 5, r) * 5 * smooth(30, 200, d)

# des éperons et des ravines en travers des pentes, puis la pluie de dix mille ans : plus aucun flanc n'est droit


@njit(cache=True)
def pluie(h, gouttes, graine):
    """Érosion par gouttes : chacune dévale le relief, arrache dans la pente, dépose dans le plat. h, en mailles, se raccorde sur lui-même."""
    n = h.shape[0]; np.random.seed(graine)
    for _ in range(gouttes):
        x = np.random.random() * n; y = np.random.random() * n; dx = 0.; dy = 0.; v = 1.; eau = 1.; sac = 0.
        for _ in range(72):
            i = int(x); j = int(y); a = x - i; b = y - j; i %= n; j %= n; i1 = (i + 1) % n; j1 = (j + 1) % n
            h00 = h[j, i]; h10 = h[j, i1]; h01 = h[j1, i]; h11 = h[j1, i1]
            gx = (h10 - h00) * (1 - b) + (h11 - h01) * b; gy = (h01 - h00) * (1 - a) + (h11 - h10) * a
            dx = dx * .12 - gx * .88; dy = dy * .12 - gy * .88; l = (dx * dx + dy * dy) ** .5
            if l < 1e-7: break
            dx /= l; dy /= l; ici = (h00 * (1 - a) + h10 * a) * (1 - b) + (h01 * (1 - a) + h11 * a) * b
            x = (x + dx) % n; y = (y + dy) % n
            i2 = int(x) % n; j2 = int(y) % n; a2 = x - int(x); b2 = y - int(y); i3 = (i2 + 1) % n; j3 = (j2 + 1) % n
            pas = (h[j2, i2] * (1 - a2) + h[j2, i3] * a2) * (1 - b2) + (h[j3, i2] * (1 - a2) + h[j3, i3] * a2) * b2 - ici
            cap = max(-pas, .01) * v * eau * 5
            if sac > cap or pas > 0:
                q = min(pas, sac) if pas > 0 else (sac - cap) * .25
                sac -= q; h[j, i] += q * (1 - a) * (1 - b); h[j, i1] += q * a * (1 - b); h[j1, i] += q * (1 - a) * b; h[j1, i1] += q * a * b
            else:
                q = min((cap - sac) * .28, -pas); sac += q
                for m in range(-2, 3):                      # la goutte creuse large : une ravine, pas un trait
                    for k in range(-2, 3):
                        h[(j + m) % n, (i + k) % n] -= q * POIDS[m + 2, k + 2]
            v = max(.05, v * v - pas * 3) ** .5; eau *= .985


POIDS = np.exp(-(np.mgrid[-2:3, -2:3] ** 2).sum(0) / 2.4); POIDS /= POIDS.sum()
pente = lambda a: gaussian_filter(np.hypot((np.roll(a, -1, 1) - np.roll(a, 1, 1)), (np.roll(a, -1, 0) - np.roll(a, 1, 0))) / (2 * M), 9, mode='wrap')
raide = smooth(.28, .85, pente(h)); loin = smooth(60, 260, d)
crag = lambda f, o: ridged(N, f, o, r) - .5
h = h + raide * loin * (crag(9, 5) * 95 + crag(26, 5) * 42 + fbm(N, 70, 4, r) * 9)
avant = h.copy(); g = (h / M).astype(np.float64); pluie(g, 2_600_000, 7); h = (g * M).astype(np.float32)
h = avant + (h - avant) * loin                      # le fond de la vallée, sous le vol, ne bouge pas
print('érosion : creusé %.0f m, comblé %.0f m au plus' % ((avant - h).max(), (h - avant).max()))

# le fjord : une bande de mer d'est en ouest
bord = 640 + fbm(N, 4, 5, r) * 260
sea = bord - np.abs(yy - 5120)                                        # > 0 dans l'eau
cap = np.exp(-(((xx - 2330) / 210) ** 2 + ((yy - 4560) / 330) ** 2)) * 620      # un cap s'y avance
sea = sea - cap
h = np.where(sea > 0, -4 - 40 * smooth(0, 160, sea), np.minimum(h, 2 + (-sea) * .55 + (h - 2) * smooth(60, 520, -sea)))
h = np.where((sea <= 0) & (h < 2.2), 2.2 + .02 * (-sea).clip(0, 60), h)

# des îlots sur la route du fjord, bossus et crevassés
bosses = ridged(N, 60, 4, r)
for ix, iz, ir, ih in [(1330, 5250, 70, 16), (1465, 5300, 34, 7), (1180, 4985, 24, 5), (3560, 5230, 130, 34), (3380, 5330, 40, 8), (2790, 5075, 22, 5), (5250, 5060, 120, 26), (5450, 5200, 50, 9), (300, 5330, 60, 12)]:
    e = np.hypot(xx - ix, yy - iz) / ir * (1 + .6 * fbm(N, 40, 4, r)); h = np.maximum(h, np.where(e < 1.6, -5 + (ih + 5) * (1 - (e / 1.45).clip(0, 1)) ** .9 * (.70 + .9 * bosses), -99))

# le lac
e = np.hypot((xx - 1960) / 700, (yy - 1500) / 430) + fbm(N, 9, 5, r) * .20
pres = np.exp(-(np.hypot(xx - 1262, yy - 1462) / 135) ** 4)             # devant les chalets, la rive est dessinée : le ponton y mène
e = e * (1 - pres) + (1 + (1240 + 8 * np.sin(yy / 23) + 5 * np.sin(yy / 9.7) - xx) / 330) * pres
lac = e < 1
rive = smooth(1., 1.55, e)
near_lac = e < 2.2
h = np.where(near_lac, np.where(lac, LAC - 2 - 26 * smooth(1, .5, e), LAC + 1.6 + 5 * smooth(1., 1.25, e) + (np.maximum(h, LAC + 8) - LAC - 6.6) * rive), h)

# une clairière pour les chalets, au bord de l'eau
CHALETS = [(1219., 1452., 9., .42), (1203., 1507., 7.5, .12), (1222., 1396., 7., .75)]
cl = np.exp(-(((xx - 1222) / 62) ** 2 + ((yy - 1452) / 98) ** 2) ** 2)
t0 = fbm(N, 90, 4, r)
h = np.where(lac, h, h * (1 - cl) + (LAC + 1.9 + (1240 - xx).clip(-10, 80) * .055 + t0 * .5) * cl)
h = h.astype(np.float32)

gy, gx = np.gradient(h, M); slope = np.hypot(gx, gy)
gx[:, 0] = (h[:, 1] - h[:, -1]) / 2 / M; gx[:, -1] = (h[:, 0] - h[:, -2]) / 2 / M; gy[0] = (h[1] - h[-1]) / 2 / M; gy[-1] = (h[0] - h[-2]) / 2 / M
n = np.dstack([-gx, -gy, np.ones_like(gx)]); n /= np.linalg.norm(n, axis=2, keepdims=True)
ao = (.80 + (h - gaussian_filter(h, 16, mode='wrap')) / 90 + (h - gaussian_filter(h, 4, mode='wrap')) / 30).clip(.25, 1)
t = fbm(N, 20, 6, r); fine = fbm(N, 160, 3, r)

# quelques maisons isolées en chemin : un replat, près de la route, tournées vers elle
dv, nv = tree.query(np.stack([xx.ravel(), yy.ravel()], 1), workers=-1); dv = dv.reshape(N, N); nv = nv.reshape(N, N)
flat = gaussian_filter(slope, 5, mode='wrap')
ok = (dv > 55) & (dv < 170) & (flat < .32) & (h > 3.5) & (h < 420) & (np.hypot(xx - 1960, yy - 1500) > 1150)
cand = np.argwhere(ok); cand = cand[np.argsort(flat[ok] + r.uniform(0, .15, len(cand)))]; seuls = []
for j, i in cand:
    if len(seuls) >= 9: break
    if all(np.hypot(i * M - o[0], j * M - o[1]) > 620 for o in seuls):
        q = P[nv[j, i]]; seuls.append((i * M, j * M, 6.5 + 2 * r.random(), float(np.arctan2(q[1] - j * M, q[0] - i * M))))
CHALETS += seuls
seul = np.min([np.hypot(xx - o[0], yy - o[1]) for o in seuls], 0)
forest = (((600 - h + t * 150) / 60).clip(0, 1) * smooth(1.05, .72, slope + fine * .15) * smooth(.5, 3.5, h - np.where(near_lac, LAC, 0)) * (1 - smooth(.15, .5, cl)) * smooth(17, 30, seul + t * 8) * smooth(-.62, -.30, t + fine * .3)).clip(0, 1)
forest[lac] = 0; forest[h < 3.2] = 0
hollow = ((gaussian_filter(h, 6, mode='wrap') - h) / 9).clip(-1, 1)
snow = smooth(.35, .65, (h - 640) / 170 + t * .4 + hollow * .5 - (slope - .8) * .55 + fine * .2)
grass = (smooth(640, 480, h + t * 90) * smooth(.95, .55, slope)).clip(0, 1)
img = lambda a: Image.fromarray((a.clip(0, 1) * 255 + .5).astype(np.uint8))
save = lambda a, name, **k: img(a).save(f'{out}/{name}.webp', method=6, **k)
v = ((h + 100) / HAUT * 65535).clip(0, 65535).astype(np.uint16)[::2, ::2]
Image.fromarray(np.dstack([v >> 8, v & 255, v * 0]).astype(np.uint8)).save(f'{out}/relief.webp', lossless=True, quality=100, method=6)
save(n[..., 0] * .5 + .5, 'pente_x', quality=80); save(n[..., 1] * .5 + .5, 'pente_z', quality=80); save(ao, 'creux', quality=70)
save(np.dstack([forest, snow, grass]), 'sol', quality=82)

# les détails, posés sur le relief par la carte graphique
D = 1024; rg = np.random.default_rng(12); g = np.zeros((D, D), np.float32); fente = np.ones((D, D), np.float32)
gy0, gx0 = np.mgrid[0:D, 0:D].astype(np.float32) / D; wx, wy = fbm(D, 5, 6, rg, .55) * .022, fbm(D, 5, 6, rg, .55) * .022
for cells, amp, crack in [(5, .55, .016), (13, .30, .010), (31, .17, .006), (74, .09, .003)]:                 # des blocs taillés dans des blocs : chaque facette a sa pente, chaque joint son ombre
    a = 1.7; m = (cells, int(round(cells * a)))                          # plus larges que hauts, comme des bancs
    jy, jx = np.mgrid[0:m[1], 0:m[0]]; q = np.stack([(jx + rg.uniform(.05, .95, jx.shape)) / m[0], (jy + rg.uniform(.05, .95, jy.shape)) / m[1]], -1).reshape(-1, 2)
    d, i = cKDTree(q * [1, a], boxsize=[1, a]).query(np.stack([(gx0 + wx) % 1, (gy0 + wy) % 1 * a], -1).reshape(-1, 2), k=2, workers=-1)
    c = q[i[:, 0]]; rel = np.stack([(gx0 + wx).ravel(), (gy0 + wy).ravel()], -1) - c; rel -= np.round(rel); tilt = rg.normal(0, 1, (len(q), 2))[i[:, 0]]
    g += amp * ((rel * tilt).sum(1) * cells * .8 + rg.normal(0, .28, len(q))[i[:, 0]]).reshape(D, D); fente *= (1 - .55 * smooth(crack, crack * .15, (d[:, 1] - d[:, 0]).reshape(D, D)))
g += .16 * fbm(D, 24, 6, rg, .7) - .30 * (1 - fente); dz, dx = np.gradient(gaussian_filter(g, .8, mode='wrap')); s = 4.2
ton = .5 + (g - g.mean()) * .42 + .10 * fbm(D, 40, 5, rg, .75) - .45 * (1 - fente)
save(np.dstack([.5 + dx * s, .5 + dz * s, ton]), 'grain', quality=86); D = 512
can = np.zeros((D, D)); R = 11; rr = np.random.default_rng(3); Y, X = np.mgrid[-R:R + 1, -R:R + 1]                 # cimes vues de loin
for _ in range(1500):
    x, y = rr.integers(0, D, 2); ra = rr.uniform(5, R); c = (1 - np.hypot(X, Y) / ra).clip(0) * rr.uniform(.6, 1); ix = np.ix_((y + Y[:, 0]) % D, (x + X[0]) % D); can[ix] = np.maximum(can[ix], c)
can = can / can.max(); gz, gx2 = np.gradient(can)
save(np.dstack([can, (.5 + .28 * fbm(D, 14, 6, rr, .75)), .5 + .22 * fbm(D, 5, 7, rr, .7)]), 'tapis', quality=92)

# feuillage : un rameau d'épicéa, une touffe de bouleau, une d'érable, des brindilles nues. Flora.java en couvre ses arbres.
# rouge = éclat, vert = une feuille n'est pas l'autre, bleu = neige posée, alpha. La base du rameau est à gauche.
def fiche(dessin, seed, w=512, k=4):
    rg = np.random.default_rng(seed); im = Image.new('RGBA', (w * k, w * k), (0, 0, 0, 0)); dessin(ImageDraw.Draw(im), rg, w * k, k)
    q = np.asarray(im, np.float32).reshape(w, k, w, k, 4) / 255; al = q[..., 3:].mean((1, 3)); o = np.dstack([(q[..., :3] * q[..., 3:]).mean((1, 3)) / np.maximum(al, 1e-3), al])
    for _ in range(40):                             # la couleur déborde sous le contour : pas de liseré sombre
        hole = o[..., 3] < .02; vois = np.stack([np.roll(o, (a, b), (0, 1)) for a, b in ((0, 1), (0, -1), (1, 0), (-1, 0))]); wv = (vois[..., 3:] + vois[..., :1] > .02).astype(np.float32)
        o[hole, :3] = ((vois[..., :3] * wv).sum(0) / np.maximum(wv.sum(0), 1))[hole]
    return o


c255 = lambda *v: tuple(int(np.clip(a * 255, 0, 255)) for a in v) + (255,)


def epicea(dr, r, w, k):
    axe = lambda u: (w * (.01 + .97 * u), w * (.5 + .025 * np.sin(u * 5)))
    def aiguilles(x0, y0, x1, y1, e, n, tone):
        an = np.arctan2(y1 - y0, x1 - x0)
        for t in np.linspace(0, 1, n):
            x, y = x0 + (x1 - x0) * t, y0 + (y1 - y0) * t
            for s in (-1, 1, r.uniform(-.6, .6)):
                b = an + s * r.uniform(.55, 1.0); l = e * r.uniform(.7, 1.15) * (1 - .35 * t); g = tone * (.45 + .80 * t) * r.uniform(.55, 1.35)
                dr.line([(x, y), (x + np.cos(b) * l, y + np.sin(b) * l)], fill=c255(g, r.uniform(.2, .8), r.uniform(.3, 1) * (abs(s) < .7)), width=int(1.15 * k))
    for u in np.linspace(.06, .97, 19):
        for s in (-1, 1):
            x, y = axe(u + r.uniform(-.012, .012)); l = w * .40 * min(1, (u + .10) * 3.2) * (1.05 - u) ** .8 * r.uniform(.70, 1.12) + w * .035; b = s * r.uniform(.72, 1.05); x1, y1 = x + np.cos(b) * l, y + np.sin(b) * l
            dr.line([(x, y), (x1, y1)], fill=c255(.16, 0, 0), width=int(1.5 * k)); aiguilles(x, y, x1, y1, w * .020, int(l / (1.3 * k)), .50 + .45 * u)
            for t in np.arange(.30, .85, .27):       # les ramilles, plus fines encore
                xa, ya = x + (x1 - x) * t, y + (y1 - y) * t; m = l * .36 * (1.1 - t); q = b - s * .75; aiguilles(xa, ya, xa + np.cos(q) * m, ya + np.sin(q) * m, w * .017, int(m / (1.4 * k)) + 2, .62 + .45 * u)
    aiguilles(*axe(0), *axe(1), w * .022, 260, .60); dr.line([axe(u) for u in np.linspace(0, .9, 20)], fill=c255(.14, 0, 0), width=int(2.6 * k))


def rameau(dr, r, w, k, leaf):
    """Des brindilles qui partent de la gauche ; leaf(x, y, angle) pose une feuille."""
    def pousse(x, y, an, l, e, rang):
        n = 7; pts = [(x, y)]
        for i in range(n):
            an += r.normal(0, .10); x += np.cos(an) * l / n; y += np.sin(an) * l / n; pts.append((x, y))
            if rang < 3 and i > 0 and r.random() < (.80 if rang else .95): pousse(x, y, an + r.choice([-1, 1]) * r.uniform(.45, .95), l * r.uniform(.42, .66), e * .62, rang + 1)
            if leaf and rang > 0 and r.random() < .62: leaf(x + r.normal(0, w * .012), y + r.normal(0, w * .012), an + r.uniform(-1.3, 1.3))
        g = r.uniform(.34, .55); dr.line(pts, fill=c255(g, .5, .9), width=max(2, int(e * k)), joint='curve')
        if leaf: leaf(x, y, an + r.uniform(-.5, .5))
    for an in (-.40, -.13, .13, .40): pousse(w * .02, w * .5, an + r.normal(0, .04), w * r.uniform(.42, .56), 3.0, 0)


def feuille(dr, r, k, taille, lobes):
    def pose(x, y, an):
        l = taille * k * r.uniform(.75, 1.25); g = .30 + .68 * r.random() ** 1.3; ton = r.random(); raccourci = r.uniform(.45, 1)
        if lobes:                                   # cinq pointes, comme une main ouverte
            pts = [(0, 0)]
            for i, (a, m) in enumerate([(-1.9, .45), (-1.35, .30), (-.95, .85), (-.55, .42), (0, 1.08), (.55, .42), (.95, .85), (1.35, .30), (1.9, .45)]): pts.append((np.cos(a) * m, np.sin(a) * m))
        else: pts = [(0, 0), (.14, .24), (.38, .34), (.66, .24), (1, 0), (.66, -.24), (.38, -.34), (.14, -.24)]
        place = lambda p: (x + l * (np.cos(an) * p[0] - np.sin(an) * p[1] * raccourci), y + l * (np.sin(an) * p[0] + np.cos(an) * p[1] * raccourci))
        dr.polygon([place(p) for p in pts], fill=c255(g, ton, r.uniform(.2, 1))); dr.line([place((0, 0)), place((.92, 0))], fill=c255(g * 1.22, ton, .5), width=max(1, k // 2))
    return pose


atlas = np.zeros((1024, 1024, 4), np.float32)
atlas[:512, :512] = fiche(epicea, 3); atlas[:512, 512:] = fiche(lambda d, r, w, k: rameau(d, r, w, k, feuille(d, r, k, 27, False)), 5)
atlas[512:, :512] = fiche(lambda d, r, w, k: rameau(d, r, w, k, feuille(d, r, k, 30, True)), 8); atlas[512:, 512:] = fiche(lambda d, r, w, k: rameau(d, r, w, k, None), 13)
Image.fromarray((atlas.clip(0, 1) * 255).astype(np.uint8), 'RGBA').save(f'{out}/feuillage.webp', quality=82, alpha_quality=80, method=6, exact=True)

# un arbre tous les huit mètres, le long du trajet seulement ; plus loin, la forêt est peinte sur le sol
dd, _ = tree.query(np.stack([xx.ravel(), yy.ravel()], 1), workers=-1); dd = dd.reshape(N, N)
st = 7.6; c = int(SIZE / st); gj, gi = np.mgrid[0:c, 0:c]; st = SIZE / c
px = (gi + .5 + r.uniform(-.48, .48, gi.shape)) * st; pz = (gj + .5 + r.uniform(-.48, .48, gi.shape)) * st
ix, iz = (px / M).astype(int) % N, (pz / M).astype(int) % N
keep = (forest[iz, ix] > r.uniform(.18, .75, gi.shape)) & (dd[iz, ix] < 620)
px, pz, ix, iz = (z[keep] for z in (px, pz, ix, iz)); nb = len(px)
size = (r.gamma(9, 1 / 9, nb) * 16.5 * (.72 + .28 * smooth(620, 420, h[iz, ix])) * (.85 + .5 * t[iz, ix].clip(-.5, .5))).clip(6.5, 25)
keep = np.ones(nb, bool)
for c in CHALETS: keep &= np.hypot(px - c[0], pz - c[1]) > 15
keep &= ~((px > 1222) & (px < 1262) & (pz > 1425) & (pz < 1490))
TC = 384; cell = (pz // TC).astype(int) * 16 + (px // TC).astype(int); order = np.lexsort((r.random(nb), cell)); order = order[keep[order]]
px, pz, ix, iz, size, cell = (z[order] for z in (px, pz, ix, iz, size, cell)); nb = len(px)
# des feuillus en bas des pentes, par bosquets, et surtout en lisière
part = (smooth(520, 360, h) * (.10 + .75 * smooth(-.05, .45, fbm(N, 30, 3, r))) + .35 * smooth(.95, .45, gaussian_filter(forest, 5, mode='wrap')) * smooth(560, 460, h))[iz, ix]
feuillu = r.random(nb) < part; size = np.where(feuillu, (size * .80).clip(6, 17), size)
seuls = [(1214.5, 1431.5, 13.5, 0), (1207., 1483.5, 12., 2), (1229., 1411., 10.5, 1), (1210.5, 1524.5, 11.5, 3)]      # et quelques beaux arbres auprès des chalets
ajout = np.array(seuls); cel = (ajout[:, 1] // TC).astype(int) * 16 + (ajout[:, 0] // TC).astype(int)
px, pz, size, cell = np.append(ajout[:, 0], px), np.append(ajout[:, 1], pz), np.append(ajout[:, 2], size), np.append(cel, cell); feuillu = np.append(np.ones(len(ajout), bool), feuillu)
sorte = np.append(ajout[:, 3].astype(int), r.integers(0, 4, nb)); order = np.argsort(cell, kind='stable'); px, pz, size, cell, feuillu, sorte = (z[order] for z in (px, pz, size, cell, feuillu, sorte))
nb = len(px); ix, iz = (px / M).astype(int) % N, (pz / M).astype(int) % N
rec = np.zeros(nb, np.dtype([('p', '<u2', 3), ('s', 'u1'), ('v', 'u1')]))        # x, altitude, z ; taille ; silhouette, sens, teinte, feuillu
rec['p'] = np.stack([px * 8, (h[iz, ix] - .4 + 100) * 32, pz * 8], 1); rec['s'] = size * 10
rec['v'] = sorte + 4 * r.integers(0, 2, nb) + 8 * r.integers(0, 16, nb) + 128 * feuillu
with open(f'{out}/arbres.bin', 'wb') as f: f.write(np.bincount(cell, minlength=256).astype('<u2').tobytes()); f.write(rec.tobytes())

# hauteur du vol : au-dessus du sol et des cimes, bas sur l'eau, sans à-coups
top = h + np.where(forest > .15, 23, 0); top = np.maximum(top, np.where(lac, LAC, 0))
i0 = np.mod(P[:, :2] / M, N).astype(int)
wide = np.max([top[(i0[:, 1] + a) % N, (i0[:, 0] + b) % N] for a in range(-9, 10, 3) for b in range(-9, 10, 3)], 0)
pas = LONG / NP; g1 = lambda a, m: gaussian_filter1d(a, m / pas, axis=0, mode='wrap')
y = g1(maximum_filter1d(wide, int(300 / pas), mode='wrap'), 75) + 6
haut_pieu = LAC + 1.05 + 1.25 + .17; du = np.arange(NP) * pas; du = np.where(du > LONG / 2, du - LONG, du)
low = np.interp(du, [-900, -420, -220, -100, -8, 0, 12, 24, 200], [LAC + 6.5, LAC + 5.5, LAC + 4.8, haut_pieu + 1.0, haut_pieu + .12, haut_pieu, haut_pieu + .9, haut_pieu + 1.7, haut_pieu + 60])
w = smooth(-1000, -500, du) * (1 - smooth(20, 150, du)); y = np.maximum(y, np.where((du > 0) & (du < 400), wide + 5, -99)); y = np.where((du > 0) & (du < 500), np.maximum(y, g1(y, 20)), y)
y = y * (1 - w) + low * w; y = np.where(np.abs(du) < 9, y, g1(y, 9) * (1 - np.exp(-(du / 30) ** 2)) + y * np.exp(-(du / 30) ** 2))
V = np.column_stack([P[:, 0], y, P[:, 1]]); gap = y - top[i0[:, 1], i0[:, 0]]
print('vol : %.0f m, garde au sol la plus basse %.1f m (hors ponton)' % (LONG, gap[np.abs(du) > 60].min()))
# trois lignes toutes prêtes : l'oiseau, la caméra (plus douce), le point qu'elle regarde (plus doux encore)
np.concatenate([V, g1(V, 7), g1(V, 13)], 1).astype('<f4').tofile(f'{out}/vol.bin')
hh = lambda x, z: float(h[int(z / M) % N, int(x / M) % N])
phare = max(((x, z) for x in range(2200, 2460, 6) for z in range(4640, 4830, 6) if hh(x, z) > 4), key=lambda p: p[1] + .3 * hh(*p)); phare = (phare[0], phare[1] - 14)
with open(f'{out}/plan.txt', 'w') as f:
    f.write(f'taille={SIZE:.0f}\nhaut={HAUT:.0f}\nlac={LAC:.0f}\npoints={NP}\nlong={LONG:.2f}\npieu=0 {PIEU[0]:.1f} {PIEU[1]:.1f}\nphare={phare[0]} {hh(*phare):.1f} {phare[1]}\n')
    for x, z, w, a in CHALETS: f.write(f'maison={x:.1f} {hh(x, z):.2f} {z:.1f} {w:.2f} {a:.3f}\n')
print('arbres', nb, 'maisons', len(CHALETS), 'phare', phare, 'Mo', sum(os.path.getsize(f'{out}/{q}') for q in os.listdir(out)) / 1e6)
if '--carte' in sys.argv:
    L = np.array([-.6, -.4, .55]); L /= np.linalg.norm(L); s = (n @ L).clip(0) * .9 + .25
    c = np.where(forest[..., None] > .3, [.12, .22, .15], np.where(grass[..., None] > .5, [.35, .42, .2], [.45, .42, .4])); c = c * (1 - snow[..., None]) + snow[..., None]
    im = img(np.where((lac | (h < 0))[..., None], [.1, .25, .4], c * s[..., None])).convert('RGB')
    for x, z in P[:, :2] / M: im.paste((255, 60, 60), (int(x) - 2, int(z) - 2, int(x) + 2, int(z) + 2))
    for c in CHALETS: im.paste((255, 220, 0), (int(c[0] / M) - 9, int(c[1] / M) - 9, int(c[0] / M) + 9, int(c[1] / M) + 9))
    im.resize((1024, 1024)).save('/tmp/carte.png')
