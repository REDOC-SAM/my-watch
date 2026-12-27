# Unpacks the pictures of a face file into one contact sheet per block. Usage: dump.py file.bin outdir   (needs lz4 or the small decoder below)
import sys, struct, os
from PIL import Image
def unlz4(b, n):
    o = bytearray(); i = 0
    while i < len(b):
        t = b[i]; i += 1; l = t >> 4
        if l == 15:
            while True:
                x = b[i]; i += 1; l += x
                if x != 255: break
        o += b[i:i + l]; i += l
        if i >= len(b): break
        d = b[i] | b[i + 1] << 8; i += 2; m = t & 15
        if m == 15:
            while True:
                x = b[i]; i += 1; m += x
                if x != 255: break
        m += 4; s = len(o) - d
        if d >= m: o += o[s:s + m]
        else:
            for k in range(m): o.append(o[s + k])
    assert len(o) == n, (len(o), n); return bytes(o)
def frame(b, a):
    st, w, h, fl, me, _, sz = struct.unpack_from('<IHHBBHI', b, a); tail = b[a + 16:a + 20]; bpp = 3 if me == 3 else 2
    raw = unlz4(b[a + 20:a + 20 + sz], w * h * bpp); px = bytearray()
    if me == 3:
        for i in range(0, len(raw), 3):
            v = raw[i] | raw[i + 1] << 8 | raw[i + 2] << 16; px += bytes(((v >> 12 & 63) * 255 // 63, (v >> 6 & 63) * 255 // 63, (v & 63) * 255 // 63, (v >> 18) * 255 // 63))
    else:
        for i in range(0, len(raw), 2):
            v = raw[i] | raw[i + 1] << 8; px += bytes(((v >> 11) * 255 // 31, (v >> 5 & 63) * 255 // 63, (v & 31) * 255 // 31, 255))
    return Image.frombytes('RGBA', (w, h), bytes(px)), a + 20 + sz, (st == a, fl, me, tail.hex())
def blocks(b):
    for i in range(b[20]):
        t, w, a, h, x, y, sp = struct.unpack_from('<HHIHHHH', b, 24 + i * 24); n = b[24 + i * 24 + 16]; fr = []; metas = set()
        for _ in range(n): im, a, me = frame(b, a); fr.append(im); metas.add(me)
        yield t, x, y, sp, fr, metas
if __name__ == '__main__':
    b = open(sys.argv[1], 'rb').read(); os.makedirs(sys.argv[2], exist_ok=True)
    for t, x, y, sp, fr, metas in blocks(b):
        w, h = fr[0].size; print(t, len(fr), w, h, '@', x, y, metas)
        s = Image.new('RGBA', ((w + 4) * min(len(fr), 14), (h + 4) * -(-len(fr) // 14)), '#446')
        for i, f in enumerate(fr): s.paste(f, (i % 14 * (w + 4), i // 14 * (h + 4)), f)
        s.save('%s/%02d.png' % (sys.argv[2], t))
