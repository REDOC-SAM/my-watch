# Reads the finished face files back, draws both clocks for every minute of a day the way the watch does,
# and compares them with the right times (worked out with real dates) drawn on their own.  Usage: check.py outdir 0|1 part parts
import sys, datetime, dump, show, make
from PIL import Image, ImageChops
aod, part, parts = map(int, sys.argv[2:5]); B = [(t, x, y, fr) for t, x, y, sp, fr, me in dump.blocks(open(sys.argv[1] + '/' + ['colour', 'aod'][aod] + '.bin', 'rb').read())]
assert len({b[0] for b in B}) == len(B), 'a kind comes twice'
assert all(b[1] % 2 == 0 and b[3][0].size[0] % 2 == 0 for b in B), 'odd'
box = (50, 90, 366, 344); W = box[2] - box[0], box[3] - box[1]; L = make.look(aod); I, V = make.ONE, make.TWO; bad = n = 0; seen = {}
clocks = [(b[0], b[1] - box[0], b[2] - box[1], b[3]) for b in B if b[0] in (5, 16, 57, 58, 59, 60)]; ink = {}
def put(im, *k):   # every text is drawn once and kept
    if k not in ink: ink[k] = make.Pic().text(*k[:-1], rows=k[-1]).im.crop(box)
    im.alpha_composite(ink[k])
off = datetime.timedelta(hours=12, minutes=30)
for t in range(part, 1440, parts):
    i = datetime.datetime(2026, 12, 28, t // 60, t % 60); v = i - off; h, hv = (i.hour - 1) % 12 + 1, (v.hour - 1) % 12 + 1; half = lambda q: 'PM' if q.hour > 11 else 'AM'
    p = Image.new('RGBA', W, 'black'); r = int(i.minute > 29); big = L['big']
    for D, hh, m, c, rows in ((I, h, i.minute, L['white'], (None, None)), (V, hv, v.minute, L['two'], (r, 0))):
        for k, d, q in (('tens', hh // 10, rows[0]), ('ones', hh % 10, rows[0]), ('m10', m // 10, rows[1]), ('m1', m % 10, rows[1])):
            if k != 'tens' or d: put(p, D[k], D['y'], str(d), D['size'], big, c, 'mm', q)
    put(p, 233, 224, half(i), 18, 600, L['grey'], 'mm', None)
    s = 2 if h == 12 else 1 if h == 2 else 0; seen[s] = seen.get(s, 0) + 1; put(p, *make.SPOTS[s], half(v), 18, 600, L['half' if s == 2 else 'grey'], 'mm', r if s == 2 else None)
    e = ImageChops.difference(show.draw(clocks, i.hour, i.minute, {}, W), p.convert('RGB')).convert('L').point(lambda a: 255 if a > 24 else 0).getbbox(); n += 1
    if e: bad += 1; bad < 4 and print('WRONG at', i.time(), 'the second clock', v.time(), 'where', e)
print(['colour', 'aod'][aod], 'times checked', n, 'AM/PM places', seen, 'wrong', bad)
