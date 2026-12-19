#!/usr/bin/env python3
"""Generate the HyperOS-style island launcher icon for 小米超级岛事件接入.

The foreground is kept inside the adaptive-icon safe zone so it works with
squircle, rounded-square and circular launcher masks.
"""

import math
import os
import random

from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "res")
S = 2048

PILL = (544, 1000, 1504, 1360)
PILL_RADIUS = 180
STAR_CENTER = (1024, 740)
STAR_RADIUS = 300


def rgba(color, alpha=255):
    return (color[0], color[1], color[2], alpha)


def vertical_gradient(size, top, bottom):
    width, height = size
    strip = Image.new("RGB", (1, height))
    pixels = strip.load()
    for y in range(height):
        t = y / max(1, height - 1)
        pixels[0, y] = tuple(
            int(round(top[i] * (1.0 - t) + bottom[i] * t)) for i in range(3)
        )
    return strip.resize((width, height), Image.Resampling.BICUBIC)


def horizontal_gradient(size, left, right):
    width, height = size
    strip = Image.new("RGB", (width, 1))
    pixels = strip.load()
    for x in range(width):
        t = x / max(1, width - 1)
        pixels[x, 0] = tuple(
            int(round(left[i] * (1.0 - t) + right[i] * t)) for i in range(3)
        )
    return strip.resize((width, height), Image.Resampling.BICUBIC)


def solid_layer(color, alpha=255):
    return Image.new("RGBA", (S, S), rgba(color, alpha))


def colored_mask(mask, color, alpha=255):
    layer = solid_layer(color, 0)
    layer.putalpha(mask.point(lambda v: int(v * alpha / 255.0)))
    return layer


def add_mask(layer, mask, color, alpha=255):
    layer.alpha_composite(colored_mask(mask, color, alpha))


def rounded_mask(bbox, radius, inset=0):
    mask = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle(
        (bbox[0] + inset, bbox[1] + inset, bbox[2] - inset, bbox[3] - inset),
        radius=max(1, radius - inset),
        fill=255,
    )
    return mask


def astroid_mask(center, radius, exponent=3.0):
    mask = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(mask)
    points = []
    for i in range(360):
        t = 2.0 * math.pi * i / 360.0
        c = math.cos(t)
        s = math.sin(t)
        x = radius * math.copysign(abs(c) ** exponent, c)
        y = radius * math.copysign(abs(s) ** exponent, s)
        points.append((center[0] + x, center[1] + y))
    draw.polygon(points, fill=255)
    return mask


def sparkle_mask(center, radius, points=4, inner_ratio=0.28, angle=-math.pi / 2):
    mask = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(mask)
    pts = []
    for i in range(points * 2):
        a = angle + math.pi * i / points
        r = radius if i % 2 == 0 else radius * inner_ratio
        pts.append((center[0] + math.cos(a) * r, center[1] + math.sin(a) * r))
    draw.polygon(pts, fill=255)
    return mask


def make_background():
    background = vertical_gradient(
        (S, S), (6, 15, 28), (14, 49, 70)
    ).convert("RGBA")

    # Deep cyan bloom behind the island and a cool indigo bounce at the edge.
    glow = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(glow)
    draw.ellipse((274, -20, 1774, 1320), fill=255)
    add_mask(background, glow.filter(ImageFilter.GaussianBlur(260)),
             (25, 143, 170), 78)

    glow = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(glow)
    draw.ellipse((-420, 1180, 940, 2280), fill=255)
    add_mask(background, glow.filter(ImageFilter.GaussianBlur(280)),
             (48, 76, 192), 56)

    glow = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(glow)
    draw.ellipse((420, 120, 1620, 1320), fill=255)
    add_mask(background, glow.filter(ImageFilter.GaussianBlur(320)),
             (46, 165, 220), 26)

    # Sparse stars. Kept faint so they do not fight with the foreground.
    rng = random.Random(1807)
    star_layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    draw = ImageDraw.Draw(star_layer)
    for _ in range(46):
        x = rng.randrange(90, S - 90)
        y = rng.randrange(100, S - 80)
        radius = rng.choice((1, 1, 2, 2, 3, 4))
        alpha = rng.randrange(45, 150)
        color = rng.choice(((192, 231, 255), (160, 210, 255),
                            (255, 232, 184)))
        draw.ellipse((x - radius, y - radius, x + radius, y + radius),
                     fill=rgba(color, alpha))
    for (x, y, radius, color) in (
            (320, 360, 20, (194, 239, 255)),
            (1705, 1470, 18, (177, 226, 255)),
            (1540, 315, 14, (255, 229, 177)),
            (258, 1540, 13, (172, 215, 255))):
        draw.ellipse((x - radius, y - radius, x + radius, y + radius),
                     fill=rgba(color, 90))
        draw.ellipse((x - radius // 4, y - radius // 4,
                      x + radius // 4, y + radius // 4),
                     fill=rgba((255, 255, 255), 190))
    background.alpha_composite(
        star_layer.filter(ImageFilter.GaussianBlur(0.7))
    )
    return background


def make_foreground():
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))

    # Broad glow around the island pill.
    pill_outer = rounded_mask(PILL, PILL_RADIUS)
    glow_mask = pill_outer.filter(ImageFilter.GaussianBlur(95))
    add_mask(fg, glow_mask, (37, 192, 229), 120)

    # Star halo behind everything.
    halo_mask = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(halo_mask)
    d.ellipse((404, 120, 1644, 1360), fill=255)
    add_mask(fg, halo_mask.filter(ImageFilter.GaussianBlur(190)),
             (80, 204, 255), 85)
    star = astroid_mask(STAR_CENTER, STAR_RADIUS + 70)
    add_mask(fg, star.filter(ImageFilter.GaussianBlur(70)),
             (124, 229, 255), 115)

    # Pill glass fill.
    pill_gradient = vertical_gradient(
        (S, S), (27, 67, 94), (6, 18, 31)
    ).convert("RGBA")
    pill_fill = pill_gradient.copy()
    pill_fill.putalpha(pill_outer)
    fg.alpha_composite(pill_fill)

    # Soft top highlight + lower rim reflection, clipped to the pill.
    top_light = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(top_light)
    d.rounded_rectangle((610, 1028, 1440, 1080), 26, fill=255)
    top_light = ImageChops.multiply(
        top_light.filter(ImageFilter.GaussianBlur(9)), pill_outer
    )
    add_mask(fg, top_light, (230, 250, 255), 46)

    bottom_rim = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(bottom_rim)
    d.rounded_rectangle((640, 1304, 1408, 1338), 17, fill=255)
    bottom_rim = ImageChops.multiply(
        bottom_rim.filter(ImageFilter.GaussianBlur(12)), pill_outer
    )
    add_mask(fg, bottom_rim, (80, 221, 255), 26)

    # Glass border with a cyan-to-blue edge.
    inner_pill = rounded_mask(PILL, PILL_RADIUS, inset=12)
    border_mask = ImageChops.subtract(pill_outer, inner_pill)
    border_color = horizontal_gradient(
        (S, S), (128, 237, 255), (35, 139, 255)
    ).convert("RGBA")
    border_color.putalpha(border_mask.point(lambda v: int(v * 0.82)))
    fg.alpha_composite(border_color)

    # Main four-point astroid star, filled with a cool white gradient.
    main_star = astroid_mask(STAR_CENTER, STAR_RADIUS)
    star_glow = main_star.filter(ImageFilter.GaussianBlur(42))
    add_mask(fg, star_glow, (168, 239, 255), 140)
    star_gradient = vertical_gradient(
        (S, S), (255, 255, 255), (152, 235, 255)
    ).convert("RGBA")
    star_fill = star_gradient.copy()
    star_fill.putalpha(main_star)
    fg.alpha_composite(star_fill)

    # Bright core and a tiny inner sparkle.
    core = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(core)
    d.ellipse((STAR_CENTER[0] - 130, STAR_CENTER[1] - 130,
               STAR_CENTER[0] + 130, STAR_CENTER[1] + 130), fill=255)
    add_mask(fg, core.filter(ImageFilter.GaussianBlur(70)),
             (255, 255, 255), 115)
    inner = astroid_mask(STAR_CENTER, 120)
    add_mask(fg, inner.filter(ImageFilter.GaussianBlur(4)),
             (255, 255, 255), 150)

    # Secondary warm sparkle and a tiny cyan glint.
    warm_center = (1360, 620)
    warm = sparkle_mask(warm_center, 62, 4, 0.27)
    add_mask(fg, warm.filter(ImageFilter.GaussianBlur(30)),
             (255, 192, 104), 95)
    add_mask(fg, warm, (255, 238, 194), 245)
    glint_center = (704, 650)
    glint = sparkle_mask(glint_center, 34, 4, 0.25)
    add_mask(fg, glint.filter(ImageFilter.GaussianBlur(18)),
             (146, 229, 255), 75)
    add_mask(fg, glint, (238, 253, 255), 225)

    # Three pin-point stars give the composition a little depth.
    d = ImageDraw.Draw(fg)
    for (x, y, radius) in ((1238, 510, 7), (790, 548, 5), (1468, 830, 5)):
        d.ellipse((x - radius, y - radius, x + radius, y + radius),
                  fill=(238, 252, 255, 175))
    return fg


def make_monochrome():
    mono = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    # Outline pill.
    outer = rounded_mask(PILL, PILL_RADIUS)
    inner = rounded_mask(PILL, PILL_RADIUS, inset=58)
    outline = ImageChops.subtract(outer, inner)
    add_mask(mono, outline, (255, 255, 255), 255)

    main_star = astroid_mask(STAR_CENTER, STAR_RADIUS)
    add_mask(mono, main_star, (255, 255, 255), 255)
    add_mask(mono, sparkle_mask((1360, 620), 62, 4, 0.27),
             (255, 255, 255), 255)
    add_mask(mono, sparkle_mask((704, 650), 34, 4, 0.25),
             (255, 255, 255), 255)
    return mono


def rounded_square_mask(radius):
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        (0, 0, S, S), radius=radius, fill=255
    )
    return mask


def circle_mask():
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, S - 1, S - 1), fill=255)
    return mask


def save_density_set(base, name, base_size, densities):
    for density, scale in densities.items():
        size = int(round(base_size * scale))
        target_dir = os.path.join(RES, "mipmap-" + density)
        os.makedirs(target_dir, exist_ok=True)
        base.resize((size, size), Image.Resampling.LANCZOS).save(
            os.path.join(target_dir, name + ".png"), optimize=True
        )


def main():
    densities = {
        "mdpi": 1.0,
        "hdpi": 1.5,
        "xhdpi": 2.0,
        "xxhdpi": 3.0,
        "xxxhdpi": 4.0,
    }

    background = make_background()
    foreground = make_foreground()
    monochrome = make_monochrome()

    # 108dp adaptive layers.
    for layer, name in ((background, "ic_launcher_background"),
                        (foreground, "ic_launcher_foreground"),
                        (monochrome, "ic_launcher_monochrome")):
        save_density_set(layer, name, 108, densities)

    # Legacy launcher icon fallbacks (48dp).
    composite = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    composite.alpha_composite(background)
    composite.alpha_composite(foreground)
    legacy = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    legacy.alpha_composite(composite)
    legacy.putalpha(rounded_square_mask(410))
    save_density_set(legacy, "ic_launcher", 48, densities)

    legacy_round = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    legacy_round.alpha_composite(composite)
    legacy_round.putalpha(circle_mask())
    save_density_set(legacy_round, "ic_launcher_round", 48, densities)

    anydpi = os.path.join(RES, "mipmap-anydpi-v26")
    os.makedirs(anydpi, exist_ok=True)
    adaptive_xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@mipmap/ic_launcher_background" />\n'
        '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
        '    <monochrome android:drawable="@mipmap/ic_launcher_monochrome" />\n'
        '</adaptive-icon>\n'
    )
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        with open(os.path.join(anydpi, name), "w", encoding="utf-8") as f:
            f.write(adaptive_xml)

    # Preview for iterative visual checking.
    preview = Image.new("RGB", (1280, 960), (238, 241, 246))
    pd = ImageDraw.Draw(preview)
    for i, (label, mask, scale) in enumerate((
            ("adaptive squircle", rounded_square_mask(340), 1.0),
            ("adaptive circle", circle_mask(), 1.0),
            ("legacy rounded", rounded_square_mask(410), 0.70),
            ("legacy round", circle_mask(), 0.70))):
        icon = Image.new("RGBA", (S, S), (0, 0, 0, 0))
        icon.alpha_composite(background)
        icon.alpha_composite(foreground)
        icon.putalpha(mask)
        size = int(420 * scale)
        icon = icon.resize((size, size), Image.Resampling.LANCZOS)
        x = 40 + (i * 310)
        y = 80
        preview.paste(icon, (x, y), icon)
        pd.text((x + 16, y + size + 26), label, fill=(30, 40, 55))
    preview.save("/tmp/island_icon_preview.png")

    # Preview the raw adaptive foreground on dark and light backgrounds.
    fg_preview = Image.new("RGB", (960, 520), (18, 25, 36))
    for i, bg_color in enumerate(((18, 25, 36), (238, 241, 246))):
        tile = Image.new("RGBA", (480, 480), rg(bg_color))
        tile.alpha_composite(foreground.resize((480, 480),
                                              Image.Resampling.LANCZOS))
        fg_preview.paste(tile.convert("RGB"), (i * 480, 20))
    fg_preview.save("/tmp/island_icon_foreground_preview.png")


def rg(color):
    return (color[0], color[1], color[2], 255)


if __name__ == "__main__":
    main()
