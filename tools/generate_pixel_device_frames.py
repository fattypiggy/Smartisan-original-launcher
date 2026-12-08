"""Draw the Pixel 11 Pro device frames used by the settings theme and animation previews.

Outputs (maintained settings resources, xxhdpi):
  theme_preview_detail_phone_white.png  large frame on the theme detail page
  phone_frame.png                       small frame on the theme list and page animation grid

Geometry follows the Pixel 11 Pro front: 152.8 x 72 mm body (2.12:1), 1280 x 2856 display
(2.23:1) with uniform slim bezels, the display cutout's punch-hole camera and the power key above the
volume rocker on the right side. The screen area is fully transparent and every other frame
pixel is opaque: MaintainedLauncherSettingsHost.maskedThemeLargePreviewBitmap() derives the
screen mask from that alpha, so the frame must not carry a soft outer shadow.

The layout sizes that hold these images are in maintained_settings_res (dimens.xml,
theme_preview_block.xml, gridview_chooser_item_layout.xml); keep them in step when the
geometry changes.
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "launcher" / "tools" / "maintained_settings_res" / "res" / "drawable-xxhdpi-v4"
SS = 4  # supersampling factor

BODY_MM = (72.0, 152.8)
BEZEL_MM = 3.3          # body edge to display edge
RAIL_MM = 0.95          # visible aluminium rail
CORNER_MM = 11.0
SCREEN_ASPECT = 2856 / 1280.0
# Punch hole from the 1280 x 2856 display cutout spec "m 689,102 a 49,49 ...": a 98 px circle
# centered 102 px below the display top, as fractions of the display width.
HOLE_DIAMETER = 98.0 / 1280.0
HOLE_CENTER = 102.0 / 1280.0
POWER_MM = (37.0, 51.0)   # from the body top
VOLUME_MM = (58.0, 84.0)
KEY_DEPTH_MM = 0.55
KEY_THICK_MM = 0.75


def lerp(a, b, t):
    return tuple(int(round(x + (y - x) * t)) for x, y in zip(a, b))


def vertical_gradient(size, top, bottom):
    w, h = size
    image = Image.new("RGBA", size)
    draw = ImageDraw.Draw(image)
    for y in range(h):
        draw.line([(0, y), (w, y)], fill=lerp(top, bottom, y / max(1, h - 1)) + (255,))
    return image


def rounded_mask(size, box, radius):
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius=radius, fill=255)
    return mask


def draw_frame(body_w, pad, out_name, detail):
    """body_w: body width in output px; pad: transparent margin on each side for the keys."""
    mm = body_w / BODY_MM[0]
    body_h = round(BODY_MM[1] * mm)
    bezel = round(BEZEL_MM * mm)
    screen_w = body_w - 2 * bezel
    screen_h = round(screen_w * SCREEN_ASPECT)
    bezel_y = (body_h - screen_h) // 2
    width, height = body_w + 2 * pad, body_h

    s = SS
    size = (width * s, height * s)
    bx0, by0 = pad * s, 0
    bx1, by1 = (pad + body_w) * s - 1, body_h * s - 1
    corner = CORNER_MM * mm * s
    rail = max(1.0, RAIL_MM * mm) * s
    canvas = Image.new("RGBA", size, (0, 0, 0, 0))

    # Side keys sit behind the rail and protrude to the right.
    key_depth = max(1.0, KEY_DEPTH_MM * mm) * s
    key_thick = max(1.0, KEY_THICK_MM * mm) * s
    for top_mm, bottom_mm in (POWER_MM, VOLUME_MM):
        box = (bx1 - key_thick, top_mm * mm * s, bx1 + key_depth, bottom_mm * mm * s)
        key = vertical_gradient(size, (128, 133, 139), (70, 74, 79))
        canvas.paste(key, (0, 0), rounded_mask(size, box, key_depth))

    # Aluminium rail: soft vertical sheen, dark outline, light inner chamfer.
    body_mask = rounded_mask(size, (bx0, by0, bx1, by1), corner)
    canvas.paste(vertical_gradient(size, (150, 155, 161), (84, 88, 94)), (0, 0), body_mask)
    ImageDraw.Draw(canvas).rounded_rectangle(
        (bx0, by0, bx1, by1), radius=corner, outline=(38, 40, 43, 255), width=max(1, s))
    inner = (bx0 + rail, by0 + rail, bx1 - rail, by1 - rail)
    ImageDraw.Draw(canvas).rounded_rectangle(
        inner, radius=corner - rail, outline=(196, 200, 205, 255), width=max(1, s))

    # Cover glass bezel.
    glass = (inner[0] + s, inner[1] + s, inner[2] - s, inner[3] - s)
    canvas.paste(vertical_gradient(size, (22, 23, 25), (8, 8, 9)), (0, 0),
                 rounded_mask(size, glass, corner - rail - s))

    # Display window: fully transparent.
    sx0 = (pad + bezel) * s
    sy0 = bezel_y * s
    screen_box = (sx0, sy0, sx0 + screen_w * s - 1, sy0 + screen_h * s - 1)
    screen_radius = max(1.0, corner - bezel * s)
    hole = rounded_mask(size, screen_box, screen_radius)
    canvas.putalpha(Image.composite(Image.new("L", size, 0), canvas.getchannel("A"), hole))

    # Punch-hole camera, opaque so the preview mask keeps it out of the screen area.
    hole_r = HOLE_DIAMETER * screen_w * s / 2
    cx = (pad + body_w / 2.0) * s
    cy = sy0 + HOLE_CENTER * screen_w * s
    draw = ImageDraw.Draw(canvas)
    draw.ellipse((cx - hole_r, cy - hole_r, cx + hole_r, cy + hole_r), fill=(6, 6, 7, 255))
    if detail:
        lens = hole_r * 0.55
        draw.ellipse((cx - lens, cy - lens, cx + lens, cy + lens), fill=(16, 22, 34, 255))
        glint = hole_r * 0.18
        gx, gy = cx - hole_r * 0.25, cy - hole_r * 0.25
        draw.ellipse((gx - glint, gy - glint, gx + glint, gy + glint), fill=(70, 90, 120, 255))

    frame = canvas.resize((width, height), Image.LANCZOS)
    # Snap the mask: screen pixels fully clear, everything else fully opaque except the
    # anti-aliased outer silhouette.
    alpha = frame.getchannel("A")
    screen = rounded_mask((width, height),
                          (pad + bezel, bezel_y, pad + bezel + screen_w - 1, bezel_y + screen_h - 1),
                          screen_radius / s).filter(ImageFilter.MinFilter(3))
    # Keep the camera opaque: clear only the screen around it.
    r = hole_r / s + 1
    ImageDraw.Draw(screen).ellipse((cx / s - r, cy / s - r, cx / s + r, cy / s + r), fill=0)
    alpha = Image.composite(Image.new("L", (width, height), 0), alpha, screen)
    frame.putalpha(alpha)
    frame.save(OUT / out_name, optimize=True)
    print("%s %dx%d body=%dx%d screen=%dx%d at (%d,%d)" % (
        out_name, width, height, body_w, body_h, screen_w, screen_h, pad + bezel, bezel_y))


def main():
    # 620dp tall detail frame; xxhdpi asset at ~2.6 px/dp like the previous artwork.
    draw_frame(body_w=752, pad=6, out_name="theme_preview_detail_phone_white.png", detail=True)
    # 140dp tall thumbnail frame at xxhdpi (3 px/dp): 66dp body, 60 x 134dp display.
    draw_frame(body_w=198, pad=3, out_name="phone_frame.png", detail=False)


if __name__ == "__main__":
    main()
