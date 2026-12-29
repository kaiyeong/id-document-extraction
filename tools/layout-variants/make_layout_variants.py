#!/usr/bin/env python3
"""
Make layout variants of a passport data-page image, to test that MRZ detection does not
depend on where the passport sits in the frame (phone photos have margins, backgrounds
and slight rotation).  Fictional specimen data only.

    python3 make_layout_variants.py samples/korea_datapage.png samples/synthetic_passport_mys_valid.png

Writes samples/variants/<name>__<variant>.png
"""
import os, sys
from PIL import Image

def place(page, canvas_size, bg, pos=None, scale=1.0, angle=0):
    page = page.convert("RGB")
    if scale != 1.0:
        page = page.resize((int(page.width * scale), int(page.height * scale)), Image.LANCZOS)
    if angle:
        page = page.rotate(angle, expand=True, resample=Image.BICUBIC, fillcolor=bg)
    canvas = Image.new("RGB", canvas_size, bg)
    if pos is None:
        pos = ((canvas_size[0] - page.width) // 2, (canvas_size[1] - page.height) // 2)
    canvas.paste(page, pos)
    return canvas

WHITE, GREY, DARK = (255, 255, 255), (170, 170, 170), (60, 60, 60)
PORTRAIT, LANDSCAPE = (1200, 1600), (1600, 1200)

def variants(page):
    w = page.width
    s = 0.85 * 1000 / w               # page about 85% of a 1200 px wide frame ... computed below per image
    big = 1000 / w
    return {
        "center_white_portrait": dict(canvas_size=PORTRAIT, bg=WHITE, scale=big),
        "top_left_grey":        dict(canvas_size=PORTRAIT, bg=GREY, pos=(40, 40), scale=big),
        "bottom_white":         dict(canvas_size=PORTRAIT, bg=WHITE, pos=(100, 1600 - int(page.height * big) - 40), scale=big),
        "rot_plus4_grey":       dict(canvas_size=PORTRAIT, bg=GREY, scale=big, angle=4),
        "rot_minus4_dark":      dict(canvas_size=PORTRAIT, bg=DARK, scale=big, angle=-4),
        "small_in_frame_white": dict(canvas_size=PORTRAIT, bg=WHITE, scale=700 / w),
        "landscape_grey":       dict(canvas_size=LANDSCAPE, bg=GREY, scale=1200 / w),
    }

def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    os.makedirs("samples/variants", exist_ok=True)
    for path in sys.argv[1:]:
        base = os.path.splitext(os.path.basename(path))[0]
        page = Image.open(path)
        for name, kw in variants(page).items():
            out = f"samples/variants/{base}__{name}.png"
            place(page, **kw).save(out)
            print(out)

if __name__ == "__main__":
    main()
