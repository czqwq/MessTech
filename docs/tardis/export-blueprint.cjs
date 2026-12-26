// Run with Node from any directory. The offline preview owns the geometry.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const { gzipSync } = require('node:zlib');

const html = fs.readFileSync(path.join(__dirname, 'preview.html'), 'utf8');
const geometry = html.slice(html.indexOf('const R=512,'), html.indexOf('const counts=new Uint32Array'));
const { R, H, WIDTH, SIDE, PLANE, depot, materials } = vm.runInNewContext(
    'const tau = Math.PI * 2;\n' + geometry +
    '\nbuildRings(); buildHub(); buildCore(); ({R,H,WIDTH,SIDE,PLANE,depot,materials})');
const counts = Array(materials.length).fill(0);
const bytes = Buffer.alloc(WIDTH * WIDTH + 3 * 9836041);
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
if (total !== 9836041 || R !== 512 || H !== 249 || materials.length !== 27) {
    throw Error('Geometry changed. Update the in-game format and tests before exporting.');
}
const header = Buffer.alloc(12);
header.write('TDB1');
header.writeUInt32BE(total, 4);
header.writeUInt32BE(pos, 8);
const packed = gzipSync(Buffer.concat([header, bytes.subarray(0, pos)]), { level: 9 });
const target = path.resolve(__dirname, '../../src/main/resources/assets/messtech/structures/tardis.bin.gz');
fs.mkdirSync(path.dirname(target), { recursive: true });
fs.writeFileSync(target, packed);
console.log({ counts, total, bytes: pos, compressed: packed.length });
