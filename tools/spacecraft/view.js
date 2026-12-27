// Draws bodies the way the app's Studio view does, with the app's own shaders. node view.js scene.json out.png
// scene: {w, h, eye, target, fov, bodies: [{file: float32 x,y,z,nx,ny,nz per corner, color, wire}]}
const fs = require('fs'), { chromium } = require('playwright')
const sc = JSON.parse(fs.readFileSync(process.argv[2])), out = process.argv[3]
const kt = fs.readFileSync(__dirname + '/../../app/src/debug/java/com/solidsketchapp/app/EditorRenderer.kt', 'utf8')
const sh = {}
for (const n of ['MESH_VS', 'MESH_FS', 'FLAT_VS', 'FLAT_FS', 'BACK_VS', 'BACK_FS']) sh[n] = kt.split(`const val ${n} = """`)[1].split('"""')[0]
sh.lampReach = +fs.readFileSync(__dirname + '/../../app/src/debug/java/com/solidsketchapp/app/SceneRules.kt', 'utf8').match(/LAMP_REACH = ([\d.]+)/)[1]
sh.lampDrop = +fs.readFileSync(__dirname + '/../../app/src/debug/java/com/solidsketchapp/app/SceneRules.kt', 'utf8').match(/LAMP_DROP = ([\d.]+)/)[1]
const num = n => kt.match(new RegExp(`val ${n} = doubleArrayOf\\(([^)]*)`))[1].split(',').map(Number)
sh.top = num('STUDIO_TOP'); sh.bottom = num('STUDIO_BOTTOM'); sh.line = +kt.match(/STUDIO_LINE = ([\d.]+)/)[1]; sh.edge = +kt.match(/STUDIO_EDGE = ([\d.]+)f/)[1]; sh.full = +kt.match(/LIGHT_FULL = ([\d.]+)/)[1]; sh.least = +kt.match(/LIGHT_LEAST = ([\d.]+)/)[1]; sh.thin = +kt.match(/STUDIO_THIN = ([\d.]+)/)[1]; sh.dark = +kt.match(/STUDIO_DARK = ([\d.]+)f/)[1]; sh.wire = +kt.match(/STUDIO_WIRE = ([\d.]+)f/)[1]
sh.halo = [...kt.match(/val HALO = listOf\((.*)\)/)[1].matchAll(/([\d.]+) to ([\d.]+)f/g)].map(m => [+m[1], +m[2]])
for (const n of ['GLOW_LINE', 'GLOW_CORE', 'GLOW_LIGHT', 'GLOW_HALO', 'BLUE_LIGHT', 'BRIGHT_LIGHT', 'ICE_LIGHT', 'STUDIO_INK']) sh[n] = Number(kt.match(new RegExp(`const val ${n} = (0x\\w+)`))[1])
;(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--ignore-gpu-blocklist'] })
  const p = await b.newPage({ viewport: { width: sc.w, height: sc.h }, deviceScaleFactor: 1 })
  p.on('console', m => console.log(m.text())); p.on('pageerror', e => console.log('ERR', e.message))
  await p.route('http://v/**', r => { const u = r.request().url(); u.endsWith('/') ? r.fulfill({ contentType: 'text/html', body: '<body style="margin:0"><canvas id=c>' }) : r.fulfill({ body: fs.readFileSync(decodeURIComponent(u.split('?f=')[1])) }) })
  await p.goto('http://v/')
  await p.evaluate(async ({ sc, sh }) => {
    const c = document.getElementById('c'); c.width = sc.w; c.height = sc.h; c.style.display = 'block'
    const g = c.getContext('webgl2', { antialias: true, preserveDrawingBuffer: true })
    const prog = (v, f) => { const q = g.createProgram(); for (const [t, s] of [[g.VERTEX_SHADER, v], [g.FRAGMENT_SHADER, f]]) { const o = g.createShader(t); g.shaderSource(o, s); g.compileShader(o); if (!g.getShaderParameter(o, g.COMPILE_STATUS)) throw Error(g.getShaderInfoLog(o)); g.attachShader(q, o) } g.linkProgram(q); return q }
    const M = prog(sh.MESH_VS, sh.MESH_FS), L = prog(sh.FLAT_VS, sh.FLAT_FS), B = prog(sh.BACK_VS, sh.BACK_FS)
    const u = (q, n) => g.getUniformLocation(q, n), rgb = c => [(c >> 16 & 255) / 255, (c >> 8 & 255) / 255, (c & 255) / 255]
    const sub = (a, b) => a.map((x, i) => x - b[i]), dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2], len = a => Math.hypot(...a), un = a => { const l = len(a) || 1; return a.map(x => x / l) }
    const cr = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
    const e = sc.eye, f = un(sub(sc.target, e)), r = un(cr(f, [0, 0, 1])), up = cr(r, f), dist = len(sub(sc.target, e))
    const n = dist * .001, fa = dist * 1500, ty = 1 / Math.tan(sc.fov * Math.PI / 360), tx = ty * sc.h / sc.w
    const V = [r[0], up[0], -f[0], 0, r[1], up[1], -f[1], 0, r[2], up[2], -f[2], 0, -dot(r, e), -dot(up, e), dot(f, e), 1]
    const P = [tx, 0, 0, 0, 0, ty, 0, 0, 0, 0, -(fa + n) / (fa - n), -1, 0, 0, -2 * fa * n / (fa - n), 0]
    const VP = new Float32Array(16); for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) for (let k = 0; k < 4; k++) VP[4 * i + j] += P[4 * k + j] * V[4 * i + k]
    const I = new Float32Array([1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1])
    const buf = a => { const o = g.createBuffer(); g.bindBuffer(g.ARRAY_BUFFER, o); g.bufferData(g.ARRAY_BUFFER, a, g.STATIC_DRAW); return o }
    g.viewport(0, 0, sc.w, sc.h); g.enable(g.BLEND); g.blendFuncSeparate(g.SRC_ALPHA, g.ONE_MINUS_SRC_ALPHA, g.ONE, g.ONE)
    g.useProgram(B); buf(new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1])); g.enableVertexAttribArray(0); g.vertexAttribPointer(0, 2, g.FLOAT, false, 0, 0)
    g.uniform3fv(u(B, 'uTop'), sh.top); g.uniform3fv(u(B, 'uBottom'), sh.bottom); g.drawArrays(g.TRIANGLE_STRIP, 0, 4); g.clear(g.DEPTH_BUFFER_BIT)
    for (const b of sc.bodies) { b.t = new Float32Array(await (await fetch('/x?f=' + encodeURIComponent(b.file))).arrayBuffer()); b.b = buf(b.t); if (b.edges) b.e = new Float32Array(await (await fetch('/x?f=' + encodeURIComponent(b.edges))).arrayBuffer()); if (b.wires) b.w = new Float32Array(await (await fetch('/x?f=' + encodeURIComponent(b.wires))).arrayBuffer()) }
    g.enable(g.DEPTH_TEST); g.enable(g.CULL_FACE); g.enable(g.POLYGON_OFFSET_FILL); g.polygonOffset(1, 1)
    g.useProgram(M); g.uniformMatrix4fv(u(M, 'uViewProj'), false, VP); g.uniformMatrix4fv(u(M, 'uModel'), false, I); g.uniform3fv(u(M, 'uEye'), e); g.uniform1f(u(M, 'uStudio'), 1)
    const mesh = b => { g.bindBuffer(g.ARRAY_BUFFER, b.b); g.enableVertexAttribArray(0); g.enableVertexAttribArray(1); g.vertexAttribPointer(0, 3, g.FLOAT, false, 24, 0); g.vertexAttribPointer(1, 3, g.FLOAT, false, 24, 12); g.drawArrays(g.TRIANGLES, 0, b.t.length / 6); g.disableVertexAttribArray(1) }
    const glow = b => b.color === 0x35e6ff, bare = b => glow(b) || [0x1f2328, 0x1f6f92, 0x5f9fb6, 0x1b5468].includes(b.color)
    const per = 2 * Math.tan(sc.fov * Math.PI / 360) / (sc.dp || sc.h)
    g.uniform1f(u(M, 'uFar'), 1); g.uniform1f(u(M, 'uReach'), dist)
    // SceneRules.lightRadius and EditorRenderer.lightStrength
    const radius = v => { const R = [], n = v.length / 18, st = Math.max(1, Math.floor(n / 4000)); for (let t = 0; t < n; t += st) { let m = Infinity; for (let c = 0; c < 3; c++) { const a = 18 * t + 6 * c, b = 18 * t + 6 * ((c + 1) % 3); const na = Math.hypot(v[a + 3], v[a + 4], v[a + 5]), nb = Math.hypot(v[b + 3], v[b + 4], v[b + 5]); if (na < .95 || nb < .95) continue; const dn = Math.hypot(v[a + 3] - v[b + 3], v[a + 4] - v[b + 4], v[a + 5] - v[b + 5]); if (dn > .1) m = Math.min(m, Math.hypot(v[a] - v[b], v[a + 1] - v[b + 1], v[a + 2] - v[b + 2]) / dn) } if (m < Infinity) R.push(m) } R.sort((x, y) => x - y); return R.length ? R[R.length >> 1] : Infinity }
    for (const b of sc.bodies) if (glow(b)) { const lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity]; for (let i = 0; i < b.t.length; i += 6) for (let j = 0; j < 3; j++) { lo[j] = Math.min(lo[j], b.t[i + j]); hi[j] = Math.max(hi[j], b.t[i + j]) } b.k = Math.max(sh.least, Math.min(1, radius(b.t) / (len(sub(lo.map((x, j) => (x + hi[j]) / 2), e)) * per) / sh.full)); if (sc.log) console.log(b.file.split('/').pop(), radius(b.t).toFixed(3), b.k.toFixed(2)) }
    const bodies = ps => { for (const b of sc.bodies) { const ln = glow(b) || b.color === 0x1f2328; if (ln !== ps) continue; g.depthMask(!ln); g.uniform1f(u(M, 'uHalo'), ln ? 3 : 0); g.uniform1f(u(M, 'uInflate'), ln ? sh.thin * per : 0); g.uniform4f(u(M, 'uColor'), ...rgb(glow(b) ? sh.GLOW_LINE : b.color), b.color === 0x1f2328 ? sh.dark : ln ? b.k : 1); g.uniform3f(u(M, 'uEmissive'), ...(glow(b) ? rgb(sh.GLOW_CORE) : b.color === 0x1f6f92 ? rgb(sh.BLUE_LIGHT) : b.color === 0x5f9fb6 ? rgb(sh.ICE_LIGHT) : b.color === 0xeef0f3 ? rgb(sh.BRIGHT_LIGHT) : [0, 0, 0])); mesh(b) } }
    { // SceneRules.lamps
      const on = sc.bodies.filter(b => glow(b) && b.t.length), lo = [1e9, 1e9, 1e9], hi = [-1e9, -1e9, -1e9]
      let left = on.map(b => { let k = 0; for (let i = 0; i < b.t.length; i += 6) { if (b.t[i + 2] > b.t[k + 2]) k = i; for (let j = 0; j < 3; j++) { lo[j] = Math.min(lo[j], b.t[i + j]); hi[j] = Math.max(hi[j], b.t[i + j]) } } return [b.t[k], b.t[k + 1], b.t[k + 2]] })
      const R = sh.lampReach * len(sub(hi, lo)), near = (a, b) => len(sub(a, b)) < R, out = []
      while (left.length && out.length < 32) { let best = left[0], m = -1; for (const a of left) { const c = left.filter(b => near(a, b)).length; if (c > m) { m = c; best = a } } const G = left.filter(b => near(best, b)); for (let j = 0; j < 3; j++) out.push(G.reduce((s, b) => s + b[j], 0) / G.length - (j === 2 ? sh.lampDrop * R : 0)); out.push(R); left = left.filter(b => !near(best, b)) }
      if (sc.log) console.log('lamps', out.map(x => x.toFixed(0)).join(' ')); g.uniform1i(u(M, 'uLamps'), out.length / 4); if (out.length) g.uniform4fv(u(M, 'uLamp'), new Float32Array(out)) }
    bodies(false); g.depthMask(true)
    g.cullFace(g.FRONT); g.uniform1f(u(M, 'uFar'), 1); g.uniform1f(u(M, 'uHalo'), 2); g.uniform1f(u(M, 'uInflate'), sh.line * per); g.uniform4f(u(M, 'uColor'), .07, .08, .09, 1)
    for (const b of sc.bodies) if (!bare(b)) mesh(b)
    g.cullFace(g.BACK); g.uniform1f(u(M, 'uInflate'), 0)
    g.depthMask(false); g.uniform1f(u(M, 'uFar'), 1); g.uniform1f(u(M, 'uHalo'), 1); g.uniform3f(u(M, 'uEmissive'), 0, 0, 0)
    for (const b of sc.bodies) if (glow(b)) for (const [d, a] of sh.halo) { g.uniform1f(u(M, 'uInflate'), d * per * b.k); g.uniform4f(u(M, 'uColor'), ...rgb(sh.GLOW_HALO), a * b.k); mesh(b) }
    bodies(true); g.uniform1f(u(M, 'uInflate'), 0)
    g.depthMask(true); g.blendFuncSeparate(g.SRC_ALPHA, g.ONE_MINUS_SRC_ALPHA, g.ONE, g.ONE); g.disable(g.POLYGON_OFFSET_FILL)
    g.useProgram(L); g.uniformMatrix4fv(u(L, 'uViewProj'), false, VP); g.uniformMatrix4fv(u(L, 'uModel'), false, I); g.uniform1f(u(L, 'uScale'), 1); g.uniform1f(u(L, 'uReach'), dist); g.uniform4f(u(L, 'uColor'), ...rgb(sh.STUDIO_INK), sh.wire)
    for (const b of sc.bodies) if (!bare(b) && b.w && b.w.length) { const w = b.w; buf(w); g.enableVertexAttribArray(0); g.vertexAttribPointer(0, 3, g.FLOAT, false, 0, 0); g.drawArrays(g.LINES, 0, w.length / 3) }
    g.uniform4f(u(L, 'uColor'), ...rgb(sh.STUDIO_INK), sh.edge); for (const b of sc.bodies) if (!bare(b) && b.e && b.e.length) { buf(b.e); g.vertexAttribPointer(0, 3, g.FLOAT, false, 0, 0); g.drawArrays(g.LINES, 0, b.e.length / 3) }
    if (g.getError()) console.log('GL error')
  }, { sc, sh })
  await p.screenshot({ path: out }); await b.close()
})()
