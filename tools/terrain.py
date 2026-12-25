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
