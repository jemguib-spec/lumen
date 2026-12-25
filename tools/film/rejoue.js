// Rejoue en WebGL les appels OpenGL écrits par Film.java (une liste JSON par ligne) et enregistre chaque image.
//   node rejoue.js <largeur> <hauteur> <dossier> [anticrénelage 1|0] < appels
// Demande Playwright et son navigateur.
const { chromium } = require('playwright'), fs = require('fs'), path = require('path'), readline = require('readline');
const [w, h, dir, aa] = process.argv.slice(2);
function page(w, h, aa) {
  const c = document.createElement('canvas'); c.width = w; c.height = h; document.body.appendChild(c);
  const gl = c.getContext('webgl2', { antialias: aa, preserveDrawingBuffer: true, alpha: false }), o = { 0: null }, fin = gl.getExtension('EXT_texture_filter_anisotropic'), loc = {};
  const bytes = s => { const b = atob(s), u = new Uint8Array(b.length); for (let i = 0; i < b.length; i++) u[i] = b.charCodeAt(i); return u; };
  const errs = [];
  const f = {
    gen: (k, id) => { o[id] = gl['create' + k](); }, delete: (k, id) => { gl['delete' + k](o[id]); delete o[id]; },
    shader: (id, t) => { o[id] = gl.createShader(t); }, source: (s, x) => gl.shaderSource(o[s], x),
    compile: s => { gl.compileShader(o[s]); if (!gl.getShaderParameter(o[s], gl.COMPILE_STATUS)) errs.push(gl.getShaderInfoLog(o[s])); },
    attach: (p, s) => gl.attachShader(o[p], o[s]), link: p => { gl.linkProgram(o[p]); if (!gl.getProgramParameter(o[p], gl.LINK_STATUS)) errs.push(gl.getProgramInfoLog(o[p])); },
    uniform: (id, p, n) => { loc[id] = gl.getUniformLocation(o[p], n); }, attrib: (id, p, n) => { loc[id] = gl.getAttribLocation(o[p], n); },
    useProgram: p => gl.useProgram(o[p]), u: (n, u, ...v) => gl[n](loc[u], ...v), m: (u, v) => gl.uniformMatrix4fv(loc[u], false, v),
    enable: a => loc[a] >= 0 && gl.enableVertexAttribArray(loc[a]), disable: a => loc[a] >= 0 && gl.disableVertexAttribArray(loc[a]),
    pointer: (a, n, t, norm, st, off) => loc[a] >= 0 && gl.vertexAttribPointer(loc[a], n, t, norm, st, off),
    bind: (k, t, id) => gl['bind' + k](t, o[id]), bufferData: (t, d, u) => gl.bufferData(t, bytes(d), u),
    texImage2D: (t, i, w, h, f, ty, d) => gl.texImage2D(t, 0, i, w, h, 0, f, ty, d ? bytes(d) : null),
    fbTexture: (t, a, tt, x) => gl.framebufferTexture2D(t, a, tt, o[x], 0), fbRenderbuffer: (t, a, tt, x) => gl.framebufferRenderbuffer(t, a, tt, o[x]),
    gl: (n, ...a) => gl[n](...a)
  };
  window.play = (s, shot) => {
    for (const l of s.split('\n')) if (l) { const [k, ...a] = JSON.parse(l); f[k](...a); }
    if (!shot) return [errs.splice(0)];
    gl.finish(); const e = gl.getError(); if (e) errs.push('erreur WebGL ' + e);
    return [errs.splice(0), c.toDataURL('image/jpeg', .94)];
  };
}
(async () => {
  fs.mkdirSync(dir, { recursive: true });
  const b = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] }), p = await b.newPage();
  p.on('pageerror', e => console.error(e.message));
  await p.evaluate(`(${page})(${+w}, ${+h}, ${aa !== '0'})`);
  const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
  let part = [], size = 0;
  const send = async shot => { const s = part.join('\n'); part = []; size = 0; const r = await p.evaluate(([s, i]) => play(s, i), [s, shot]); for (const e of r[0]) console.error(e); return r[1]; };
  for await (const l of rl) {
    if (l.startsWith('["image"')) {
      const t = Date.now(), d = await send(true), n = path.join(dir, JSON.parse(l)[1]);
      fs.writeFileSync(n + '.tmp', Buffer.from(d.split(',')[1], 'base64')); fs.renameSync(n + '.tmp', n + '.jpg');
      if (process.env.DUREES) console.log(path.basename(n), Date.now() - t, 'ms');
    } else { part.push(l); size += l.length; if (size > 2e7) await send(false); }
  }
  await b.close();
})();
