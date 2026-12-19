#!/usr/bin/env python3
"""Generate the illustrated flashlight and power icons for the torch card."""

import math
import os

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageOps

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "res", "drawable-nodpi")
S = 1024
ANGLE = -35.0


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


def colored_mask(mask, color, alpha=255):
    layer = Image.new("RGBA", mask.size, (color[0], color[1], color[2], 0))
    layer.putalpha(mask.point(lambda v: int(v * alpha / 255.0)))
    return layer


def rounded_mask(bbox, radius):
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle(bbox, radius=radius, fill=255)
    return mask


def rotate_point(x, y):
    radians = math.radians(-ANGLE)
    dx = x - S / 2.0
    dy = y - S / 2.0
    # Pillow uses a negative angle here for a clockwise rotation. Match the
    # screen-coordinate direction that the image itself rotates by.
    rx = dx * math.cos(radians) - dy * math.sin(radians)
    ry = dx * math.sin(radians) + dy * math.cos(radians)
    return S / 2.0 + rx, S / 2.0 + ry


def flashlight_mask():
    mask = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(mask)
    # Handle
    draw.rounded_rectangle((454, 510, 570, 874), radius=58, fill=255)
    # Flared head and a bright lens cap
    draw.polygon(((386, 362), (638, 362), (590, 540), (434, 540)), fill=255)
    draw.ellipse((374, 304, 650, 424), fill=255)
    return mask


def make_flashlight_layer():
    silhouette = flashlight_mask()
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))

    # Metallic body fill.
    fill = vertical_gradient((S, S), (250, 252, 255), (148, 165, 180)).convert("RGBA")
    fill.putalpha(silhouette)
    layer.alpha_composite(fill)

    # Outline gives the white flashlight contrast on light cards too.
    outer = silhouette.filter(ImageFilter.MaxFilter(11))
    inner = silhouette.filter(ImageFilter.MinFilter(11))
    outline = ImageChops.subtract(outer, inner)
    layer.alpha_composite(colored_mask(outline, (72, 89, 107), 185))

    # Bright lens area.
    lens = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(lens)
    d.ellipse((394, 318, 630, 408), fill=255)
    layer.alpha_composite(colored_mask(lens.filter(ImageFilter.GaussianBlur(8)),
                                      (255, 255, 255), 230))

    # Rubber switch and a metal band on the handle.
    switch = rounded_mask((478, 650, 546, 748), 30)
    layer.alpha_composite(colored_mask(switch, (34, 46, 60), 225))
    sw_hi = rounded_mask((490, 668, 505, 730), 8)
    layer.alpha_composite(colored_mask(sw_hi.filter(ImageFilter.GaussianBlur(3)),
                                      (142, 163, 184), 130))

    band = rounded_mask((436, 532, 588, 558), 13)
    layer.alpha_composite(colored_mask(band, (255, 255, 255), 100))

    # Soft highlight down the handle and around the lens.
    hi = rounded_mask((468, 580, 486, 840), 9)
    layer.alpha_composite(colored_mask(hi.filter(ImageFilter.GaussianBlur(6)),
                                      (255, 255, 255), 105))
    glow = Image.new("L", (S, S), 0)
    ImageDraw.Draw(glow).ellipse((430, 270, 600, 430), fill=255)
    layer.alpha_composite(colored_mask(glow.filter(ImageFilter.GaussianBlur(45)),
                                      (255, 255, 255), 65))

    return layer.rotate(ANGLE, resample=Image.Resampling.BICUBIC,
                        center=(S / 2.0, S / 2.0), expand=False)


def make_beam_layer():
    lens = rotate_point(512, 348)
    radians = math.radians(-ANGLE)
    # The original upward vector (0, -1) after rotating clockwise.
    direction = (math.sin(radians), -math.cos(radians))
    perpendicular = (-direction[1], direction[0])

    def point(distance, sideways):
        return (lens[0] + direction[0] * distance + perpendicular[0] * sideways,
                lens[1] + direction[1] * distance + perpendicular[1] * sideways)

    beam = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    outer = Image.new("L", (S, S), 0)
    ImageDraw.Draw(outer).polygon(
        (point(-8, -28), point(265, -95), point(265, 95), point(-8, 28)),
        fill=255)
    beam.alpha_composite(colored_mask(outer.filter(ImageFilter.GaussianBlur(30)),
                                      (213, 239, 255), 120))
    inner = Image.new("L", (S, S), 0)
    ImageDraw.Draw(inner).polygon(
        (point(0, -16), point(220, -58), point(220, 58), point(0, 16)),
        fill=255)
    beam.alpha_composite(colored_mask(inner.filter(ImageFilter.GaussianBlur(18)),
                                      (255, 255, 255), 150))
    return beam, lens


def make_torch_card():
    canvas = Image.new("RGBA", (S, S), (0, 0, 0, 0))

    # A dark halo behind the illustration keeps it readable on light cards.
    halo = ImageOps.invert(Image.radial_gradient("L")).resize(
        (S, S), Image.Resampling.BICUBIC)
    canvas.alpha_composite(colored_mask(halo, (5, 16, 30), 135))

    beam, lens = make_beam_layer()
    canvas.alpha_composite(beam)

    flashlight = make_flashlight_layer()
    canvas.alpha_composite(flashlight)

    # Soft bright spot where the beam leaves the lens.
    spot = Image.new("L", (S, S), 0)
    ImageDraw.Draw(spot).ellipse(
        (lens[0] - 55, lens[1] - 55, lens[0] + 55, lens[1] + 55), fill=255)
    canvas.alpha_composite(colored_mask(spot.filter(ImageFilter.GaussianBlur(20)),
                                        (255, 255, 255), 160))

    return canvas.resize((320, 320), Image.Resampling.LANCZOS)


def make_flashlight_glyph():
    silhouette = flashlight_mask()
    white = Image.new("RGBA", (S, S), (255, 255, 255, 0))
    white.putalpha(silhouette)
    rotated = white.rotate(ANGLE, resample=Image.Resampling.BICUBIC,
                           center=(S / 2.0, S / 2.0), expand=False)
    bbox = rotated.getbbox()
    if bbox:
        rotated = rotated.crop(bbox)
    side = max(rotated.width, rotated.height)
    square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    square.alpha_composite(rotated,
                           ((side - rotated.width) // 2,
                            (side - rotated.height) // 2))
    return square.resize((128, 128), Image.Resampling.LANCZOS)


def make_power_glyph():
    size = 1024
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    width = 72
    box = (184, 184, 840, 840)
    draw.arc(box, start=-45, end=225, fill=(255, 255, 255, 255), width=width)
    draw.line((512, 118, 512, 512), fill=(255, 255, 255, 255), width=width)
    draw.ellipse((512 - width // 2, 118 - width // 2,
                  512 + width // 2, 118 + width // 2),
                 fill=(255, 255, 255, 255))
    draw.ellipse((512 - width // 2, 512 - width // 2,
                  512 + width // 2, 512 + width // 2),
                 fill=(255, 255, 255, 255))
    return img.resize((128, 128), Image.Resampling.LANCZOS)


def main():
    os.makedirs(OUT, exist_ok=True)
    card = make_torch_card()
    glyph = make_flashlight_glyph()
    power = make_power_glyph()
    card.save(os.path.join(OUT, "torch_flashlight.png"), optimize=True)
    glyph.save(os.path.join(OUT, "torch_flashlight_glyph.png"), optimize=True)
    power.save(os.path.join(OUT, "torch_power.png"), optimize=True)

    # Visual check on a dark and a light card-like background.
    preview = Image.new("RGB", (1120, 600), (235, 238, 243))
    for i, color in enumerate(((22, 23, 26), (246, 247, 250))):
        tile = Image.new("RGBA", (520, 520), (color[0], color[1], color[2], 255))
        art = card.resize((360, 360), Image.Resampling.LANCZOS)
        tile.alpha_composite(art, (80, 80))
        preview.paste(tile.convert("RGB"), (20 + i * 560, 40))
        # Small glyph and power previews.
        small = glyph.resize((72, 72), Image.Resampling.LANCZOS)
        pwr = power.resize((72, 72), Image.Resampling.LANCZOS)
        tile2 = Image.new("RGBA", (120, 120), (color[0], color[1],
                                               color[2], 255))
        tile2.alpha_composite(small, (0, 24))
        tile2.alpha_composite(pwr, (48, 24))
        preview.paste(tile2.convert("RGB"), (160 + i * 560, 430))
    preview.save("/tmp/torch_art_preview.png")


if __name__ == "__main__":
    main()
