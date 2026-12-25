"""
Le monde de Lumen : un seul décor en relief (montagnes, forêts, lac, fjord, chalets), que la TV survole en
direct derrière les oiseaux. Il se raccorde sur lui-même des quatre côtés : le vol n'a ni début ni fin.

    python3 tools/monde.py <dossier>

Écrit : relief.png (altitude, 16 bits sur deux couleurs), pente.png (normale et creux), sol.png (forêt, neige, herbe),
grain.png (détails de la roche), tapis.png (sous-bois, herbe, neige), sapins.png, arbres.bin, vol.json.
"""
import json, os, sys
import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, maximum_filter1d, gaussian_filter1d
from scipy.spatial import cKDTree
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from terrain import fbm, ridged, noise
import scenes

SIZE = 6144.; N = 2048; M = SIZE / N                # mètres ; 3 m par point
LAC = 230.
HAUT = 1100.                                        # altitude codée de -100 à HAUT - 100
out = sys.argv[1] if len(sys.argv) > 1 else '/tmp/vol/data'
os.makedirs(out, exist_ok=True)
smooth = scenes.smooth

# le trajet : x, z, altitude du fond de vallée. Une boucle.
TRAJET = np.array([(600, 5150, 0), (1900, 5050, 0), (3200, 4950, 0), (4250, 4350, 15), (4750, 3300, 120), (4350, 2300, 330), (3500, 1720, 520),
                   (2700, 1560, 300), (1950, 1500, LAC), (1330, 1540, LAC), (760, 2300, 420), (720, 3250, 560), (480, 4200, 180)], float)


def spline(p, n):
    """Courbe fermée passant par les points (Catmull-Rom), sur un monde qui se raccorde."""
    k = len(p); t = np.arange(n) * k / n; i = t.astype(int); u = (t - i)[:, None]
    a, b, c, d = (p[(i + o) % k].copy() for o in (-1, 0, 1, 2))
    return .5 * (2 * b + (c - a) * u + (2 * a - 5 * b + 4 * c - d) * u ** 2 + (3 * b - a - 3 * c + d) * u ** 3)


P = spline(TRAJET, 4000)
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

# le fjord : une bande de mer d'est en ouest
bord = 640 + fbm(N, 4, 5, r) * 260
sea = bord - np.abs(yy - 5120)                                        # > 0 dans l'eau
cap = np.exp(-(((xx - 2330) / 210) ** 2 + ((yy - 4560) / 330) ** 2)) * 620      # un cap s'y avance
sea = sea - cap
h = np.where(sea > 0, -4 - 40 * smooth(0, 160, sea), np.minimum(h, 2 + (-sea) * .55 + (h - 2) * smooth(60, 520, -sea)))
h = np.where((sea <= 0) & (h < 2.2), 2.2 + .02 * (-sea).clip(0, 60), h)

# le lac
e = np.hypot((xx - 1960) / 700, (yy - 1500) / 430) + fbm(N, 9, 5, r) * .20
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
forest = (((600 - h + t * 150) / 60).clip(0, 1) * smooth(1.05, .72, slope + fine * .15) * smooth(.5, 3.5, h - np.where(near_lac, LAC, 0)) * (1 - smooth(.15, .5, cl)) * smooth(-.62, -.30, t + fine * .3)).clip(0, 1)
forest[lac] = 0; forest[sea > -6] = 0
hollow = ((gaussian_filter(h, 6, mode='wrap') - h) / 9).clip(-1, 1)
snow = smooth(.35, .65, (h - 640) / 170 + t * .4 + hollow * .5 - (slope - .8) * .55 + fine * .2)
grass = (smooth(640, 480, h + t * 90) * smooth(.95, .55, slope)).clip(0, 1)
img = lambda a: Image.fromarray((a.clip(0, 1) * 255 + .5).astype(np.uint8))
v = ((h + 100) / HAUT * 65535).clip(0, 65535).astype(np.uint16)[::2, ::2]
Image.fromarray(np.dstack([v >> 8, v & 255, v * 0]).astype(np.uint8)).save(f'{out}/relief.png')
img(np.dstack([n[..., 0] * .5 + .5, n[..., 1] * .5 + .5, ao])).save(f'{out}/pente.png')
img(np.dstack([forest, snow, grass])).save(f'{out}/sol.png')

# les détails, posés sur le relief par la carte graphique
D = 512; g = ridged(D, 5, 6, r, .62) + .5 * fbm(D, 12, 5, r, .6); k = noise(D, 3, r) * .25
bed = np.sin((np.arange(D)[:, None] / D * 2 * np.pi * 9) + 3 * fbm(D, 4, 4, r)) * .10            # strates
g = g + bed; dz, dx = np.gradient(gaussian_filter(g, .7, mode='wrap')); s = 5.5
img(np.dstack([.5 + dx * s, .5 + dz * s, .5 + (g - g.mean()) * .55 + k * .3])).save(f'{out}/grain.png')
can = np.zeros((D, D)); R = 11; rr = np.random.default_rng(3); Y, X = np.mgrid[-R:R + 1, -R:R + 1]                 # cimes vues de loin
for _ in range(1500):
    x, y = rr.integers(0, D, 2); ra = rr.uniform(5, R); c = (1 - np.hypot(X, Y) / ra).clip(0) * rr.uniform(.6, 1); ix = np.ix_((y + Y[:, 0]) % D, (x + X[0]) % D); can[ix] = np.maximum(can[ix], c)
can = can / can.max(); gz, gx2 = np.gradient(can)
img(np.dstack([can, (.5 + .28 * fbm(D, 14, 6, rr, .75)), .5 + .22 * fbm(D, 5, 7, rr, .7)])).save(f'{out}/tapis.png')

# sapins : quatre silhouettes. rouge = éclat, vert = côté, bleu = neige posée, alpha
W0, H0 = 256, 512; atlas = np.zeros((H0, W0 * 4, 4), np.float32); S = 4
for i in range(4):
    col = np.zeros((H0 * S, W0 * S, 3), np.float32); a = np.zeros(col.shape[:2], np.float32); sn = a.copy(); go = a.copy()
    one = np.ones((1, 6), np.float32); one[:, 3:] = 0
    scenes._firs(col, a, sn, go, np.zeros(1, np.float32), np.array([W0 * S / 2.]), np.array([H0 * S - 6.]), np.array([H0 * S * .97]), one, 0., 11 + i * 7)
    f = lambda z: z.reshape(H0, S, W0, S, -1).mean((1, 3))
    A = f(a); c = f(col * a[..., None]) / np.maximum(A, 1e-3); xs = (np.arange(W0) - W0 / 2) / (W0 / 2)
    atlas[:, i * W0:(i + 1) * W0] = np.dstack([c[..., :1] * .75, np.broadcast_to(.5 + .5 * xs[None, :, None] * 1.6, c[..., :1].shape).clip(0, 1), f(sn * a) / np.maximum(A, 1e-3), A])
Image.fromarray((atlas.clip(0, 1) * 255).astype(np.uint8), 'RGBA').save(f'{out}/sapins.png')

# un arbre tous les huit mètres, le long du trajet seulement ; plus loin, la forêt est peinte sur le sol
dd, _ = tree.query(np.stack([xx.ravel(), yy.ravel()], 1), workers=-1); dd = dd.reshape(N, N)
st = 7.6; c = int(SIZE / st); gj, gi = np.mgrid[0:c, 0:c]; st = SIZE / c
px = (gi + .5 + r.uniform(-.48, .48, gi.shape)) * st; pz = (gj + .5 + r.uniform(-.48, .48, gi.shape)) * st
ix, iz = (px / M).astype(int) % N, (pz / M).astype(int) % N
keep = (forest[iz, ix] > r.uniform(.18, .75, gi.shape)) & (dd[iz, ix] < 620)
px, pz, ix, iz = (z[keep] for z in (px, pz, ix, iz)); size = r.uniform(11, 23, len(px)) * (.75 + .25 * smooth(620, 420, h[iz, ix]))
np.stack([px, h[iz, ix] - .4, pz, size + 100 * r.integers(0, 4, len(px))], 1).astype(np.float32).tofile(f'{out}/arbres.bin')

# hauteur du vol : au-dessus du sol et des cimes, bas sur l'eau, sans à-coups
top = h + np.where(forest > .2, 20, 0); top = np.maximum(top, np.where(sea > 0, 0, np.where(lac, LAC, -99)))
i0 = np.mod(P[:, :2] / M, N).astype(int)
wide = np.max([top[(i0[:, 1] + a) % N, (i0[:, 0] + b) % N] for a in range(-9, 10, 3) for b in range(-9, 10, 3)], 0)
y = gaussian_filter1d(maximum_filter1d(wide, 90, mode='wrap'), 45, mode='wrap') + 11
json.dump(dict(taille=SIZE, haut=HAUT, lac=LAC, vol=np.round(np.column_stack([P[:, 0], y, P[:, 1]])[::8], 2).tolist(), chalets=[(x, float(h[int(z / M), int(x / M)]), z, w, a) for x, z, w, a in CHALETS]), open(f'{out}/vol.json', 'w'))
print('arbres', len(px), 'relief', h.min(), h.max(), 'long', np.hypot(*np.diff(P[:, :2], axis=0).T).sum())
L = np.array([-.6, -.4, .55]); L /= np.linalg.norm(L); s = (n @ L).clip(0) * .9 + .25
c = np.where(forest[..., None] > .3, [.12, .22, .15], np.where(grass[..., None] > .5, [.35, .42, .2], [.45, .42, .4])); c = c * (1 - snow[..., None]) + snow[..., None]
c = np.where((lac | (sea > 0))[..., None], [.1, .25, .4], c * s[..., None]); im = img(c).convert('RGB')
for x, z in np.mod(P[::4, :2], SIZE) / M: im.putpixel((int(x) % N, int(z) % N), (255, 60, 60))
im.resize((1024, 1024)).save(f'{out}/../carte.png')
