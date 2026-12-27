# Draws a face the way the watch does: blocks in order, see-through pictures over what is there, and of a kind that comes twice only the last one.
from PIL import Image
def draw(blocks, h24, m, v, size=(466, 466)):
    im = Image.new('RGBA', size, (0, 0, 0, 255)); h = (h24 - 1) % 12 + 1; n = {57: h // 10, 58: h % 10, 59: m // 10, 60: m % 10}
    last = {b[0]: i for i, b in enumerate(blocks)}
    for i, (t, x, y, pics) in enumerate(blocks):
        if last[t] != i and t != 16: continue
        w = pics[0].size[0]
        if t == 10: continue
        if t in n: s = [3 + n[t]]
        elif t == 4: s = [3 + h // 10, 3 + h % 10]
        elif t == 5: s = [3 + m // 10, 3 + m % 10]
        elif t == 13: s = [3 + int(c) for c in '%02d' % v['day']]
        elif t == 21: q = v['temp'] & 255; q -= 256 if q > 127 else 0; s = [None if c == ' ' else 0 if c == '-' else 3 + int(c) for c in str(q).rjust(4)]  # one signed byte, right-aligned in FOUR places
        elif t == 15: s = [7 + v['week']]
        elif t == 16: s = [2 + (h24 >= 12)]
        elif t == 20: s = [v['weather']]
        elif t == 32: s = [v['steps']]
        else: s = [0]
        for j, k in enumerate(s):
            if k is None: continue
            p = pics[k].convert('RGBA'); im.alpha_composite(p, (x + j * w, y))
    return im.convert('RGB')
