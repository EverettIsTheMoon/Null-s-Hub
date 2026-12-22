// adds a light version of every person for far away: the same points, fewer triangles. node lod.mjs
import fs from 'fs'; import { MeshoptSimplifier as S } from '../mo/node_modules/meshoptimizer/index.js';
await S.ready;
for (let i = 0; i < 9; i++) {
  const f = `${import.meta.dirname}/out/${i}.bin`, b = fs.readFileSync(f), n = b.readUInt32LE(0), H = JSON.parse(b.subarray(4, 4 + n)); if (H.groups1) { console.log(i, 'has it'); continue; }
  const get = (k, T) => { const [o, l] = H.bufs[k], c = new Uint8Array(b.subarray(4 + n + o, 4 + n + o + l)); return new T(c.buffer); }, P = Float32Array.from(get('pos', Int16Array), x => x / 16000), ix = get('ix', Uint16Array), out = [], gs = []; let s = 0;
  H.groups.forEach((c, g) => { const [r, e] = S.simplify(Uint32Array.from(ix.subarray(s, s + c)), P, 3, Math.floor(c * [0.3, 0.22, 0.6][g] / 3) * 3, 0.02, ['LockBorder']); s += c; gs.push(r.length); out.push(...r); });
  const body = b.subarray(4 + n), pad = (4 - body.length % 4) % 4; H.groups1 = gs; H.bufs.ix1 = [body.length + pad, out.length * 2];
  let j = Buffer.from(JSON.stringify(H)); j = Buffer.concat([j, Buffer.alloc((4 - j.length % 4) % 4, 32)]); const h = Buffer.alloc(4); h.writeUInt32LE(j.length);
  fs.writeFileSync(f, Buffer.concat([h, j, body, Buffer.alloc(pad), Buffer.from(Uint16Array.from(out).buffer)])); console.log(i, ix.length / 3, '->', out.length / 3, new Set(out).size, 'points of', H.nv);
}
