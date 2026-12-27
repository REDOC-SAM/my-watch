# Writes a watch face file. A block = (type, x, y, [pictures]); pictures in a block share one size.
import struct, zlib
def lz4(d):
    """Plain LZ4 block packer (greedy, last 5 bytes literal, last match starts 12+ before the end)."""
    n = len(d); o = bytearray(); a = i = 0; seen = {}
    def put(lit, off=0, m=0):
        l = len(lit); k = max(0, m - 4); o.append((min(l, 15) << 4) | (min(k, 15) if m else 0))
        for v in ([l - 15] if l >= 15 else []): o.extend(b'\xff' * (v // 255)); o.append(v % 255)
        o.extend(lit)
        if m:
            o.extend(struct.pack('<H', off))
            if k >= 15: o.extend(b'\xff' * ((k - 15) // 255)); o.append((k - 15) % 255)
    while i < n - 12:
        q = d[i:i + 4]; j = seen.get(q, -1); seen[q] = i
        if j < 0 or i - j > 65535: i += 1; continue
        m = 4; top = n - 5 - i
        while m + 64 <= top and d[j + m:j + m + 64] == d[i + m:i + m + 64]: m += 64
        while m < top and d[j + m] == d[i + m]: m += 1
        put(d[a:i], i - j, m)
        for k in range(i + 1, min(i + m, n - 12), 1 if m < 64 else 7): seen[d[k:k + 4]] = k
        i += m; a = i
    put(d[a:]); return bytes(o)
def pack(im, solid):
    """solid: 2 bytes a pixel, no see-through. Otherwise 3 bytes a pixel with see-through."""
    o = bytearray()
    if solid:
        for r, g, b in im.convert('RGB').getdata(): o += struct.pack('<H', (r * 31 + 127) // 255 << 11 | (g * 63 + 127) // 255 << 5 | (b * 31 + 127) // 255)
    else:
        for r, g, b, a in im.convert('RGBA').getdata(): o += ((a * 63 + 127) // 255 << 18 | (r * 63 + 127) // 255 << 12 | (g * 63 + 127) // 255 << 6 | (b * 63 + 127) // 255).to_bytes(3, 'little')
    return bytes(o)
def build(face_id, blocks, aod):
    """Blocks are kept in the given order (= drawing order). Same picture lists are stored once."""
    at = 24 + 24 * len(blocks) + 2; heads = b''; body = b''; done = {}
    for t, x, y, pics in blocks:
        w, h = pics[0].size; assert w % 2 == 0 and x % 2 == 0, (t, x, w, 'the watch leaves out pictures with an odd width or left edge'); assert all(p.size == (w, h) for p in pics) and x >= 0 and y >= 0 and x + w <= 466 and y + h <= 466, (t, x, y, w, h)
        solid = t in (10, 17, 32); key = (solid, w, h, b''.join(p.convert('RGBA').tobytes() for p in pics))
        if key not in done:
            done[key] = at
            for p in pics:
                z = lz4(pack(p, solid)); f = struct.pack('<IHHBBHI', at, w, h, 0 if solid else 1, 2 if solid else 3, 0, len(z)) + b'\x02\x01\0\0' + z; body += f; at += len(f)
        heads += struct.pack('<HHIHHHHBB', t, w, done[key], h, x, y, 0, len(pics), 0) + bytes(6)
    rest = heads + b'\0\0' + body; assert len(rest) + 24 <= 679936
    return struct.pack('<IIIHH', face_id, len(rest), zlib.crc32(rest), 466, 466) + bytes([0, 1, 255, 4, len(blocks), 255, 1 if aod else 255, 255]) + rest
