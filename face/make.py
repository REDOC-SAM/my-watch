# Builds the colour face and its always-on twin.  Usage: make.py outdir 0|1
# Rules learned on the real watch: even widths and left edges only (facefile.py checks); few and small pictures (at 7:00 the always-on
# face lost its two biggest, 200 KB each, when hour and minutes changed together); the "temperature" is one signed byte (975 came out as 49).
import sys, os
from PIL import Image, ImageDraw, ImageFont, ImageChops
import facefile
OUT = sys.argv[1] if len(sys.argv) > 1 else ''; K = 4
FONT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../app/src/main/res/font/rounded.ttf'); fonts = {}
def font(size, w):
    if (size, w) not in fonts:
        f = ImageFont.truetype(FONT, size * K); f.set_variation_by_axes([w if a['maximum'] > 300 else a['default'] for a in f.get_variation_axes()]); fonts[size, w] = f
    return fonts[size, w]
BLACK = (0, 0, 0, 255)
class Pic:
    """A see-through picture the size of the screen. rows 0 or 1 = only every other line of the screen: two texts can so share one
    place, and a later picture blacks out the lines of the wrong one."""
    def __init__(s): s.im = Image.new('RGBA', (466, 466), (0, 0, 0, 0))
    def mask(s, x, y, t, size, wt, a='mm', rows=None):
        r = size * max(1, len(t)); b = [int(x) - r, int(y) - size, int(x) + r, int(y) + size]
        m = Image.new('L', (2 * r * K, 2 * size * K), 0); ImageDraw.Draw(m).text(((x - b[0]) * K, (y - b[1]) * K), t, font=font(size, wt), fill=255, anchor=a)
        o = Image.new('L', (466, 466), 0); o.paste(m.resize((2 * r, 2 * size), Image.BOX), b[:2])
        return ImageChops.multiply(o, LINES[rows]) if rows is not None else o
    def text(s, x, y, t, size, wt, c, a='mm', rows=None):
        l = Image.new('RGBA', (466, 466), c + '00'); l.putalpha(s.mask(x, y, t, size, wt, a, rows))
        s.im = Image.composite(Image.alpha_composite(s.im, l), l, s.im.getchannel('A').point(lambda v: 255 if v else 0)); return s
    def hide(s, x, y, w, h, rows=None):
        m = Image.new('L', (466, 466), 0); m.paste(255, (x, y, x + w, y + h)); s.im.paste(BLACK, (0, 0), ImageChops.multiply(m, LINES[rows]) if rows is not None else m); return s
LINES = [Image.new('L', (466, 466), 0) for _ in (0, 1)]
for y in range(466): LINES[y % 2].paste(255, (0, y, 466, y + 1))
GYM = ['PUSH', 'PULL', 'LEGS', 'UPPER', 'LOWER', 'REST', 'DONE']   # FaceData.java sends: place here + 7 x (0 left, 1 over, + 2 when in hundreds); 28 to 33 = amount not known
ONE = dict(tens=84, ones=142, colon=193, m10=244, m1=316, y=152, size=118)      # the first clock, "6:58" stands in the middle
TWO = dict(tens=161, ones=189, colon=214, m10=241, m1=277, y=288, size=58)      # the second clock, the same
SPOTS = (233, 328), (195, 328), (157, 328)   # the second clock's AM / PM: usual, the first clock's 2 o'clock, the first clock's 12 o'clock
MONEY = 228   # left edge of the four places of the number; its two digits stand in the last two
BAR = 92, 244, 374, 252
def bar(p, tenths, on, off, aod):
    """The steps line; on the always-on face thinner."""
    w, h = BAR[2] - BAR[0], BAR[3] - BAR[1]; t = 3 if aod else 6; im = Image.new('RGB', (w * K, h * K)); d = ImageDraw.Draw(im); y = (h - t) * K // 2
    d.rounded_rectangle([0, y, w * K - 1, y + t * K - 1], t * K // 2, fill=off)
    if tenths: d.rounded_rectangle([0, y, w * K * tenths // 10 - 1, y + t * K - 1], t * K // 2, fill=on)
    p.im.paste(im.resize((w, h), Image.BOX), BAR[:2]); return p
def look(aod):
    if aod: return dict(white='#8C9296', grey='#5C6266', two='#C6CDD2', half='#858C91', orange='#5C6266', left='#5C6266', over='#5C6266', steps='#5C6266', track='#000000', big=400)
    return dict(white='#FFFFFF', grey='#A9B2B4', two='#BFE0FF', half='#EEF2F3', orange='#FFB454', left='#4FD39A', over='#FF5A4F', steps='#FFB454', track='#23292C', big=600)   # two and half: brighter, because only every other line is lit
def face(aod):
    L = look(aod); big = L['big']; B = []; order = '-./0123456789:'
    def add(t, pics):  # only the part of the pictures that is used, on even edges
        b = [p.im.getbbox() for p in pics if p.im.getbbox()]; b = min(q[0] for q in b) & ~1, min(q[1] for q in b), max(q[2] for q in b) + 1 & ~1, max(q[3] for q in b)
        B.append((t, b[0], b[1], [p.im.crop(b) for p in pics]))
    def pool(f): return [f(int(c)) if c.isdigit() else Pic() for c in order]
    def cells(t, x, y, w, h, f): B.append((t, x, y, [f(c).im.crop((0, 0, w, h)) for c in order]))
    # --- what never changes
    bg = Pic(); bg.im.paste(BLACK, (0, 0, 466, 466)); bar(bg, 0, L['track'], L['track'], aod)
    bg.text(ONE['colon'], ONE['y'], ':', ONE['size'], big, L['white']).text(TWO['colon'], TWO['y'], ':', TWO['size'], big, L['two'], rows=0).text(160, 398, 'gym', 16, 600, L['grey'])
    B.append((17, 0, 0, [bg.im]))
    # --- steps: the line between the clocks fills from left to right, 0 to 100 % of the goal in tenths (a ring made the edge of the screen look thicker)
    B.append((32, BAR[0], BAR[1], [bar(Pic(), i, L['steps'], L['track'], aod).im.crop((BAR[0], BAR[1], BAR[2], BAR[3])) for i in range(11)]))
    # --- date
    days = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT']
    add(15, [Pic().text(238, 66, s, 24, 600, L['grey'], 'rm') for s in days * 2])
    cells(13, 246, 52, 16, 28, lambda c: Pic().text(8, 14, c, 24, 600, L['grey']) if c.isdigit() else Pic())
    # --- both clocks. the second clock = the first clock minus 12 h 30: "hour - 1" (minutes below 30) is on the even lines, "hour" on the odd lines of the same place;
    # the picture of the first clock's minute tens comes last and blacks out the wrong lines.
    # AM / PM is the other half of the day than the first clock, except from 12:00 to 12:29.
    vt, vo = TWO['tens'], TWO['ones']; TOP, TALL = 262, 52; HX, HW = vt - 14, vo + 18 - vt + 14
    def one(p, k, n): return p.text(ONE[k], ONE['y'], str(n), ONE['size'], big, L['white'])
    def two(p, k, n, rows=0): return p.text(TWO[k], TWO['y'], str(n), TWO['size'], big, L['two'], rows=rows)
    def no(p, i, rows=None): return p.hide(SPOTS[i][0] - 18, SPOTS[i][1] - 10, 36, 20, rows)
    def ampm(i):
        p = Pic().text(233, 224, ('AM', 'PM')[i], 18, 600, L['grey']); same, other = ('AM', 'PM')[i], ('PM', 'AM')[i]
        for k in (0, 1): p.text(*SPOTS[k], other, 18, 600, L['grey'])
        return p.text(*SPOTS[2], same, 18, 600, L['half'], rows=0).text(*SPOTS[2], other, 18, 600, L['half'], rows=1)
    add(16, [ampm(0), ampm(1)] * 2)
    def h10(n):
        p = Pic()
        if n == 1: one(p, 'tens', 1); two(p, 'tens', 1, 0); two(p, 'ones', 0, 0); two(p, 'tens', 1, 1); no(p, 1)
        else: no(p, 2)
        if n == 0: two(p, 'ones', 2, 0)
        return p
    def h1(n):
        p = one(Pic(), 'ones', n); cut = vo - 17
        if n == 1: two(p.hide(HX, TOP, cut - HX, TALL, 0), 'tens', 1, 0)
        elif n == 2: two(p.hide(cut, TOP, HX + HW - cut, TALL, 0), 'ones', 1, 0)
        else: two(p.hide(HX, TOP, HW, TALL, 0), 'ones', (n - 1) % 10, 0)
        two(p, 'ones', n, 1)
        return no(p, 0) if n == 2 else no(no(p, 1), 2)
    def m10(n): p = Pic(); e = n < 3; p.hide(HX, TOP, HW, TALL, 1 if e else 0); no(p, 2, 1 if e else 0); return two(p, 'm10', (n + 3) % 6 if n < 6 else n)
    def m1(n): return two(Pic(), 'm1', n)
    # the first clock's minutes are a double block of their own (kind 5: two places side by side), so that the second clock's pictures can stay small
    B.append((5, 208, 104, [(Pic().text(36, ONE['y'] - 104, c, ONE['size'], big, L['white']) if c.isdigit() else Pic()).im.crop((0, 0, 72, 94)) for c in order]))
    for t, f in ((57, h10), (58, h1), (60, m1), (59, m10)): add(t, pool(f))
    # --- from the phone. The number's two digits are holes in black, so the colour behind them shows: red over, green left. Zeros are added here (tens or hundreds).
    def phone(i):
        p = Pic()
        if i > 33: return p
        g, m = i % 7, i // 7; w = GYM[g]; p.text(160, 372, w, 34 if len(w) < 5 else 28, big, L['orange'])
        if m == 4: return p.text(306, 398, '\u20b9 ?', 16, 600, L['grey'])
        c = L['over' if m % 2 else 'left']; z = 1 + m // 2; p.im.paste(c, (MONEY + 44, 354, MONEY + 88, 390))
        for k in range(z): p.text(MONEY + 99 + 22 * k, 372, '0', 34, big, c)
        return p.text(MONEY + 66 + 11 * z, 398, '\u20b9 over' if m % 2 else '\u20b9 left', 16, 600, L['grey'] if aod or m % 2 == 0 else c)
    add(20, [phone(i) for i in range(34)])
    def hole(c):
        p = Pic(); a = Image.new('L', (466, 466), 255)
        if c.isdigit(): a = ImageChops.invert(p.mask(11, 18, c, 34, big))
        p.im = Image.new('RGBA', (466, 466), BLACK); p.im.putalpha(a); return p
    cells(21, MONEY, 354, 22, 36, hole)
    s = {t: p[0].size[0] * p[0].size[1] * (2 if t in (17, 32) else 3) // 1024 for t, x, y, p in B}; print('always-on' if aod else 'colour', 'KB in memory per kind', s, 'all', sum(s.values()))
    return B
if __name__ == '__main__':
    import show
    os.makedirs(OUT, exist_ok=True); aod = int(sys.argv[2]); A = face(aod)
    prev = show.draw(A, 10, 8, dict(week=1, day=28, steps=7, weather=0, temp=64)).resize((298, 298), Image.LANCZOS); p = Image.new('RGB', (382, 298)); p.paste(prev, (42, 0))
    A.insert(1, (10, 0, 0, [p])); b = facefile.build([17999001, 11599001][aod], A, aod); n = OUT + '/' + ['colour', 'aod'][aod] + '.bin'; open(n, 'wb').write(b); print(n, len(b), 'bytes')
