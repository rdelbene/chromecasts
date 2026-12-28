from PIL import Image, ImageDraw
def art(size, full):
    S = 4 * size; k = S / 108; im = Image.new('RGBA', (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    if full: d.rounded_rectangle([0, 0, S - 1, S - 1], S * .22, fill='#12161C'); z = 1.3
    else: z = 1
    f = lambda v: (54 + (v - 54) * z) * k
    c = lambda x, y, r, col: d.ellipse([f(x - r), f(y - r), f(x + r), f(y + r)], fill=col)
    d.rounded_rectangle([f(40), f(25), f(68), f(83)], 13 * k * z, fill='#EDEFF2')
    c(54, 39, 10.5, '#36404E'); c(54, 39, 4.2, '#F2B45A')
    for x in (47.5, 60.5):
        for y in (57, 69): c(x, y, 3.6, '#F2B45A' if (x, y) == (60.5, 57) else '#36404E')
    return im.resize((size, size), Image.LANCZOS)
import os
for n, m in (('mdpi', 1), ('hdpi', 1.5), ('xhdpi', 2), ('xxhdpi', 3), ('xxxhdpi', 4)):
    p = f'res/mipmap-{n}'; os.makedirs(p, exist_ok=True); art(int(48 * m), True).save(p + '/icon.png'); art(int(108 * m), False).save(p + '/icon_front.png')
