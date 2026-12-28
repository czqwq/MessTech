// Run with Node from any directory. The offline preview owns the geometry.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { gzipSync } = require('node:zlib');

const html = fs.readFileSync(path.join(__dirname, 'preview.html'), 'utf8');
// Default to the permanent controller. Only an explicit --legacy can regenerate the original resource.
if (process.argv.slice(2).some(arg => arg !== '--legacy')) throw Error('Usage: node export-blueprint.cjs [--legacy]');
const standard = !process.argv.includes('--legacy');
const expected = standard
    ? { radius: 128, height: 161, blocks: 852191, file: 'tardis-standard.bin.gz', y: 14, z: 41, eye: 71 }
    : { radius: 512, height: 249, blocks: 9836041, file: 'tardis.bin.gz', y: 22, z: 61, eye: 110 };
const geometry = html.slice(html.indexOf('const R=standard?'), html.indexOf('const counts=new Uint32Array'));
const { R, H, WIDTH, SIDE, PLANE, depot, materials, portY, portZ, eye } = vm.runInNewContext(
    'const tau = Math.PI * 2;\n' + geometry +
    '\nbuildRings(); buildHub(); buildCore(); ({R,H,WIDTH,SIDE,PLANE,depot,materials,portY,portZ,eye:hubY(110)})',
    { standard });
if (R !== expected.radius || H !== expected.height || portY !== expected.y || portZ !== expected.z ||
    eye !== expected.eye || materials.length !== 27) throw Error('Geometry does not match the controller');
const counts = Array(materials.length).fill(0);
const bytes = Buffer.alloc(WIDTH * WIDTH + 3 * expected.blocks);
let pos = 0;
// Z major, X minor. Per column: one run count, then (first Y, last Y inclusive, material) triples.
for (let z = 0; z < WIDTH; z++) {
    for (let x = 0; x < WIDTH; x++) {
        const start = pos++;
        const i = (x >> 4) + (z >> 4) * SIDE;
        const j = (x & 15) | ((z & 15) << 4);
        let last = 0;
        for (let y = 0; y < H; y += 16) {
            const cell = depot[i + (y >> 4) * PLANE];
            if (!cell) { last = 0; continue; }
            for (let dy = 0; dy < 16 && y + dy < H; dy++) {
                const id = cell.data[j | (dy << 8)] & 63;
                if (id) {
                    counts[id]++;
                    if (last === id) bytes[pos - 2]++;
                    else {
                        bytes[start]++;
                        bytes[pos++] = y + dy;
                        bytes[pos++] = y + dy;
                        bytes[pos++] = id;
                    }
                }
                last = id;
            }
        }
    }
}
const total = counts.reduce((a, b) => a + b);
if (total !== expected.blocks || counts.slice(22).join() !== '1,1,2,1,1') {
    throw Error('Geometry changed. Update the in-game format and tests before exporting.');
}
const header = Buffer.alloc(12);
header.write('TDB1');
header.writeUInt32BE(total, 4);
header.writeUInt32BE(pos, 8);
const packed = gzipSync(Buffer.concat([header, bytes.subarray(0, pos)]), { level: 9 });
const target = path.resolve(__dirname, '../../src/main/resources/assets/messtech/structures', expected.file);
fs.mkdirSync(path.dirname(target), { recursive: true });
fs.writeFileSync(target, packed);
console.log({ counts, total, bytes: pos, compressed: packed.length });
