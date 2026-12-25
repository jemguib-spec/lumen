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
  c = max(mix(vec3(dot(c, vec3(.25, .6, .15))), c, 1.14), 0.) * 1.08;
  c = (c * (2.51 * c + .03)) / (c * (2.43 * c + .59) + .14);
  return pow(clamp(c, 0., 1.), vec3(1. / 2.2));
}
// l'ombre portée des choses proches : quatre points de la carte vue du soleil, adoucis
uniform sampler2D carte; uniform mat4 versOmbre; uniform float force;
float lu(vec2 u, float z) { return step(z, dot(texture2D(carte, u).rgb, vec3(1., 1. / 255., 1. / 65025.))); }
float portee3(vec3 p, float biais) {
  if (force <= 0.) return 1.;
  vec3 s = (versOmbre * vec4(p, 1.)).xyz; vec2 b = abs(s.xy - .5);
  float bord = smoothstep(.5, .42, max(b.x, b.y)); if (bord <= 0.) return 1.;
  s.z -= biais / 840.;
  vec2 t = s.xy * TAILLE - .5, f = fract(t), i = (floor(t) + .5) / TAILLE; float e = 1. / TAILLE;
  float a = mix(mix(lu(i, s.z), lu(i + vec2(e, 0.), s.z), f.x), mix(lu(i + vec2(0., e), s.z), lu(i + vec2(e, e), s.z), f.x), f.y);
  return 1. - (1. - a) * bord * force;
}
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
  vec4 a = texture2D(pente, u); vec3 s = texture2D(sol, u).rgb;
  float L = length(P - cam);
  vec3 n; n.xz = a.rg * 2. - 1.; n.y = sqrt(max(1. - dot(n.xz, n.xz), .02));
  vec3 w = pow(abs(n), vec3(4.)); w /= w.x + w.y + w.z;
  vec3 gx = texture2D(grain, P.zy / 46.).rgb, gz = texture2D(grain, P.xy / 46.).rgb, gy = texture2D(grain, P.xz / 46.).rgb;
  vec3 far = texture2D(grain, (P.xz + P.y * vec2(.5, .8)) / 260.).rgb;
  vec3 g = gx * w.x + gz * w.z + gy * w.y;
  vec3 t1 = texture2D(tapis, P.xz / 38.).rgb, t3 = texture2D(tapis, P.xz / 420.).rgb;
  float near = 0.; vec3 g2 = vec3(.5), t2 = vec3(.5), gx2 = vec3(.5), gz2 = vec3(.5);
#ifdef PRES
  near = 1. - smoothstep(40., 420., L);
  gx2 = texture2D(grain, P.zy / 9.1).rgb; gz2 = texture2D(grain, P.xy / 9.1).rgb; t2 = texture2D(tapis, P.xz / 7.3).rgb;
  g2 = gx2 * w.x + gz2 * w.z + gy * w.y;
#endif
  float rockB = (g.b - .5) * 1.5 + (g2.b - .5) * near * 1.2 + (far.b - .5) * 1.1;
  // des bancs de roche plus clairs et plus sombres suivent l'altitude
  float banc = sin(P.y * .11 + (t3.g - .5) * 26. + (far.b - .5) * 7.) * .5 + .5;
  vec3 rock = mix(vec3(.105, .098, .098), vec3(.275, .25, .228), clamp(.5 + rockB, 0., 1.)) * mix(vec3(1.08, .97, .87), vec3(.90, .98, 1.08), t3.g) * (.84 + .28 * banc);
  // fissures sombres, arêtes claires : la pierre garde du relief de près comme de loin
  rock *= 1. - .50 * smoothstep(.46, .26, g.b) - .38 * near * smoothstep(.45, .25, g2.b) - .16 * smoothstep(.45, .25, far.b);
  vec3 grass = mix(vec3(.060, .082, .026), vec3(.150, .150, .054), clamp((t1.g - .3) * 1.3 + (t2.g - .5) * .9 * near, 0., 1.)) * (.65 + .7 * t3.b);
#ifdef PRES
  float tout = 1. - smoothstep(12., 95., L); vec3 t4 = texture2D(tapis, P.xz / 1.7).rgb, t5 = texture2D(tapis, P.zx / .61).rgb;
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
  col = mix(col, mix(mix(col, vec3(.028, .030, .016), .85), wood, loin), fw);
  nn += fw * loin * vec3(t1.r - .5, 0., t1.g - .5) * .8;
  float wet = smoothstep(1.7, .5, abs(P.y - eauY)) * (1. - fw);
  col = mix(col, vec3(.105, .095, .082) * (.6 + .8 * g.b), wet * .85);
  col = mix(col, vec3(.80, .84, .90), sn * (1. - fw * mix(.75, .58, hiver)) * (1. - wet));
  nn = normalize(nn);
  float sh = ombre(hor, u, 0.), d = max(dot(nn, lum), 0.), pied = 1.;
#ifdef PRES
  if (L < 260.) sh *= portee3(P, .35);
  for (int i = 0; i < 3; i++) { vec2 e = P.xz - socle[i].xy; e = vec2(e.x * socle[i].z + e.y * socle[i].w, e.y * socle[i].z - e.x * socle[i].w); vec2 o = max(abs(e) - socle2[i].xy, 0.); pied *= 1. - .62 * exp(-length(o) / 1.5) * step(.1, socle2[i].x); }
#endif
  d = mix(d, d * .5 + .08, fw * loin);
  vec3 c = col * (lumCol * d * sh + (amb * (.55 + .45 * nn.y) * a.b * (1. + eclair) + horS * .10 * max(dot(nn, normalize(vec3(sun.x, .15, sun.z))), 0.) * a.b) * pied + lampes(P, nn) * mix(.6, 1., pied));
  gl_FragColor = vec4(film(haze(c, P)), 1.);
}

//== arbre.vert
precision highp float;
attribute vec3 pos; attribute vec4 inf;      // x, altitude, z ; taille, variante, coin
uniform mat4 vp; uniform vec2 off; uniform vec3 cam; uniform float time, portee;
varying vec3 P; varying vec2 uv; varying vec3 q; varying float fade;
void main() {
  float s = inf.x * .1, k = mod(inf.y, 4.), flip = mod(floor(inf.y / 4.), 2.) * 2. - 1.; vec2 e = vec2(inf.z * 2. - 1., inf.w);
  vec3 b = vec3(pos.x / 8. + off.x, pos.y / 32. - 100., pos.z / 8. + off.y);
  vec2 d = normalize(cam.xz - b.xz), r = vec2(-d.y, d.x);
  float L = distance(cam, b); fade = 1. - smoothstep(portee * .72, portee, L);
  s *= mix(.55, 1., fade);
  float sway = sin(time * 1.3 + b.x * .21 + b.z * .17) * .012 * e.y * e.y;
  float fin = .215 + .05 * fract(inf.y * .37);      // des sapins plus ou moins élancés
  b.xz += r * (e.x * fin + sway) * s; b.y += e.y * s;
  P = b; q = vec3(e, floor(inf.y / 8.) / 16.); uv = vec2((k + .5 + e.x * .49 * flip) / 4., 1. - e.y * .995);
  gl_Position = fade <= 0. ? vec4(2., 2., 2., 1.) : vp * vec4(b, 1.);
}

//== arbre.frag
varying vec3 P; varying vec2 uv; varying vec3 q; varying float fade;
uniform sampler2D sapin, hor, sol; uniform float clip;
void main() {
  if (P.y < clip) discard;
  vec4 t = texture2D(sapin, uv, -.6);
  if (t.a < mix(.75, .42, fade)) discard;
  vec2 u = P.xz / 6144.; vec2 d = normalize(cam.xz - P.xz); vec3 r = vec3(-d.y, 0., d.x);
  vec3 n = normalize(r * (q.x * 1.5) + vec3(d.x, 0., d.y) * .55 + vec3(0., .5, 0.));
  float v = texture2D(tapis, P.xz / 420.).g;
  vec3 col = mix(vec3(.007, .017, .012), vec3(.036, .058, .033), clamp(t.r * 1.5, 0., 1.)) * (.55 + .8 * v) * (.72 + .56 * q.z);
  col *= mix(vec3(1.18, 1.0, .70), vec3(.86, 1.0, 1.12), fract(q.z * 7.3));
  float gold = automne * step(.86 - .42 * smoothstep(.5, .62, texture2D(tapis, P.xz / 700. + .2).b), fract(q.z * 5.1));
  col = mix(col, mix(vec3(.045, .025, .008), vec3(.150, .084, .024), t.r) * (.8 + .4 * q.z), gold);
  col *= mix(.38, 1.15, q.y);
  float sn = texture2D(sol, u).g;
  col = mix(col, vec3(.70, .75, .82), clamp(smoothstep(.22, .85, t.b) * smoothstep(.2, .7, sn + hiver) * .66 + hiver * t.r * .05, 0., 1.));
  float sh = ombre(hor, u, (1. - q.y) * .05); if (distance(P, cam) < 260.) sh *= mix(1., portee3(P + lum * 2.4, .5), .85); float thru = pow(max(dot(normalize(P - cam), lum), 0.), 5.);
  vec3 c = col * (lumCol * sh * (max(dot(n, lum), 0.) * 1.15 + .10 + thru * .4 * t.r) + amb * (.35 + .75 * q.y) * (1. + eclair) + lampes(P, n) * .8);
  gl_FragColor = vec4(film(haze(c, P)), 1.);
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
void main() {
  if (P.y < clip) discard;
  vec3 n = normalize(N), v = normalize(P - cam); if (dot(n, v) > 0.) n = -n;
  float sh = ombre(hor, P.xz / 6144., 0.), al = K.a, L = distance(P, cam), pres = 1. - smoothstep(25., 160., L); vec3 col = K.rgb, c;
  float plume = step(.28, al), pierre = step(.05, al) * step(al, .15);
  vec3 w = abs(n); w /= w.x + w.y + w.z;
  vec3 g = texture2D(grain, P.zy / 3.1).rgb * w.x + texture2D(grain, P.xy / 3.1).rgb * w.z + texture2D(grain, P.xz / 3.1).rgb * w.y;
  // le bois : des veines dans le sens du rondin ; la pierre : un grain et des creux
  vec2 fil = mix(vec2(P.y, (P.x + P.z) * .06), vec2(P.x * .5 + P.z, (P.x - P.z) * .05), step(.75, w.y));
  float bois = texture2D(tapis, fil * vec2(.9, .9)).g + (texture2D(tapis, fil * vec2(4.6, 2.2)).b - .5) * 1.5 * pres;
  if (plume < .5) { col *= mix(.55 + .85 * bois, .70 + .75 * (g.b - .25), pierre); n = normalize(n + (g - .5) * mix(.18, .75, pierre) * pres * vec3(1., 0., 1.)); }
  if (al < .28) col = mix(col, vec3(.80, .84, .90), hiver * smoothstep(.42, .72, n.y));
  if (al > 1.5) {       // une vitre : la lampe derrière, le ciel dessus
    float feu = al - 1.; vec3 chaud = col * feu * (.78 + .5 * texture2D(tapis, vec2(P.x + P.z, P.y) * .23).g);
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
precision highp float;
attribute vec3 pos; attribute vec4 inf; uniform mat4 vp; uniform vec2 off, travers;
varying float z; varying vec2 uv;
void main() {
  float s = inf.x * .1, k = mod(inf.y, 4.), flip = mod(floor(inf.y / 4.), 2.) * 2. - 1.; vec2 e = vec2(inf.z * 2. - 1., inf.w);
  vec3 b = vec3(pos.x / 8. + off.x, pos.y / 32. - 100., pos.z / 8. + off.y);
  b.xz += travers * e.x * (.215 + .05 * fract(inf.y * .37)) * s; b.y += e.y * s;
  gl_Position = vp * vec4(b, 1.); z = gl_Position.z * .5 + .5; uv = vec2((k + .5 + e.x * .49 * flip) / 4., 1. - e.y * .995);
}

//== porteeArbre.frag
precision highp float;
varying float z; varying vec2 uv; uniform sampler2D sapin;
void main() { if (texture2D(sapin, uv).a < .4) discard; vec3 e = fract(z * vec3(1., 255., 65025.)); gl_FragColor = vec4(e - e.yzz * vec3(1. / 255., 1. / 255., 0.), 1.); }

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
void main() { s = pos * .5; gl_Position = vec4(pos, 0., 1.); }

//== voile.frag
precision mediump float;
varying vec2 s;
void main() { gl_FragColor = vec4(vec3(1. - dot(s, s) * .35), 1.); }
