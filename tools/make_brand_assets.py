"""Generate the 超级TV launcher icon and Android TV banner.

The artwork is an original illustration inspired by the fresh green/purple
palette and white TV motif of the 奇异果TV icon. It does not copy that app's
artwork or trademarks.
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "src" / "main" / "res"
DOCS = ROOT / "docs" / "screenshots"
FONT_BOLD = Path(r"C:\Windows\Fonts\msyhbd.ttc")
FONT_REGULAR = Path(r"C:\Windows\Fonts\msyh.ttc")

MASTER = 2048
SCALE = MASTER / 1024.0


def k(value: float) -> float:
    return value * SCALE


def gradient(size: int, colors: list[tuple[int, int, int]], stops: list[float]) -> Image.Image:
    y, x = np.mgrid[0:size, 0:size]
    t = (x * 0.55 + y * 0.45) / float(size - 1)
    arr = np.empty((size, size, 3), dtype=np.uint8)
    for channel in range(3):
        values = [c[channel] for c in colors]
        arr[..., channel] = np.interp(t, stops, values).astype(np.uint8)
    return Image.fromarray(arr, "RGB").convert("RGBA")


def rounded_mask(size: int, box: tuple[float, float, float, float], radius: float) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius=radius, fill=255)
    return mask


def bezier(p0, p1, p2, p3, steps=48):
    points = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1 - t
        x = mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0]
        y = mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1]
        points.append((x, y))
    return points


def leaf_polygon(base, tip, bulge):
    dx, dy = tip[0] - base[0], tip[1] - base[1]
    length = math.hypot(dx, dy)
    ux, uy = dx / length, dy / length
    px, py = -uy, ux
    c1 = (base[0] + ux * length * 0.32 + px * bulge, base[1] + uy * length * 0.32 + py * bulge)
    c2 = (base[0] + ux * length * 0.68 + px * bulge, base[1] + uy * length * 0.68 + py * bulge)
    left = bezier(base, c1, c2, tip)
    right = bezier(base, (base[0] + ux * length * 0.32 - px * bulge, base[1] + uy * length * 0.32 - py * bulge),
                   (base[0] + ux * length * 0.68 - px * bulge, base[1] + uy * length * 0.68 - py * bulge), tip)
    return left + right[-2::-1]


def add_leaf(layer: Image.Image, base, tip, bulge, fill=(255, 255, 255, 255), vein=(26, 154, 115, 150), clean=False):
    draw = ImageDraw.Draw(layer)
    polygon = [(k(x), k(y)) for x, y in leaf_polygon(base, tip, bulge)]
    draw.polygon(polygon, fill=fill)
    if clean:
        return
    # A soft central vein gives the leaf a bit of depth at large sizes.
    draw.line([(k(base[0]), k(base[1])), (k(tip[0]), k(tip[1]))], fill=vein, width=int(k(8)))
    # Soft highlight along one half of the leaf.
    dx, dy = tip[0] - base[0], tip[1] - base[1]
    length = math.hypot(dx, dy)
    px, py = -dy / length, dx / length
    highlight = [
        (k(base[0] + px * bulge * 0.20), k(base[1] + py * bulge * 0.20)),
        (k(base[0] + dx * 0.55 + px * bulge * 0.45), k(base[1] + dy * 0.55 + py * bulge * 0.45)),
        (k(base[0] + dx * 0.75 + px * bulge * 0.16), k(base[1] + dy * 0.75 + py * bulge * 0.16)),
        (k(base[0] + dx * 0.48 + px * bulge * 0.14), k(base[1] + dy * 0.48 + py * bulge * 0.14)),
    ]
    draw.polygon(highlight, fill=(255, 255, 255, 80))


def add_sparkle(layer: Image.Image, center, outer, inner, fill=(255, 249, 206, 245)):
    cx, cy = center
    points = []
    for i in range(8):
        angle = -math.pi / 2 + i * math.pi / 4
        radius = outer if i % 2 == 0 else inner
        points.append((k(cx + math.cos(angle) * radius), k(cy + math.sin(angle) * radius)))
    ImageDraw.Draw(layer).polygon(points, fill=fill)


def rounded_play(layer: Image.Image, center, size):
    cx, cy = center
    half = size / 2.0
    # Equilateral-ish triangle pointing right, inset slightly for optical balance.
    left = cx - half * 0.82
    right = cx + half * 0.95
    top = cy - half * 0.86
    bottom = cy + half * 0.86
    triangle = [(left, top), (left, bottom), (right, cy)]
    draw = ImageDraw.Draw(layer)
    draw.polygon([(k(x), k(y)) for x, y in triangle], fill=(255, 255, 255, 255))
    # Round off the three corners.
    for px, py in triangle:
        r = k(half * 0.13)
        draw.ellipse((k(px) - r, k(py) - r, k(px) + r, k(py) + r), fill=(255, 255, 255, 255))


def make_icon(filled_tv: bool = False, clean: bool = True) -> Image.Image:
    colors = [(58, 233, 96), (13, 178, 164), (127, 71, 255)]
    bg = gradient(MASTER, colors, [0.0, 0.52, 1.0])

    # Subtle top-left light bloom.
    y, x = np.mgrid[0:MASTER, 0:MASTER]
    dist = np.sqrt((x - MASTER * 0.22) ** 2 + (y - MASTER * 0.18) ** 2) / (MASTER * 0.85)
    bloom = np.clip(1.0 - dist, 0, 1) * 0.14
    arr = np.asarray(bg, dtype=np.float32)
    arr[..., :3] = arr[..., :3] * (1 - bloom[..., None]) + 255 * bloom[..., None]
    bg = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGBA")

    mask = rounded_mask(MASTER, (0, 0, MASTER - 1, MASTER - 1), k(238))
    icon = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    icon.paste(bg, (0, 0), mask)

    tv_box = tuple(k(v) for v in (180, 376, 844, 802))
    circle_center = (512, 589)
    circle_radius = 142

    # TV drop shadow. The clean variant stays flat so it remains sharp when
    # the TV launcher scales the icon down to a small tile.
    if not clean:
        shadow = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
        sd = ImageDraw.Draw(shadow)
        sd.rounded_rectangle((k(180), k(404), k(844), k(830)), radius=k(98), fill=(5, 20, 28, 80))
        shadow = shadow.filter(ImageFilter.GaussianBlur(k(28)))
        icon = Image.alpha_composite(icon, shadow)

    # Leaves behind the TV top edge.
    leaf_layer = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    add_leaf(leaf_layer, (512, 380), (394, 215), 56, clean=clean)
    add_leaf(leaf_layer, (512, 380), (652, 190), 68, clean=clean)
    icon = Image.alpha_composite(icon, leaf_layer)

    draw = ImageDraw.Draw(icon)
    if filled_tv:
        draw.rounded_rectangle(tv_box, radius=k(98), fill=(255, 255, 255, 255))
    else:
        draw.rounded_rectangle(tv_box, radius=k(98), outline=(255, 255, 255, 255), width=int(k(58)))

    # Kiwi-inspired play badge.
    if not clean:
        circle_shadow = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
        ImageDraw.Draw(circle_shadow).ellipse(
            (
                k(circle_center[0] - circle_radius),
                k(circle_center[1] - circle_radius + 8),
                k(circle_center[0] + circle_radius),
                k(circle_center[1] + circle_radius + 8),
            ),
            fill=(6, 77, 68, 75),
        )
        circle_shadow = circle_shadow.filter(ImageFilter.GaussianBlur(k(18)))
        icon = Image.alpha_composite(icon, circle_shadow)
        draw = ImageDraw.Draw(icon)

    # Circular badge, lighter at the top-left and deeper at the bottom-right.
    badge = gradient(MASTER, [(126, 244, 137), (29, 207, 175), (4, 139, 155)], [0.0, 0.55, 1.0])
    badge_mask = Image.new("L", (MASTER, MASTER), 0)
    ImageDraw.Draw(badge_mask).ellipse(
        (
            k(circle_center[0] - circle_radius),
            k(circle_center[1] - circle_radius),
            k(circle_center[0] + circle_radius),
            k(circle_center[1] + circle_radius),
        ),
        fill=255,
    )
    badge_layer = Image.new("RGBA", (MASTER, MASTER), (0, 0, 0, 0))
    badge_layer.paste(badge, (0, 0), badge_mask)
    icon = Image.alpha_composite(icon, badge_layer)
    if not clean:
        draw = ImageDraw.Draw(icon)
        draw.ellipse(
            (
                k(circle_center[0] - circle_radius),
                k(circle_center[1] - circle_radius),
                k(circle_center[0] + circle_radius),
                k(circle_center[1] + circle_radius),
            ),
            outline=(226, 255, 238, 150),
            width=int(k(5)),
        )

        # Subtle kiwi seeds around the play symbol.
        for i in range(12):
            angle = i * (2 * math.pi / 12) + 0.2
            sx = circle_center[0] + math.cos(angle) * 116
            sy = circle_center[1] + math.sin(angle) * 116
            r = 6.4
            draw.ellipse((k(sx - r), k(sy - r), k(sx + r), k(sy + r)), fill=(7, 96, 74, 95))

    rounded_play(icon, (526, 589), 142)

    if not clean:
        # A small sparkle marks the "super" in 超级TV.
        add_sparkle(icon, (809, 300), 38, 9)
        add_sparkle(icon, (849, 242), 15, 4)

        # Thin inner rim to keep the edge crisp on bright TV home screens.
        ImageDraw.Draw(icon).rounded_rectangle(
            (k(7), k(7), k(1017), k(1017)), radius=k(233), outline=(255, 255, 255, 45), width=int(k(6))
        )
    icon.putalpha(Image.composite(icon.getchannel("A"), Image.new("L", icon.size, 0), mask))
    return icon


def make_banner(icon: Image.Image) -> Image.Image:
    width, height = 640, 360
    yy, xx = np.mgrid[0:height, 0:width]
    t = (xx * 0.45 + yy * 0.55) / float(width)
    arr = np.empty((height, width, 3), dtype=np.uint8)
    banner_colors = [(7, 13, 22), (13, 37, 52), (22, 53, 69)]
    for channel in range(3):
        values = [color[channel] for color in banner_colors]
        arr[..., channel] = np.interp(t, [0.0, 0.55, 1.0], values).astype(np.uint8)
    banner = Image.fromarray(arr, "RGB").convert("RGBA")

    # Soft colored glow in the corners, echoing the icon gradient.
    glow = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((430, -160, 820, 230), fill=(74, 224, 114, 42))
    gd.ellipse((430, 150, 790, 520), fill=(127, 71, 255, 50))
    gd.ellipse((-180, 180, 250, 520), fill=(13, 178, 164, 30))
    glow = glow.filter(ImageFilter.GaussianBlur(66))
    banner = Image.alpha_composite(banner, glow)

    # A faint top highlight makes the banner feel less flat.
    overlay = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    for i in range(180):
        alpha = int(20 * (1 - i / 180))
        od.line([(0, i), (width, i)], fill=(180, 255, 225, alpha))
    banner = Image.alpha_composite(banner, overlay)

    icon_small = icon.resize((224, 224), Image.Resampling.LANCZOS)
    icon_shadow = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    isd = ImageDraw.Draw(icon_shadow)
    isd.rounded_rectangle((54, 74, 274, 294), radius=52, fill=(0, 0, 0, 105))
    icon_shadow = icon_shadow.filter(ImageFilter.GaussianBlur(22))
    banner = Image.alpha_composite(banner, icon_shadow)
    banner.alpha_composite(icon_small, (50, 68))

    draw = ImageDraw.Draw(banner)
    title_font = ImageFont.truetype(str(FONT_BOLD), 82)
    sub_font = ImageFont.truetype(str(FONT_REGULAR), 30)
    title = "超级TV"
    subtitle = "电视直播 · 频道切换"
    draw.text((302, 78), title, font=title_font, fill=(255, 255, 255, 255))
    draw.text((304, 180), subtitle, font=sub_font, fill=(174, 222, 213, 255))

    # Accent line matching the icon gradient.
    line_y = 244
    line_mask = Image.new("L", (280, 8), 0)
    for x in range(280):
        value = int(200 * math.sin(math.pi * (x + 1) / 281) ** 0.45)
        ImageDraw.Draw(line_mask).line([(x, 0), (x, 8)], fill=value)
    line_gradient = gradient(512, [(74, 224, 114), (14, 180, 164), (127, 71, 255)], [0.0, 0.5, 1.0]).resize((280, 8), Image.Resampling.LANCZOS)
    banner.paste(line_gradient, (304, line_y), line_mask)
    return banner.resize((320, 180), Image.Resampling.LANCZOS)


def write_icons(icon: Image.Image):
    # The TV launcher enlarges the application icon for its app tiles. Render
    # the icon at 128dp (instead of the usual 48dp launcher size) so a 240dpi
    # TV gets a 192px hdpi source instead of a 72px one that would be upscaled
    # and look soft. Launchers that want a 48dp icon still downscale it cleanly.
    sizes = {
        "mipmap-mdpi": 128,
        "mipmap-hdpi": 192,
        "mipmap-xhdpi": 256,
        "mipmap-xxhdpi": 384,
        "mipmap-xxxhdpi": 512,
    }
    for folder, size in sizes.items():
        target = RES / folder / "ic_launcher.png"
        target.parent.mkdir(parents=True, exist_ok=True)
        icon.resize((size, size), Image.Resampling.LANCZOS).save(target, optimize=True)
    icon.resize((512, 512), Image.Resampling.LANCZOS).save(DOCS / "app-icon.png", optimize=True)


def main():
    filled = "--filled" in sys.argv
    preview = "--preview" in sys.argv
    icon = make_icon(filled_tv=filled)
    if preview:
        suffix = "filled" if filled else "outline"
        icon.resize((512, 512), Image.Resampling.LANCZOS).save(ROOT / "tools" / f"icon-preview-{suffix}.png")
        return
    write_icons(icon)
    banner = make_banner(icon)
    banner.save(RES / "drawable" / "tv_banner.png", optimize=True)
    banner.save(DOCS / "tv-banner.png", optimize=True)


if __name__ == "__main__":
    main()
