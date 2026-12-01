"""Renders Peek's in-app intro animation (DemoView.kt + the edge tab from BubbleView.kt) to a GIF.

A straight port of the Kotlin drawing code: same timeline, geometry and colours, drawn with Pillow.
Usage: python render_demo.py docs/demo.gif   (needs Pillow; set PEEK_FONT / PEEK_FONT_BOLD to
a Chinese-capable font on non-Windows systems)
"""
import os
import sys
from PIL import Image, ImageDraw, ImageFont

SS = 2                       # supersampling factor
DP_W, DP_H = 380, 470        # size of the view on the phone, in dp
DENSITY = 1.2                # output px per dp
FPS = 15
LOOP = 8.5

# Any font with Chinese glyphs works; defaults are Windows' Microsoft YaHei.
FONT = os.environ.get("PEEK_FONT", r"C:\Windows\Fonts\msyh.ttc")
FONT_B = os.environ.get("PEEK_FONT_BOLD", r"C:\Windows\Fonts\msyhbd.ttc")

WHITE = 0xFFFFFFFF

ROWS = [
    ("双十二 年终大促", "Double 12 · Year-end sale", 0xFFFF5000, WHITE, True),
    ("今日下单 明天送达", "Order today, arrives tomorrow", WHITE, 0xFF222222, False),
    ("满99减10 店铺券", "¥10 off ¥99 · Store coupon", 0xFFFFECEC, 0xFFE0262B, False),
    ("限时特价 全场包邮", "Flash sale · Free shipping", WHITE, 0xFF222222, False),
    ("新品上市 买一送一", "New in · Buy 1 get 1 free", 0xFFFFF3DD, 0xFFB25E00, False),
    ("加入购物车", "Add to cart", 0xFFFF5000, WHITE, False),
]
THUMBS = [0xFFFFD8C2, 0xFFCDE3FF, 0xFFD7F2DA, 0xFFF2D7F0, 0xFFFFF0B8, 0xFFD9D9F5]

_fonts = {}


def font(size, bold):
    key = (int(size * 4), bold)
    if key not in _fonts:
        _fonts[key] = ImageFont.truetype(FONT_B if bold else FONT, max(1, size))
    return _fonts[key]


def rgba(c, a=1.0):
    return ((c >> 16) & 255, (c >> 8) & 255, c & 255, int(((c >> 24) & 255) * a))


def seg(t, a, b):
    return min(1.0, max(0.0, (t - a) / (b - a)))


def ease(x):
    return x * x * (3 - 2 * x)


def blend(a, b, t):
    ca, cb = rgba(a), rgba(b)
    return 0xFF000000 | (int(ca[0] + (cb[0] - ca[0]) * t) << 16) | (int(ca[1] + (cb[1] - ca[1]) * t) << 8) | int(ca[2] + (cb[2] - ca[2]) * t)


class Painter:
    def __init__(self, img):
        self.img = img
        self.g = ImageDraw.Draw(img, "RGBA")

    def rrect(self, x0, y0, x1, y1, r, color, a=1.0):
        if x1 <= x0 or y1 <= y0:
            return
        self.g.rounded_rectangle([x0, y0, x1, y1], radius=max(0, min(r, (x1 - x0) / 2, (y1 - y0) / 2)), fill=rgba(color, a))

    def rect(self, x0, y0, x1, y1, color, a=1.0):
        self.g.rectangle([x0, y0, x1, y1], fill=rgba(color, a))

    def circle(self, cx, cy, r, color=None, a=1.0, outline=None, width=1):
        self.g.ellipse([cx - r, cy - r, cx + r, cy + r], fill=rgba(color, a) if color is not None else None,
                       outline=rgba(outline, a) if outline is not None else None, width=max(1, int(width)))

    def line(self, s, x, y, w, h, color, a, bold, d):
        size = h * 0.85
        f = font(int(size), bold)
        while self.g.textlength(s, font=f) > w and size > 5 * d:
            size *= 0.92
            f = font(int(size), bold)
        self.g.text((x, y + h / 2), s, font=f, fill=rgba(color, a), anchor="lm")


def tab(p, x0, y0, x1, y1, pressed, d):
    """BubbleView.draw: the right-edge tab with pause / camera / close."""
    w, h = x1 - x0, y1 - y0
    rad = w * 0.5
    layer = Image.new("RGBA", p.img.size, (0, 0, 0, 0))
    lg = ImageDraw.Draw(layer, "RGBA")
    # Rounded on the left only: round rect plus a square block covering the right half.
    lg.rounded_rectangle([x0, y0, x1, y1], radius=rad, fill=rgba(0xF21A73E8))
    lg.rectangle([x0 + rad, y0, x1, y1], fill=rgba(0xF21A73E8))
    sh = h / 3
    if pressed >= 0:
        lg.rectangle([x0 + (0 if pressed != 0 and pressed != 2 else 0), y0 + sh * pressed, x1, y0 + sh * (pressed + 1)],
                     fill=(255, 255, 255, 0x40))
    for i in (1, 2):
        y = y0 + sh * i
        lg.line([x0 + w * 0.28, y, x1 - w * 0.18, y], fill=(255, 255, 255, 0x50), width=max(1, int(1 * d)))
    cx = x0 + w * 0.54
    s = w * 0.17
    white = (255, 255, 255, 255)
    y1c = y0 + sh * 0.5
    bw = s * 0.6
    lg.rounded_rectangle([cx - s * 0.85, y1c - s, cx - s * 0.85 + bw, y1c + s], radius=bw / 3, fill=white)
    lg.rounded_rectangle([cx + s * 0.85 - bw, y1c - s, cx + s * 0.85, y1c + s], radius=bw / 3, fill=white)
    y2 = y0 + sh * 1.5
    sw = max(1, int(1.8 * d))
    lg.rounded_rectangle([cx - s * 1.15, y2 - s * 0.7, cx + s * 1.15, y2 + s * 0.85], radius=s * 0.3, outline=white, width=sw)
    lg.ellipse([cx - s * 0.42, y2 + s * 0.08 - s * 0.42, cx + s * 0.42, y2 + s * 0.08 + s * 0.42], outline=white, width=sw)
    lg.rectangle([cx - s * 0.45, y2 - s * 1.0, cx + s * 0.45, y2 - s * 0.7], fill=white)
    y3 = y0 + sh * 2.5
    cw = max(1, int(2.2 * d))
    lg.line([cx - s * 0.8, y3 - s * 0.8, cx + s * 0.8, y3 + s * 0.8], fill=white, width=cw)
    lg.line([cx + s * 0.8, y3 - s * 0.8, cx - s * 0.8, y3 + s * 0.8], fill=white, width=cw)
    p.img.alpha_composite(layer)


def frame(sec, bg):
    d = DENSITY * SS
    W, H = DP_W * d, DP_H * d
    img = Image.new("RGBA", (int(W), int(H)), rgba(bg))
    p = Painter(img)
    loop = 0

    def en(i):
        if sec < 4.3:
            return ease(seg(sec, 1.7 + i * 0.1, 1.95 + i * 0.1))
        if sec < 5.35:
            return 0.0
        if sec < 7.0:
            return ease(seg(sec, 5.35, 5.55))
        return 1.0 - seg(sec, 7.0, 7.2)

    ph = H * 0.96
    pw = min(W * 0.66, ph * 0.49)
    px, py = (W - pw) / 2, (H - ph) / 2

    # phone body + side button
    p.rrect(px, py, px + pw, py + ph, pw * 0.13, 0xFF1C1C1E)
    press = ease(seg(sec, 0.9, 1.05)) - ease(seg(sec, 1.45, 1.6))
    sbx, sby, sbh = px + pw, py + ph * 0.28, ph * 0.09
    p.rrect(sbx - 1.5 * d * press, sby, sbx + 3 * d - 1.5 * d * press, sby + sbh, 2 * d, blend(0xFF48484A, 0xFF1A73E8, press))
    if 0.9 <= sec <= 2.0:
        rp = seg(sec, 0.9, 2.0)
        p.circle(sbx + 1.5 * d, sby + sbh / 2, 6 * d + rp * 26 * d, outline=0xFF1A73E8, a=1 - rp, width=2 * d)

    # screen, drawn on its own layer and clipped to a rounded rectangle
    ins = pw * 0.035
    sx, sy, sw, sh = px + ins, py + ins, pw - 2 * ins, ph - 2 * ins
    scr = Image.new("RGBA", img.size, (0, 0, 0, 0))
    q = Painter(scr)
    q.rect(sx, sy, sx + sw, sy + sh, 0xFFF2F3F5)
    gap, hh, rowH = sh * 0.022, sh * 0.12, sh * 0.155
    scroll = ease(seg(sec, 4.35, 5.1)) * (rowH + gap)

    for i in range(7):
        zh, eng, rbg, rfg, banner = ROWS[(loop + i) % len(ROWS)]
        y = sy + hh + gap + i * (rowH + gap) - scroll
        if y > sy + sh:
            break
        a = en(i)
        if banner:
            q.rrect(sx + gap, y, sx + sw - gap, y + rowH, 8 * d, rbg)
            tx, tw = sx + gap * 3, sw - gap * 6
            ty, th = y + rowH * 0.3, rowH * 0.4
            q.line(zh, tx, ty, tw, th, rfg, 1.0, True, d)
            if a > 0:
                q.rect(tx - 2 * d, ty - 2 * d, tx + tw + 2 * d, ty + th + 2 * d, rbg, a)
                q.line(eng, tx, ty, tw, th, rfg, a, True, d)
            continue
        q.rrect(sx + gap, y, sx + sw - gap, y + rowH, 8 * d, WHITE)
        th0 = rowH - gap * 2
        q.rrect(sx + gap * 2, y + gap, sx + gap * 2 + th0, y + gap + th0, 6 * d, THUMBS[(loop + i) % len(THUMBS)])
        tx = sx + gap * 3 + th0
        tw = sw - (tx - sx) - gap * 2.5
        ty, tht = y + rowH * 0.18, rowH * 0.3
        q.rrect(tx - 2 * d, ty - 1 * d, tx + tw, ty + tht + 1 * d, 4 * d, rbg)
        q.line(zh, tx, ty, tw, tht, rfg, 1.0, False, d)
        if a > 0:
            q.rrect(tx - 2 * d, ty - 1 * d, tx + tw, ty + tht + 1 * d, 4 * d, rbg, a)
            q.line(eng, tx, ty, tw, tht, rfg, a, False, d)
        q.line("¥%d.9" % (19 + (loop + i) % 6 * 10), tx, y + rowH * 0.58, tw * 0.5, rowH * 0.26, 0xFFE0262B, 1.0, True, d)

    # header with search box
    q.rect(sx, sy, sx + sw, sy + hh, 0xFFFF5000)
    bx, by, bw, bh = sx + gap * 2, sy + hh * 0.38, sw - gap * 4, hh * 0.46
    q.rrect(bx, by, bx + bw, by + bh, bh / 2, WHITE)
    q.line("搜索宝贝", bx + bh * 0.6, by + bh * 0.2, bw * 0.6, bh * 0.6, 0xFF8A8A8A, 1.0, False, d)
    ha = en(-1)
    if ha > 0:
        q.rect(bx + bh * 0.5, by + bh * 0.12, bx + bw * 0.72, by + bh * 0.88, WHITE, ha)
        q.line("Search items", bx + bh * 0.6, by + bh * 0.2, bw * 0.6, bh * 0.6, 0xFF8A8A8A, ha, False, d)

    # edge tab
    tab_in = ease(seg(sec, 1.55, 1.95)) - ease(seg(sec, 7.2, 7.6))
    if tab_in > 0:
        tw_ = sw * 0.085
        tab_h = tw_ * 3.6
        tx_ = sx + sw - tw_ * tab_in
        ty_ = sy + sh * 0.5 - tab_h / 2
        tab(q, tx_, ty_, tx_ + tw_, ty_ + tab_h, 2 if 6.75 <= sec <= 7.05 else -1, d * 0.5)

    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([sx, sy, sx + sw, sy + sh], radius=pw * 0.1, fill=255)
    clipped = Image.new("RGBA", img.size, (0, 0, 0, 0))
    clipped.paste(scr, (0, 0), mask)
    img.alpha_composite(clipped)

    # finger: swipe up, then tap ✕
    def finger(x, y, a):
        p.circle(x, y, 13 * d, color=0x55000000, a=a)
        p.circle(x, y, 13 * d, outline=WHITE, a=a, width=2 * d)

    swipe = seg(sec, 4.15, 4.3) - seg(sec, 5.0, 5.2)
    if swipe > 0:
        finger(sx + sw * 0.45, sy + sh * (0.78 - 0.3 * ease(seg(sec, 4.3, 5.05))), swipe)
    tap = seg(sec, 6.45, 6.65) - seg(sec, 7.05, 7.25)
    if tap > 0:
        tw_ = sw * 0.085
        tab_h = tw_ * 3.6
        finger(sx + sw - tw_ * 0.5, sy + sh * 0.5 + tab_h / 3, tap)

    out = img.resize((int(W / SS), int(H / SS)), Image.LANCZOS)
    return out.convert("RGB")


def main():
    out = sys.argv[1]
    bg = 0xFFF3F5F9          # the intro screen's light background
    frames = [frame(i / FPS, bg) for i in range(int(LOOP * FPS))]
    pal = [f.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE) for f in frames]
    pal[0].save(out, save_all=True, append_images=pal[1:], duration=int(1000 / FPS), loop=0, optimize=True, disposal=1)
    frames[int(3.5 * FPS)].save(out.replace(".gif", "-translated.png"))
    frames[int(0.5 * FPS)].save(out.replace(".gif", "-original.png"))
    print("frames", len(frames))


if __name__ == "__main__":
    main()
