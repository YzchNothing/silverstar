# -*- coding: utf-8 -*-
"""把 SkyRift.java 里的几何复刻成一张「天空球摊平图」，方便在聊天里看形状。

横轴 = 方位角，纵轴 = 仰角；深蓝是光幕本体，白点是星河，两侧亮线是流动的边光。
逐列填充（不用多边形），避免自交产生假形状。

参数与 SkyRift.java 保持一致；改了那边记得同步这里。
"""
import math
import numpy as np
from PIL import Image, ImageDraw

# —— 与 SkyRift.java 一致的参数 ——
SWEEP_DEG = 170.0
ELEV_DEG = 22.0
UP_DEG = 3.0
DOWN_DEG = 1.4
THORN_AMP = 1.05
BULGE_AMP = 0.30
BULGE_COUNT = 1.5
THORN_COUNT = 30
WAVE_AMP = 0.25
WAVE_COUNT = 8.0
WAVE_SPEED = 0.25
AZIMUTH_DEG = 180.0
SEGMENTS = 160
VOID = (26, 38, 64)
EDGE = (198, 236, 255)
EDGE_SHARE = 0.16
EDGE_SPEED = 0.55
EDGE_WAVES = 3.0
# 预览取 t = 0 的那一帧
T = 0.0

ROOT = r"D:\GoldenStar\mod构建\SilverStar"
MASK = ROOT + r"\src\main\resources\assets\silverstar\textures\misc\sky_rift.png"
OUT = ROOT + r"\docs\天空光幕-预览.png"


def envelope(s):
    return math.pow(max(0.0, math.sin(math.pi * s)), 0.62)


def hash01(x):
    v = math.sin(x) * 43758.5453
    return v - math.floor(v)


def thorn(s, side):
    total = 0.0
    seed = 11.3 if side == 0 else 57.7
    for i in range(THORN_COUNT):
        c = (i + 0.5) / THORN_COUNT + (hash01(seed + i * 3.7) - 0.5) * 0.024
        w = 0.004 + 0.007 * hash01(seed + i * 5.1 + 1.7)
        a = 0.30 + 0.70 * hash01(seed + i * 7.9 + 3.1)
        if i % 7 == 3:
            a *= 1.9
            w *= 0.5
        a *= 1.0 + 0.22 * math.sin(T * 0.9 + i * 1.7)
        d = (s - c) / w
        total += a * math.exp(-d * d)
    return total


def bulge(s):
    return 1.0 + BULGE_AMP * math.sin((s * BULGE_COUNT * 2.0) * math.pi + 0.6)


def travelling(s, phase, amp, waves, speed):
    return amp * math.sin((s * waves - T * speed) * math.pi * 2.0 + phase)


def azimuth(s):
    return (s - 0.5) * SWEEP_DEG + AZIMUTH_DEG


def elev_at(s, frac):
    env = envelope(s) * bulge(s)
    up = UP_DEG * env * (1.0 + THORN_AMP * thorn(s, 0))
    down = DOWN_DEG * env * (1.0 + THORN_AMP * 0.8 * thorn(s, 1))
    top = ELEV_DEG + up + travelling(s, 0.0, WAVE_AMP, WAVE_COUNT, WAVE_SPEED)
    bot = ELEV_DEG - down + travelling(s, 2.2, WAVE_AMP * 0.4, WAVE_COUNT, WAVE_SPEED)
    blend = min(1.0, max(0.0, (frac + 1.0) * 0.5))
    return bot + (top - bot) * blend


def edge_alpha(s, t):
    u = s * EDGE_WAVES - t * EDGE_SPEED
    a = 0.5 + 0.5 * math.sin(u * math.pi * 2.0)
    b = 0.5 + 0.5 * math.sin(u * math.pi * 2.0 + 2.1)
    lit = max(a, b * 0.85) ** 2.2
    return 70 + 185 * lit


def build_mask():
    """天空整体要用的遮罩：中间满、靠边淡出（和游戏里那张 sky_rift.png 同一套逻辑）。"""
    img = Image.open(MASK).convert("RGBA")
    w, h = img.size
    return np.asarray(img, dtype=np.float32)[:, :, 3] / 255.0


def main():
    mask = build_mask()
    w, h = 1800, 700
    img = Image.new("RGB", (w, h), (10, 12, 18))
    draw = ImageDraw.Draw(img)

    az_lo, az_hi = 90.0, 270.0
    el_lo, el_hi = 10.0, 40.0

    def px(az_deg, elev_deg):
        x = (az_deg - az_lo) / (az_hi - az_lo) * w
        y = h - (elev_deg - el_lo) / (el_hi - el_lo) * h
        return x, y

    # 光幕本体：逐列填充
    step = 1.0 / (SEGMENTS * 2.0)
    for i in range(SEGMENTS * 2):
        s = i / (SEGMENTS * 2.0)
        x0, _ = px(azimuth(s), 0.0)
        x1, _ = px(azimuth(s + step), 0.0)
        _, y_top = px(0.0, elev_at(s, 1.0))
        _, y_bot = px(0.0, elev_at(s, -1.0))
        if y_top > y_bot:
            y_top, y_bot = y_bot, y_top
        draw.rectangle([x0, y_top, x1 + 1, y_bot], fill=VOID)

    # 两侧流动亮边：靠边 16% 的窄带，亮度随 s、t 变
    for side in (1.0, -1.0):
        for i in range(SEGMENTS * 2):
            s = i / (SEGMENTS * 2.0)
            x0, _ = px(azimuth(s), 0.0)
            x1, _ = px(azimuth(s + step), 0.0)
            outer = elev_at(s, side)
            inner = elev_at(s, side * (1.0 - EDGE_SHARE))
            _, y0 = px(0.0, outer)
            _, y1 = px(0.0, inner)
            a = edge_alpha(s, T) / 255.0
            col = tuple(int(c * a + v * (1 - a)) for c, v in zip(EDGE, VOID))
            lo, hi = min(y0, y1), max(y0, y1)
            draw.rectangle([x0, lo, x1 + 1, hi], fill=col)

    # 星河：在遮罩里按 alpha 抽样，投到光幕内部
    rng = np.random.default_rng(20261127)
    mh, mw = mask.shape
    placed = 0
    for _ in range(14000):
        s = rng.random()
        frac = rng.uniform(-1.0, 1.0)
        u = int(rng.random() * mw) if False else int((frac + 1.0) * 0.5 * (mw - 1))
        v = int(s * (mh - 1))
        if mask[v, u] < rng.random() * 0.9:
            continue
        az = azimuth(s)
        elev = elev_at(s, frac)
        x, y = px(az, elev)
        bright = int(170 + 85 * rng.random())
        draw.point((x, y), fill=(bright, min(255, bright + 30), 255))
        placed += 1

    # 网格与标注
    for az in range(90, 271, 30):
        draw.line([px(az, el_lo), px(az, el_hi)], fill=(34, 40, 52))
    for el in range(12, 37, 6):
        draw.line([px(az_lo, el), px(az_hi, el)], fill=(34, 40, 52))
    draw.text((10, 6), "sky rift: flat bottom + arched top, 8 flowing waves   x=azimuth %.0f-%.0f  y=elevation %.0f-%.0f"
              % (az_lo, az_hi, el_lo, el_hi), fill=(150, 160, 180))

    img.save(OUT)
    print("saved", OUT, img.size, "stars", placed)


if __name__ == "__main__":
    main()
