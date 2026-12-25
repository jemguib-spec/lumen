"""
Paysages Lumen : 4 scènes (crêtes, lac, horizon, vallée) x 4 moments, rendues ici en calques puis
animées sur la TV par LivingScene.java. Rien n'est photographié : le relief est calculé (terrain.py).

    pip install numpy scipy numba pillow
    python3 tools/scenes.py [scène…]      # sans argument : tout, plus les nuages et la brume

Écrit assets/paysages/<scène>/ :
  <moment>_ciel.jpg, <moment>_0.webp (lointain) … <moment>_n.webp (proche), neige_<k>.webp (manteau
  d'hiver, à teinter), plan.txt (positions que LivingScene doit connaître : soleil, lune, eau, fenêtres…)
"""
import os, sys
os.environ.setdefault('NUMBA_NUM_THREADS', '4')
import numpy as np
from PIL import Image
from numba import njit
from scipy.ndimage import gaussian_filter, gaussian_filter1d
from terrain import noise, fbm, ridged, carve, grow, shadow, view

W, H = 1920, 1080
S = 2                                    # rendu en double, réduit ensuite : bords nets sans escalier
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'assets', 'paysages')
CACHE = os.environ.get('LUMEN_RELIEF', '/tmp/lumen-relief')
PERIODS = ['aube', 'jour', 'soir', 'nuit']


def rgb(*c): return np.array(c, np.float32) / 255


# ciel : couleurs de haut en bas (position, couleur) ; light = direction vers le soleil (droite, loin, haut)
P = {
    'aube': dict(sky=[(0, rgb(52, 66, 112)), (.22, rgb(104, 104, 148)), (.38, rgb(186, 146, 160)), (.52, rgb(246, 194, 164)), (1, rgb(250, 206, 178))],
                 sun=(.70, .47), glow=rgb(255, 206, 160), glowk=.55, light=(.72, .50, .24), sunc=rgb(255, 186, 140) * 1.55,
                 amb=rgb(108, 112, 158) * .62, haze=rgb(206, 170, 178), sky_haze=.5, dark=rgb(34, 30, 48)),
    'jour': dict(sky=[(0, rgb(34, 84, 146)), (.3, rgb(84, 138, 190)), (.52, rgb(170, 202, 222)), (1, rgb(196, 216, 228))],
                 sun=(.16, -.06), glow=rgb(255, 246, 226), glowk=.40, light=(-.70, .10, .60), sunc=rgb(255, 238, 208) * 1.35,
                 amb=rgb(110, 146, 190) * .62, haze=rgb(158, 190, 214), sky_haze=.4, dark=rgb(14, 26, 32)),
    'soir': dict(sky=[(0, rgb(28, 30, 70)), (.2, rgb(74, 52, 98)), (.36, rgb(158, 84, 102)), (.50, rgb(244, 146, 92)), (1, rgb(250, 170, 110))],
                 sun=(.36, .49), glow=rgb(255, 184, 104), glowk=.75, light=(-.62, .62, .20), sunc=rgb(255, 142, 78) * 1.6,
                 amb=rgb(86, 68, 120) * .56, haze=rgb(196, 112, 104), sky_haze=.6, dark=rgb(24, 14, 30)),
    'nuit': dict(sky=[(0, rgb(5, 9, 24)), (.3, rgb(14, 24, 52)), (.52, rgb(36, 56, 94)), (1, rgb(42, 62, 100))],
                 sun=(.72, .19), glow=rgb(150, 178, 230), glowk=.20, light=(.62, .16, .55), sunc=rgb(150, 180, 235) * .52,
                 amb=rgb(40, 58, 104) * .42, haze=rgb(34, 52, 90), sky_haze=.3, dark=rgb(3, 6, 14)),
}


def ramp(stops, t):
    x = [s[0] for s in stops]
    return np.dstack([np.interp(t, x, [s[1][c] for s in stops]) for c in range(3)]).astype(np.float32)


def smooth(a, b, x):
    t = ((x - a) / (b - a)).clip(0, 1); return t * t * (3 - 2 * t)


def sun_glow(p, w, h, wide):
    v, u = np.mgrid[0:h, 0:w].astype(np.float32); u /= w; v /= h
    d = np.hypot((u - p['sun'][0]) * 16 / 9, (v - p['sun'][1]) * 1.35)
    return np.exp(-(d / wide) ** 1.25)[..., None]


def make_sky(p, name):
    v = np.mgrid[0:H, 0:W][0] / H
    img = ramp(p['sky'], v)
    k = 0 if name == 'nuit' else p['glowk']            # la nuit, le halo suit la vraie lune (LivingScene)
    g = sun_glow(p, W, H, .42) * k + sun_glow(p, W, H, .10) * k * .75
    img = img + (p['glow'] - img) * g.clip(0, 1)
    return img


def save_jpg(img, path, seed, q=88):
    r = np.random.default_rng(seed)       # un grain très fin : pas de bandes dans les dégradés
    a = img * 255 + r.normal(0, 1.1, (len(img), W, 1))
    Image.fromarray(a.clip(0, 255).astype(np.uint8)).save(path, quality=q, progressive=True, optimize=True)


def down(a):
    h, w = a.shape[0] // S, a.shape[1] // S
    return a[:h * S, :w * S].reshape(h, S, w, S, -1).mean((1, 3))


def save_layer(col, a, path, q=82, end=H):
    """Calque avec transparence ; rend la première ligne utile (les lignes vides du haut sont coupées)."""
    c = down(col * a[..., None]); a = down(a[..., None])[..., 0]
    c = c / np.maximum(a, 1e-4)[..., None]
    top = int(np.argmax(a.max(1) > .004)); top -= top % 2
    px = np.dstack([c, a])[top:end]
    Image.fromarray((px.clip(0, 1) * 255 + .5).astype(np.uint8), 'RGBA').save(path, quality=q, method=6, alpha_quality=90)
    return top


def save_mask(a, top, path, end=H):
    a = down(a[..., None])[..., 0][top:end]
    im = Image.fromarray((a.clip(0, 1) * 255).astype(np.uint8)).resize((W // 2, len(a) // 2), 1)
    w = Image.new('L', im.size, 255)
    Image.merge('RGBA', (w, w, w, im)).save(path, quality=60, method=6, alpha_quality=88)


# ------------------------------------------------------------------ relief

def relief(seed, wide=2):
    """Une chaîne de montagnes de 2048 x 2048, tuilable, creusée par les rivières (mise en cache)."""
    os.makedirs(CACHE, exist_ok=True)
    f = f'{CACHE}/{seed}_{wide}.npy'
    if os.path.exists(f): return np.load(f)
    r = np.random.default_rng(seed)
    u = ridged(256, wide, 3, r, .5) + fbm(256, 3, 3, r) * .35
    u = (u - u.min()) / (u.max() - u.min())
    base = u < np.quantile(u, .10)
    up = np.where(base, 0, (u - .1).clip(0) ** 1.3)
    h = carve(u * .5 + r.random(u.shape) * .05, up * .6, base, 60, .10, 1.1, .03)
    h = carve(grow(h, 512) * 2 + fbm(512, 32, 4, r) * 1.2, grow(up, 512).clip(0) * .8, grow(base * 1., 512) > .5, 25, .10, 1.15, .03)
    h = grow(h, 2048).clip(0) * 4
    k = h / h.max()
    h += fbm(2048, 128, 4, r, .55) * 4 * np.sqrt(k) + ridged(2048, 64, 5, r) * 6 * k
    h = h.astype(np.float32)
    np.save(f, h)
    return h


class Ground:
    """Relief + ce qui ne dépend pas de l'heure : pentes, neige des sommets, forêt, creux."""
    def __init__(self, seed, zs, wide=2, shape=None):
        self.h = h = (relief(seed, wide) * zs * (1 if shape is None else shape)).astype(np.float32); self.max = m = h.max()
        gy, gx = np.gradient(h)
        n = np.dstack([-gx, -gy, np.ones_like(gx)]); self.n = n / np.linalg.norm(n, axis=2, keepdims=True)
        s = gaussian_filter(h, 2.5, mode='wrap'); gy, gx = np.gradient(s); slope = np.hypot(gx, gy) / zs
        t = fbm(2048, 32, 5, np.random.default_rng(9)); k = h / m
        self.snow = ((k - .54 + t * .06) * 8 - (slope - .75) * 2.6).clip(0, 1)
        raide = np.hypot(self.n[..., 0], self.n[..., 1])                    # la roche raide reste presque nue
        self.winter = (.28 + .72 * smooth(.90, .74, .5 * raide + .5 * gaussian_filter(raide, 1.2) + t * .03)) * (1 - self.snow * .7)
        forest = ((.44 - k + t * .07) * 8).clip(0, 1)[..., None]
        rock = rgb(92, 86, 88) * (1 + t[..., None] * .28)
        self.c = rock * (1 - forest) + rgb(28, 42, 36) * (1 + t[..., None] * .35) * forest
        self.c = self.c * (1 - self.snow[..., None]) + rgb(238, 242, 252) * self.snow[..., None]
        self.ao = (1 + (h - gaussian_filter(h, 24, mode='wrap')) / (m * .42)).clip(.3, 1.2)[..., None]

    def lit(self, p):
        L = np.array(p['light']); L = L / np.linalg.norm(L); q = np.hypot(L[0], L[1])
        sh = gaussian_filter(shadow(self.h, L[0] / q * 2.2, L[1] / q * 2.2, L[2] / q * 2.2, .14), .8, mode='wrap')
        d = (self.n @ L).clip(0) * sh
        return (self.c * (d[..., None] * p['sunc'] + p['amb'] * self.ao)).astype(np.float32)


# ------------------------------------------------------------------ sapins

@njit(cache=True)
def _firs(col, a, snow, xs, ys, hs, tone, light, seed):
    """Chaque sapin est dessiné branche par branche : elles retombent, s'allongent vers le bas, jamais pareilles."""
    np.random.seed(seed)
    HH, WW = a.shape
    for k in range(len(xs)):
        h = hs[k]; y1 = ys[k]; y0 = y1 - h
        lean = (np.random.random() - .5) * .05; fat = .13 + np.random.random() * .08
        for y in range(max(0, int(y0)), min(HH, int(y1) + 1)):          # tronc
            x = int(xs[k] + lean * (y - y1)); r = int(h * .006 * (y - y0) / h + .5)
            for xx in range(max(0, x - r), min(WW, x + r + 1)):
                a[y, xx] = 1.; snow[y, xx] = 0.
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
                    snow[y, x] = max(0., 1 - e * 1.5) * (.35 + .65 * u) * min(1., sh + .1)


def line(seed, f, octaves=5):
    r = np.random.default_rng(seed); x = np.arange(W * S) / (W * S); out = np.zeros(W * S); amp = 1.
    for _ in range(octaves):
        p = r.normal(0, 1, f + 1); out += amp * np.interp(x * f, np.arange(f + 1), p); f *= 2; amp *= .5
    return gaussian_filter1d(out, 3)


def bank(p, prof, clumps, tall, seed, haze, deep=.26):
    """Un premier plan : pente sombre couverte de sapins. prof et tall en fraction de la hauteur."""
    HH, WW = H * S, W * S
    col = np.zeros((HH, WW, 3), np.float32); a = np.zeros((HH, WW), np.float32); sn = np.zeros((HH, WW), np.float32)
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
    body = (p['dark'] * (1.25 - .75 * near) + p['haze'] * .16 * (1 - near)) * v
    _firs(col, a, sn, x, yb + hs * .05, hs, np.hstack([body, p['sunc'] * (.075 - .05 * near) * v]), float(np.sign(p['sun'][0] - .5)), seed)
    fade = 1 - .75 * smooth(.80, 1., y / HH)                       # le bas s'éteint : le texte s'y pose
    col *= fade[..., None]; sn *= fade ** 1.5 * (1 - .5 * smooth(.02, .2, d))
    col = col * (1 - haze) + p['haze'] * haze
    return col, a, sn


# ------------------------------------------------------------------ mise en scène

def air(p, img, dist, alt, reach, low, lowk, even=False):
    """Perspective aérienne : le lointain se fond dans la couleur du ciel, l'air stagne dans les vallées."""
    hh, ww = dist.shape
    f = 1 - np.exp(-(dist / reach) ** 1.5)
    g = lowk * np.exp(-(alt.clip(0) / low) ** 1.4) * smooth(.12, .7, dist / reach)
    f = (1 - (1 - f) * (1 - g))[..., None]
    if even: return img * (1 - f) + p['haze'] * f
    c = p['haze'] + (p['glow'] - p['haze']) * sun_glow(p, ww, hh, .34) * min(1, p['glowk'] * 1.1)
    return img * (1 - f) + c * f


def layers_of(g, p, cam, cuts):
    lit = g.lit(p); out = []
    for z0, z1 in cuts:
        col, dist, alt = view(g.h, lit, W * S, H * S, cam['x'], cam['z'], cam['y'] * g.max, cam['hor'] * H * S, cam['f'] * W * S, z0, z1, cam.get('persp', 1), cam.get('rise', 260.))
        out.append((air(p, col, dist, alt, cam['reach'], cam['low'] * g.max, cam['lowk'], not cam.get('persp', 1)), (dist > 0).astype(np.float32), dist, alt))
    return out


def winter_of(g, cam, cuts):
    w = np.repeat(g.winter[..., None], 3, 2).astype(np.float32); out = []
    for z0, z1 in cuts:
        col, dist, alt = view(g.h, w, W * S, H * S, cam['x'], cam['z'], cam['y'] * g.max, cam['hor'] * H * S, cam['f'] * W * S, z0, z1, cam.get('persp', 1), cam.get('rise', 260.))
        f = np.exp(-(dist / cam['reach']) ** 1.5)
        out.append(col[..., 0] * f * (dist > 0))
    return out


def write(name, period, sky, lay, plan):
    """lay : liste de (couleur, alpha, neige ou None), du lointain au proche."""
    d = f'{OUT}/{name}'; os.makedirs(d, exist_ok=True)
    # ce qu'un calque plus proche (ou l'eau) cache partout n'est pas gardé : autant de mémoire en moins sur la TV
    hid = np.zeros((H, W), np.float32); ends = []
    if 'eau' in plan: hid[int(np.ceil(plan['eau'] * H)):] = 1
    alphas = [down(a[..., None])[..., 0] for _, a, _ in lay]; front = int(plan.get('devant', 0))
    for k in range(len(lay) - 1, -1, -1):
        seen = alphas[k] * (1 if k >= len(lay) - front else 1 - hid)
        rows = np.nonzero(seen.max(1) > .01)[0]; ends.insert(0, min(H, int(rows[-1]) + 13) // 2 * 2)
        a = np.repeat(alphas[k].min(1)[:, None], W, 1) if plan.get('defile') else alphas[k]
        if k < len(lay) - front: hid = 1 - (1 - hid) * (1 - a)
    rows = np.nonzero((1 - hid).max(1) > .01)[0]
    save_jpg(sky[:min(H, int(rows[-1]) + 13)], f'{d}/{period}_ciel.jpg', len(period))
    tops = []
    for k, (c, a, s) in enumerate(lay):
        top = save_layer(c, a, f'{d}/{period}_{k}.webp', end=ends[k]); tops.append(top)
        if s is not None and period == 'jour': save_mask(s, top, f'{d}/neige_{k}.webp', ends[k])
    plan['tops'] = tops
    return plan


def write_plan(name, plan):
    lines = [f"{k}={' '.join(str(round(float(x), 4)) for x in (v if isinstance(v, (list, tuple)) else [v]))}" for k, v in plan.items()]
    for q in PERIODS: lines.append(f"astre_{q}={P[q]['sun'][0]} {P[q]['sun'][1]}")
    open(f'{OUT}/{name}/plan.txt', 'w').write('\n'.join(lines) + '\n')


def cabin(col, a, sn, p, x, y, w, plan, seed=0):
    """Un chalet : volume sombre, toit débordant. Ses fenêtres sont notées dans plan.txt, la TV les allume."""
    x, y, w = x * W * S, y * H * S, w * S; h = w * .40; ro = w * .30
    yy, xx = np.mgrid[int(y - h - ro - 4):int(y + 3), int(x - w):int(x + w)]
    wall = (abs(xx - x) < w / 2) & (yy > y - h) & (yy < y + 2)
    roof = (abs(xx - x) < (yy - (y - h - ro)) * (w * .60 / ro)) & (yy >= y - h - ro) & (yy < y - h + w * .07)
    sl = np.s_[yy[0, 0]:yy[-1, 0] + 1, xx[0, 0]:xx[0, -1] + 1]
    c, al, s_ = col[sl], a[sl], sn[sl]
    here = c.mean((0, 1))                  # le chalet prend l'air de l'endroit où il est posé
    m = .82 if w < 15 * S else .62         # au loin, il se fond dans la brume
    c[wall] = here * m + p['dark'] * (1 - m) * .6; al[wall] = 1; s_[wall] = 0
    c[roof] = here * (m - .10) + p['dark'] * (1 - m) * .6; al[roof] = 1; s_[roof] = .95
    if plan is not None:
        for dx in (-.24, .10) if seed % 2 == 0 else (-.05,):
            plan.setdefault('fenetres', []).extend([(x + dx * w) / W / S, (y - h * .62) / H / S, w * .15 / W / S, h * .34 / H / S])


def cretes(periods):
    g = Ground(2, 1.5); plan = {}
    cam = dict(x=1040., z=-250., y=.70, hor=.37, f=.80, reach=1500., low=.24, lowk=.85)
    cuts = [(1050, 3000), (430, 1050)]
    win = winter_of(g, cam, cuts)
    u = np.arange(W * S) / (W * S)
    prof = .73 + .08 * np.exp(-((u - .56) / .2) ** 2) - .07 * smooth(.25, .0, u) - .05 * smooth(.78, 1, u) + line(5, 5) * .010
    clump = (.25 + .9 * smooth(.42, .05, u) + .9 * smooth(.70, .98, u) + line(6, 9) * .35).clip(0.03, 1), 1.
    for q in periods:
        p = P[q]; plan = {}; L = layers_of(g, p, cam, cuts); w1 = win[1].copy()
        for k, (x, y, w) in enumerate([(.6215, .6865, 9), (.6300, .6835, 8), (.6365, .6895, 10), (.6455, .6860, 8), (.6130, .6920, 10), (.6275, .6960, 11)]):
            cabin(L[1][0], L[1][1], w1, p, x, y, w, plan, k)
        plan['sapin'] = [.6335, .6975, .024]
        n = bank(p, prof, clump, .17, 21, 0.)
        write('cretes', q, make_sky(p, q), [(L[0][0], L[0][1], win[0]), (L[1][0], L[1][1], w1), n], plan)
    write_plan('cretes', plan)


def lac(periods):
    g = Ground(4, 1.5); plan = {}
    wy = .60
    cam = dict(x=700., z=-420., y=.05, hor=wy - .012, f=.86, reach=1900., low=.13, lowk=.9, rise=420.)
    cuts = [(620, 3200)]
    win = winter_of(g, cam, cuts); u = np.arange(W * S) / (W * S)
    shore = wy - .012 - .035 * smooth(.45, 0, u) - .022 * smooth(.62, 1, u) + line(8, 7) * .004
    left = 1.02 - .20 * smooth(.30, 0, u) - .0 * u + line(9, 6) * .008
    left = np.where(u > .34, 1.2, left)
    for q in periods:
        p = P[q]; plan = {'eau': wy}; L = layers_of(g, p, cam, cuts)
        c, a, s_ = bank(p, shore, ((.62 + line(10, 11) * .75).clip(.08, 1), 5.), .070, 31, .10, .05)
        cut = np.arange(H * S) >= wy * H * S
        for k, (x, y, w) in enumerate([(.660, wy - .003, 26), (.690, wy - .004, 21), (.637, wy - .002, 19)]): cabin(c, a, s_, p, x, y, w, plan, k)
        plan['sapin'] = [.6755, wy - .003, .050]
        a[cut] = 0; s_[cut] = 0; L[0][1][cut] = 0
        n = bank(p, left, (np.where(u < .33, .9 * smooth(.33, .1, u), 0), .55), .30, 41, 0.)
        n[1][:, u > .335] *= (n[1][:, u > .335] > 0) * (np.arange(H * S)[:, None] < 1.0 * H * S)
        plan['devant'] = 1                 # ce nombre de calques passe devant l'eau
        write('lac', q, make_sky(p, q), [(L[0][0], L[0][1], win[0]), (c, a, s_), n], plan)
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
    sl = gaussian_filter(sl, (1, 2))
    up = (.50 - .50 * (t * .55 + sl * .16 + .05)).clip(0, .52)          # hauteur de ciel reflétée
    c = ramp(p['sky'], up); fres = (.62 - .42 * t + sl * .10).clip(.08, .8)[..., None]
    out = c * fres * .88 + p['dark'] * .55 * (1 - fres)
    dx = (x / ww - p['sun'][0]); wid = .035 + .16 * t
    gl = np.exp(-(dx / wid) ** 2) * smooth(.16, .75, sl + .28) * p['glowk'] * (1.25 - .75 * t)
    if name == 'jour': gl *= .35
    out = out + p['glow'] * gl[..., None] * .9
    out *= (1 - .62 * smooth(.35, 1, t))[..., None]
    k = smooth(.05, 0, t)[..., None]; out = out * (1 - k * .5) + p['haze'] * k * .5
    return out


def horizon(periods):
    yy, xx = np.mgrid[0:2048, 0:2048].astype(np.float32); wy = .56
    b = lambda x, z, rx, rz: np.exp(-(((xx - x) / rx) ** 2 + ((yy - z) / rz) ** 2) ** 1.4)
    g = Ground(3, .85, shape=np.maximum.reduce([b(1640, 900, 330, 200), .55 * b(1240, 1010, 60, 50), .8 * b(330, 1750, 260, 120), .6 * b(760, 1900, 160, 90)]))
    g.h -= g.max * .055; g.snow *= 0
    cam = dict(x=1024., z=0., y=.10, hor=wy, f=.80, reach=2300., low=.05, lowk=.35, rise=1.)
    cuts = [(1300, 2040), (560, 1300)]
    win = winter_of(g, cam, cuts); u = np.arange(W * S) / (W * S)
    for q in periods:
        p = P[q]; plan = {'eau': wy, 'mer': 1, 'devant': 0}; L = layers_of(g, p, cam, cuts); lay = []
        for k, (c, a, d, al) in enumerate(L):
            a = a * (al > 0); a[int((wy + .035) * H * S):] = 0; w = win[k] * a
            if k == 1:                     # le phare, au bout du cap
                X, R = .672, 3.2 * S; col = a[:, int(X * W * S)]; Y = int(np.argmax(col > .5)); h = int(.040 * H * S)
                for yv in range(Y - h, Y + 6):
                    r_ = R * (.62 + .38 * (yv - Y + h) / h); a[yv, int(X * W * S - r_):int(X * W * S + r_)] = 1
                    c[yv, int(X * W * S - r_):int(X * W * S + r_)] = p['dark'] * 1.2 + p['haze'] * .35; w[yv, int(X * W * S - r_):int(X * W * S + r_)] = 0
                a[Y - h - 5 * S:Y - h, int(X * W * S - 2 * S):int(X * W * S + 2 * S)] = 1; c[Y - h - 5 * S:Y - h, int(X * W * S - 2 * S):int(X * W * S + 2 * S)] = p['dark']
                plan['phare'] = [X, (Y - h - 2.5 * S) / H / S]
            lay.append((c, a, w))
        write('horizon', q, make_sky(p, q), lay, plan)
        s = down(sea(p, q, wy)); Image.fromarray((s.clip(0, 1) * 255).astype(np.uint8)).save(f'{OUT}/horizon/{q}_eau.webp', quality=80, method=6)
    write_plan('horizon', plan)


def vallee(periods):
    """Mer de nuages : quatre chaînes qui se raccordent sur elles-mêmes et défilent sans fin."""
    plan = {}; cfg = [(3, 1.25, .40, 1500, 2700, .55), (2, 1.3, .36, 900, 1500, .52), (4, .80, .36, 620, 1060, .60)]
    for q in periods:
        p = P[q]; lay = []; plan = {'defile': 1}
        for seed, zs, y, z0, z1, low in cfg:
            g = Ground(seed, zs)
            if zs < 1:                     # la chaîne proche est plus basse : forêt et roche, peu de neige
                g.c = g.c * (1 - g.snow[..., None] * .7) + rgb(66, 66, 72) * g.snow[..., None] * .7
            cam = dict(x=0., z=300., y=y * 1.35, hor=.42 + (z1 < 2000) * .04 + (z1 < 1200) * .05, f=.70, reach=2600., low=low * .62, lowk=1., persp=0, rise=200.)
            (c, a, d, al), = layers_of(g, p, cam, [(z0, z1)]); w, = winter_of(g, cam, [(z0, z1)])
            k = np.exp(-(al.clip(0) / (g.max * low * .55)) ** 2.); a = a * (1 - k * .97); w = w * (1 - k)   # le pied se perd dans la brume
            m = p['haze'] * .9; lay.append((c, a, w))
        prof = .775 + .035 * np.cos(np.arange(W * S) / (W * S) * 2 * np.pi)
        lay.append(bank(p, prof, (np.full(W * S, .8), .8), .14, 51, 0.))
        sky = make_sky(p, q) * (1 - .55 * smooth(.56, .85, np.mgrid[0:H, 0:W][0] / H))[..., None]
        write('vallee', q, sky, lay, plan)
    write_plan('vallee', plan)


# ------------------------------------------------------------------ nuages et brume (communs à toutes les scènes)

def sheet(seed, w, h, fx, sq):
    f = fbm(1024, fx, 7, np.random.default_rng(seed), .55)
    y = (np.arange(h) * sq * 1024 / w).astype(int) % 1024; x = (np.arange(w) * 1024 / w).astype(int)
    return f[y][:, x]


def ciel(_):
    def put(l, a, name, q=70):
        px = np.dstack([l, l, l, a]).clip(0, 1); Image.fromarray((px * 255).astype(np.uint8), 'RGBA').save(f'{OUT}/{name}.webp', quality=q, method=6, alpha_quality=80)
    w, h = 1536, 420; v = np.linspace(0, 1, h)[:, None]
    f = sheet(61, w, h, 3, 2.7) + .35 * sheet(62, w, h, 9, 3.2)
    d = smooth(.10, .85, f); up = np.roll(gaussian_filter(d, 5, mode='wrap'), 14, 0)
    edge = smooth(0, .3, v) * smooth(1, .65, v)
    put((.80 + .5 * (d - up)).clip(.55, 1), d ** 1.2 * edge * .9, 'nuages')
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
