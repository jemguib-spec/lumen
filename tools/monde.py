"""
Le monde de Lumen : un seul décor en relief (montagnes, forêts, lac, fjord, chalets), que la TV survole en
direct derrière les oiseaux. Il se raccorde sur lui-même des quatre côtés : le vol n'a ni début ni fin.

    python3 tools/monde.py [dossier] [--carte]   (assets/monde par défaut, environ une minute)

Écrit : relief.webp (altitude, 16 bits sur deux couleurs), pente_x, pente_z et creux.webp (gris), sol.webp (forêt, neige,
herbe), grain.webp (détails de la roche), tapis.webp (cimes, herbe, sous-bois), sapins.webp, arbres.bin, vol.bin et plan.txt.
Lu par World.java ; film et essais sans TV : tools/film.sh.
"""
import json, os, sys
import numpy as np
from PIL import Image, ImageDraw
from scipy.ndimage import gaussian_filter, maximum_filter1d, gaussian_filter1d
from scipy.spatial import cKDTree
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

# le fjord : une bande de mer d'est en ouest
bord = 640 + fbm(N, 4, 5, r) * 260
sea = bord - np.abs(yy - 5120)                                        # > 0 dans l'eau
cap = np.exp(-(((xx - 2330) / 210) ** 2 + ((yy - 4560) / 330) ** 2)) * 620      # un cap s'y avance
sea = sea - cap
h = np.where(sea > 0, -4 - 40 * smooth(0, 160, sea), np.minimum(h, 2 + (-sea) * .55 + (h - 2) * smooth(60, 520, -sea)))
h = np.where((sea <= 0) & (h < 2.2), 2.2 + .02 * (-sea).clip(0, 60), h)

# des îlots sur la route du fjord
for ix, iz, ir, ih in [(1330, 5250, 70, 16), (1465, 5300, 34, 7), (1180, 4985, 24, 5), (3560, 5230, 130, 34), (3380, 5330, 40, 8), (2790, 5075, 22, 5), (5250, 5060, 120, 26), (5450, 5200, 50, 9), (300, 5330, 60, 12)]:
    e = np.hypot(xx - ix, yy - iz) / ir * (1 + .5 * fbm(N, 40, 4, r)); h = np.maximum(h, np.where(e < 1.6, -5 + (ih + 5) * (1 - (e / 1.35).clip(0, 1) ** 2) ** .8 + rel * .05 * (e < 1), -99))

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

# sapins : quatre arbres construits en volume, verticille par verticille, rameau par rameau. rouge = éclat, bleu = neige posée, alpha
W0, H0 = 256, 512; atlas = np.zeros((H0, W0 * 4, 4), np.float32)


def sapin(seed, fat, gaps, droop):
    k = 4; r = np.random.default_rng(seed); w, hh = W0 * k, H0 * k; im = Image.new('RGBA', (w, hh), (0, 0, 0, 0)); dr = ImageDraw.Draw(im); foot = hh - 6 * k; tall = foot - 14 * k
    dr.polygon([(w / 2 - 9, foot), (w / 2 + 9, foot), (w / 2 + 1, foot - tall), (w / 2 - 1, foot - tall)], fill=(52, 128, 0, 255))
    twigs = []; t = .015
    while t < .93:                                                      # t : distance à la cime
        for q in range(r.integers(6, 10)):
            if r.random() < gaps: continue
            an = r.uniform(0, 2 * np.pi); ln = tall * fat * (t ** .82) * r.uniform(.62, 1.08) + 3 * k; n1 = int(6 + ln / (3.2 * k))
            ox, oz = np.cos(an), np.sin(an); y0 = t + r.uniform(-.008, .008); shade = r.uniform(.72, 1.1)
            for u in np.linspace(.12, 1, n1):
                x = ox * u * ln; z = oz * u * ln; y = y0 * tall + ln * (droop * u + .22 * u * u - .26 * u ** 4) - 4 * k * (1 - t) * u
                for e in (-1, 1):                                       # les rameaux, de part et d'autre de la branche
                    m = ln * .30 * (1.15 - u) * r.uniform(.5, 1.2) + 2.2 * k; b = an + e * r.uniform(.5, 1.0)
                    twigs.append((z + np.sin(b) * m * .5, x, y, x + np.cos(b) * m, y + m * r.uniform(.12, .45), (.30 + .70 * u) * shade * (.62 + .38 * (z / ln + 1) / 2 * 1.25), r.uniform(.5, 1)))
        t += r.uniform(.020, .034) * (.75 + .6 * t)
    twigs.sort(key=lambda v: v[0])
    for z, x0, y0, x1, y1, g, sn in twigs:
        c = int(np.clip(g * 215, 0, 255)); dr.line([(w / 2 + x0, foot - tall + y0), (w / 2 + x1, foot - tall + y1)], fill=(c, 128, 0, 255), width=int(1.35 * k))
        dr.line([(w / 2 + x0, foot - tall + y0 - 1.1 * k), (w / 2 + x1, foot - tall + y1 - 1.1 * k)], fill=(min(255, c + 22), 128, int(255 * sn), 255), width=int(.8 * k))
    q = np.asarray(im, np.float32).reshape(H0, k, W0, k, 4) / 255; al = q[..., 3:].mean((1, 3)); return np.dstack([(q[..., :3] * q[..., 3:]).mean((1, 3)) / np.maximum(al, 1e-3), al])


for i, v in enumerate([(3, .235, .05, .30), (8, .20, .16, .42), (21, .255, .10, .22), (34, .17, .24, .50)]): atlas[:, i * W0:(i + 1) * W0] = sapin(*v)
for _ in range(24):                                 # la couleur déborde sous le contour : pas de liseré sombre
    hole = atlas[..., 3] < .02; near4 = np.stack([np.roll(atlas, (a, b), (0, 1)) for a, b in ((0, 1), (0, -1), (1, 0), (-1, 0))]); w4 = (near4[..., 3:] + near4[..., :1] > .02).astype(np.float32)
    atlas[hole, :3] = ((near4[..., :3] * w4).sum(0) / np.maximum(w4.sum(0), 1))[hole]
Image.fromarray((atlas.clip(0, 1) * 255).astype(np.uint8), 'RGBA').save(f'{out}/sapins.webp', quality=88, alpha_quality=85, method=6, exact=True)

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
rec = np.zeros(nb, np.dtype([('p', '<u2', 3), ('s', 'u1'), ('v', 'u1')]))        # x, altitude, z ; taille ; silhouette, sens, teinte
rec['p'] = np.stack([px * 8, (h[iz, ix] - .4 + 100) * 32, pz * 8], 1); rec['s'] = size * 10
rec['v'] = r.integers(0, 4, nb) + 4 * r.integers(0, 2, nb) + 8 * r.integers(0, 16, nb)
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
