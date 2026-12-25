// Shaders du vol (OpenGL ES 2.0, GLSL ES 1.00). Chaque section « //== nom » est un fichier à part ; « commun » précède
// tous les fragments. Lus par World.java, et par tools/film pour filmer sans TV.

//== commun
precision highp float;
uniform vec3 cam, sun, sunCol, lum, lumCol, zen, horS, horA, amb;
uniform vec4 moon;                 // direction, éclat
uniform float fogD, time, couv, nuages, hiver, automne, lit, eclair;
uniform vec4 lamp[4];
uniform sampler2D tapis;
vec3 skyBase(vec3 d) {
  float s = pow(.5 + .5 * dot(normalize(d.xz + 1e-5), normalize(sun.xz)), 3.);
  vec3 h = mix(horA, horS, s);
  vec3 c = mix(h, zen, 1. - exp(-max(d.y, 0.) * 4.2));
  float g = max(dot(d, sun), 0.);
  c += horS * (pow(g, 6.) * .22 + pow(g, 40.) * .5) * smoothstep(-.14, .03, sun.y) * (1. - couv);
  float m = max(dot(d, moon.xyz), 0.);
  return c + vec3(.10, .13, .20) * moon.w * (pow(m, 12.) * .25 + pow(m, 160.) * .7);
}
vec3 haze(vec3 col, vec3 p) {
  vec3 v = p - cam; float l = length(v); vec3 d = v / l;
  float low = exp(-max(p.y - cam.y + 30., 0.) * .004);
  float f = 1. - exp(-pow(l * fogD, 1.25) * (.55 + .6 * low));
  f = max(f, smoothstep(3300., 4300., l));
  vec3 h = skyBase(vec3(d.x, max(d.y, .015), d.z));
  return mix(col, h * mix(vec3(.80, .9, 1.06), vec3(1.), smoothstep(.2, .95, f)), f);
}
vec3 lampes(vec3 p, vec3 n) {
  vec3 s = vec3(0.);
  for (int i = 0; i < 4; i++) { vec3 q = lamp[i].xyz - p; float d = dot(q, q) + .01; s += lamp[i].w * max(dot(n, q) / sqrt(d) * .7 + .3, 0.) / (1. + d * .06); }
  return s * lit * vec3(1., .47, .15);
}
vec3 film(vec3 c) {
  c = max(mix(vec3(dot(c, vec3(.25, .6, .15))), c, 1.06), 0.) * 1.10;
  c = (c * (2.51 * c + .09)) / (c * (2.43 * c + .59) + .14);
  return pow(clamp(c, 0., 1.), vec3(1. / 2.2));
}
// l'ombre portée des choses proches : neuf points de la carte vue du soleil, au bord doux
uniform sampler2D carte; uniform mat4 versOmbre; uniform float force;
float lu(vec2 u, float z) { return step(z, dot(texture2D(carte, u).rgb, vec3(1., 1. / 255., 1. / 65025.))); }
float portee3(vec3 p, float biais) {
  if (force <= 0.) return 1.;
  vec3 s = (versOmbre * vec4(p, 1.)).xyz; vec2 b = abs(s.xy - .5);
  float bord = smoothstep(.5, .42, max(b.x, b.y)); if (bord <= 0.) return 1.;
  s.z -= biais / 840.;
  vec2 t = s.xy * TAILLE, f = fract(t), i = (floor(t) - .5) / TAILLE; float e = 1. / TAILLE;
  vec3 w = vec3(1. - f.x, 1., f.x);
  float a = dot(w, vec3(lu(i, s.z), lu(i + vec2(e, 0.), s.z), lu(i + vec2(2. * e, 0.), s.z))) * (1. - f.y)
          + dot(w, vec3(lu(i + vec2(0., e), s.z), lu(i + vec2(e, e), s.z), lu(i + vec2(2. * e, e), s.z)))
          + dot(w, vec3(lu(i + vec2(0., 2. * e), s.z), lu(i + vec2(e, 2. * e), s.z), lu(i + vec2(2. * e, 2. * e), s.z))) * f.y;
  return 1. - (1. - a * .25) * bord * force;
}
// l'image finale est plus fine que chaque passe : les textures gardent les détails d'un cran de plus
vec4 net(sampler2D t, vec2 u) { return texture2D(t, u, -.7); }
float ombre(sampler2D hor, vec2 u, float bas) { return smoothstep(-.03, .05, lum.y - texture2D(hor, u).r * 2. - bas); }

//== terrain.vert
precision highp float;
attribute vec3 pos;                // colonne, altitude (16 bits), ligne
uniform mat4 vp; uniform vec2 off; uniform float maille;
varying vec3 P;
void main() { P = vec3(pos.x * maille + off.x, pos.y * (1100. / 65535.) - 100., pos.z * maille + off.y); gl_Position = vp * vec4(P, 1.); }

//== terrain.frag
varying vec3 P;
uniform sampler2D pente, sol, grain, hor; uniform vec4 socle[3], socle2[3];
uniform float clip, eauY, portee;
void main() {
  if (P.y < clip) discard;
  vec2 u = P.xz / 6144.;
  vec4 a = net(pente, u); vec3 s = net(sol, u).rgb;
  float L = length(P - cam);
  vec3 n; n.xz = a.rg * 2. - 1.; n.y = sqrt(max(1. - dot(n.xz, n.xz), .02));
  vec3 w = pow(abs(n), vec3(4.)); w /= w.x + w.y + w.z;
  vec3 gx = net(grain, P.zy / 46.).rgb, gz = net(grain, P.xy / 46.).rgb, gy = net(grain, P.xz / 46.).rgb;
  vec3 far = net(grain, (P.xz + P.y * vec2(.5, .8)) / 260.).rgb;
  vec3 g = gx * w.x + gz * w.z + gy * w.y;
  vec3 t1 = net(tapis, P.xz / 38.).rgb, t3 = net(tapis, P.xz / 420.).rgb;
  float near = 0.; vec3 g2 = vec3(.5), t2 = vec3(.5), gx2 = vec3(.5), gz2 = vec3(.5);
#ifdef PRES
  near = 1. - smoothstep(40., 420., L);
  gx2 = net(grain, P.zy / 9.1).rgb; gz2 = net(grain, P.xy / 9.1).rgb; t2 = net(tapis, P.xz / 7.3).rgb;
  g2 = gx2 * w.x + gz2 * w.z + gy * w.y;
#endif
  float recul = smoothstep(500., 1500., L); vec3 loin3 = net(grain, (P.xz * .7 + P.y * vec2(.3, 1.1)) / 1150.).rgb;
  float rockB = (g.b - .5) * 1.5 * (1. - .75 * recul) + (g2.b - .5) * near * 1.2 + (far.b - .5) * 1.1 + (loin3.b - .5) * 1.0;
  // des bancs de roche plus clairs et plus sombres suivent l'altitude
  float banc = sin(P.y * .11 + (t3.g - .5) * 26. + (far.b - .5) * 7.) * .5 + .5;
  vec3 rock = mix(vec3(.082, .082, .080), vec3(.262, .252, .232), clamp(.5 + rockB, 0., 1.)) * mix(vec3(1.07, .98, .86), vec3(.92, .99, 1.04), t3.g) * (.84 + .28 * banc);
  // fissures sombres, arêtes claires : la pierre garde du relief de près comme de loin
  rock *= 1. - .50 * (1. - .7 * recul) * smoothstep(.46, .26, g.b) - .38 * near * smoothstep(.45, .25, g2.b) - .16 * smoothstep(.45, .25, far.b);
  rock = mix(rock, vec3(.070, .082, .034) * (.5 + g.b), .60 * smoothstep(.50, .80, n.y + (far.b - .5) * .5) * smoothstep(760., 420., P.y));       // lichens et herbe rase sur les vires
  vec3 grass = mix(vec3(.036, .062, .018), vec3(.118, .132, .044), clamp((t1.g - .3) * 1.3 + (t2.g - .5) * .9 * near, 0., 1.)) * (.65 + .7 * t3.b);
#ifdef PRES
  float tout = 1. - smoothstep(12., 95., L); vec3 t4 = net(tapis, P.xz / 1.7).rgb, t5 = net(tapis, P.zx / .61).rgb;
  grass *= 1. + tout * ((t4.g - .5) * 1.7 + (t5.g - .5) * 1.3);
#endif
  grass = mix(grass, grass * vec3(1.45, 1.0, .62), clamp(automne * .75 + (t3.g - .5) * .8, 0., 1.));
  float larch = automne * smoothstep(.52, .60, t1.b * .5 + t3.b * .5);
  vec3 wood = mix(mix(vec3(.006, .014, .010), vec3(.030, .054, .029), t1.r * (.6 + .8 * t3.g)), mix(vec3(.030, .020, .008), vec3(.125, .072, .020), t1.r), larch) * (1. + (t2.b - .5) * near);
  float fw = smoothstep(.35, .65, s.r + (t1.g - .5) * .5), gw = smoothstep(.35, .65, s.b + (t1.g - .5) * .5 - (g.b - .5) * .4);
  float sn = smoothstep(.38, .62, s.g + hiver * (1.05 * smoothstep(.45, .80, n.y + (g.b - .5) * .35) - .1) - ((g.b - .5) * .5 + (g2.b - .5) * .35 * near) * smoothstep(.05, .35, s.g + hiver));
  vec3 col = mix(rock, grass, gw);
  float rough = (1. - gw) * (1. - sn * .8);
  vec3 nn = n + (vec3(0., gx.g - .5, gx.r - .5) * w.x + vec3(gz.r - .5, gz.g - .5, 0.) * w.z) * rough * 2.1 + vec3(gy.r - .5, 0., gy.g - .5) * w.y * .7 + vec3(far.r - .5, 0., far.g - .5) * rough * 1.2;
  nn += (vec3(0., gx2.g - .5, gx2.r - .5) * w.x + vec3(gz2.r - .5, gz2.g - .5, 0.) * w.z) * rough * near * 1.5;
  float loin = smoothstep(portee * .55, portee * .93, L);
  col = mix(col, mix(mix(col, mix(vec3(.060, .050, .030), vec3(.040, .062, .020), smoothstep(.42, .60, t2.b * .5 + t1.b * .5)) * (.35 + 1.3 * t2.g), .85), wood, loin), fw);
  nn += fw * loin * vec3(t1.r - .5, 0., t1.g - .5) * .8;
  float wet = smoothstep(1.7, .5, abs(P.y - eauY)) * (1. - fw);
  col = mix(col, vec3(.105, .095, .082) * (.6 + .8 * g.b), wet * .85);
  col = mix(col, vec3(.80, .84, .90), sn * (1. - fw * mix(.75, .58, hiver)) * (1. - wet));
  nn = normalize(nn);
  float sh = ombre(hor, u, 0.), d = max(dot(nn, lum), 0.), pied = 1.;
#ifdef PRES
  if (L < 260.) sh *= portee3(P + n * .45, .25);
  for (int i = 0; i < 3; i++) { vec2 e = P.xz - socle[i].xy; e = vec2(e.x * socle[i].z + e.y * socle[i].w, e.y * socle[i].z - e.x * socle[i].w); vec2 o = max(abs(e) - socle2[i].xy, 0.); pied *= 1. - .40 * exp(-length(o) / 1.2) * step(.1, socle2[i].x); }
#endif
  d = mix(d, d * .5 + .08, fw * loin);
  vec3 c = col * (lumCol * d * sh + (amb * (.55 + .45 * nn.y) * (1. + .8 * near) * a.b * (1. + eclair) + horS * .10 * max(dot(nn, normalize(vec3(sun.x, .15, sun.z))), 0.) * a.b) * pied + lampes(P, nn) * mix(.6, 1., pied));
  gl_FragColor = vec4(film(haze(c, P)), 1.);
}

//== vent
precision highp float;
// le même souffle pour l'arbre de près et pour son image de loin : une rafale qui traverse la forêt, puis un frisson
uniform float time, vent;
vec2 souffle(vec2 pied, float y) {
  float rafale = .5 + .5 * sin(time * .55 - dot(pied, vec2(.031, .019))) * sin(time * .23 + pied.y * .011), a = .003 + .030 * vent;
  return vec2(.93, .37) * y * y * a * (1.5 * rafale + .45 * sin(time * 1.7 + dot(pied, vec2(.31, .23))));
}

//== feuille
uniform sampler2D hor, sol; uniform float clip, pres; uniform vec4 pied, genre;
// ample : distance au tronc, pour que l'arbre ne porte pas son ombre plate sur lui-même.
// t : éclat, écorce, neige ; q : place en travers, hauteur, teinte ; sorte : 0 à 3 épicéas, 4 et 5 bouleaux, 6 et 7 érables
vec3 arbre(vec3 t, vec3 q, float sorte, vec3 P, vec3 n, float ample) {
  vec2 u = P.xz / 6144.; float v = texture2D(tapis, P.xz / 420.).g, bois = smoothstep(.62, .80, t.g), ton = clamp(t.g * 1.5, 0., 1.), feuillu = step(3.5, sorte), bouleau = feuillu * step(sorte, 5.5);
  vec3 col = mix(vec3(.007, .014, .008), vec3(.050, .070, .032), clamp(t.r * t.r * 1.9, 0., 1.)) * (.65 + .6 * v) * (.75 + .5 * q.z) * mix(vec3(1.16, 1., .74), vec3(.92, 1., 1.02), fract(q.z * 7.3));
  float gold = automne * step(.86 - .42 * smoothstep(.5, .62, texture2D(tapis, P.xz / 700. + .2).b), fract(q.z * 5.1));
  col = mix(col, mix(vec3(.045, .025, .008), vec3(.190, .108, .028), t.r) * (.8 + .4 * q.z), gold);
  vec3 vert = mix(vec3(.010, .021, .005), mix(vec3(.060, .086, .024), vec3(.094, .104, .034), ton), t.r * t.r * 1.15) * (.72 + .5 * q.z), roux = mix(mix(vec3(.40, .235, .030), vec3(.36, .28, .06), ton), mix(vec3(.40, .115, .020), vec3(.42, .22, .035), ton * .7 + q.z * .3), 1. - bouleau) * (.07 + .72 * t.r * t.r);
  col = mix(col, mix(vert, roux, clamp(automne * (.55 + .9 * fract(q.z * 3.7 + ton * .4)), 0., 1.)), feuillu);
  vec3 ecorce = mix(mix(vec3(.015, .012, .009), vec3(.048, .040, .033), feuillu), vec3(.26, .245, .22), bouleau * smoothstep(.70, .30, q.y)) * (.35 + 1.3 * t.r);
  col = mix(col, ecorce, bois);
  col *= mix(mix(.40, 1.12, q.y), mix(.50, 1.12, q.y), feuillu);
  float sn = texture2D(sol, u).g;
  col = mix(col, vec3(.72, .77, .84), clamp(smoothstep(.22, .85, t.b) * smoothstep(.2, .7, sn + hiver) * .72 + hiver * t.r * .05 * (1. - bois), 0., 1.));
  float sh = ombre(hor, u, (1. - q.y) * .05); if (distance(P, cam) < 260.) sh *= mix(1., portee3(P + lum * (1.4 + ample), .5), .85);
  float thru = pow(max(dot(normalize(P - cam), lum), 0.), 4.) * (1. - bois) * (.4 + .8 * feuillu);
  vec3 c = col * (lumCol * sh * (max(dot(n, lum), 0.) * 1.05 + .10 + thru * t.r) + amb * (.20 + .80 * q.y) * (1. + eclair) + lampes(P, n) * .8);
  return film(haze(c, P));
}
// de près, l'arbre cède la place à ses vraies branches, point par point
uniform float tour;
float tamis(vec2 p) { p += 5.588238 * tour; return fract(52.9829189 * fract(dot(p, vec2(.06711056, .00583715)))); }

//== arbre.vert
attribute vec3 pos; attribute vec4 inf;      // x, altitude, z ; taille, variante, coin
uniform mat4 vp; uniform vec2 off; uniform vec3 cam; uniform float portee, pres;
varying vec3 P; varying vec2 uv; varying vec4 q; varying float fade, ample;
void main() {
  float s = inf.x * .1, k = mod(inf.y, 4.), flip = mod(floor(inf.y / 4.), 2.) * 2. - 1., feuillu = step(127.5, inf.y); vec2 e = vec2(inf.z * 2. - 1., inf.w);
  vec3 b = vec3(pos.x / 8. + off.x, pos.y / 32. - 100., pos.z / 8. + off.y);
  vec2 d = normalize(cam.xz - b.xz), r = vec2(-d.y, d.x), a = b.xz;
  float L = distance(cam.xz, b.xz), y = e.y * 1.08 - .02; fade = 1. - smoothstep(portee * .72, portee, L);
  s *= mix(.55, 1., fade);
  b.xz += (r * e.x * mix(.25, .54, feuillu) * (.85 + .35 * fract(inf.y * .37)) + souffle(a, max(y, 0.))) * s; b.y += y * s;
  ample = e.x * mix(.25, .54, feuillu) * 1.2 * s; P = b; q = vec4(e.x * flip, y, mod(floor(inf.y / 8.), 16.) / 16., k + 4. * feuillu); uv = vec2((k + .5 + e.x * .498 * flip) / 4., (feuillu + .004 + e.y * .992) / 2.);
  gl_Position = fade <= 0. || L < pres - 9. ? vec4(2., 2., 2., 1.) : vp * vec4(b, 1.);
}

//== arbre.frag
varying vec3 P; varying vec2 uv; varying vec4 q; varying float fade, ample;
uniform sampler2D fiches;
void main() {
  if (P.y < clip) discard;
  vec4 t = texture2D(fiches, uv, -1.5);
  if (t.a < mix(.70, .36, fade) || smoothstep(pres - 8., pres, distance(cam.xz, P.xz)) < tamis(gl_FragCoord.xy)) discard;
  vec2 d = normalize(cam.xz - P.xz); vec3 r = vec3(-d.y, 0., d.x);
  gl_FragColor = vec4(arbre(t.rgb, q.xyz, q.w, P, normalize(r * (q.x * 1.3) + vec3(d.x, 0., d.y) * .6 + vec3(0., .25 + .5 * q.y, 0.)), abs(ample)), 1.);
}

//== plante.vert
attribute vec3 pos, nor; attribute vec4 lieu;      // place dans feuillage, souplesse, matière
uniform mat4 vp; uniform vec4 pied, genre;         // pied et taille ; tour (cosinus, sinus), largeur, teinte
varying vec3 P, N; varying vec2 uv; varying vec3 q; varying float m;
void main() {
  vec3 p = pos * vec3(genre.z, 1., genre.z); float a = (.0016 + .013 * vent) * lieu.z, h = dot(pied.xz, vec2(.7, .4));
  p += a * vec3(sin(time * 1.9 + h + pos.y * 11.), .8 * sin(time * 2.4 + h + pos.x * 13.), sin(time * 2.1 + h + pos.z * 12.));
  if (lieu.w > .5) p += (.0006 + .0035 * vent) * vec3(sin(time * 8.3 + pos.y * 170.), sin(time * 9.7 + pos.x * 150.), sin(time * 7.9 + pos.z * 160.));   // la feuille tremble
  p = vec3(p.x * genre.x - p.z * genre.y, p.y, p.x * genre.y + p.z * genre.x); p.xz += souffle(pied.xz, max(pos.y, 0.));
  P = pied.xyz + p * pied.w; N = vec3(nor.x * genre.x - nor.z * genre.y, nor.y, nor.x * genre.y + nor.z * genre.x);
  uv = lieu.xy; q = vec3(pos.x, pos.y, length(pos.xz)); m = lieu.w; gl_Position = vp * vec4(P, 1.);
}

//== fiche.frag
varying vec3 P, N; varying vec2 uv; varying vec3 q; varying float m;
uniform sampler2D feuillage; uniform float feuilles, sorte;
// un point de l'arbre : éclat, écorce, neige, présence
vec4 point() {
  if (m > .5) {
    if (sorte > 3.5 && fract(m) * 1.11 > feuilles) return vec4(0.);
    vec4 t = texture2D(feuillage, uv, -1.4); float dedans = smoothstep(.0, mix(.24 * (1.08 - q.y), .30, step(3.5, sorte)), q.z);
    // chaque touffe a sa lumière : le dessus prend le ciel, le dedans reste sombre
    return vec4(t.r * mix(.42, 1.12, dedans) * mix(1., (.55 + .55 * fract(m * 7.3)) * (.80 + .30 * normalize(N).y), .35 + .5 * step(3.5, sorte)), t.g * .55, t.b, t.a);
  }
  if (m < -.5) { vec4 t = texture2D(feuillage, uv); return vec4(t.r * .7, 1., t.b * .8, t.a); }
  float marque = texture2D(tapis, vec2(uv.x * .5, uv.y * 5.)).g * .7 + texture2D(tapis, vec2(uv.x * .16, uv.y * 14.)).b * .5, trait = sorte > 3.5 && sorte < 5.5 ? smoothstep(.50, .62, texture2D(tapis, vec2(uv.x * .10, uv.y * 6.5)).g) : 0.;
  return vec4(clamp(marque - trait * .75, 0., 1.), 1., .55 * smoothstep(.3, .8, normalize(N).y), 1.);
}
#ifdef FICHE
void main() { vec4 t = point(); if (t.a < .4) discard; gl_FragColor = vec4(t.rgb, 1.); }
#endif

//== plante.frag
void main() {
  if (P.y < clip) discard;
  vec4 t = point();
  if (t.a < .42 || smoothstep(pres - 8., pres, distance(cam.xz, P.xz)) > tamis(gl_FragCoord.xy)) discard;
  vec3 n = normalize(N); if (m < .5 && dot(n, P - cam) > 0.) n = -n;
  gl_FragColor = vec4(arbre(t.rgb, vec3(q.x, q.y, genre.w), sorte, P, n, q.z * pied.w * 1.2), 1.);
}

//== ciel.vert
attribute vec2 pos; varying vec2 s;
void main() { s = pos; gl_Position = vec4(pos, .99999, 1.); }

//== ciel.frag
varying vec2 s;
uniform mat4 inv; uniform float stars, phase, rougeur, noel; uniform vec3 noelDir;
float cl(vec2 p) { return texture2D(tapis, p).g * .60 + texture2D(tapis, p * 2.7 + .3).g * .26 + texture2D(tapis, p * 7.1 + .7).g * .14; }
void main() {
  vec4 v = inv * vec4(s, 1., 1.); vec3 d = normalize(v.xyz / v.w - cam);
  vec3 c = skyBase(d);
  float g = max(dot(d, sun), 0.);
  c += sunCol * (smoothstep(.99985, .99995, g) * 9. + pow(g, 900.) * .8) * smoothstep(-.03, .0, d.y);
  if (stars > 0. && d.y > 0.) {
    vec2 sp = d.xz / (d.y + .35) * 62., id = floor(sp); float r = fract(sin(dot(id, vec2(127.1, 311.7))) * 43758.5);
    vec2 o = vec2(fract(r * 91.), fract(r * 47.)) * .6 + .2; float tw = .8 + .2 * sin(time * (1. + r * 2.) + r * 60.);
    float voie = exp(-pow(dot(d, normalize(vec3(.55, .38, -.62))) * 4.2, 2.));     // la Voie lactée
    c += stars * step(.86 - .10 * voie, r) * smoothstep(.09, 0., length(fract(sp) - o)) * (.35 + fract(r * 13.)) * tw * mix(vec3(1., .88, .75), vec3(.75, .87, 1.), fract(r * 7.)) * smoothstep(.02, .3, d.y);
    c += stars * voie * vec3(.016, .019, .034) * (.3 + 1.5 * texture2D(tapis, d.xz / (d.y + .4) * .55).g) * smoothstep(.0, .4, d.y);
  }
  if (moon.w > 0.) {          // la Lune et sa vraie phase, éclairée de côté
    vec3 mr = normalize(cross(moon.xyz, vec3(0., 1., 0.))), mu = cross(mr, moon.xyz);
    float R = mix(.017, .030, rougeur); vec2 m = vec2(dot(d, mr), dot(d, mu)) / R; float l = dot(m, m);
    if (l < 1.1 && dot(d, moon.xyz) > 0.) {
      vec3 mn = vec3(m, sqrt(max(1. - l, 0.))); float on = clamp(dot(mn, vec3(sin(phase), 0., -cos(phase))) * 4. + .1, 0., 1.);
      float mer = smoothstep(.45, .62, texture2D(tapis, m * .13 + .31).b) * .38;
      c = mix(c, mix(vec3(1.05, 1.02, .95), vec3(1.05, .55, .20), rougeur) * (on * (1. - mer) + .015), smoothstep(1.06, .94, l) * clamp(moon.w * 3., 0., 1.));
    }
  }
  if (noel > 0.) {            // l'étoile de Noël : plus vive, une fine croix de lumière
    vec3 nr = normalize(cross(noelDir, vec3(0., 1., 0.))), nu = cross(nr, noelDir); vec2 m = vec2(dot(d, nr), dot(d, nu)); float l = length(m), q = .85 + .15 * sin(time * .9);
    if (dot(d, noelDir) > 0.) c += noel * vec3(1., .93, .80) * (exp(-l * l * 160000.) * 3. + exp(-l * 130.) * .35 * q + (exp(-abs(m.x) * 1400.) * exp(-abs(m.y) * 62.) + exp(-abs(m.y) * 1400.) * exp(-abs(m.x) * 90.)) * .8 * q);
  }
  if (d.y > .004) {
    vec2 p = d.xz / (d.y + .10) * .075 + vec2(time * .00035, time * .0001) + .13, Ls = normalize(lum.xz) * .012;
    float a = cl(p), b = cl(p + Ls), band = texture2D(tapis, p * .23 + .4).b, seuil = mix(.60, .42, nuages) - couv * .32;
    float k = smoothstep(seuil, seuil + mix(.22, .12, couv), a + (band - .5) * .55), lu = clamp(.55 + (a - b) * 7., 0., 1.), e = smoothstep(.0, .16, d.y);
    vec3 h = skyBase(vec3(d.x, .02, d.z)), under = mix(h * .62, zen * 1.6 + .15 * h, .45), hi = h * .75 + sunCol * .42 * (.45 + .75 * pow(g, 3.)) + horS * .30 * (1. - couv) + vec3(.05, .06, .09) * moon.w;
    under = mix(under, h * (.50 + .5 * a), couv); hi = mix(hi, h * 1.12, couv);
    vec2 q2 = d.xz / (d.y + .25) * vec2(.05, .16); float ci = smoothstep(.5, .85, texture2D(tapis, q2 + .6).g * .7 + texture2D(tapis, q2 * 3.1).g * .3) * e;
    c = mix(c, hi, ci * .35 * (1. - k) * (1. - stars * .7)); c = mix(c, mix(under, hi, lu), k * e * .9);
  }
  c *= 1. + eclair * 1.6 * exp(-pow(d.y * 3. - .6, 2.));
  gl_FragColor = vec4(film(c), 1.);
}

//== eau.vert
precision highp float;
attribute vec2 pos; uniform mat4 vp; uniform float y;
varying vec3 P; varying vec4 C;
void main() { P = vec3(pos.x, y, pos.y); C = vp * vec4(P, 1.); gl_Position = C; }

//== eau.frag
varying vec3 P; varying vec4 C;
uniform sampler2D refl, hor, fond; uniform float sea, y, vent, pluie;
void main() {
  vec3 v = P - cam; float l = length(v); vec3 d = v / l; vec2 p = P.xz; float t = time;
  vec2 n1 = texture2D(tapis, p / 23. + vec2(t * .021, t * .013)).gb - .5, n2 = texture2D(tapis, p / 7.1 - vec2(t * .05, -t * .031)).bg - .5,
       n3 = texture2D(tapis, p / 2.3 + vec2(-t * .11, t * .09)).gb - .5, n4 = texture2D(tapis, p / 160. + t * .004).bg - .5;
  float gust = smoothstep(.40, .62, texture2D(tapis, p / 330. + t * .003).g + vent * .25 - .04);
  vec2 n = (n1 * .55 + n2 * .5 * exp(-l / 260.) + n3 * .20 * exp(-l / 60.) + n4 * .35) * mix(.085, .23 + .10 * vent, gust) * (1. + sea * .9);
  if (pluie > 0. && l < 90.) {        // les gouttes : des ronds qui s'ouvrent et s'effacent
    vec2 c0 = p / 1.3, id = floor(c0); float h = fract(sin(dot(mod(id, 512.), vec2(12.98, 78.23))) * 43758.5), ph = fract(t * .9 + h);
    vec2 e = fract(c0) - .5 - (vec2(fract(h * 17.), fract(h * 39.)) - .5) * .5; float r = length(e);
    n += normalize(e + 1e-4) * sin((r - ph * .42) * 60.) * smoothstep(.07, 0., abs(r - ph * .42)) * (1. - ph) * .34 * pluie * smoothstep(90., 20., l);
  }
  vec3 N = normalize(vec3(n.x, 1., n.y));
  vec2 sc = C.xy / C.w * .5 + .5; sc += vec2(n.x * .55, -abs(n.y) * 1.1) * (.25 + 12. / (l + 25.));
  vec3 R = pow(texture2D(refl, clamp(sc, .002, .998)).rgb, vec3(2.2)); R = R / (1.06 - R * .55);
  float f = clamp(.02 + .98 * pow(1. - max(dot(-d, N), 0.), 5.), 0., .92);
  float dep = texture2D(fond, p / 6144.).r * 25.5;
  float sh = ombre(hor, p / 6144., 0.);
  vec3 deep = mix(vec3(.006, .030, .038), vec3(.030, .085, .080), exp(-dep * .22)) * (amb * 1.5 + lumCol * .35 * sh) * (1. - couv * .45);
  deep = mix(deep, vec3(dot(deep, vec3(.33))) * vec3(.85, 1., 1.1), couv * .6);
  vec3 c = mix(deep, R, f);
  float sp = pow(max(dot(normalize(vec3(n.x * 1.6, 1., n.y * 1.6)), normalize(lum - d)), 0.), 420.);
  c += lumCol * sp * 3. * sh * (1. - couv);
  float crete = smoothstep(.60, .74, texture2D(tapis, p / 11. + vec2(t * .03, t * .012)).g) * gust * sea * exp(-l / 420.);
  c = mix(c, (amb + lumCol * .4 * sh) * .6, crete * (.10 + .5 * vent));          // l'écume du large
  c = mix(c, c + (amb + lumCol * .2 * sh) * .16, smoothstep(1.3, .1, dep) * clamp(.4 + n3.x * 2., 0., 1.) * exp(-l / 160.));
  gl_FragColor = vec4(film(haze(c, P)), 1.);
}

//== objet.vert
precision highp float;
attribute vec3 pos, nor; attribute vec4 col; uniform mat4 vp; uniform vec2 off;
varying vec3 P, N; varying vec4 K;
void main() { P = pos + vec3(off.x, 0., off.y); N = nor; K = col; gl_Position = vp * vec4(P, 1.); }

//== objet.frag
varying vec3 P, N; varying vec4 K;
uniform sampler2D hor, grain; uniform float clip;
#ifdef OISEAU
uniform sampler2D profondeur; uniform vec2 taille;
#endif
void main() {
#ifdef OISEAU
  if (texture2D(profondeur, gl_FragCoord.xy / taille).r < gl_FragCoord.z - .00002) discard;      // derrière une branche, un toit
#endif
  if (P.y < clip) discard;
  vec3 n = normalize(N), v = normalize(P - cam); if (dot(n, v) > 0. && (K.a < .22 || K.a > .27)) n = -n;      // l'herbe garde la lumière du pré
  float sh = ombre(hor, P.xz / 6144., 0.), al = K.a, L = distance(P, cam), pres = 1. - smoothstep(25., 160., L); vec3 col = K.rgb, c;
  float plume = step(.28, al), pierre = step(.05, al) * step(al, .15);
  vec3 w = abs(n); w /= w.x + w.y + w.z;
  vec3 g = net(grain, P.zy / 3.1).rgb * w.x + net(grain, P.xy / 3.1).rgb * w.z + net(grain, P.xz / 3.1).rgb * w.y;
  // le bois : des veines dans le sens du rondin ; la pierre : un grain et des creux
  vec2 fil = mix(vec2(P.y, (P.x + P.z) * .06), vec2(P.x * .5 + P.z, (P.x - P.z) * .05), step(.75, w.y));
  float bois = net(tapis, fil * vec2(.9, .9)).g + (net(tapis, fil * vec2(4.6, 2.2)).b - .5) * 1.5 * pres;
  if (plume < .5) { col *= mix(.55 + .85 * bois, .70 + .75 * (g.b - .25), pierre); n = normalize(n + (g - .5) * mix(.18, .75, pierre) * pres * vec3(1., 0., 1.)); }
  if (al < .28) col = mix(col, vec3(.80, .84, .90), hiver * smoothstep(.42, .72, n.y) * (al > .22 ? .30 : 1.));
  if (al > 1.5) {       // une vitre : la lampe derrière, le ciel dessus
    float feu = al - 1.; vec3 chaud = col * feu * (.78 + .5 * net(tapis, vec2(P.x + P.z, P.y) * .23).g);
    c = mix(vec3(.02, .025, .03), chaud, lit) + skyBase(reflect(v, n)) * (.05 + .5 * pow(1. - abs(dot(n, v)), 4.));
  } else {
    float back = pow(max(dot(v, lum), 0.), 3.) * .35 * al * plume;
    if (L < 260.) sh *= portee3(P + n * .10, .16);
    c = col * (lumCol * sh * (max(dot(n, lum), 0.) + back) + amb * (.6 + .4 * n.y) * (1. + eclair) + horS * .12 + lampes(P, n) * (1. - .6 * plume));
  }
  gl_FragColor = vec4(film(haze(c, P)), 1.);
}

//== portee.vert
precision highp float;
attribute vec3 pos; uniform mat4 vp; varying float z;
void main() { gl_Position = vp * vec4(pos, 1.); z = gl_Position.z * .5 + .5; }

//== portee.frag
precision highp float;
varying float z;
void main() { vec3 e = fract(z * vec3(1., 255., 65025.)); gl_FragColor = vec4(e - e.yzz * vec3(1. / 255., 1. / 255., 0.), 1.); }

//== porteeArbre.vert
attribute vec3 pos; attribute vec4 inf; uniform mat4 vp; uniform vec2 off, travers;
varying float z; varying vec2 uv;
void main() {
  float s = inf.x * .1, k = mod(inf.y, 4.), flip = mod(floor(inf.y / 4.), 2.) * 2. - 1., feuillu = step(127.5, inf.y); vec2 e = vec2(inf.z * 2. - 1., inf.w);
  vec3 b = vec3(pos.x / 8. + off.x, pos.y / 32. - 100., pos.z / 8. + off.y); float y = e.y * 1.08 - .02;
  b.xz += (travers * e.x * mix(.25, .54, feuillu) * (.85 + .35 * fract(inf.y * .37)) + souffle(b.xz, max(y, 0.))) * s; b.y += y * s;
  gl_Position = vp * vec4(b, 1.); z = gl_Position.z * .5 + .5; uv = vec2((k + .5 + e.x * .498 * flip) / 4., (feuillu + .004 + e.y * .992) / 2.);
}

//== porteeArbre.frag
precision highp float;
varying float z; varying vec2 uv; uniform sampler2D fiches;
void main() { if (texture2D(fiches, uv).a < .4) discard; vec3 e = fract(z * vec3(1., 255., 65025.)); gl_FragColor = vec4(e - e.yzz * vec3(1. / 255., 1. / 255., 0.), 1.); }

//== lueur.vert
precision highp float;
attribute vec4 pos; attribute vec3 col; uniform mat4 vp; uniform vec2 off; uniform float ph; varying vec3 K;
void main() { K = col; gl_Position = vp * vec4(pos.x + off.x, pos.y, pos.z + off.y, 1.); gl_PointSize = clamp(pos.w * ph / gl_Position.w, 1., 400.); }

//== lueur.frag
precision mediump float;
varying vec3 K;
void main() { float r = length(gl_PointCoord - .5) * 2.; gl_FragColor = vec4(K * pow(max(1. - r, 0.), 2.6), 1.); }

//== flocon.vert
precision highp float;
attribute vec4 pos; attribute float e; uniform mat4 vp; uniform vec3 cam; uniform float t, ph, rain, vent; varying float a;
void main() {
  vec3 B = mix(vec3(22., 14., 22.), vec3(26., 18., 26.), rain), v = mix(vec3(.45 + 3. * vent, -1.05, .25), vec3(.6 + 5. * vent, -10., .5), rain);
  v.xz *= .7 + .6 * pos.w; v.y *= .75 + .5 * pos.w;
  vec3 p = pos.xyz * B + v * t;
  p.x += (1. - rain) * sin(t * 1.1 + pos.w * 40.) * .25; p.z += (1. - rain) * cos(t * .9 + pos.w * 60.) * .25;
  p = mod(p - cam, B) - B * .5 + cam; float d = distance(p, cam); p -= v * e * .030 * rain;
  gl_Position = vp * vec4(p, 1.); gl_PointSize = clamp(ph * (.016 + .020 * pos.w) / gl_Position.w, 1., ph * .03);
  a = smoothstep(.8, 2.6, d) * smoothstep(11., 6., d) * mix(.85, .20, rain);
}

//== flocon.frag
precision highp float;
varying float a; uniform float rain; uniform vec3 k;
void main() { float r = length(gl_PointCoord - .5) * 2.; float c = rain > .5 ? 1. : smoothstep(1., .35, r); gl_FragColor = vec4(k, 1.) * c * a; }

//== voile.vert
attribute vec2 pos; varying vec2 s;
void main() { s = pos; gl_Position = vec4(pos, 0., 1.); }

//== tisse.frag
// Chaque passe voit le monde décalé d'une fraction de point ; tissées ensemble, elles donnent une image bien plus fine.
precision highp float;
varying vec2 s; uniform sampler2D scene, profondeur, avant; uniform mat4 retour; uniform vec2 passe, sortie, pas; uniform float neuf;
void main() {
  vec2 e = 1. / passe, q = (s * .5 + .5) * passe + pas, i = (floor(q) + .5) * e, d = (q - floor(q) - .5) * sortie * e;
  vec3 c = texture2D(scene, i).rgb, a = texture2D(scene, i + vec2(e.x, 0.)).rgb, b = texture2D(scene, i - vec2(e.x, 0.)).rgb, h = texture2D(scene, i + vec2(0., e.y)).rgb, g = texture2D(scene, i - vec2(0., e.y)).rgb;
  vec4 p = retour * vec4(s, texture2D(profondeur, i).r * 2. - 1., 1.); vec2 u = p.xy / p.w * .5 + .5;      // où ce point était à l'image d'avant
  vec3 bas = min(c, min(min(a, b), min(h, g))), haut = max(c, max(max(a, b), max(h, g)));
  vec3 v = clamp(texture2D(avant, u).rgb, bas - .015, haut + .015);
  // entre deux points de la passe, on fond les voisins ; pile sur un point, on le prend tel quel
  vec2 f = abs(q - floor(q) - .5); float juste = exp(-1.4 * dot(d, d));
  c = mix(c + f.x * ((q.x > floor(q.x) + .5 ? a : b) - c) + f.y * ((q.y > floor(q.y) + .5 ? h : g) - c), c, juste);
  float k = max(max(neuf, step(.5, max(abs(u.x - .5), abs(u.y - .5)))), mix(.045, .30, juste));
  gl_FragColor = vec4(mix(v, c, k), 1.);
}

//== affiche.frag
precision highp float;
varying vec2 s; uniform sampler2D scene; uniform vec2 passe; uniform float vif, voile;
void main() {
  vec2 u = s * .5 + .5, e = 1. / passe; vec3 c = texture2D(scene, u).rgb;
  if (vif > 0.) c += (4. * c - texture2D(scene, u + vec2(e.x, 0.)).rgb - texture2D(scene, u - vec2(e.x, 0.)).rgb - texture2D(scene, u + vec2(0., e.y)).rgb - texture2D(scene, u - vec2(0., e.y)).rgb) * vif;
  // les coins s'assombrissent à peine ; un grain invisible évite les marches dans le ciel
  c *= 1. - dot(s, s) * .0875 * voile;
  gl_FragColor = vec4(c + (fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715)))) - .5) / 255., 1.);
}
