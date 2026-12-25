# Relief des paysages Lumen : une vraie carte d'altitude (bruit en crêtes puis érosion par la pluie),
# éclairée par le soleil du moment et vue par une caméra. Utilisé par tools/scenes.py. Demande numpy et numba.
import numpy as np
from numba import njit, prange


def noise(n, f, rng, periodic=True):
    """Bruit de gradient tuilable, n x n, f cellules par côté."""
    a = rng.uniform(0, 2 * np.pi, (f, f))
    gx, gy = np.cos(a), np.sin(a)
    t = np.arange(n) / n * f
    i = t.astype(int); r = t - i
    s = r * r * r * (r * (r * 6 - 15) + 10)
    X, Y = np.meshgrid(r, r); SX, SY = np.meshgrid(s, s); IX, IY = np.meshgrid(i, i)
    def g(ox, oy):
        jx, jy = (IX + ox) % f, (IY + oy) % f
        return gx[jy, jx] * (X - ox) + gy[jy, jx] * (Y - oy)
    top = g(0, 0) * (1 - SX) + g(1, 0) * SX
    bot = g(0, 1) * (1 - SX) + g(1, 1) * SX
    return (top * (1 - SY) + bot * SY) * 1.5


def fbm(n, f, octaves, rng, gain=.5):
    out = np.zeros((n, n)); amp = 1.
    for _ in range(octaves):
        if f > n // 2: break
        out += amp * noise(n, f, rng); amp *= gain; f *= 2
    return out


def ridged(n, f, octaves, rng, gain=.5):
    """Crêtes vives, vallées douces."""
    out = np.zeros((n, n)); amp = 1.; w = np.ones((n, n)); tot = 0
    for _ in range(octaves):
        if f > n // 2: break
        s = (1 - np.abs(noise(n, f, rng)) * 1.35).clip(0, 1) ** 2 * w
        out += amp * s; tot += amp
        w = (s * 1.8).clip(0, 1); amp *= gain; f *= 2
    return out / tot


@njit(cache=True)
def _flow(h, order, k, talus, base):
    """Un pas d'érosion fluviale implicite : l'eau suit la plus forte pente, creuse là où elle s'accumule."""
    n = h.shape[0]; N = n * n
    f = h.ravel(); rec = np.arange(N); ln = np.ones(N); area = np.ones(N)
    for p in range(N):
        j = p // n; i = p % n; best = 0.
        for dj in (-1, 0, 1):
            for di in (-1, 0, 1):
                if di == 0 and dj == 0: continue
                q = ((j + dj) % n) * n + (i + di) % n
                l = 1.41421356 if di and dj else 1.
                s = (f[p] - f[q]) / l
                if s > best: best = s; rec[p] = q; ln[p] = l
    for a in range(N - 1, -1, -1):
        p = order[a]
        if rec[p] != p: area[rec[p]] += area[p]
    for a in range(N):
        p = order[a]; q = rec[p]
        if q == p or base.ravel()[p]: continue
        c = k * area[p] ** .45 / ln[p]
        z = (f[p] + c * f[q]) / (1 + c)
        f[p] = min(z, f[q] + talus * ln[p])
    return h


def carve(h, uplift, base, steps, k, talus, diff):
    """Montagnes creusées par les rivières : soulèvement, érosion, léger lissage des pentes."""
    for _ in range(steps):
        h = h + np.where(base, 0, uplift)
        h = _flow(h, np.argsort(h.ravel(), kind='stable'), k, talus, base)
        lap = np.roll(h, 1, 0) + np.roll(h, -1, 0) + np.roll(h, 1, 1) + np.roll(h, -1, 1) - 4 * h
        h = h + diff * lap * ~base
    return h


def grow(h, m):
    """Agrandit une carte tuilable, en courbes douces."""
    from scipy.ndimage import map_coordinates
    n = h.shape[0]; q = np.arange(m) * n / m
    return map_coordinates(h, np.meshgrid(q, q, indexing='ij'), order=3, mode='grid-wrap')


@njit(parallel=True, cache=True)
def shadow(h, sx, sy, slope, soft):
    """Ombre portée douce : 1 = au soleil. (sx, sy) = direction vers le soleil sur la carte."""
    n = h.shape[0]; out = np.ones((n, n), np.float32); r = n / 2048
    for j in prange(n):
        for i in range(n):
            z = h[j, i]; m = 1.
            for k in range(1, 260):
                x = i + sx * k * r; y = j + sy * k * r
                q = h[int(y) % n, int(x) % n]
                e = z + slope * k - q
                if e < 0: m = min(m, 0.) if -e > soft * k else min(m, 1 + e / (soft * k))
                if m <= 0: break
            out[j, i] = m
    return out


@njit(parallel=True, cache=True)
def view(h, col, W, H, cx, cz, camh, horizon, focal, z0, z1, persp, rise):
    """
    Vue « voxel » du relief, de l'avant vers l'arrière, colonne par colonne.
    persp=1 : vraie perspective ; persp=0 : largeur constante, l'image se raccorde sur elle-même.
    Les distances sont comptées pour une carte de 2048, quelle que soit sa finesse.
    rise : distance sur laquelle le sol monte depuis z0 (pas de falaise coupée net au premier plan).
    Rend couleur (carte col), distance et altitude par pixel ; distance 0 = vide.
    """
    n = h.shape[0]; r = n / 2048
    out = np.zeros((H, W, 3), np.float32); dist = np.zeros((H, W), np.float32); alt = np.zeros((H, W), np.float32)
    for X in prange(W):
        top = H; z = z0
        while z < z1 and top > 0:
            if persp: wx = cx + (X - W / 2) / focal * z
            else: wx = X / W * 2048
            wz = (cz + z) * r; wx *= r
            i = int(np.floor(wx)); j = int(np.floor(wz)); u = wx - i; w = wz - j
            i %= n; j %= n; i1 = (i + 1) % n; j1 = (j + 1) % n
            a = (1 - u) * (1 - w); b = u * (1 - w); c = (1 - u) * w; d = u * w
            e = h[j, i] * a + h[j, i1] * b + h[j1, i] * c + h[j1, i1] * d
            if z - z0 < rise: q0 = (z - z0) / rise; e *= q0 * q0 * (3 - 2 * q0)
            y = int(horizon + (camh - e) / z * focal)
            if y < 0: y = 0
            if y < top:
                for ch in range(3):
                    q = col[j, i, ch] * a + col[j, i1, ch] * b + col[j1, i, ch] * c + col[j1, i1, ch] * d
                    for yy in range(y, top): out[yy, X, ch] = q
                for yy in range(y, top): dist[yy, X] = z; alt[yy, X] = e
                top = y
            z += max(.10, z * .0008)
    return out, dist, alt


@njit(parallel=True, cache=True, fastmath=True)
def grain(x, y, z, px, long, short, seed):
    """
    Grain de la roche en trois dimensions, donc jamais étiré sur les parois : des octaves de plus en plus
    fines, jusqu'à la taille d'un pixel à cet endroit (px, en unités de la carte). Se raccorde tous les 2048 en x.
    long, short : plus grande et plus petite longueur d'onde (puissances de deux, en unités).
    Rend la valeur (environ -1 à 1) et la pente (x, hauteur, profondeur).
    """
    HH, WW = x.shape; out = np.zeros((HH, WW, 4), np.float32)
    n = int(round(np.log2(long / short))) + 1
    for Y in prange(HH):
        k = np.zeros(8)
        for X in range(WW):
            f = px[Y, X]
            if f <= 0: continue
            tot = 0.
            for o in range(n):
                wl = long / 2 ** o
                g = min(1., max(0., wl / f / 2. - 1.))           # trop fin pour ce pixel : s'efface
                if g <= 0: break
                a, b, c = x[Y, X] / wl, y[Y, X] / wl + o * 17.3, z[Y, X] / wl + o * 5.7
                i, j, l = np.floor(a), np.floor(b), np.floor(c); u, v, w = a - i, b - j, c - l
                per = int(round(2048 / wl)); i0 = int(i) % per; i1 = (i0 + 1) % per
                for q in range(8):
                    m = (i1 if q & 1 else i0) * 374761393 + (int(j) + (q >> 1 & 1)) * 668265263 + (int(l) + (q >> 2)) * 2147483647 + (seed + o) * 1274126177
                    m = ((m ^ (m >> 13)) * 1103515245) & 0xFFFFFFFF; m = ((m ^ (m >> 15)) * 2246822519) & 0xFFFFFFFF
                    k[q] = ((m ^ (m >> 16)) & 0xFFFFFF) / 8388608. - 1
                du, dv, dw = 30 * u * u * (u - 1) ** 2, 30 * v * v * (v - 1) ** 2, 30 * w * w * (w - 1) ** 2
                u, v, w = u ** 3 * (u * (u * 6 - 15) + 10), v ** 3 * (v * (v * 6 - 15) + 10), w ** 3 * (w * (w * 6 - 15) + 10)
                a00 = k[0] + (k[1] - k[0]) * u; a10 = k[2] + (k[3] - k[2]) * u; a01 = k[4] + (k[5] - k[4]) * u; a11 = k[6] + (k[7] - k[6]) * u
                b0 = a00 + (a10 - a00) * v; b1 = a01 + (a11 - a01) * v; val = b0 + (b1 - b0) * w
                e0 = (k[1] - k[0]) * (1 - v) + (k[3] - k[2]) * v; e1 = (k[5] - k[4]) * (1 - v) + (k[7] - k[6]) * v
                gx = (e0 + (e1 - e0) * w) * du; gy = ((a10 - a00) * (1 - w) + (a11 - a01) * w) * dv; gz = (b1 - b0) * dw
                s = -1. if val > 0 else 1.                       # arêtes vives plutôt que des bosses rondes
                amp = g * .72 ** o; tot += amp
                out[Y, X, 0] += amp * (1 - 2.6 * abs(val)); out[Y, X, 1] += g * s * gx; out[Y, X, 2] += g * s * gy; out[Y, X, 3] += g * s * gz
            if tot > 0: out[Y, X, 0] /= tot ** .6
    return out


@njit(cache=True)
def woods(idx, dist, gb, xs, ys, hs, seed):
    """
    Une forêt vue de loin, sapin par sapin, du plus lointain au plus proche. gb reçoit ce que la lumière
    demande ensuite : teinte, normale, ombre propre, neige, or. idx : pixel du sol où pousse l'arbre.
    """
    np.random.seed(seed); HH, WW = dist.shape
    for k in range(len(xs)):
        h = hs[k]; bx = xs[k]; by = ys[k]; base = by * WW + bx; d = dist[by, bx]
        fat = .15 + .07 * np.random.random(); tone = .65 + .7 * np.random.random(); warm = np.random.random(); lar = 1. if np.random.random() > .45 else .25
        ph = np.random.random() * 6.28; whorl = max(2.2, h * .13); gold = gb[by, bx, 9]
        for y in range(max(0, int(by - h)), by + 1):
            t = (y - by + h) / h
            q = ((by - y) / whorl + ph) % 1.                     # étages de branches : large en bas de chacun
            w = h * fat * t ** .9 * (1.25 - .75 * q) * (.8 + .4 * np.random.random()) + .45
            for x in range(int(np.floor(bx - w + .5)), int(np.floor(bx + w + .5)) + 1):
                if x < 0 or x >= WW: continue
                u = (x - bx) / (w + .3)
                g = gb[y, x]
                g[0], g[1], g[2] = (.094 + .03 * warm) * tone, (.150 + .02 * warm) * tone, .124 * tone
                g[3] = u * .85; g[4] = -.45; g[5] = .55 - .25 * q
                g[6] = (.55 + .55 * (1 - q)) * (.45 + .55 * min(1., (1 - t) * 1.6 + .2)) * (.75 + .5 * np.random.random())
                g[7] = 0.; g[8] = min(1., max(0., 1.15 - 1.5 * q + (np.random.random() - .5) * .5)) * .85
                g[9] = gold * lar * (.7 + .5 * np.random.random()); g[10] = 1.
                idx[y, x] = base; dist[y, x] = d
