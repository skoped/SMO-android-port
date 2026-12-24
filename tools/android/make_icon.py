"""The app's launcher icon, drawn here (clean flat placeholder art, nothing from the game): an adaptive icon, a
simple coral ring with a mint dot on a deep plum field. Easy to swap: change the two colours / the drawing in
background() and foreground() below, or put your own picture on it.

    python tools/android/make_icon.py [out_res_dir]       # default build/android/res

SMO_ICON=<picture> (any PNG with transparency) puts that picture in the middle instead of the ring: a private
build's own icon. The picture is the builder's own and stays out of this repository.

Writes mipmap-<density>/ic_launcher_background.png and ic_launcher_foreground.png (108 dp each),
drawable/ic_launcher_monochrome.xml and mipmap-anydpi-v26/ic_launcher.xml; tools/android/build_apk.py compiles them
with aapt2. Also icon_preview.png (512 px, the round mask a launcher puts on it) beside the folder.

The themed icon (Android 13+ "Themed icons") is <monochrome> in ic_launcher.xml: one vector drawable made from
tools/android/ic_launcher_monochrome.svg (the refined Cappy mark: a single flat path, transparent background). The
launcher tints that layer with the wallpaper colours, so the svg is only the shape.
"""
import os
import re
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

DENSITIES = {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}   # 108 dp in pixels
SS = 1728                                                                             # drawn at 4x xxxhdpi, scaled down

PLUM_TOP = (38, 27, 44)          # deep plum field, slightly lighter at the top
PLUM_LOW = (20, 16, 22)
CORAL = (255, 180, 172)          # primary accent (the launcher's ACCENT)
MINT = (156, 217, 195)           # second accent (the launcher's ACCENT2)


def background():
    """Flat deep plum field with one soft tonal circle behind the mark."""
    img = Image.new('RGB', (SS, SS))
    px = img.load()
    for y in range(SS):
        t = y / (SS - 1)
        c = tuple(int(PLUM_TOP[i] + (PLUM_LOW[i] - PLUM_TOP[i]) * t) for i in range(3))
        for x in range(SS):
            px[x, y] = c
    glow = Image.new('L', (SS, SS), 0)
    ImageDraw.Draw(glow).ellipse([SS * 0.14, SS * 0.14, SS * 0.86, SS * 0.86], fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(SS * 0.05))
    img = Image.composite(Image.new('RGB', (SS, SS), (62, 44, 66)), img, glow)
    return img


def foreground():
    """A bold coral ring (a nod to the 'O' of Odyssey) with a small mint dot in its upper right, drawn flat."""
    img = Image.new('RGBA', (SS, SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cx = cy = SS * 0.5
    r = SS * 0.235
    w = SS * 0.082
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=CORAL + (255,))
    d.ellipse([cx - r + w, cy - r + w, cx + r - w, cy + r - w], fill=(0, 0, 0, 0))
    dr = SS * 0.056
    dx, dy = SS * 0.685, SS * 0.315
    d.ellipse([dx - dr, dy - dr, dx + dr, dy + dr], fill=MINT + (255,))
    return img


def picture_foreground(path):
    """The builder's own picture, fitted into the middle of the icon (the 66 dp a launcher's mask never cuts), with a
    soft shadow."""
    pic = Image.open(path).convert('RGBA')
    if pic.getchannel('A').getextrema()[0] == 255:                         # no transparency: the white around it goes
        rgb = pic.convert('RGB')
        for corner in [(0, 0), (rgb.width - 1, 0), (0, rgb.height - 1), (rgb.width - 1, rgb.height - 1)]:
            if min(rgb.getpixel(corner)) > 235:
                ImageDraw.floodfill(rgb, corner, (255, 0, 255), thresh=40)
        key = Image.eval(ImageChops.difference(rgb, Image.new('RGB', rgb.size, (255, 0, 255))).convert('L'), lambda v: 255 if v > 24 else 0)
        pic.putalpha(key.filter(ImageFilter.MinFilter(3)).filter(ImageFilter.GaussianBlur(0.7)))
    box = SS * 0.56
    k = box / max(pic.size)
    pic = pic.resize((max(1, int(pic.width * k)), max(1, int(pic.height * k))), Image.LANCZOS)
    img = Image.new('RGBA', (SS, SS), (0, 0, 0, 0))
    at = ((SS - pic.width) // 2, (SS - pic.height) // 2)
    shadow = Image.new('L', (SS, SS), 0)
    shadow.paste(pic.getchannel('A').point(lambda v: v * 0.45), (at[0], at[1] + int(SS * 0.02)))
    img.alpha_composite(Image.merge('RGBA', [Image.new('L', (SS, SS), 10)] * 3 + [shadow.filter(ImageFilter.GaussianBlur(SS * 0.015))]))
    img.alpha_composite(pic, at)
    return img


def monochrome_vector(svg_path):
    """The themed-icon layer: Android vector drawable with the paths of the monochrome svg (white, tinted by the launcher)."""
    if not os.path.isfile(svg_path):
        raise SystemExit('themed icon source missing: %s' % svg_path)
    paths = re.findall(r'<path\b[^>]*\bd="([^"]+)"', open(svg_path, encoding='utf-8').read())
    if not paths:
        raise SystemExit('no path in %s' % svg_path)
    body = ''.join('    <path\n        android:fillColor="#FFFFFFFF"\n        android:fillType="evenOdd"\n'
                   '        android:pathData="%s" />\n' % d for d in paths)
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Generated by tools/android/make_icon.py from tools/android/ic_launcher_monochrome.svg. Do not edit here. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp"\n'
            '    android:height="108dp"\n'
            '    android:viewportWidth="108"\n'
            '    android:viewportHeight="108">\n' + body + '</vector>\n')


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, '..', '..', 'build', 'android', 'res')
    pic = os.environ.get('SMO_ICON')
    bg, fg = background(), picture_foreground(pic) if pic else foreground()
    for name, px in DENSITIES.items():
        d = os.path.join(out, 'mipmap-' + name)
        os.makedirs(d, exist_ok=True)
        bg.resize((px, px), Image.LANCZOS).save(os.path.join(d, 'ic_launcher_background.png'))
        fg.resize((px, px), Image.LANCZOS).save(os.path.join(d, 'ic_launcher_foreground.png'))
    d = os.path.join(out, 'drawable')
    os.makedirs(d, exist_ok=True)
    open(os.path.join(d, 'ic_launcher_monochrome.xml'), 'w', encoding='utf-8').write(
        monochrome_vector(os.path.join(here, 'ic_launcher_monochrome.svg')))
    d = os.path.join(out, 'mipmap-anydpi-v26')
    os.makedirs(d, exist_ok=True)
    open(os.path.join(d, 'ic_launcher.xml'), 'w', encoding='utf-8').write(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@mipmap/ic_launcher_background" />\n'
        '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
        '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
        '</adaptive-icon>\n')
    prev = bg.convert('RGBA')                                              # what a round launcher mask shows (72 of 108 dp)
    prev.alpha_composite(fg)
    m = SS * 18 // 108
    prev = prev.crop((m, m, SS - m, SS - m)).resize((512, 512), Image.LANCZOS)
    mask = Image.new('L', (2048, 2048), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, 2047, 2047], fill=255)
    prev.putalpha(mask.resize((512, 512), Image.LANCZOS))
    prev.save(os.path.join(out, '..', 'icon_preview.png'))
    print('icon: %s' % os.path.abspath(out))


if __name__ == '__main__':
    main()
